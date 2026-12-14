package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "InfiniteAssembly": a machine that players build from parts. They place it, then put each of its
 * parts, blocks of their own, where it goes; and with the last it unfolds into the whole machine,
 * which hides them. Break any of them, and it folds up again, with what it holds still in it.
 *
 * <pre>{@code
 * "InfiniteAssembly": {
 *   "Key": { "F": "My_Frame", "P": "My_Piston" },
 *   "Layers": [ [ "FFF", "F*F" ], [ " P " ] ],
 *   "UnfoldTime": 1.5,
 *   "Sound": "My_Unfolding_Sound",
 *   "Particles": "My_Puff_Of_Steam",
 *   "Screen": "My_Machine"
 * }
 * }</pre>
 *
 * <p>Its {@code Layers} go from the bottom up, the rows of each from back to front, and each row
 * from left to right, as someone sees it who stands before the front of its model: its +Z side. An
 * asterisk is the machine itself.
 *
 * <p>The block needs a state {@value #BUILT}, with the model of the whole machine; until it's
 * built it's in its default state. While it unfolds, for as long as {@code UnfoldTime} says, in
 * seconds, it's in its state {@value #UNFOLD}, if it has one. It can spend the first
 * {@code FitTime} seconds in {@value #FIT} to show the parts fitting together before the
 * mechanism rises. An optional {@value #FOLD} state reverses that rise when a finished
 * machine loses a part. Its {@code Use} interaction is an
 * {@link AssemblyInteraction}.
 *
 * <p>Until it's built, nothing puts energy or items in it, or takes any out. What works it each
 * tick has to wait until then: see {@link Assemblies#idleState}.
 */
public final class Assembly implements Component<ChunkStore> {
    public static final String ID = "InfiniteAssembly";

    /** The state of a machine that's built of all its parts; and that of a part built into one. */
    public static final String BUILT = "Built";
    /** An optional opening shot with the parts in their original places. */
    public static final String FIT = "Fit";
    /** The state of a machine that's unfolding. */
    public static final String UNFOLD = "Unfold";
    /** Optional teardown animation, as long as the unfolding motion after Fit. */
    public static final String FOLD = "Fold";

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    public static final BuilderCodec<Assembly> CODEC = BuilderCodec.builder(Assembly.class, Assembly::new)
        .documentation("A machine that players build from parts.")
        .append(new KeyedCodec<>("Key", new MapCodec<>(Codec.STRING, HashMap::new)), (a, v) -> a.key = v, a -> a.key)
        .documentation("The block that each letter in its Layers stands for.")
        .add()
        .append(new KeyedCodec<>("Layers", new ArrayCodec<>(Codec.STRING_ARRAY, String[][]::new)), (a, v) -> a.layers = v, a -> a.layers)
        .documentation("Where its parts go: layers from the bottom up, their rows from back to front, with a letter for each part and * for the machine.")
        .add()
        .append(new KeyedCodec<>("UnfoldTime", Codec.FLOAT), (a, v) -> a.unfoldTime = v, a -> a.unfoldTime)
        .documentation("How long it takes to unfold, in seconds.")
        .add()
        .append(new KeyedCodec<>("FitTime", Codec.FLOAT), (a, v) -> a.fitTime = v, a -> a.fitTime)
        .documentation("How many seconds at the start of UnfoldTime to spend fitting the parts together.")
        .add()
        .append(new KeyedCodec<>("Sound", Codec.STRING), (a, v) -> a.sound = v, a -> a.sound)
        .documentation("What it sounds like as it unfolds: the id of a sound event.")
        .add()
        .append(new KeyedCodec<>("Particles", Codec.STRING), (a, v) -> a.particles = v, a -> a.particles)
        .documentation("What's seen where each of its parts was as it starts to unfold: the id of a particle system.")
        .add()
        .append(new KeyedCodec<>("Screen", Codec.STRING), (a, v) -> a.screen = v, a -> a.screen)
        .documentation("The screen it opens for a player who uses it.")
        .add()
        .build();

    private static ComponentType<ChunkStore, Assembly> componentType;

    private Map<String, String> key = new HashMap<>();
    private String[][] layers = {};
    private float unfoldTime;
    private float fitTime;
    private String sound = "";
    private String particles = "";
    private String screen = "";

    @Nullable
    private Blueprint blueprint;

    public Assembly() {}

    static void setComponentType(@Nonnull ComponentType<ChunkStore, Assembly> type) {
        componentType = type;
    }

    @Nonnull
    public static ComponentType<ChunkStore, Assembly> getComponentType() {
        return componentType;
    }

    /** What a block says in its JSON of how it's built from parts; null if it isn't. */
    @Nullable
    public static Assembly of(@Nullable BlockType type) {
        return Blocks.template(type, componentType);
    }

    /** The parts it's built from. None, if its JSON makes no sense, which is logged. */
    @Nonnull
    public Blueprint blueprint() {
        if (blueprint == null) {
            try {
                blueprint = Blueprint.read(layers, key);
            } catch (IllegalArgumentException e) {
                blueprint = Blueprint.EMPTY;
                LOGGER.atSevere().log("A machine can't be built from parts: %s", e.getMessage());
            }
        }
        return blueprint;
    }

    /** How long it takes to unfold, in seconds. */
    public float unfoldTime() {
        return unfoldTime;
    }

    /** How much of that time the parts take to fit together, in seconds. */
    public float fitTime() {
        return fitTime;
    }

    /** What it sounds like as it unfolds: the id of a sound event, or "". */
    @Nonnull
    public String sound() {
        return sound;
    }

    /** What's seen where each of its parts was as it starts to unfold: the id of a particle system, or "". */
    @Nonnull
    public String particles() {
        return particles;
    }

    /** The screen it opens (see {@link com.hytaleinfinite.api.ui.BlockScreen#register}), or "". */
    @Nonnull
    public String screen() {
        return screen;
    }

    @Override
    public Component<ChunkStore> clone() {
        Assembly copy = new Assembly();
        copy.key = new HashMap<>(key);
        copy.layers = layers.clone();
        copy.unfoldTime = unfoldTime;
        copy.fitTime = fitTime;
        copy.sound = sound;
        copy.particles = particles;
        copy.screen = screen;
        return copy;
    }
}
