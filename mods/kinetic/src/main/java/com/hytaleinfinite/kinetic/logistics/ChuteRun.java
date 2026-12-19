package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fan.Fans;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

/**
 * Loaded chute connections for this tick. A physical connection always runs downhill. Air can
 * travel either way, so two passes over height propagate fan pressure without a recursive search.
 */
final class ChuteRun {
    @Nullable private final World world;
    @Nullable private final MountedChutes deck;
    private final int x, y, z;
    private final Chute chute;
    private final List<ChuteRun> upper = new ArrayList<>(1);
    private final ChuteRun lower;
    private final float topFan;
    private final float bottomFan;
    private float pull;
    private float push;

    ChuteRun(World world, long pos, Chute chute, Long2ObjectOpenHashMap<ChuteRun> below) {
        this(world, null, pos, chute, chute.outlet(), below);
    }

    ChuteRun(@Nullable World world, @Nullable MountedChutes deck, long pos, Chute chute, Direction outlet,
             Long2ObjectOpenHashMap<ChuteRun> below) {
        this.world = world;
        this.deck = deck;
        this.chute = chute;
        x = BlockPos.x(pos);
        y = BlockPos.y(pos);
        z = BlockPos.z(pos);
        lower = chute.blocked ? null : below.get(BlockPos.pack(x + outlet.dx, y - chute.drop(), z + outlet.dz));
        if (lower != null) lower.upper.add(this);
        topFan = -fan(UP);
        bottomFan = lower == null && outlet == DOWN ? fan(DOWN) : 0;
        pull = topFan;
    }

    private float fan(Direction side) {
        int h = y + side.dy;
        if (deck != null) return deck.ports.fan(BlockPos.pack(x, h, z), side.opposite());
        if (Blocks.sectionRef(world, x, h, z) == null || Fans.at(world, x, h, z) == null) return 0;
        var fan = KineticBlock.of(Blocks.type(world, x, h, z));
        if (fan == null || fan.front(Blocks.rotation(world, x, h, z)) != side.opposite()) return 0;
        return KineticNetworks.of(world).speed(x, h, z);
    }

    void pull() {
        if (lower != null) lower.pull += pull;
    }

    void push() {
        push = lower == null ? bottomFan : lower.push / lower.upper.size();
        chute.air = Math.clamp(pull + push, -256f, 256f);
        chute.sideOutput = chute.rising() ? topFan != 0 : bottomFan != 0;
        if (world != null) Chutes.trace(world, chute, x, y, z);
    }

    private boolean closed() { return chute.powered() || chute.blocked; }

    private void save() {
        if (deck != null) deck.changed = true;
        else BlockEntities.markChanged(world, x, y, z);
    }

    void tick(boolean rising) {
        if (chute.rising() != rising || closed()) return;
        if (chute.wait > 0) {
            chute.wait--;
            if (chute.falling()) save();
            return;
        }
        if (chute.isEmpty() || chute.gathering()) {
            chute.wait = Chutes.RETRY_TICKS;
            if (fill()) save();
            return;
        }
        chute.falling = false;
        var stack = chute.items();
        ChuteRun next = next(stack);
        if (next != null) {
            int accepted = next.chute.receive(stack, false, true);
            if (accepted > 0) {
                chute.give(accepted);
                next.save();
                save();
            }
        } else if (terminal()) {
            int sent = output(stack);
            if (sent > 0) {
                chute.give(sent);
                save();
            }
            if (!chute.isEmpty()) chute.wait = Chutes.RETRY_TICKS;
        }
    }

    private boolean terminal() {
        return chute.rising() ? upper.isEmpty() : lower == null && chute.outlet() == DOWN;
    }

    /** In a reverse junction, prefer the strongest available pull. Ties follow stable position order. */
    @Nullable
    private ChuteRun next(ItemStack stack) {
        if (!chute.rising()) return lower != null && !lower.chute.rising() ? lower : null;
        ChuteRun best = null;
        for (var branch : upper) {
            if (branch.closed() || !branch.chute.rising() || branch.chute.room() == 0 || !branch.chute.matches(stack)) continue;
            if (best == null || best.chute.air < branch.chute.air) best = branch;
        }
        return best;
    }

    /** Check all intervening cards, locks, exact batch requirements and destination space before drawing. */
    private int required(ItemStack stack) {
        int required = 0;
        int minimumRoom = 1;
        boolean inTransit = false;
        for (ChuteRun node = this; node != null; node = node.next(stack)) {
            Chute part = node.chute;
            if (node.closed() || !part.matches(stack)) return -1;
            // Ordinary segments can follow one another through a busy column. A downstream
            // exact gate must first account for all smaller loads already headed towards it.
            if (!part.isEmpty() && !part.gathering()) inTransit = true;
            if (part.exact()) {
                if (inTransit) return -1;
                if (required == 0) required = part.room();
                minimumRoom = Math.max(minimumRoom, part.amount());
            }
            if (node.terminal()) {
                return node.admit(stack, minimumRoom, required);
            }
        }
        return -1;
    }

