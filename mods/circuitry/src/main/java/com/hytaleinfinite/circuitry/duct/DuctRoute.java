package com.hytaleinfinite.circuitry.duct;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.circuitry.duct.IndustrialDucts.*;

/** One bounded walk per dispatch. Straight casings, branch frames and outlet grilles have distinct jobs. */
final class DuctRoute {
    private static final int LIMIT = 96;
    private static final int REACH = 32;
    private static final int STACK = 8;
    private static final int MEASURE = 1000;
    private static final int CHARGE = 4096;

    private DuctRoute() {}

    private record Step(long pos, Direction along, @Nullable Step parent, int depth) {}
    private record End(long pos, Direction face, long base) {
        static End at(World w, long pos, Direction face) {
            if (!awake(w, pos)) return null;
            long base = Blocks.base(w, x(pos), y(pos), z(pos));
            return awake(w, base) ? new End(pos, face, base) : null;
        }

        ItemPort items(World w) { return ItemLookup.find(w, x(pos), y(pos), z(pos), face); }
    }

    private record Offer(@Nullable ItemStack item, String fluid, int amount) {
        ItemStack visual() {
            if (item != null) return item.withQuantity(1);
            return new ItemStack(fluid.isEmpty() ? "Circuitry_Duct_Energy_Pulse" : "Circuitry_Duct_Fluid_Pulse");
        }
    }

    static final class Trip {
        private final Step[] path;
        private final int outlet;
        private final Offer offer;
        private final ItemStack visual;
        private double progress;

        Trip(Step end, int outlet, Offer offer) {
            this.path = new Step[end.depth + 1];
            for (Step s = end; s != null; s = s.parent) path[s.depth] = s;
            this.outlet = outlet;
            this.offer = offer;
            this.visual = offer.visual();
        }

        String description() {
            String unit = offer.item != null ? " × " + offer.item.getItemId()
                : offer.fluid.isEmpty() ? " E" : " mB " + offer.fluid;
            return "Sending " + offer.amount + unit + " · " + (path.length - 1) + " blocks";
        }

        ItemDisplays.Shown display() {
            int n = (int) progress;
            long point = path[n].pos;
            var d = path[n + 1].along;
            return new ItemDisplays.Shown(visual, new Vector3d(x(point) + .5, y(point) + .44, z(point) + .5)
                .add((progress - n) * d.dx, (progress - n) * d.dy, (progress - n) * d.dz), 0f, .70f);
        }

        /** Only a preview moves. Breaking, closing or unloading a joint cancels without taking anything. */
        boolean advance(World w, DuctDrive drive) {
            progress = Math.min(path.length - 1, progress + 8.0 / Math.max(1, w.getTps()));
            if (!awake(w, path[(int) Math.ceil(progress)].pos)) {
                drive.status = "Path unloaded";
                return true;
            }
            if (progress < path.length - 1) return false;
            var start = path[0];
            if (outward(w, start.pos, drive) != start.along) {
                drive.status = "Fan turned";
                return true;
            }
            for (int n = 1; n < path.length; n++) {
                var s = path[n];
                int ports = ports(w, s.pos, n == path.length - 1);
                if ((ports & bit(s.along.opposite())) == 0 || n + 1 < path.length && (ports & bit(path[n + 1].along)) == 0) {
                    drive.status = "Route interrupted";
                    return true;
                }
            }
            var src = End.at(w, offset(start.pos, start.along.opposite()), start.along);
            var end = path[path.length - 1];
            var dst = End.at(w, offset(end.pos, end.along), end.along.opposite());
            if (src == null || dst == null || src.base == dst.base
                    || exchange(w, drive, src, dst, offer) == null) {
                drive.status = "Ports changed · retrying";
            } else {
                drive.next = outlet + 1;
                drive.status = "Delivered";
                drive.delivered = true;
            }
            return true;
        }
    }

    private static int bit(Direction side) { return 1 << side.ordinal(); }

