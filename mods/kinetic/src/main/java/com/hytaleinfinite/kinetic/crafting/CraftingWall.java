package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * A face has exactly one outgoing arrow. Starting at each outlet and walking upstream gives
 * disjoint recipes even when several walls touch. A face never reached belongs to a loop.
 */
public final class CraftingWall {
    private static final int MAX_SIDE = 9;
    private static final double FRONT = .51;
    private static final double FINISH = 2;
    private static final String LOOP = "Arrow loop · turn one arrow towards an output";

    private CraftingWall() {}

    /** A rigid deck has its own complete set of neighbours and speed readings. */
    public static final class Mounted {
        record Table(String id, BenchBlock bench) {}

        private final Long2ObjectOpenHashMap<Face> faces = new Long2ObjectOpenHashMap<>();
        private final Long2ObjectOpenHashMap<Table> tables = new Long2ObjectOpenHashMap<>();
        private long[] positions;

        public void add(long pos, MechanicalCrafter block, Direction front, float rpm, @Nullable ItemPort output) {
            if (positions != null) throw new IllegalStateException("Wall already assembled");
            var face = new Face(pos, block, front);
            face.speed = rpm;
            face.output = output;
            faces.put(pos, face);
        }

        public void install(long pos, String id, BenchBlock bench) { tables.put(pos, new Table(id, bench)); }
        @Nullable Table table(long pos) { return tables.get(pos); }

        /** Item position relative to the same grid as the faces, including a cover or part in transit. */
        @Nullable public ItemDisplays.Shown sample(long pos) {
            var face = faces.get(pos);
            return face == null ? null : face.sample();
        }

        public boolean advance(World world, long origin) {
            if (positions == null) {
                positions = faces.keySet().toLongArray();
                Arrays.sort(positions);
                for (long pos : positions) faces.get(pos).link(null, faces);
            }
            for (var face : faces.values()) face.motion = 0;
            return process(world, null, positions, faces, null, this, origin);
        }
    }

    private static final class Face {
        final long pos;
        final MechanicalCrafter block;
        final Direction front;
        final Direction arrow;
        final long destination;
        final int column;
        final int row;
        @Nullable Face next;
        @Nullable Face first;
        @Nullable Face sibling;
        int depth = -1;
        boolean edge;
        boolean dirty;
        double motion;
        int span;
        float speed;
        @Nullable ItemPort output;

        Face(long pos, MechanicalCrafter block, Direction front) {
            this.pos = pos;
            this.block = block;
            this.front = front;
            this.arrow = block.arrow().direction(front);
            this.destination = BlockPos.offset(pos, arrow);
            this.column = x() * front.dz - z() * front.dx;
            this.row = -y();
        }

        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }

        void link(@Nullable World world, Long2ObjectOpenHashMap<Face> faces) {
            Face to = faces.get(destination);
            if (to != null && to.front == front) {
                next = to;
                sibling = to.first;
                to.first = this;
            }
            if (world == null) return;
            // Never start a smaller recipe just because one end of the wall has unloaded.
            int along = front.dx == 0 ? x() : z();
            if ((along & 31) == 0 || (along & 31) == 31) {
                int step = (along & 31) == 0 ? -1 : 1;
                edge = Blocks.sectionRef(world, x() + step * Math.abs(front.dz), y(), z() + step * Math.abs(front.dx)) == null;
            }
        }

        void idle(String reason) {
            dirty |= block.order != 0 || block.progress != 0 || !block.shipment.isEmpty();
            block.cancel();
            block.status = reason;
        }

        void show(World world, ItemDisplays displays) {
            if (dirty) {
                BlockEntities.markChanged(world, x(), y(), z());
            }
            MechanicalCrafters.paint(world, x(), y(), z(), block.state());
            var picture = sample();
            if (picture == null) displays.show(world, pos);
            else displays.show(world, pos, picture);
        }

