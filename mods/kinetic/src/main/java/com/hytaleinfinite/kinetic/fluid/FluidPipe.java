package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** A passive six-way joint. Its wrench settings and optional inlet filter apply in both directions. */
public final class FluidPipe implements Component<ChunkStore> {
    public static final String BLOCK = "Kinetic_Fluid_Pipe";
    public static final String FILTERED = "Kinetic_Filtered_Fluid_Pipe";
    // Track unknown fluids too. Unrestricted routes must keep carrying other mods' fluids.
    static final int ALL = 1 | 2 | 4;

    public enum Filter {
        PLAIN("", ALL), ANY("Any", ALL), WATER("Water", 1), LAVA("Lava", 2);

        public final String label;
        final int allowed;

        Filter(String label, int allowed) {
            this.label = label;
            this.allowed = allowed;
        }

        static Filter read(String label) {
            return switch (label) {
                case "Water" -> WATER;
                case "Lava" -> LAVA;
                case "Any" -> ANY;
                default -> PLAIN;
            };
        }
    }

    static int kind(String fluid) {
        return switch (fluid) {
            case "Water" -> Filter.WATER.allowed;
            case "Lava" -> Filter.LAVA.allowed;
            default -> 4;
        };
    }

    static final String ID = "KineticFluidPipe";
    static ComponentType<ChunkStore, FluidPipe> type;
    public static final BuilderCodec<FluidPipe> CODEC = BuilderCodec.builder(FluidPipe.class, FluidPipe::new)
        .documentation("Carries pressure from a mechanical pump.")
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (p, v) -> p.closed = v & 63, p -> p.closed)
        .documentation("Faces isolated with the wrench.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (p, v) -> p.filter = Filter.read(v), p -> p.filter.label)
        .documentation("Any, Water or Lava for a filtered joint. Omit on a plain pipe.").add().build();

    private int closed;
    private Filter filter = Filter.PLAIN;

    @Nullable
    public static FluidPipe at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    static int bit(Direction side) {
        return 1 << side.ordinal();
    }

    public boolean open(Direction side) {
        return (closed & bit(side)) == 0;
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
        };
        return filter != Filter.PLAIN;
    }

    String state(int mask) {
        return (filter == Filter.PLAIN ? "Pipe" : filter.label) + mask;
    }

    @Override
    public FluidPipe clone() {
        FluidPipe copy = new FluidPipe();
        copy.closed = closed;
        copy.filter = filter;
        return copy;
    }
}
