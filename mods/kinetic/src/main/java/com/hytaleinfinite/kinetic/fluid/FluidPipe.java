package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/** A passive six-way joint. Its wrench settings and optional inlet filter apply in both directions. */
public final class FluidPipe implements Component<ChunkStore>, MachineOwners.Machine {
    public static final String BLOCK = "Kinetic_Fluid_Pipe";
    public static final String FILTERED = "Kinetic_Filtered_Fluid_Pipe";
    public static final String GLASS = "Kinetic_Glass_Fluid_Pipe";
    public static final String ENCASED = "Kinetic_Encased_Fluid_Pipe";
    public static final String INDUSTRIAL = "Kinetic_Industrial_Filter";
    public static boolean isPipe(@Nullable String id) {
        return BLOCK.equals(id) || FILTERED.equals(id) || GLASS.equals(id) || ENCASED.equals(id) || INDUSTRIAL.equals(id);
    }

    private static final byte[][] LOCAL_MASKS = localMasks();

    public enum Filter {
        PLAIN(""), ANY("Any"), WATER("Water"), LAVA("Lava"),
        CRUDE("CrudeOil"), HEAVY("HeavyOil"), NAPHTHA("Naphtha"),
        DIESEL("Diesel"), BIOFUEL("Biofuel"), STEAM("Steam");

        private static final Filter[] ENTRIES = values();

        public final String label;