        @Nullable ItemDisplays.Shown sample() {
            ItemStack item = block.item();
            if (item == null && !block.covered()) return null;
            Vector3d at = new Vector3d(x() + .5 + front.dx * FRONT, y() + .34, z() + .5 + front.dz * FRONT);
            float yaw = (float) Math.atan2(-front.dx, -front.dz);
            if (item == null) {
                return new ItemDisplays.Shown(new ItemStack("Kinetic_Plate_Iron", 1),
                    at.add(0, .15, 0), yaw, (float) (Math.PI / 2), .65f);
            }
            float scale = .85f;
            if (motion > 0) {
                // Once items meet, keep their original positions in a miniature of the recipe.
                Face here = this;
                double left = motion;
                while (here.next != null && left >= 1) {
                    here = here.next;
                    left--;
                }
                double mix = here.next == null ? 0 : left * left * (3 - 2 * left);
                double right = here.column - column + here.arrow.dx * mix * front.dz - here.arrow.dz * mix * front.dx;
                double up = row - here.row + here.arrow.dy * mix;
                double spread = Math.clamp(1 - (motion - depth) / FINISH, 0, 1);
                double factor = 1 - spread * .7 / Math.max(1, span);
                at.add(front.dz * right * factor, up * factor + .08, -front.dx * right * factor);
                scale = span <= 2 ? .65f : span <= 3 ? .5f : .35f;
            }
            return new ItemDisplays.Shown(item, at, yaw, scale);
        }
    }

    static void run(World world, KineticNetworks networks, long[] positions, ItemDisplays displays) {
        Long2ObjectOpenHashMap<Face> faces = new Long2ObjectOpenHashMap<>(positions.length);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            MechanicalCrafter block = MechanicalCrafter.at(world, x, y, z);
            if (block != null) {
                faces.put(pos, new Face(pos, block, MechanicalCrafters.front(world, x, y, z)));
            } else {
                displays.show(world, pos);
            }
        }
        for (long pos : positions) {
            Face face = faces.get(pos);
            if (face != null) {
                face.link(world, faces);
            }
        }
        process(world, networks, positions, faces, displays, null, 0);
    }

    private static boolean process(World world, @Nullable KineticNetworks networks, long[] positions,
                                   Long2ObjectOpenHashMap<Face> faces, @Nullable ItemDisplays displays,
                                   @Nullable Mounted deck, long origin) {
        List<Face> group = new ArrayList<>();
        for (long pos : positions) {
            Face end = faces.get(pos);
            if (end == null || end.next != null) {
                continue;
            }
            group.clear();
            group.add(end);
            end.depth = 0;
            for (int i = 0; i < group.size(); i++) {
                Face parent = group.get(i);
                for (Face child = parent.first; child != null; child = child.sibling) {
                    child.depth = parent.depth + 1;
                    group.add(child);
                }
            }
            tick(world, networks, end, group, deck, deck == null ? end.pos : origin);
        }
        boolean changed = false;
        for (Face face : faces.values()) {
            if (face.depth < 0) {
                face.idle(LOOP);
            }
            if (displays != null) face.show(world, displays);
            changed |= face.dirty;
            face.dirty = false;
        }
        return changed;
    }

    private static void stop(List<Face> group, String reason) {
        for (Face face : group) {
            face.idle(reason);
        }
    }

    private static void tick(World world, @Nullable KineticNetworks networks, Face end, List<Face> group,
                             @Nullable Mounted deck, long soundAt) {
        if (group.size() > MAX_SIDE * MAX_SIDE) {
            stop(group, "Grid too large · up to 9 × 9");
            return;
        }
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        int filled = 0;
        int blanks = 0;
        boolean pulse = false;
        boolean output = false;
        boolean stacked = false;
        for (Face face : group) {
            MechanicalCrafter block = face.block;
            block.needed = 1;
            stacked |= block.supplied() > 1;
            if (face.edge) {
                // Pause with the ingredients in their original blocks until the neighbour is back.
                for (Face member : group) {
                    member.block.status = "Waiting for the rest of the wall to load";
                    member.block.busy = false;
                    member.block.pulse = false;
                }
                return;
            }
            pulse |= block.pulse;
            block.pulse = false;
            if (block.finished()) {
                output = true;
            } else if (block.item() != null) {
                filled++;
                left = Math.min(left, face.column);
                right = Math.max(right, face.column);
                top = Math.min(top, face.row);
                bottom = Math.max(bottom, face.row);
            } else if (!block.covered()) {
                blanks++;
            }
        }
        if (output) {
            boolean ready = end.block.finished();
            if (ready) {
                export(deck == null ? world : null, end);
            }
            stop(group, !ready ? "Collect the finished item before loading again"
                : end.block.finished() ? "Output waiting · collect it or clear the destination" : "Delivered");
            return;
        }
        if (filled == 0 || blanks > 0 && !pulse && end.block.order == 0) {
            stop(group, "Loaded " + filled + " · open " + blanks + " · a pulse skips open spaces");
            return;
        }
        int width = right - left + 1, height = bottom - top + 1;
        if (width > MAX_SIDE || height > MAX_SIDE) {
            stop(group, "Grid too large · up to 9 × 9");
            return;
        }
        var cells = new ItemStack[width * height];
        Arrays.fill(cells, ItemStack.EMPTY);
        long key = 1;
        float speed = Float.MAX_VALUE;
        for (Face face : group) {
            MechanicalCrafter block = face.block;
            if (block.item() != null) cells[(face.row - top) * width + face.column - left] = block.item();
            // Relocating an intact wall keeps its order. Changing the pattern still restarts it.
            key = 31 * key + (face.column - end.column) * 257L + face.row - end.row;
            if (block.item() != null) key = 31 * key + block.item().hashCode() + block.supplied() - 1;
            key = 31 * key + block.arrow().ordinal() + (block.covered() ? 4 : 0);
            speed = Math.min(speed, Math.abs(networks == null ? face.speed : networks.speed(face.x(), face.y(), face.z())));
        }
        String product = end.block.product.isEmpty() ? end.block.shipment : end.block.product;
        var resolved = WallCrafts.resolve(new WallAccess(world, end.pos, end.block, deck), Arrays.asList(cells), width, product, stacked);
        if (!resolved.missing().isEmpty()) {
            // Leave a parcel and any pulse in place while the required bench is offline.
            for (Face member : group) {
                member.block.status = resolved.missing();
                member.block.busy = false;
            }
            end.block.pulse = pulse;
            return;
        }
        if (resolved.quantities() != null) {
            boolean complete = true;
            for (Face face : group) {
                if (face.block.item() == null) continue;
                int expected = resolved.quantities()[(face.row - top) * width + face.column - left];
                face.block.needed = expected;
                complete &= face.block.supplied() == expected;
            }
            if (!complete) {
                for (Face face : group) {
                    var block = face.block;
                    block.busy = false;
                    block.status = block.supplied() > block.needed ? "Take excess material off this face"
                        : block.supplied() == block.needed || block.item() == null ? "Waiting for the rest of the ingredients"
                        : "Supply more of this item · " + block.supplied() + " / " + block.needed;
                }
                end.block.pulse = pulse;
                return;
            }
        }
        var result = resolved.made();
        var job = resolved.recipe();
        if (job != null) key = 31 * key + job.getId().hashCode();
        if (result != null) key = 31 * key + result.hashCode();
        if (key == 0) {
            key = 1;
        }
        if (result == null || job == null) {
            stop(group, "No matching recipe · check the layout and arrows");
            return;
        }
        if (end.block.order != key) {
            if (blanks > 0 && !pulse) {
                stop(group, "Layout changed · send a new pulse");
                return;
            }
            end.block.order = key;
            end.block.progress = 0;
            end.dirty = true;
        }
        int depth = group.getLast().depth;
        double before = end.block.progress;
        double progress = before;
        if (speed > 0) {
            // One move costs 1000 units at twenty updates per second. Finishing takes two moves.
            progress += Math.clamp(speed, 4, 250) / (50.0 * Math.max(1, world.getTps()));
            end.block.progress = progress;
            end.dirty = true;
            if (before <= depth && progress > depth) {
                MechanicalCrafters.sound(world, soundAt, "SFX_Kinetic_Crafter");
            } else if (progress < depth && (int) before < (int) progress) {
                MechanicalCrafters.sound(world, soundAt, "SFX_Kinetic_Engage");
            }
        }
        if (progress >= depth + FINISH) {
            // The entire pattern was rechecked on this tick. Publish the result only after the
            // ingredients are gone. No external ports are called during this exchange.
            var products = WallCrafts.finish(job);
            for (Face face : group) {
                face.block.consume();
                face.block.status = "Craft complete";
                face.dirty = true;
            }
            end.block.produce(products);
            return;
        }
        String status = speed == 0 ? "Waiting for rotation at the back"
            : "Crafting · " + Math.min(99, (int) (100 * progress / (depth + FINISH))) + "%";
        for (Face face : group) {
            MechanicalCrafter block = face.block;
            if (face != end && block.order != 0) {
                block.cancel();
                face.dirty = true;
            }
            block.busy = speed > 0;
            block.status = status;
            face.span = Math.max(width, height);
            face.motion = Math.max(0, progress - (depth - face.depth));
        }
    }

    /** The output face is a buffer. A full destination or a partial transfer never discards the rest. */
    private static void export(@Nullable World world, Face end) {
        long pos = end.destination;
        var port = world == null ? end.output : ItemLookup.find(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), end.arrow.opposite());
        ItemStack stack = end.block.item();
        if (port != null && port.canInsert() && stack != null) {
            int count = port.insert(stack, false);
            if (count > 0) {
                end.block.sent(count);
                end.dirty = true;
            }
        }
    }
}
