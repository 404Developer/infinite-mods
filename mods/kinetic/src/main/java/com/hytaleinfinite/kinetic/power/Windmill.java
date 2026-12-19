package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.motion.AssemblyIssue;
import javax.annotation.Nullable;

/**
 * "KineticWindmill": a windmill's bearing. Used, it takes up the sails built on the block in front
 * of it and turns, faster the more sails it carries; used again, it puts them down. Its block also
 * lists the API's InfiniteKineticSource, which carries its speed. It keeps where its sails are, as
 * the API's networks forget what's carried when the world stops.
 */
public final class Windmill implements Component<ChunkStore> {
    public static final String ID = "KineticWindmill";

    public static final BuilderCodec<Windmill> CODEC = BuilderCodec.builder(Windmill.class, Windmill::new)
        .documentation("A windmill's bearing, turned by the sails it carries.")
        .append(new KeyedCodec<>("Clockwise", Codec.BOOLEAN), (w, v) -> w.clockwise = v, w -> w.clockwise)
        .documentation("Whether it turns clockwise, looking at its front, where its sails are.")
        .add()
        .append(new KeyedCodec<>("ThroughTerrain", Codec.BOOLEAN), (w, v) -> w.through = v, w -> w.through)
        .documentation("Allow the visual rotor to pass through terrain.").add()
        .append(new KeyedCodec<>("Sails", Codec.INT_ARRAY), (w, v) -> w.sails = valid(v) ? v : new int[0], w -> w.sails)
        .documentation("Where each sail it carries is from it, three numbers each; none while it stands still.")
        .add()
        .append(new KeyedCodec<>("Rotor", Codec.STRING_ARRAY), (w, v) -> w.rotor = WindmillRotor.read(v), w -> w.rotor.write())
        .documentation("Selected sails and building blocks on a glued rotor, relative to its bearing.").add()
        .append(new KeyedCodec<>("Pickup", Codec.DOUBLE), (w, v) -> w.pickup = Double.isFinite(v) ? v : 0, w -> w.pickup)
        .documentation("Its angle when it took its sails up, in turns.")
        .add()
        .build();

    boolean clockwise = true;
    boolean through;
    int[] sails = new int[0];
    WindmillRotor rotor = WindmillRotor.EMPTY;
    @Nullable AssemblyIssue issue;

    @Nullable public AssemblyIssue issue() { return issue; }

    void problem(World world, long cell, String reason) {
        if (issue == null) issue = AssemblyIssue.at(world, cell, reason);
    }

    double pickup;
    /**
     * While it starts, its sails locking on: the tick it started at, the last it's seen to, and the
     * tick it takes them up and turns at. Not kept: started again with the world, it turns at once.
     */
    long assembledAt;
    long stepped;
    long startsAt;

    public Windmill() {}

    private Windmill(Windmill other) {
        clockwise = other.clockwise;
        through = other.through;
        sails = other.sails.clone();
        rotor = other.rotor;
        pickup = other.pickup;
        assembledAt = other.assembledAt;
        stepped = other.stepped;
        startsAt = other.startsAt;
    }

    /** Whether it has taken up its sails, and so turns. */
    public boolean isTurning() {
        return sails.length > 0;
    }

    public boolean clockwise() {
        return clockwise;
    }

    public boolean throughTerrain() { return through; }

    public int sailCount() { return sails.length / 3; }
    public int rotorSize() { return rotor == WindmillRotor.EMPTY ? sailCount() : rotor.size(); }

    private static boolean valid(int[] data) {
        if (data == null || data.length > 3 * BlockMotion.MAX_BLOCKS || data.length % 3 != 0) return false;
        for (int offset : data) if (offset < -128 || offset > 128) return false;
        return true;
    }

    /** Where the sails are that a bearing at x, y, z carries. */
    long[] sails(int x, int y, int z) {
        long[] out = new long[sails.length / 3];
        for (int i = 0; i < out.length; i++) {
            out[i] = BlockPos.pack(x + sails[3 * i], y + sails[3 * i + 1], z + sails[3 * i + 2]);
        }
        return out;
    }

    /** Keeps these as the sails a bearing at x, y, z carries. */
    void setSails(int x, int y, int z, long[] positions) {
        int[] out = new int[3 * positions.length];
        for (int i = 0; i < positions.length; i++) {
            out[3 * i] = BlockPos.x(positions[i]) - x;
            out[3 * i + 1] = BlockPos.y(positions[i]) - y;
            out[3 * i + 2] = BlockPos.z(positions[i]) - z;
        }
        sails = out;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Windmill(this);
    }
}
