package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

/** A saved permit names one exact plot. A moved controller or changed perimeter cannot inherit it. */
final class QuarryPlan {
    static final int FLOOR = 2047; // Upper end of the signed Y range in BlockPos.
    private static final List<Integer> DEPTHS = List.of(3, 8, 16, 32, 64, 128, FLOOR);
    static final BuilderCodec<QuarryPlan> CODEC = BuilderCodec.builder(QuarryPlan.class, QuarryPlan::new)
        .documentation("A player-locked perimeter and survey limits for a mining laser.")
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (p, v) -> p.owner = v, p -> p.owner)
        .documentation("Player who placed or claimed the laser.").add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (p, v) -> p.world = v, p -> p.world)
        .documentation("World where the perimeter was locked.").add()
        .append(new KeyedCodec<>("Controller", Codec.LONG), (p, v) -> p.controller = v, p -> p.controller)
        .documentation("Original controller position.").add()
        .append(new KeyedCodec<>("First", Codec.LONG), (p, v) -> p.first = v, p -> p.first)
        .documentation("First interior cell.").add()
        .append(new KeyedCodec<>("Facing", Codec.STRING), (p, v) -> p.facing = v, p -> p.facing)
        .documentation("Original working direction.").add()
        .append(new KeyedCodec<>("Width", Codec.INTEGER), (p, v) -> p.width = v, p -> p.width)
        .documentation("Interior width.").add()
        .append(new KeyedCodec<>("Length", Codec.INTEGER), (p, v) -> p.length = v, p -> p.length)
        .documentation("Interior length.").add()
        .append(new KeyedCodec<>("Depth", Codec.INTEGER), (p, v) -> p.depth = DEPTHS.contains(v) ? v : 3, p -> p.depth)
        .documentation("Maximum drop from the border to the floor.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (p, v) -> p.filter = Deposits.METALS.contains(v) ? v : "", p -> p.filter)
        .documentation("Optional deposit filter.").add()
        .build();

    @Nullable UUID owner;
    @Nullable private UUID world;
    private long controller, first;
    private String facing = "";
    int width, length;
    int depth = 3;
    String filter = "";
    // Never re-arm destructive work from disk. The owner can resume with another confirmation.
    boolean cutting;
    record Cover(String block, long deposit, String ore) {}
    final Long2ObjectOpenHashMap<Cover> approved = new Long2ObjectOpenHashMap<>(0);
    int searched;
    boolean covered;
    MiningMachine.Status skipped = MiningMachine.Status.NO_NODE;

    boolean locked() { return world != null; }
    boolean permits(UUID player) { return owner == null || owner.equals(player); }

    boolean contains(long pos) {
        if (!locked()) return false;
        Direction front = Direction.valueOf(facing);
        int dx = BlockPos.x(pos) - BlockPos.x(first), dz = BlockPos.z(pos) - BlockPos.z(first);
        int across = dx * front.dz - dz * front.dx, along = dx * front.dx + dz * front.dz;
        int below = BlockPos.y(first) - BlockPos.y(pos);
        return across >= 0 && across < width && along >= 0 && along < length && below >= 0 && below <= depth;
    }

    boolean matches(UUID dimension, long pos, Direction front, WorkArea area) {
        return owner != null && dimension.equals(world) && controller == pos && facing.equals(front.name())
            && area.valid() && area.first() == first && area.front() == front && width == area.width() && length == area.depth();
    }

    void lock(UUID player, UUID dimension, long pos, WorkArea area) {
        owner = player;
        world = dimension;
        controller = pos;
        first = area.first();
        width = area.width();
        length = area.depth();
        facing = area.front().name();
    }

    void cycleDepth() {
        depth = DEPTHS.get((DEPTHS.indexOf(depth) + 1) % DEPTHS.size());
    }

    void cycleFilter() {
        int next = Deposits.METALS.indexOf(filter) + 1;
        filter = next == Deposits.METALS.size() ? "" : Deposits.METALS.get(next);
    }

    void resetSearch() {
        searched = 0;
        covered = false;
        skipped = MiningMachine.Status.NO_NODE;
    }

    QuarryPlan copy() {
        var plan = new QuarryPlan();
        plan.owner = owner;
        plan.world = world;
        plan.controller = controller;
        plan.first = first;
        plan.facing = facing;
        plan.width = width;
        plan.length = length;
        plan.depth = depth;
        plan.filter = filter;
        // Copy the plot, never the owner's live approval to change it.
        return plan;
    }
}
