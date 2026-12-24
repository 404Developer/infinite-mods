package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;
import javax.annotation.Nullable;

/** Travel belongs to the stationary machine. The cargo always remains real blocks in the world. */
public final class LinearDrive implements Component<ChunkStore> {
    static final int MAX = 64;
    static final int MAX_ROPE = 384;
    static final String ID = "KineticLinearDrive";
    static ComponentType<ChunkStore, LinearDrive> type;
    public static final BuilderCodec<LinearDrive> CODEC = BuilderCodec.builder(LinearDrive.class, LinearDrive::new)
        .append(new KeyedCodec<>("Length", Codec.INTEGER), (d, v) -> d.length = Math.clamp(v, 0, MAX_ROPE), d -> d.length)
        .documentation("Number of complete sections out in front of the drive.").add()
        .append(new KeyedCodec<>("StopMode", Codec.STRING), (d, v) -> d.stopMode = StopMode.read(v), d -> d.stopMode.name())
        .documentation("Leave the load attached, place at every stop, or place only at home.").add()
        .append(new KeyedCodec<>("CarriageTravel", Codec.INT_ARRAY),
            (d, v) -> d.carriageTravel = v.length == 6 ? v.clone() : new int[0], d -> d.carriageTravel)
        .documentation("Signed displacement of the carriage on each face from its own starting section.").add()
        .append(new KeyedCodec<>("Placed", Codec.INTEGER), (d, v) -> d.placed = Math.clamp(v, -1, 2), d -> d.placed)
        .documentation("Last placed direction. Two means no landing is latched.").add()
        .append(new KeyedCodec<>("Limit", Codec.INTEGER), (d, v) -> d.limit = Math.clamp(v, 1, MAX_ROPE), d -> d.limit)
        .documentation("Travel stop set with the wrench.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE), (d, v) -> d.travel = Double.isFinite(v) && Math.abs(v) < 1 ? v : 0, d -> d.travel)
        .documentation("Part of the next cell already wound on the shaft.").add()
        .append(new KeyedCodec<>("Stock", Codec.INTEGER), (d, v) -> d.stock = Math.clamp(v, -1, MAX), d -> d.stock)
        .documentation("Poles taken from the rear rack. Older drives still have their entire rack behind them.").add()
        .append(new KeyedCodec<>("RackFace", Codec.INTEGER), (d, v) -> d.rackFace = Math.clamp(v, 0, 5), d -> d.rackFace)
        .documentation("Direction of the arm, retained when the body is removed.").add()
        .append(new KeyedCodec<>("Reverse", Codec.BOOLEAN), (d, v) -> d.reverse = v, d -> d.reverse)
        .documentation("Drive reversed by a wrench.").add()
        .append(new KeyedCodec<>("SolidContact", Codec.BOOLEAN), (d, v) -> d.solidContact = v, d -> d.solidContact)
        .documentation("Detect any solid block instead of a facing contact.").add()
        .append(new KeyedCodec<>("Tripped", Codec.BOOLEAN), (d, v) -> d.tripped = v, d -> d.tripped)
        .documentation("A missing part stops the drive until it is reset.").add()
        .append(new KeyedCodec<>("Loaded", Codec.BOOLEAN), (d, v) -> d.loaded = v, d -> d.loaded)
        .documentation("The hook is carrying a load. A free hook stops at a landing.").add()
        .append(new KeyedCodec<>("Caught", Codec.BOOLEAN), (d, v) -> d.caught = v, d -> d.caught)
        .documentation("A free hook landed on a loose block. Only that landing can lift it.").add()
        .append(new KeyedCodec<>("MovingLoad", Codec.INTEGER), (d, v) -> d.resumeLoad = Math.clamp(v, 0, 2), LinearDrive::movingLoad)
        .documentation("Recheck an attached load (1) or a piston push row (2) when restoring a partial stroke.").add()
        .append(new KeyedCodec<>("WorkStop", Codec.BOOLEAN), (d, v) -> d.workStop = v, d -> d.workStop)
        .documentation("A committed tool load may service the final stop before this drive rests.").add()
        .append(new KeyedCodec<>("Release", Codec.BOOLEAN), (d, v) -> d.release = v, d -> d.release)
        .documentation("Leave cargo behind on this return trip. Resets at home.").add()
        .append(new KeyedCodec<>("Held", Codec.BOOLEAN), (d, v) -> d.held = v, d -> d.held)
        .documentation("The gripping pad is engaged.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (d, v) -> d.powered = v, d -> d.powered)
        .documentation("Last sampled control level for edge detection.").add()
        .build();

    StopMode stopMode = StopMode.HOLD;
    int[] carriageTravel = new int[0];
    static final int FREE = 2;
    int placed = FREE;
    boolean atLimit;
    public boolean placed() { return placed != FREE; }

    public boolean idleStock() {
        return !placed() && cargo == null && passage == null && path == null && !dismantled
            && !waitingForMasks && resumeLoad == 0 && drums == 1 && servicing == 0 && issue == null && !gantryOutput;
    }

    /** A freshly mounted piston samples its direction and initializes an empty rack. */
    public boolean factoryRack(World world, long pos, LinearDrive template) {
        var expected = template.clone();
        if (stock == 0) {
            expected.stock = 0;
            expected.rackFace = LinearMotion.facing(world, pos).ordinal();
        }
        return CODEC.encode(expected, new ExtraInfo()).equals(CODEC.encode(this, new ExtraInfo()));
    }
    public StopMode stopMode() { return stopMode; }

    boolean canPlace() {
        return stopMode == StopMode.PLACE || stopMode == StopMode.HOME && length == 0 && Math.abs(travel) <= .25;
    }

    int length;
    int limit = MAX;
    double travel;
    int stock = -1;
    int rackFace;
    @Nullable MovingContacts.Path path;
    boolean reverse;
    boolean solidContact;
    boolean tripped;
    boolean loaded;
    boolean caught;
    boolean workStop;
    boolean release;
    boolean held;
    boolean powered;
    // Recomputed observations, never a saved decision to move.
    String status = "Stopped";
    @Nullable AssemblyIssue issue;
    int drums = 1;
    // Recomputed for the whole loaded screw. A saved brake must never reconnect a stale output.
    boolean gantryOutput;
    int servicing;
    // Only the first section of a lead screw owns the last committed passage. On load the
    // placed blocks are already authoritative, so neither save nor clone the moving picture.
    Gantry.Passage passage;
    // A snapshot of this step only. The actual passengers are the placed blocks and their bonds.
    StrokeLoad cargo;
    // A manually dismantled drive has released its pictures as well as its physical sections.
    boolean dismantled;
    int resumeLoad;
    boolean waitingForMasks;

    int movingLoad() {
        if (travel >= 0) return 0;
        if (cargo == null) return resumeLoad;
        return cargo.pushing ? 2 : 1;
    }

    @Nullable
    public static LinearDrive at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    static LinearDrive at(World world, long pos) {
        return at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    public int length() { return length; }
    /** Actual piston head or hook offset, including the current fraction of a block. */
    public double position() { return length + travel; }
    /** Real poles held in the arm and available to return on retraction. */
    public int stock() { return Math.max(0, stock); }
    public int limit() { return limit; }
    public boolean caught() { return caught; }
    public int drums() { return drums; }

    static int maximum(String name) {
        var settings = KineticSettings.current();
        return LinearMotion.PULLEY.equals(name) ? settings.ropeLength() : settings.pistonPoles();
    }

    int stop(String name) { return Math.min(limit, maximum(name)); }
    public boolean reversed() { return reverse; }
    public boolean tripped() { return tripped; }
    public boolean gripping() { return held; }
    public boolean loaded() { return loaded; }
    public boolean released() { return release; }
    public String status() { return status; }
    @Nullable public AssemblyIssue issue() { return issue; }

    /** Signed blocks per tick. Never replay time spent unloaded, jammed or paused. */
    double distance(float rpm, int tps) {
        double rate = Math.clamp(rpm / 25.6, -9.8, 9.8) * (reverse ? -1 : 1);
        return Float.isFinite(rpm) ? Math.clamp(rate / Math.max(1, tps), -1, 1) : 0;
    }

    int advance(float rpm, int tps) {
        if (rpm == 0 || !Float.isFinite(rpm)) {
            return 0;
        }
        double rate = distance(rpm, tps);
        if (rate * travel < 0) {
            travel = 0;
        }
        travel += rate;
        if (Math.abs(travel) < 1 - 1e-9) {
            return 0;
        }
        int step = travel > 0 ? 1 : -1;
        travel -= step;
        if (Math.abs(travel) < 1e-9) {
            travel = 0;
        }
        return step;
    }

    @Override
    public LinearDrive clone() {
        LinearDrive copy = new LinearDrive();
        copyTo(copy);
        return copy;
    }

    void copyTo(LinearDrive copy) {
        copy.length = length;
        copy.stopMode = stopMode;
        copy.carriageTravel = carriageTravel.clone();
        copy.placed = placed;
        copy.limit = limit;
        copy.travel = travel;
        copy.stock = stock;
        copy.rackFace = rackFace;
        copy.reverse = reverse;
        copy.solidContact = solidContact;
        copy.tripped = tripped;
        copy.loaded = loaded;
        copy.caught = caught;
        copy.workStop = workStop;
        copy.resumeLoad = movingLoad();
        copy.release = release;
        copy.held = held;
        copy.powered = powered;
        copy.status = status;
        copy.issue = issue;
    }
}
