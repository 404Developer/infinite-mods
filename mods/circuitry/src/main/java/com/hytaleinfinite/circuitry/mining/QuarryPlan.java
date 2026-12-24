package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.world.BlockPos;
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
        .append(new KeyedCodec<>("Repeat", Codec.BOOLEAN), (p, v) -> p.repeat = v, p -> p.repeat)
        .documentation("Rescan after clearing a run. This preference alone cannot start the laser.").add()
        .append(new KeyedCodec<>("Follow", Codec.BOOLEAN), (p, v) -> p.follow = v, p -> p.follow)
        .documentation("Use each new beam contact as the centre of the next quarry cube.").add()
        .append(new KeyedCodec<>("Hunt", Codec.STRING), (p, v) -> {
            for (var mode : MiningMachine.Hunt.values()) if (mode.name().equals(v)) p.hunt = mode;
        }, p -> p.hunt.name())
        .documentation("Owner-selected targets for a Hunter Module.").add()
        .append(new KeyedCodec<>("HuntRange", Codec.STRING), QuarryPlan::readRange, p -> p.huntRange.name())
        .documentation("Hunter reach. Older plans retain full reach. Fittings counts installed Hunters, including Hearts.").add()
        .append(new KeyedCodec<>("Power", Codec.BOOLEAN), (p, v) -> p.power = v, p -> p.power)
        .documentation("A receiver target cannot become a mining target when the block is moved.").add()
        .append(new KeyedCodec<>("Aim", Codec.LONG), (p, v) -> p.aim = inRange(v) ? v : 0, p -> p.aim)
        .documentation("Relative aim set by the Link Tool or a confirmed receiver. Zero follows the front face.").add()
        .append(new KeyedCodec<>("Run", LaserRun.CODEC), (p, v) -> p.run = v, QuarryPlan::savedRun)
        .documentation("The exact owner, location and program authorized by the last Start. Absent when stopped.").add()
        .append(new KeyedCodec<>("Focus", Codec.LONG), (p, v) -> p.focus = v, p -> p.focus)
        .documentation("Centre of a moving quarry pass that has already begun.").add()
        .afterDecode(QuarryPlan::restore)
        .build();

    @Nullable UUID owner;
    @Nullable private UUID world;
    private long controller, first;
    private String facing = "";
    int width, length;
    int depth = 3;
    long aim;
    boolean power;
    MiningMachine.Hunt hunt = MiningMachine.Hunt.HOSTILE;
    MiningMachine.HuntRange huntRange = MiningMachine.HuntRange.FULL;
    private boolean invalidRange;
    boolean repeat, follow;
    int radius;
    long focus;

    static boolean inRange(long offset) {
        return Math.abs(BlockPos.x(offset)) + Math.abs(BlockPos.y(offset)) + Math.abs(BlockPos.z(offset))
            <= MiningTargets.RANGE;
    }

    @Nullable LaserRun run;
    @Nullable private LaserRun snapshot;
    boolean resuming;
    boolean authorizing;
    int searched;
    MiningMachine.Status skipped = MiningMachine.Status.COMPLETE;

    private void readRange(String value) {
        for (var range : MiningMachine.HuntRange.values()) {
            if (range.name().equals(value)) {
                huntRange = range;
                return;
            }
        }
        // Missing means a legacy Full plan. An unknown value cannot authorize a wider shot.
        huntRange = MiningMachine.HuntRange.NEAR;
        invalidRange = true;
    }

    LaserRun.Program program() {
        return new LaserRun.Program(aim, power, hunt.name(), depth, repeat, follow,
            huntRange == MiningMachine.HuntRange.FULL ? null : huntRange.name());
    }
    LaserRun.Plot plot() { return new LaserRun.Plot(locked(), first, width, length); }

    @Nullable private LaserRun savedRun() {
        var value = snapshot != null ? snapshot : run;
        // Adapter-only receivers without a block entity can be used live, but their
        // installation cannot be verified across a reload.
        return value != null && value.receiver() != null && value.receiver().identity() == null ? null : value;
    }

    void attached() { snapshot = null; }

    void disarm() {
        snapshot = run = null;
        resuming = false;
    }

    // The server takes a detached serialization snapshot before writing a section. Even this
    // snapshot must be inert if installed directly as a block instead of going through the codec.
    void snapshotOf(QuarryPlan source) {
        snapshot = source.savedRun();
        focus = source.focus;
    }

    private void restore() {
        if (invalidRange || run == null || !run.matches(this) || run.receiver() != null && run.receiver().identity() == null) {
            run = null;
            focus = 0;
            return;
        }
        radius = run.optics().radius();
        resuming = true;
    }

    boolean locked() { return world != null; }
    boolean permits(UUID player) { return owner == null || owner.equals(player); }

    boolean boundTo(UUID dimension, long pos, Direction front) {
        return owner != null && dimension.equals(world) && controller == pos && facing.equals(front.name());
    }

    boolean matches(UUID dimension, long pos, Direction front, WorkArea area) {
        return boundTo(dimension, pos, front) && area.valid() && area.first() == first && area.front() == front && width == area.width() && length == area.depth();
    }

    boolean authorized(UUID dimension, long pos, Direction front, WorkArea area) {
        return run != null && run.at(dimension, pos, front) && run.program().equals(program())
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
        aim = 0;
        power = false;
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
            if (action == QuarryWork.Action.RESET && !area.present() && aim != 0) {
                aim = 0;
                power = false;
                return true;
            }
            if (action != QuarryWork.Action.START && action != QuarryWork.Action.LOCK) return false;
            if (area.present()) {
                if (!area.valid() || area.front() != front) return false;
                lock(player, dimension, pos, area);
                if (action == QuarryWork.Action.LOCK) return true;
            }
        }
        if (action != QuarryWork.Action.START) return false;
        owner = player;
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
        plan.aim = aim;
        plan.power = power;
        plan.hunt = hunt;
        plan.huntRange = huntRange;
        plan.repeat = repeat;
        plan.follow = follow;
        return plan;
    }
}
