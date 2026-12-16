package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** A passive six-way joint. Its wrench settings and optional inlet filter apply in both directions. */
public final class FluidPipe implements Component<ChunkStore> {
    public static final String BLOCK = "Kinetic_Fluid_Pipe";
    public static final String FILTERED = "Kinetic_Filtered_Fluid_Pipe";
    public static final String GLASS = "Kinetic_Glass_Fluid_Pipe";
    public static final String ENCASED = "Kinetic_Encased_Fluid_Pipe";
    // Track unknown fluids too. Unrestricted routes must keep carrying other mods' fluids.
    private static final int OTHER = 1 << 8;
    static final int ALL = (OTHER << 1) - 1;
    private static final byte[][] LOCAL_MASKS = localMasks();

    public enum Filter {
        PLAIN("", ALL), ANY("Any", ALL), WATER("Water", 1), LAVA("Lava", 2),
        CRUDE("CrudeOil", 4), HEAVY("HeavyOil", 8), NAPHTHA("Naphtha", 16),
        DIESEL("Diesel", 32), BIOFUEL("Biofuel", 64), STEAM("Steam", 128);

        private static final Filter[] ENTRIES = values();

        public final String label;
        final int allowed;

        Filter(String label, int allowed) {
            this.label = label;
            this.allowed = allowed;
        }

        static Filter read(String label) {
            for (Filter candidate : ENTRIES) {
                if (candidate.label.equals(label)) {
                    return candidate;
                }
            }
            return PLAIN;
        }
    }

    static int kind(String fluid) {
        Filter filter = Filter.read(fluid);
        return filter == Filter.PLAIN || filter == Filter.ANY ? OTHER : filter.allowed;
    }

    static final String ID = "KineticFluidPipe";
    static ComponentType<ChunkStore, FluidPipe> type;
    public static final BuilderCodec<FluidPipe> CODEC = BuilderCodec.builder(FluidPipe.class, FluidPipe::new)
        .documentation("Carries pressure from a mechanical pump.")
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (p, v) -> p.closed = v & 63, p -> p.closed)
        .documentation("Faces isolated with the wrench.").add()
        .append(new KeyedCodec<>("Glass", Codec.BOOLEAN), (p, v) -> p.glass = v, p -> p.glass)
        .documentation("A sight glass runs along local Y.").add()
        .append(new KeyedCodec<>("Encased", Codec.BOOLEAN), (p, v) -> p.encased = v, p -> p.encased)
        .documentation("The wrench selects the clicked face of a full casing.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (p, v) -> p.filter = Filter.read(v), p -> p.filter.label)
        .documentation("Selected liquid or Any for a filter. Omit on a plain pipe.").add().build();

    private int closed;
    private boolean glass;
    private boolean encased;
    // The world saves rotation on the block itself.
    private Direction front = Direction.UP;
    private Filter filter = Filter.PLAIN;

    @Nullable
    public static FluidPipe at(World world, int x, int y, int z) {
        FluidPipe pipe = BlockEntities.get(type, world, x, y, z);
        if (pipe != null && pipe.glass) {
            pipe.front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        }
        return pipe;
    }

    public boolean glass() { return glass; }
    public boolean encased() { return encased; }
    Direction front() { return front; }
    boolean socket(Direction side) { return !glass || side.axis() == front.axis(); }

    static int bit(Direction side) {
        return 1 << side.ordinal();
    }

    public boolean open(Direction side) {
        return socket(side) && (closed & bit(side)) == 0;
    }

    void toggle(Direction side) {
        closed ^= bit(side);
    }

    public Filter filter() {
        return filter;
    }

    /** The dial ends ten texels from the center. A retracted end takes priority on its own cap. */
    boolean selectsFilter(BlockHit hit) {
        if (filter == Filter.PLAIN) {
            return false;
        }
        double extent = Math.max(Math.abs(hit.x()), Math.max(Math.abs(hit.y()), Math.abs(hit.z())));
        if (extent > 10.5 / 32) {
            return false;
        }
        Direction cap = WrenchInteraction.nearestEnd(hit, d -> true);
        return extent < 9.5 / 32 || cap == null || open(cap);
    }

    boolean cycle() {
        filter = switch (filter) {
            case PLAIN -> Filter.PLAIN;
            case ANY -> Filter.WATER;
            case WATER -> Filter.LAVA;
            case LAVA -> Filter.ANY;
            case CRUDE -> Filter.HEAVY;
            case HEAVY -> Filter.NAPHTHA;
            case NAPHTHA -> Filter.DIESEL;
            case DIESEL -> Filter.BIOFUEL;
            case BIOFUEL -> Filter.STEAM;
            case STEAM -> Filter.CRUDE;
        };
        return filter != Filter.PLAIN;
    }

    String glassState() {
        if (open(front)) {
            return open(front.opposite()) ? Blocks.DEFAULT_STATE : "BackClosed";
        }
        return open(front.opposite()) ? "FrontClosed" : "BothClosed";
    }

    /**
     * The engine rotates both the joint model and its hitboxes after selecting a state.
     * Map the six world connections to model faces once for each possible block rotation.
     */
    private static byte[][] localMasks() {
        byte[][] masks = new byte[RotationTuple.VALUES.length][64];
        for (RotationTuple rotation : RotationTuple.VALUES) {
            byte[] local = masks[rotation.index()];
            for (Direction face : Direction.ALL) {
                int worldBit = bit(Direction.of(Blocks.rotate(rotation, face.dx, face.dy, face.dz)));
                byte localBit = (byte) bit(face);
                for (int mask = 0; mask < local.length; mask++) {
                    if ((mask & worldBit) != 0) local[mask] |= localBit;
                }
            }
        }
        return masks;
    }

    /** Routing, wrench clicks and the saved closed faces all stay in world coordinates. */
    String jointState(RotationTuple rotation, int connections) {
        int local = LOCAL_MASKS[rotation.index()][connections];
        return (filter == Filter.PLAIN ? "Pipe" : filter.label) + local;
    }

    @Override
    public FluidPipe clone() {
        FluidPipe copy = new FluidPipe();
        copy.closed = closed;
        copy.glass = glass;
        copy.encased = encased;
        copy.front = front;
        copy.filter = filter;
        return copy;
    }
}
