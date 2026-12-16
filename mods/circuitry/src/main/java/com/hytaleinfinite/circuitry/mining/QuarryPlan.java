package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

/** The plot can be saved. Permission to mine exists only for a run started by the owner. */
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
        .build();

    @Nullable UUID owner;
    @Nullable private UUID world;
    private long controller, first;
    private String facing = "";
    int width, length;
    int depth = 3;

    // No codec or clone path for a live authorization. The same instance must survive each callback.
    record Run(UUID dimension, long pos, Direction front) {}
    @Nullable Run run;
    int searched;
    MiningMachine.Status skipped = MiningMachine.Status.COMPLETE;

    boolean locked() { return world != null; }
    boolean permits(UUID player) { return owner == null || owner.equals(player); }

    boolean matches(UUID dimension, long pos, Direction front, WorkArea area) {
        return owner != null && world != null && world.equals(dimension) && controller == pos && facing.equals(front.name())
            && area.valid() && area.first() == first && area.front() == front && width == area.width() && length == area.depth();
    }

    boolean authorized(UUID dimension, long pos, Direction front, WorkArea area) {
        return run != null && run.dimension.equals(dimension) && run.pos == pos && run.front == front
            && (locked() ? matches(dimension, pos, front, area) : area.state() == WorkArea.State.NONE);
    }

    private void lock(UUID player, UUID dimension, long pos, WorkArea area) {
        owner = player;
        world = dimension;
        controller = pos;
        first = area.first();
        width = area.width();
        length = area.depth();
        facing = area.front().name();
    }

    /** A missing marker on an existing plot must never redirect the laser into straight mode. */
    boolean configure(QuarryWork.Action action, UUID player, UUID dimension, long pos, Direction front, WorkArea area) {
        if (!permits(player) || run != null || dimension == null || front.dy != 0) return false;
        if (locked()) {
            if (!matches(dimension, pos, front, area)) return false;
            if (action == QuarryWork.Action.DEPTH) {
                depth = DEPTHS.get((DEPTHS.indexOf(depth) + 1) % DEPTHS.size());
                return true;
            }
        } else {
            if (action != QuarryWork.Action.START && action != QuarryWork.Action.LOCK) return false;
            if (area.present()) {
                if (!area.valid() || area.front() != front) return false;
                lock(player, dimension, pos, area);
                if (action == QuarryWork.Action.LOCK) return true;
            }
        }
        if (action != QuarryWork.Action.START) return false;
        owner = player;
        run = new Run(dimension, pos, front);
        return true;
    }

    void resetSearch() {
        searched = 0;
        skipped = MiningMachine.Status.COMPLETE;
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
        return plan;
    }
}
