package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Makes a block part of a rotation network. Any mod's block joins by listing it in its block
 * entity, with no code:
 *
 * <pre>{@code
 * "BlockEntity": { "Components": { "InfiniteKinetic": { "Shape": "Cog", "Impact": 2 } } }
 * }</pre>
 *
 * <p>The values always come from the block's type, so changing them in an update reaches blocks
 * that are already placed.
 */
public final class KineticBlock implements Component<ChunkStore> {
    /** The name blocks use for this component in their JSON. */
    public static final String ID = "InfiniteKinetic";
    /** How far placement checks for a wheel the player could build into. */
    static final int MAX_SWEEP_RADIUS = 2;
    /** Seconds from one play of a block's sound to the next, as made, when its type doesn't say. */
    public static final float DEFAULT_SOUND_EVERY = 1.4f;

    public static final BuilderCodec<KineticBlock> CODEC = BuilderCodec.builder(KineticBlock.class, KineticBlock::new)
        .documentation("Makes a block part of an Infinite rotation network.")
        .append(new KeyedCodec<>("Shape", Codec.STRING), KineticBlock::setShape, b -> pretty(b.shape))
        .documentation("Shaft (both ends of the axis), Chain or Adjustable_Chain (parallel shafts with InfiniteChain), Clutch (disconnects), Gearshift (reverses), Sequencer (variable ratio), Controller (sets RPM across a large cog), Cog (a shaft with a gear), Large_Cog (a shaft with a gear twice as big), Gearbox (the four sides round the axis), Face (front end only), Back (back end only), Back_Cog (back end only, with a gear), Face_Cog (front end only, with a gear) or None (neither end).")
        .add()
        .append(new KeyedCodec<>("Axis", Codec.STRING), KineticBlock::setAxis, b -> "XYZ".substring(b.axis.axis(), b.axis.axis() + 1))
        .documentation("Which way the block's axis runs in its model: Y (up, the default), or X or Z for a machine that stands upright with its shaft lying level through it. Its front is the end that points along it.")
        .add()
        .append(new KeyedCodec<>("AlignToShaft", Codec.BOOLEAN), (b, v) -> b.alignToShaft = v, b -> b.alignToShaft)
        .documentation("Orient a bearing by its back axle instead of fixing it upright.").add()
        .append(new KeyedCodec<>("Crank", Codec.BOOLEAN), (b, v) -> b.crank = v, b -> b.crank)
        .documentation("The front face also drives a transverse crankshaft.").add()
        .append(new KeyedCodec<>("Crankshaft", Codec.BOOLEAN), (b, v) -> b.crankshaft = v, b -> b.crankshaft)
        .documentation("This plain shaft can take a crank on its side.").add()
        .append(new KeyedCodec<>("UprightShaft", Codec.BOOLEAN), (b, v) -> b.uprightShaft = v, b -> b.uprightShaft)
        .documentation("When facing up, use a through shaft along the model's X axis instead of the usual input.")
        .add()
        .append(new KeyedCodec<>("Links", Codec.STRING_ARRAY), KineticBlock::setLinks, KineticBlock::writtenLinks)
        .documentation("The blocks this one's joined to as if by a belt, so that they turn together: where each is in this one's model, in blocks, as \"0 0 1\". Each must link back to this one, and have its axis along the same line. Up to one block away each way, and not at a corner.")
        .add()
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (b, v) -> b.speed = v, b -> b.speed)
        .documentation("Makes the block a source that drives its network at this many RPM. Positive turns it counterclockwise looking at its front.")
        .add()
        .append(new KeyedCodec<>("Capacity", Codec.FLOAT), (b, v) -> b.capacity = v, b -> b.capacity)
        .documentation("Stress a source can carry, per RPM it turns at.")
        .add()
        .append(new KeyedCodec<>("Impact", Codec.FLOAT), (b, v) -> b.impact = v, b -> b.impact)
        .documentation("Stress the block puts on its network, per RPM it turns at.")
        .add()
        .append(new KeyedCodec<>("Teeth", Codec.INTEGER), (b, v) -> b.teeth = v, b -> b.teeth)
        .documentation("Teeth on the block's gear, if it has one: neighbours are turned half a tooth apart so they mesh.")
        .add()
        .append(new KeyedCodec<>("Gauge", Codec.STRING), KineticBlock::setGauge, b -> pretty(b.gauge))
        .documentation("What the block's gauge shows, if it has one: None (the default), Speed (its own) or Stress (its network's load against what its sources can carry). A gauge plays the shared gauge animations, whose needle the API moves.")
        .add()
        .append(new KeyedCodec<>("Stroke", Codec.FLOAT), (b, v) -> b.stroke = v, b -> b.stroke)
        .documentation("How many turns a stroke of the block's arm takes, if it has one that its mod has strike now and then, as a press has: under 2. Such a block's animation holds its strokes, as KineticAnimation says.")
        .add()
        .append(new KeyedCodec<>("Dip", Codec.FLOAT), (b, v) -> b.dip = v, b -> b.dip)
        .documentation("How many turns the block's head takes to go down into what it works on, and as many to come up again, if it has one that its mod lowers and raises, as a mixer's: under 2. Such a block's animation holds its head's moves, as KineticAnimation says.")
        .add()
        .append(new KeyedCodec<>("Carried", Codec.BOOLEAN), (b, v) -> b.carried = v, b -> b.carried)
        .documentation("Whether a bearing can carry the block round its axis, as a windmill's bearing carries its sails. Carried, it turns with the bearing about the bearing's axis, in its state for where it is (KineticAnimation.orbitState). Give it Shape None: it joins a network only through what carries it.")
        .add()
        .append(new KeyedCodec<>("Overhead", Codec.BOOLEAN), (b, v) -> b.overhead = v, b -> b.overhead)
        .documentation("Whether the block works from above, its arm reaching through the block below it to a worktop (a depot, say) under that. Put on a worktop, it goes a block higher.")
        .add()
        .append(new KeyedCodec<>("DirectionalWork", Codec.BOOLEAN), (b, v) -> b.directionalWork = v, b -> b.directionalWork)
        .documentation("For an overhead machine whose hand can point along any of the six axes, opposite its shaft.")
        .add()
        .append(new KeyedCodec<>("Wide", Codec.BOOLEAN), (b, v) -> b.wide = v, b -> b.wide)
        .documentation("Whether the block needs clearance across its axis, as a large cogwheel or water wheel does.")
        .add()
        .append(new KeyedCodec<>("SweepRadius", Codec.INTEGER), (b, v) -> b.sweepRadius = v, b -> b.sweepRadius)
        .documentation("How many blocks a Wide wheel reaches from its centre. One by default for a 3 by 3 wheel, two for a 5 by 5 wheel.")
        .add()
        .append(new KeyedCodec<>("Paddles", Codec.BOOLEAN), (b, v) -> b.paddles = v, b -> b.paddles)
        .documentation("Paddle wheels may touch each other along a common axle only.").add()
        .append(new KeyedCodec<>("SweepsCorners", Codec.BOOLEAN), (b, v) -> b.sweepsCorners = v, b -> b.sweepsCorners)
        .documentation("Whether a Wide block's model also sweeps through the four blocks at its corners, as a water wheel's paddles do: then those must be clear too, with no cog or shaft there, and it shares none of the blocks round it with another wide block, as two large cogs can.")
        .add()
        .append(new KeyedCodec<>("Sound", Codec.STRING), (b, v) -> b.sound = v, b -> b.sound)
        .documentation("The sound event the block makes while it turns, played near players over and over, a new one every SoundEvery seconds: each should last a little longer and fade in and out, so they run together. Leave it out for a quiet block, as a shaft.")
        .add()
        .append(new KeyedCodec<>("SoundEvery", Codec.FLOAT), (b, v) -> b.soundEvery = v, b -> b.soundEvery)
        .documentation("Seconds from one play of the block's sound to the next, as made: 1.4 if left out. Played higher, a sound is shorter, and the next comes that much sooner.")
        .add()
        .append(new KeyedCodec<>("SoundBySpeed", Codec.STRING), KineticBlock::setSoundBySpeed, b -> pretty(b.soundBySpeed))
        .documentation("How the block's sound follows its speed: Pitch (the default), one sound, higher the faster the block turns; Bands, four sounds, the Sound's name with _1 to _4 after it, made for 16, 32, 64 and 128 RPM and each played higher up to the next; or Fixed, one sound, the same at any speed.")
        .add()
        .append(new KeyedCodec<>("SoundPitch", Codec.FLOAT), (b, v) -> b.soundPitch = v, b -> b.soundPitch)
        .documentation("How high the block's sound plays against another's at the same speed: 1 as made (the default), lower for a bigger gear.")
        .add()
        .append(new KeyedCodec<>("SoundWhen", Codec.STRING), KineticBlock::setSoundWhen, b -> pretty(b.soundWhen))
        .documentation("When the block makes its sound: Turning (the default), all the while it turns, or Working, only while its mod says it's at work, as a machine with something to grind.")
        .add()
        .append(new KeyedCodec<>("DriveBuilder", Codec.UUID_STRING), (b, v) -> b.builder = v, b -> b.builder)
        .documentation("Builder of this particular drive part.").add()
        .append(new KeyedCodec<>("DriveClearance", Codec.STRING), (b, v) -> b.clearance = v, b -> b.clearance)
        .documentation("Site where a fault may release this part while its builder is away.").add()
        .build();

    /** How a block's sound follows its speed. */
    public enum SoundBySpeed {
        /** One sound, played higher the faster the block turns ({@link KineticSounds#pitch(float)}). */
        PITCH,
        /**
         * Four sounds, the block's sound's name with _1 to _4 after it, made for the speeds in
         * {@link KineticSounds#BAND_RPM}: each plays from its own speed up to the next one's,
         * higher the faster.
         */
        BANDS,
        /** One sound, the same at any speed. */
        FIXED
    }

    /** When a block makes its sound. */
    public enum SoundWhen {
        /** All the while it turns. */
        TURNING,
        /** While it turns and is at work: while its mod calls {@link KineticSounds#working} for it. */
        WORKING
    }

    /** What a gauge shows. */
    public enum Gauge {
        /** Nothing: the block has no gauge. */
        NONE,
        /** The block's own speed, either way. */
        SPEED,
        /** How much of its network's capacity its machines use; full when it's overstressed. */
        STRESS
    }

    /** A plain drive can also belong to a moving load or a glued structure outside
     * the rotation network. The mod providing the drive must check that state. */
    @FunctionalInterface
    public interface StockSite {
        boolean clear(World world, long pos);
    }

    /** Opt in a complete single-cell machine with additional state. A plain stock drive
     * never grants permission to discard another component from its block. */
    public interface StockMachine extends StockSite {
        boolean supports(@Nonnull BlockType template);
        boolean pristine(@Nonnull World world, long pos, @Nonnull UUID builder);
        void installed(@Nonnull World world, long pos, @Nonnull UUID builder);
        default boolean collectsDrops() { return false; }
        default boolean suspended() { return false; }
        default boolean pairsAcrossGap() { return false; }
        default boolean idleState(@Nonnull String state) { return false; }
    }

    private static final Map<String, StockSite> STOCK = new HashMap<>();

    /** Opt in only drives that can be rebuilt from an untouched item. Called at setup. */
    public static void registerStock(String id, StockSite site) {
        if (STOCK.putIfAbsent(id, java.util.Objects.requireNonNull(site)) != null)
            throw new IllegalArgumentException("Stock drive already registered for " + id);
    }

    @Nullable public static StockSite stock(String id) { return STOCK.get(id); }

    private static ComponentType<ChunkStore, KineticBlock> type;

    private KineticShape shape = KineticShape.SHAFT;
    private Direction axis = Direction.UP;
    private boolean alignToShaft;
    private boolean crank;
    private boolean crankshaft;
    private boolean uprightShaft;
    private List<Vector3i> links = List.of();
    private float stroke;
    private float dip;
    private boolean carried;
    private boolean overhead;
    private boolean directionalWork;
    private float speed;
    private float capacity;
    private float impact;
    private int teeth;
    private Gauge gauge = Gauge.NONE;
    private boolean wide;
    private int sweepRadius = 1;
    private boolean sweepsCorners;
    private boolean paddles;
    private String sound;
    private float soundEvery = DEFAULT_SOUND_EVERY;
    private SoundBySpeed soundBySpeed = SoundBySpeed.PITCH;
    private float soundPitch = 1;
    private SoundWhen soundWhen = SoundWhen.TURNING;

    private UUID builder;
    private String clearance;

    public KineticBlock() {}

    private KineticBlock(KineticBlock other) {
        builder = other.builder;
        clearance = other.clearance;
        shape = other.shape;
        axis = other.axis;
        alignToShaft = other.alignToShaft;
        crank = other.crank;
        crankshaft = other.crankshaft;
        uprightShaft = other.uprightShaft;
        links = other.links;
        stroke = other.stroke;
        dip = other.dip;
        carried = other.carried;
        overhead = other.overhead;
        directionalWork = other.directionalWork;
        speed = other.speed;
        capacity = other.capacity;
        impact = other.impact;
        teeth = other.teeth;
        gauge = other.gauge;
        wide = other.wide;
        sweepRadius = other.sweepRadius;
        sweepsCorners = other.sweepsCorners;
        paddles = other.paddles;
        sound = other.sound;
        soundEvery = other.soundEvery;
        soundBySpeed = other.soundBySpeed;
        soundPitch = other.soundPitch;
        soundWhen = other.soundWhen;
    }

    public static ComponentType<ChunkStore, KineticBlock> getComponentType() {
        return type;
    }

    static void setComponentType(ComponentType<ChunkStore, KineticBlock> componentType) {
        type = componentType;
    }

    /** The kinetic properties of a block type, or null if it doesn't take part in rotation. */
    @Nullable
    public static KineticBlock of(@Nullable BlockType blockType) {
        return Blocks.template(blockType, type);
    }

    /** Only use on the placed block entity, never the shared block type template. */
    public void installed(UUID player, @Nullable String site) {
        builder = player;
        clearance = site;
    }

    @Nullable public UUID builder() { return builder; }

    public boolean approved(String site) { return builder != null && site.equals(clearance); }

    public KineticShape shape() {
        return shape;
    }

    public boolean alignToShaft() { return alignToShaft; }

    boolean crank() { return crank; }

    boolean crankshaft() { return crankshaft; }

    boolean uprightShaft() {
        return uprightShaft;
    }

    /** Resolve the drive separately from the working face, without altering the shared block type. */
    KineticBlock drive(RotationTuple rotation) {
        if (!uprightShaft || front(rotation) != Direction.UP) {
            return this;
        }
        KineticBlock drive = new KineticBlock(this);
        drive.uprightShaft = false;
        drive.shape = KineticShape.SHAFT;
        drive.axis = Direction.EAST;
        return drive;
    }

    /** Where the block's front is in its model: up, unless its shaft lies level through it. */
    @Nonnull
    public Direction axis() {
        return axis;
    }

    /** Where the block's front is when it's placed this way; null if the game's rotation is none we know. */
    @Nullable
    public Direction front(@Nonnull RotationTuple rotation) {
        return Direction.of(Blocks.rotate(rotation, axis.dx, axis.dy, axis.dz));
    }

    /** Positive shaft direction used by the solver. A gearbox has several independent shaft faces. */
    @Nullable
    public Direction shaftFront(@Nonnull RotationTuple rotation) {
        var part = drive(rotation);
        return part.shape == KineticShape.GEARBOX ? null : part.front(rotation);
    }

    /** The blocks this one's joined to as if by a belt: where each is in its model, in blocks. Not to be changed. */
    @Nonnull
    public List<Vector3i> links() {
        return links;
    }

    /** How many turns a stroke of the block's arm takes; 0 if it has none. */
    public float stroke() {
        return stroke;
    }

    /** How many turns the block's head takes to go down, and to come up; 0 if it has none. */
    public float dip() {
        return dip;
    }

    /** Whether a bearing can carry the block round its axis (see {@link KineticNetworks#carry}). */
    public boolean carried() {
        return carried;
    }

    /** Whether the block works on a {@link Worktop} two blocks below it. */
    public boolean overhead() {
        return overhead;
    }

    /** A two-block reach opposite the local top shaft, including horizontal and upward strokes. */
    public boolean directionalWork() {
        return overhead && directionalWork;
    }

    /** RPM this block drives its network at; 0 if it isn't a source. */
    public float speed() {
        return speed;
    }

    public boolean isSource() {
        return speed != 0;
    }

    public float capacity() {
        return capacity;
    }

    public float impact() {
        return impact;
    }

    public int teeth() {
        return teeth;
    }

    public Gauge gauge() {
        return gauge;
    }

    /** Whether the block's model reaches into the blocks round it across its axis. */
    public boolean wide() {
        return wide;
    }

    /** Blocks of clearance to each side of the axle, or zero for an ordinary block. */
    public int sweepRadius() {
        return wide ? Math.clamp(sweepRadius, 1, MAX_SWEEP_RADIUS) : 0;
    }

    /** Whether the block is wide and its model sweeps through even the corners round it, leaving no room for a cog or shaft there. */
    public boolean sweepsCorners() {
        return wide && sweepsCorners;
    }

    public boolean paddles() { return paddles; }

    /** The sound event the block makes while it turns, or null if it's quiet. */
    @Nullable
    public String sound() {
        return sound == null || sound.isBlank() ? null : sound;
    }

    /** Seconds from one play of the block's sound to the next, as made. */
    public float soundEvery() {
        return soundEvery > 0 ? soundEvery : DEFAULT_SOUND_EVERY;
    }

    /** How the block's sound follows its speed. */
    public SoundBySpeed soundBySpeed() {
        return soundBySpeed;
    }

    /** How high the block's sound plays against another's at the same speed; 1 as made. */
    public float soundPitch() {
        return soundPitch > 0 ? soundPitch : 1;
    }

    /** When the block makes its sound. */
    public SoundWhen soundWhen() {
        return soundWhen;
    }

    private void setShape(String value) {
        shape = KineticShape.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private void setAxis(String value) {
        axis = switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "X" -> Direction.EAST;
            case "Y" -> Direction.UP;
            case "Z" -> Direction.SOUTH;
            default -> throw new IllegalArgumentException("Axis is X, Y or Z, not " + value);
        };
    }

    private void setLinks(String[] values) {
        List<Vector3i> found = new ArrayList<>();
        for (String value : values) {
            String[] parts = value.trim().split("\\s+");
            if (parts.length != 3) {
                throw new IllegalArgumentException("A link is three numbers, as \"0 0 1\", not " + value);
            }
            Vector3i link = new Vector3i(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            int steps = Math.abs(link.x) + Math.abs(link.y) + Math.abs(link.z);
            if (steps < 1 || steps > 2 || Math.max(Math.abs(link.x), Math.max(Math.abs(link.y), Math.abs(link.z))) > 1) {
                throw new IllegalArgumentException("A link is to a block beside this one, or one that shares an edge with it, not " + value);
            }
            found.add(link);
        }
        links = List.copyOf(found);
    }

    private String[] writtenLinks() {
        return links.stream().map(link -> link.x + " " + link.y + " " + link.z).toArray(String[]::new);
    }

    private void setGauge(String value) {
        gauge = Gauge.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private void setSoundBySpeed(String value) {
        soundBySpeed = SoundBySpeed.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private void setSoundWhen(String value) {
        soundWhen = SoundWhen.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    /** "LARGE_COG" as blocks write it: "Large_Cog". */
    private static String pretty(Enum<?> value) {
        StringBuilder out = new StringBuilder();
        for (String word : value.name().split("_")) {
            if (!out.isEmpty()) {
                out.append('_');
            }
            out.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return out.toString();
    }

    @Override
    public Component<ChunkStore> clone() {
        return new KineticBlock(this);
    }
}