    /** An exact funnel cannot accept a one-item probe. Ask before pulling anything out of the source. */
    private int admit(ItemStack stack, int minimum, int required) {
        if (chute.sideOutput) {
            if (chute.sealed()) return -1;
            for (var side : Direction.ALL) {
                if (side.dy != 0) continue;
                var receiver = port(side);
                if (receiver == null) continue;
                int need = admit(receiver, stack, minimum, required);
                if (need >= 0) return need;
            }
            return -1;
        }
        var end = chute.rising() ? UP : DOWN;
        var receiver = port(end);
        if (receiver != null) return admit(receiver, stack, minimum, required);
        return world != null && stack.getItem().getMaxStack() >= minimum && Blocks.isClear(Blocks.type(world, x, y + end.dy, z)) ? required : -1;
    }

    private int admit(ItemPort receiver, ItemStack stack, int minimum, int required) {
        if (!receiver.canInsert()) return -1;
        int batch = Math.max(1, receiver.minimumInsert());
        if (batch > chute.amount() || batch > 1 && required != 0 && minimum % batch != 0) return -1;
        int probe = batch > 1 ? batch : minimum;
        if (stack.getItem().getMaxStack() < Math.max(probe, minimum)
                || receiver.insert(stack.withQuantity(probe), true) < probe) return -1;
        return required > 0 || batch == 1 ? required : batch;
    }

    private boolean fill() {
        boolean rising = chute.rising();
        if (rising ? lower != null || chute.outlet() != DOWN : !upper.isEmpty()) return false;
        if ((rising ? bottomFan : topFan) != 0) {
            if (chute.sealed()) return false;
            // The fan covers one end. It leaves the four sides at that end for inventory connections.
            for (Direction side : Direction.ALL) {
                if (side.dy == 0 && draw(port(side))) return true;
            }
            return false;
        }
        Direction inlet = rising ? DOWN : UP;
        if (deck != null) return draw(port(inlet));
        int h = y + inlet.dy;
        if (Blocks.sectionRef(world, x, h, z) == null || Chutes.at(world, x, h, z) != null) return false;
        var source = port(inlet);
        if (source != null) return draw(source);
        if (!Blocks.isClear(Blocks.type(world, x, h, z))) return false;
        int depth = 1;
        if (rising) {
            int reach = 1 + (int) Math.min(3, chute.air / 64);
            while (depth < reach && Blocks.isClear(Blocks.type(world, x, y - depth - 1, z))) depth++;
        }
        return DroppedItems.collect(world, new Vector3d(x, rising ? y - depth : y + .9, z),
            new Vector3d(x + 1, rising ? y + .1 : y + 1.5, z + 1), new Mouth()) > 0;
    }

    /** Simulate across fragmented slots, counting only identical variants toward any one exact batch. */
    private boolean draw(@Nullable ItemPort source) {
        if (source == null || !source.canExtract()) return false;
        if (ItemStack.isEmpty(chute.sample())) source = source.outputsOnly();
        var counted = new HashMap<ItemStack, Integer>();
        var offer = source.extract(chute.room(), stack -> {
            int need = required(stack);
            if (need < 0) return false;
            if (stack.getQuantity() >= need) return true;
            return counted.merge(stack.withQuantity(1), stack.getQuantity(), Integer::sum) >= need;
        }, true);
        if (ItemStack.isEmpty(offer)) return false;
        int need = required(offer);
        if (need < 0) return false;
        int limit = need == 0 ? chute.room() : Math.min(need, chute.room());
        // Some ports expose a larger stored stack than their allowed withdrawal.
        if (need > 0 && offer.getQuantity() < limit && !counted.containsKey(offer.withQuantity(1))) return false;
        int count = 0;
        ItemStack actual = null;
        while (count < limit) {
            var part = source.extract(limit - count,
                item -> offer.equals(item.withQuantity(offer.getQuantity())), false);
            if (ItemStack.isEmpty(part)) break;
            count += part.getQuantity();
            actual = part.withQuantity(count);
            if (need == 0) break;
        }
        if (actual == null) return false;
        chute.take(actual);
        return true;
    }

    @Nullable
    private ItemPort port(Direction side) {
        int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
        if (deck != null) return deck.ports.port(BlockPos.pack(nx, ny, nz), side.opposite());
        if (Blocks.sectionRef(world, nx, ny, nz) == null || Chutes.at(world, nx, ny, nz) != null) return null;
        return ItemLookup.find(world, nx, ny, nz, side.opposite());
    }

    private int output(ItemStack stack) {
        if (chute.sideOutput) {
            if (chute.sealed()) return 0;
            for (Direction side : Direction.ALL) {
                if (side.dy != 0) continue;
                ItemPort port = port(side);
                if (port == null || !port.canInsert()) continue;
                int taken = port.insert(stack, false);
                if (taken > 0) return taken;
            }
            return 0;
        }
        Direction end = chute.rising() ? UP : DOWN;
        ItemPort port = port(end);
        if (port != null) return port.canInsert() ? port.insert(stack, false) : 0;
        if (world == null || !Blocks.isClear(Blocks.type(world, x, y + end.dy, z))) return 0;
        var from = new Vector3d(x + .5, y + (chute.rising() ? 1.2 : -.4), z + .5);
        var speed = new Vector3d(0, chute.rising() ? 3 + chute.air / 32 : 0, 0);
        return DroppedItems.spawn(world, from, speed, stack) == null ? 0 : stack.getQuantity();
    }

    private final class Mouth implements ItemPort {
        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (chute.room() == 0) return 0;
            int need = required(stack);
            if (need < 0 || stack.getQuantity() < need) return 0;
            return chute.receive(need == 0 ? stack : stack.withQuantity(need), simulate, false);
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }
    }
}
