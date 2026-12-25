package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Optional surface wiring. Each set bit is one paid strip pointing toward its support in world space. */
public final class WireFaces {
    private WireFaces() {}

    /** A dot is ordinary wire set to power only its support while it has no connection. */
    public record State(int faces, int ordinary, boolean dot) {
        public State(int faces, int ordinary) { this(faces, ordinary, false); }
    }

    public interface Provider {
        @Nullable State read(World world, Vector3i at);
        boolean supported(World world, Vector3i at, Direction side);
        /** The caller supplies one approved item. A failure must leave both the cell and payment unchanged. */
        boolean fit(World world, Vector3i at, Direction side, String item);
        /** Set the saved shape of a fitted wire. A connection still turns a dot into a line. */
        default void shape(World world, Vector3i at, boolean dot) {}
    }

    /** Optional span geometry for fittings that require a disconnected site. */
    public interface Routes extends Provider {
        /** Read only. False if a connected span from either loaded end crosses this
         * packed cell, including an obstructed span or one linked since the last tick. */
        boolean clear(World world, long cell);
    }

    @Nullable private static volatile Provider provider;
    public static void register(Provider wiring) {
        provider = wiring;
        Registrations.undo(() -> { if (provider == wiring) provider = null; });
    }
    @Nullable public static Provider provider() { return provider; }

    /** Surface parts use dynamic supports outside native face rules. Check the real paid
     * faces on a folded wire. A single part always rests on its rotated local bottom. */
    public static boolean backedBy(World world, int x, int y, int z, BlockType block, int rotation, BlockFace face) {
        if (provider == null) return false;
        var base = Blocks.withoutState(block);
        if (base == null || base.getBlockEntity() == null) return false;
        var d = face.getDirection();
        var side = Direction.of(d.x(), d.y(), d.z());
        if (side == null) return false;
        var registry = ChunkStore.REGISTRY.getData();
        var part = registry.getComponentType("InfiniteSignalPart");
        var schema = base.getBlockEntity().getArchetype();
        // Plates always rest on the floor. Logic uses a rotated backing except for
        // an Observer, which watches the sensed block without attaching to it.
        var sensor = registry.getComponentType("InfiniteSignalSensor");
        if (sensor != null && schema.contains(sensor)) return side == Direction.DOWN;
        var logic = registry.getComponentType("InfiniteSignalLogic");
        if (logic != null && schema.contains(logic) && !"Signals_Observer".equals(base.getId()))
            return Direction.DOWN.toWorld(RotationTuple.get(rotation)) == side;
        if (part == null || !schema.contains(part)) return false;
        var surface = registry.getComponentType("SignalsSurfaceWire");
        if (surface == null || !schema.contains(surface)) return Direction.DOWN.toWorld(RotationTuple.get(rotation)) == side;
        var state = provider.read(world, new Vector3i(x, y, z));
        return state == null || (state.faces() & (1 << side.ordinal())) != 0;
    }

    // All protection listeners still receive the actual placement event. Only the interactive
    // corner picker must ignore it, as the support and the paid item are already specified.
    private static final ScopedValue<PlaceBlockEvent> FACE = ScopedValue.newInstance();
    public static void planned(PlaceBlockEvent event, Runnable notify) { ScopedValue.where(FACE, event).run(notify); }
    public static boolean planned(PlaceBlockEvent event) { return FACE.isBound() && FACE.get() == event; }
}