        Filter(String label) {
            this.label = label;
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

    static final String ID = "KineticFluidPipe";
    static ComponentType<ChunkStore, FluidPipe> type;
    private static final int AUTO = 64;
    public static final BuilderCodec<FluidPipe> CODEC = BuilderCodec.builder(FluidPipe.class, FluidPipe::new)
        .documentation("Carries pressure from a mechanical pump.")
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (p, v) -> p.owner = v, p -> p.owner)
        .documentation("Builder for permission checks on exposed pipe ends.").add()
        .append(new KeyedCodec<>("OpenEnd", Codec.INTEGER), (p, v) -> p.worldFace = v == AUTO ? AUTO : v & 63, p -> p.worldFace)
        .documentation("World connection, closed or waiting for its first joint. Existing caps remain closed.").add()
        .append(new KeyedCodec<>("End", FluidStore.CODEC), (p, v) -> p.buffer.set(v.fluid(), v.amount()), p -> p.buffer)
        .documentation("Liquid waiting for the rest of a bucket at an open end.").add()
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (p, v) -> p.closed = v & 63, p -> p.closed)
        .documentation("Faces isolated with the wrench.").add()
        .append(new KeyedCodec<>("Cover", Codec.STRING), (p, v) -> p.cover = switch (v) {
            case "WINDOW" -> Cover.WINDOW;
            case "CASE" -> Cover.CASE;
            case "BRACE" -> Cover.BRACE;
            case "WOOD_BRACE" -> Cover.WOOD_BRACE;
            default -> Cover.NONE;
        }, p -> p.cover.name())
        .documentation("Optional removable fitting on an ordinary pipe.").add()
        .append(new KeyedCodec<>("Sockets", Codec.INTEGER), (p, v) -> p.sockets = v & 63, p -> p.sockets)
        .documentation("World faces retained by a fitted case.").add()
        .append(new KeyedCodec<>("Glass", Codec.BOOLEAN), (p, v) -> p.glass = v, p -> p.glass)
        .documentation("A sight glass runs along local Y.").add()
        .append(new KeyedCodec<>("Encased", Codec.BOOLEAN), (p, v) -> p.encased = v, p -> p.encased)
        .documentation("The wrench selects the clicked face of a full casing.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (p, v) -> p.filter = Filter.read(v), p -> p.filter.label)
        .documentation("Selected liquid or Any for a filter. Omit on a plain pipe.").add()
        .append(new KeyedCodec<>("Liquids", Codec.STRING_ARRAY),
            (p, v) -> p.card = new FluidSet(p.card != null && p.card.except(),
                Arrays.stream(v).filter(s -> !s.isBlank()).collect(Collectors.toUnmodifiableSet())),
            p -> p.card == null ? null : p.card.names().stream().sorted().toArray(String[]::new))
        .documentation("Exact liquid names copied from a list filter.").add()
        .append(new KeyedCodec<>("DenyLiquids", Codec.BOOLEAN), (p, v) -> {
            if (v) p.card = new FluidSet(true, p.card == null ? Set.of() : p.card.names());
        }, p -> p.card != null && p.card.except())
        .documentation("Reject those liquids instead of admitting them.").add()
        .append(new KeyedCodec<>("Sample", Codec.STRING), (p, v) -> p.sample = v, p -> p.sample)
        .documentation("Exact fluid selected with a container, cleared by the wrench.").add().build();

    public enum Cover {
        NONE, WINDOW, CASE, BRACE, WOOD_BRACE;
        public boolean bracket() { return this == BRACE || this == WOOD_BRACE; }
    }

    final PipeOutlet outlet = new PipeOutlet();
    final FluidStore buffer = outlet.buffer;
    @Nullable private UUID owner;
    @Override @Nullable public UUID owner() { return owner; }
    @Override public void bind(UUID builder) { if (owner == null) owner = builder; }
    public int buffered() { return buffer.amount(); }

    private int worldFace = AUTO;

    /** Decide once when connected. Removing a branch from a sealed line cannot open a fresh spill. */
    boolean firstJoint(int mask) {
        if (worldFace != AUTO || mask == 0) return false;
        worldFace = Integer.bitCount(mask) == 1 ? bit(Direction.ALL[Integer.numberOfTrailingZeros(mask)].opposite()) : 0;
        return true;
    }

    boolean exposed(Direction face) { return face != null && (worldFace == AUTO || worldFace == bit(face)); }
    void expose(Direction face) { worldFace = exposed(face) ? 0 : bit(face); }
    private int closed;
    private Cover cover = Cover.NONE;
    private int sockets;
    private boolean glass;
    private boolean encased;
    // The world saves rotation on the block itself.
    private Direction front = Direction.UP;
    private Filter filter = Filter.PLAIN;
    private String sample = "";
    private FluidSet card;

    @Nullable
    public static FluidPipe at(World world, int x, int y, int z) {
        FluidPipe pipe = BlockEntities.get(type, world, x, y, z);
        if (pipe != null && pipe.straight()) {
            pipe.front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        }
        return pipe;
    }

    public Cover cover() { return cover; }
    public boolean glass() { return glass || cover == Cover.WINDOW; }
    public boolean encased() { return encased || cover == Cover.CASE; }
    boolean straight() { return glass() || cover.bracket(); }

    void fit(Cover next, int mask) {
        cover = next;
        sockets = next == Cover.CASE ? mask : 0;
    }
    Direction front() { return front; }
    boolean socket(Direction side) {
        if (cover == Cover.CASE) return (sockets & bit(side)) != 0;
        return !straight() || side.axis() == front.axis();
    }

    static int bit(Direction side) {
        return 1 << side.ordinal();
    }

    void turnSockets(java.util.function.UnaryOperator<Direction> turn) {
        closed = Direction.turnMask(closed, turn);
        if (worldFace != AUTO) worldFace = Direction.turnMask(worldFace, turn);
        sockets = Direction.turnMask(sockets, turn);
        front = turn.apply(front);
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

    public String selected() {
        if (card != null) {
            if (card.names().isEmpty()) return card.except() ? "Any" : "None";
            return (card.except() ? "Deny " : "Allow ") + card.names().stream()
                .map(FluidContainers::name).sorted().collect(Collectors.joining(", "));
        }
        return sample.isEmpty() ? filter.label : sample;
    }

    public boolean allows(String fluid) { return allowed().allows(fluid); }

    FluidSet allowed() {
        if (card != null) return card;
        if (!sample.isEmpty()) return FluidSet.only(sample);
        return filter == Filter.PLAIN || filter == Filter.ANY ? FluidSet.ALL : FluidSet.only(filter.label);
    }

    boolean sample(FluidSet fluids) {
        if (filter == Filter.PLAIN || fluids == null) return false;
        sample = "";
        card = fluids;
        return true;
    }

    boolean sample(String fluid) {
        if (filter == Filter.PLAIN || fluid.isEmpty()) return false;
        card = null;
        sample = fluid;
        return true;
    }

    boolean cycle() {
        if (card != null || !sample.isEmpty()) {
            card = null;
            sample = "";
            return true;
        }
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
        if (cover.bracket()) return (cover == Cover.WOOD_BRACE ? "WoodBrace" : "Brace")
            + ((open(front) ? 0 : 2) + (open(front.opposite()) ? 0 : 1));
        if (cover == Cover.CASE) return "Cased" + LOCAL_MASKS[rotation.index()][sockets & ~closed];
        int local = LOCAL_MASKS[rotation.index()][connections];
        return (card != null || !sample.isEmpty() ? "Sample" : filter == Filter.PLAIN ? "Pipe" : filter.label) + local;
    }

    @Override
    public FluidPipe clone() {
        FluidPipe copy = new FluidPipe();
        copy.buffer.set(buffer.fluid(), buffer.amount());
        copy.owner = owner;
        copy.worldFace = worldFace;
        copy.closed = closed;
        copy.cover = cover;
        copy.sockets = sockets;
        copy.glass = glass;
        copy.encased = encased;
        copy.front = front;
        copy.filter = filter;
        copy.sample = sample;
        copy.card = card;
        return copy;
    }
}