    /** Port mask in world coordinates. A hatch is always the terminal, never a pass-through. */
    private static int ports(World w, long pos, boolean hatch) {
        if (!awake(w, pos)) return 0;
        String kind = id(w, pos);
        if (hatch ? !COVER.equals(kind) : !SECTION.equals(kind) && !FRAME.equals(kind)) return 0;
        String state = Blocks.state(w, x(pos), y(pos), z(pos));
        if (state.endsWith("Shut")) return 0;
        if (FRAME.equals(kind)) {
            int mask = panels(state);
            if (mask == 0) return 63;
            int open = 0;
            for (var face : Direction.ALL) {
                if ((mask & bit(face)) == 0) open |= bit(rotated(w, pos, face));
            }
            return open;
        }
        var axis = rotated(w, pos, Direction.UP);
        return bit(axis) | bit(axis.opposite());
    }

    static Trip plan(World world, long fan, DuctDrive drive) {
        Direction forward = outward(world, fan, drive);
        End source = End.at(world, offset(fan, forward.opposite()), forward);
        if (source == null) {
            drive.status = "Source unloaded";
            return null;
        }
        var exits = new ArrayList<Step>();
        var queue = new ArrayDeque<Step>();
        var visited = new LongOpenHashSet();
        visited.add(fan);
        queue.add(new Step(fan, forward, null, 0));
        while (!queue.isEmpty()) {
            Step here = queue.remove();
            int mask = here.depth == 0 ? bit(forward) : ports(world, here.pos, false);
            for (Direction along : Direction.ALL) {
                if ((mask & bit(along)) == 0) continue;
                long next = offset(here.pos, along);
                if (visited.contains(next) || !awake(world, next)) continue;
                boolean end = COVER.equals(id(world, next));
                if ((ports(world, next, end) & bit(along.opposite())) == 0) continue;
                if (here.depth >= REACH || visited.size() >= LIMIT) {
                    drive.status = "Route too large · 32 blocks from fan, 96 pieces total";
                    return null;
                }
                visited.add(next);
                var step = new Step(next, along, here, here.depth + 1);
                if (end) exits.add(step);
                else queue.add(step);
            }
        }
        for (int i = 0; i < exits.size(); i++) {
            int index = (drive.next % exits.size() + i) % exits.size();
            Step end = exits.get(index);
            var sink = End.at(world, offset(end.pos, end.along), end.along.opposite());
            if (sink == null || sink.base == source.base) continue;
            Offer offer = exchange(world, drive, source, sink, null);
            if (offer != null) return new Trip(end, index, offer);
        }
        drive.status = exits.isEmpty() ? "Connect duct to an open grille" : "Check source and receiving ports";
        return null;
    }

    /** Run a preview first. At contact, resolve fresh ports and check capacity before each withdrawal. */
    private static Offer exchange(World w, DuctDrive d, End from, End to, @Nullable Offer wanted) {
        return switch (d.load) {
            case ITEMS -> items(w, d, from, to, wanted);
            case FLUID -> fluid(w, d, from, to, wanted);
            case POWER -> power(w, d, from, to, wanted);
        };
    }

