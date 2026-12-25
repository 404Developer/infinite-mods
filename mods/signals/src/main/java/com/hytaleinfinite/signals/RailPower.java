package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Powered and activator rails hand their power to eight more of their kind along the line, in the same step. */
final class RailPower {
    static final String POWERED = "Signals_Powered_Rail", DETECTOR = "Signals_Detector_Rail", ACTIVATOR = "Signals_Activator_Rail";
    private static final String HIGH = "High", SLOPE = "Slope";
    private static final int REACH = 8;

    private static final class Rail {
        final String id;
        final String shape;
        final int rotation;
        final RailTrack track;
        /** The game has told us what arrives here since it was loaded or laid. */
        boolean heard;

        Rail(String id, String shape, int rotation, RailTrack track) {
            this.id = id;
            this.shape = shape;
            this.rotation = rotation;
            this.track = track;
        }
    }

    private final Long2ObjectOpenHashMap<Rail> rails = new Long2ObjectOpenHashMap<>();
    private LongOpenHashSet touched = new LongOpenHashSet();

    static void setup() {
        for (String id : List.of(POWERED, ACTIVATOR)) {
            SignalInputs.register(id, (world, x, y, z, previous, level) -> SignalNetwork.of(world).rails.heard(pack(x, y, z)));
        }
        for (String id : List.of(POWERED, DETECTOR, ACTIVATOR)) BlockMotion.registerRebuildable(id);
    }

    static String shape(String state) { return state.startsWith(SLOPE) ? SLOPE : ""; }
    static boolean live(String state) { return state.endsWith(HIGH); }

    static String state(String shape, boolean live) {
        return live ? shape + HIGH : shape.isEmpty() ? Blocks.DEFAULT_STATE : shape;
    }

    /** The kind of rail in a cell, if it is one of ours. */
    @Nullable
    static String kind(@Nullable BlockType type) {
        String id = type == null ? null : Blocks.withoutState(type).getId();
        return POWERED.equals(id) || ACTIVATOR.equals(id) || DETECTOR.equals(id) ? id : null;
    }

    private void heard(long pos) {
        var rail = rails.get(pos);
        if (rail != null) rail.heard = true;
        touched.add(pos);
    }

    /** A block came, went or changed here. */
    void sample(World world, long pos, @Nullable BlockType type) {
        var old = rails.get(pos);
        String id = kind(type);
        if (id == null || id.equals(DETECTOR)) {
            if (old == null) return;
            rails.remove(pos);
        } else {
            int x = x(pos), y = y(pos), z = z(pos);
            String shape = shape(Blocks.state(world, x, y, z));
            int rotation = Blocks.rotation(world, x, y, z).index();
            if (old != null && old.id.equals(id) && old.shape.equals(shape) && old.rotation == rotation) return;
            var track = RailTrack.at(world, pos, null);
            if (track == null) return;
            var rail = new Rail(id, shape, rotation, track);
            rail.heard = old != null && old.id.equals(id) && old.heard;
            rails.put(pos, rail);
        }
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            touched.add(offset(pos, dx, dy, dz));
        }
    }

    /** After the signals settle, every line that heard something decides which of its rails are live. */
    void step(World world, SignalNetwork network) {
        if (rails.isEmpty()) {
            touched.clear();
            return;
        }
        // Laying a neighbour can turn or tilt a rail in place.
        for (long pos : rails.keySet().toLongArray()) {
            var type = Blocks.type(world, x(pos), y(pos), z(pos));
            if (type != null) sample(world, pos, type);
        }
        if (touched.isEmpty()) return;
        var near = touched;
        touched = new LongOpenHashSet();
        var affected = new LongOpenHashSet();
        for (long pos : near) {
            var rail = rails.get(pos);
            if (rail == null) continue;
            affected.add(pos);
            walk(world, network, rail, true, affected);
            walk(world, network, rail, false, affected);
        }
        long[] order = affected.toLongArray();
        Arrays.sort(order);
        for (long pos : order) {
            var rail = rails.get(pos);
            var here = source(network, rail);
            if (here != Source.LIVE) {
                var one = walk(world, network, rail, true, null);
                var other = walk(world, network, rail, false, null);
                if (one == Source.LIVE || other == Source.LIVE) here = Source.LIVE;
                // Whatever feeds this line may still be asleep. Keep the last answer until it wakes.
                else if (one == Source.UNKNOWN || other == Source.UNKNOWN) here = Source.UNKNOWN;
            }
            if (here == Source.UNKNOWN) continue;
            String next = state(rail.shape, here == Source.LIVE);
            if (!next.equals(Blocks.state(world, x(pos), y(pos), z(pos)))) Blocks.setState(world, x(pos), y(pos), z(pos), next);
        }
    }

    private enum Source { DEAD, LIVE, UNKNOWN }

    private static Source source(SignalNetwork network, Rail rail) {
        return network.input(rail.track.pos) > 0 ? Source.LIVE
            : rail.heard && !network.boundary.sleeping(rail.track.pos) ? Source.DEAD : Source.UNKNOWN;
    }

    /** Follow the line one way, up to eight rails of the same kind. */
    private Source walk(World world, SignalNetwork network, Rail from, boolean last, @Nullable LongOpenHashSet passed) {
        var found = Source.DEAD;
        var rail = from;
        for (int n = 0; n < REACH; n++) {
            var end = rail.track.end(last);
            Rail next = null;
            for (long pos : rail.track.beyond(last)) {
                var other = rails.get(pos);
                if (other == null) {
                    if (Blocks.type(world, x(pos), y(pos), z(pos)) == null) found = Source.UNKNOWN;
                } else if (next == null && other.id.equals(from.id) && (other.track.end(false).equals(end) || other.track.end(true).equals(end))) {
                    next = other;
                }
            }
            if (next == null) return found;
            // Leave by the end that this one did not come in by.
            last = next.track.end(false).equals(end);
            rail = next;
            if (passed != null) {
                passed.add(rail.track.pos);
            } else {
                var source = source(network, rail);
                if (source == Source.LIVE) return source;
                if (source == Source.UNKNOWN) found = source;
            }
        }
        return found;
    }
}