    private static Offer items(World w, DuctDrive d, End from, End to, @Nullable Offer wanted) {
        var input = from.items(w);
        var src = input == null ? null : input.outputsOnly();
        var dst = to.items(w);
        if (dst == null || !dst.canInsert()
                || input != null && input.storageKey(from.base).equals(dst.storageKey(to.base))) return null;
        int limit = wanted == null ? STACK : wanted.amount;
        int minimum = Math.max(1, dst.minimumInsert());
        if (limit < minimum) return null;
        ItemStack stock = d.spare;
        if (stock == null) {
            if (src == null || !src.canExtract()) return null;
            // A trip only previews the cargo. At arrival, recheck a complete lot against
            // the live receiver and skip smaller stacks of the same item on both passes.
            stock = src.extract(limit, s -> s.getQuantity() >= minimum && (wanted == null || s.isStackableWith(wanted.item))
                && dst.previewInsertFrom(input, s.withQuantity(Math.min(s.getQuantity(), limit))) >= minimum, true);
        }
        if (ItemStack.isEmpty(stock)) return null;
        var batch = stock.withQuantity(Math.min(stock.getQuantity(), limit));
        int n = d.spare == null ? dst.previewInsertFrom(input, batch) : dst.insert(batch, true);
        if (n < minimum) return null;
        if (wanted == null) return new Offer(stock.withQuantity(1), "", n);
        if (d.spare == null) d.spare = src.extract(n,
            s -> s.getQuantity() >= n && s.isStackableWith(wanted.item), false);
        if (ItemStack.isEmpty(d.spare)) return null;
        int sent = dst.insert(d.spare.withQuantity(Math.min(n, d.spare.getQuantity())), false);
        int left = d.spare.getQuantity() - sent;
        d.spare = left > 0 ? d.spare.withQuantity(left) : null;
        return sent == 0 ? null : wanted;
    }

    private static Offer fluid(World w, DuctDrive d, End from, End to, @Nullable Offer wanted) {
        long a = from.pos, b = to.pos;
        var targets = FluidLookup.findAll(w, x(b), y(b), z(b), to.face);
        if (targets.isEmpty()) return null;
        if (d.remainder > 0) return transfer(d, null, targets, wanted);
        for (var src : FluidLookup.findAll(w, x(a), y(a), z(a), from.face)) {
            if (!src.canExtract()) continue;
            var offer = transfer(d, src, targets, wanted);
            if (offer != null || d.remainder > 0) return offer;
        }
        return null;
    }

    /** A shared valve can expose several tanks. A paid remainder always goes first. */
    private static Offer transfer(DuctDrive d, @Nullable FluidPort src, java.util.List<FluidPort> targets,
                                  @Nullable Offer wanted) {
        String id = src == null ? d.fluid : src.fluid();
        if (id.isEmpty() || wanted != null && !id.equals(wanted.fluid)) return null;
        int limit = wanted == null ? MEASURE : wanted.amount;
        int available = src == null ? Math.min(limit, d.remainder) : src.extract(id, limit, true);
        if (available <= 0) return null;
        for (var dst : targets) {
            if (!dst.canInsert() || src != null && FluidLookup.identity(src) == FluidLookup.identity(dst)) continue;
            int n = dst.insert(id, available, true);
            if (n <= 0) continue;
            if (wanted == null) return new Offer(null, id, n);
            if (src != null) {
                d.remainder = src.extract(id, n, false);
                if (d.remainder <= 0) return null;
                d.fluid = id;
            }
            int sent = dst.insert(id, Math.min(n, d.remainder), false);
            d.remainder -= sent;
            if (d.remainder == 0) d.fluid = "";
            return sent == 0 ? null : wanted;
        }
        return null;
    }

    private static Offer power(World w, DuctDrive d, End from, End to, @Nullable Offer wanted) {
        long a = from.pos, b = to.pos;
        var src = EnergyLookup.find(w, x(a), y(a), z(a), from.face);
        var dst = EnergyLookup.find(w, x(b), y(b), z(b), to.face);
        if (dst == null || src == dst || !dst.canInsert()
                || d.remainder == 0 && (src == null || !src.canExtract())) return null;
        long available = d.remainder > 0 ? d.remainder : src.extract(wanted == null ? CHARGE : wanted.amount, true);
        int n = available > 0 ? (int) dst.insert(available, true) : 0;
        if (n <= 0) return null;
        if (wanted == null) return new Offer(null, "", n);
        if (d.remainder == 0) d.remainder = (int) src.extract(n, false);
        int sent = d.remainder > 0 ? (int) dst.insert(Math.min(n, d.remainder), false) : 0;
        d.remainder -= sent;
        return sent == 0 ? null : wanted;
    }
}
