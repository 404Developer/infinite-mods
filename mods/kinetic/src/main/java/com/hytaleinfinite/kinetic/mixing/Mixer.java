package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockConfigSync;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "KineticMixer": mixes what's in the basin two blocks under it, with its head down in it; see
 * {@link Mixers}. It makes its own recipes, and the game's recipes of the benches it borrows from
 * that take two kinds of thing or more, all but the fuel they burn.
 */
public final class Mixer implements Component<ChunkStore>, BlockConfigSync.Configurable<Mixer> {
    public static final String ID = "KineticMixer";

    public static final BuilderCodec<Mixer> CODEC = BuilderCodec.builder(Mixer.class, Mixer::new)
        .documentation("Mixes what's in the basin two blocks under it.")
        .append(new KeyedCodec<>("Recipes", Codec.STRING), (m, v) -> m.recipes = v, m -> m.recipes)
        .documentation("The machine whose recipes it follows: those with a bench requirement of this id.")
        .add()
        .append(new KeyedCodec<>("Borrows", Codec.STRING_ARRAY), (m, v) -> m.borrows = List.of(v), m -> m.borrows.toArray(String[]::new))
        .documentation("Ids of benches whose recipes it makes too, those that take two kinds of thing or more. Those that burn fuel need heat instead.")
        .add()
        .append(new KeyedCodec<>("Brews", Codec.STRING_ARRAY), (m, v) -> m.brews = List.of(v), m -> m.brews.toArray(String[]::new))
        .documentation("Ids of benches it borrows from whose recipes all need heat, as brewing does.")
        .add()
        .append(new KeyedCodec<>("LeastSpeed", Codec.FLOAT), (m, v) -> m.leastSpeed = v, m -> m.leastSpeed)
        .documentation("How fast it has to turn to start mixing, in RPM.")
        .add()
        .append(new KeyedCodec<>("Batch", Codec.STRING), (m, v) -> m.batch = v, m -> m.batch)
        .documentation("The recipe that earned the saved mixing time.").add()
        .append(new KeyedCodec<>("Mixed", Codec.FLOAT), (m, v) -> m.progress = Float.isFinite(v)
            ? Math.clamp(v, 0, 1) : 0, m -> m.progress)
        .documentation("Completed share of one batch. Ingredients stay in the basin until completion.").add()
        .build();

    private String recipes = "Kinetic_Mixer";
    private List<String> borrows = List.of("Cookingbench", "Alchemybench");
    private List<String> brews = List.of("Alchemybench");
    private float leastSpeed = 30;

    /** What it's mixing, from the moment its head starts down; null when it's mixing nothing. */
    @Nullable
    Mixes.Mix mixing;
    /** How long it has left to mix that, in seconds, once its head is down; -1 until then. */
    float left = -1;
    private String batch = "";
    private float progress;
    private float duration;
    /** Ticks since it last threw up bits of what it's mixing. */
    int sinceBits;

    public Mixer() {}

    private Mixer(Mixer other) {
        copySettingsFrom(other);
        batch = other.batch;
        progress = other.progress;
        mixing = other.mixing;
        duration = other.duration;
        left = other.left;
        sinceBits = other.sinceBits;
    }

    public float progress() {
        return progress;
    }

    void clearBatch() {
        batch = "";
        progress = duration = 0;
        left = -1;
    }

    /** On a speed change or reload, only the uncompleted part uses the new time. */
    boolean stir(float speed, float seconds) {
        String recipe = mixing.recipe().getId();
        if (!batch.equals(recipe)) {
            clearBatch();
            batch = recipe;
        }
        float time = Mixes.seconds(speed, mixing);
        if (left < 0 || duration != time) {
            duration = time;
            left = (1 - progress) * duration;
        }
        left -= seconds;
        progress = Math.clamp(1 - left / duration, 0, 1);
        return left <= 0;
    }

    @Override
    public void copySettingsFrom(@Nonnull Mixer template) {
        recipes = template.recipes;
        borrows = template.borrows;
        brews = template.brews;
        leastSpeed = template.leastSpeed;
    }

    @Nonnull
    String recipes() {
        return recipes;
    }

    @Nonnull
    List<String> borrows() {
        return borrows;
    }

    @Nonnull
    List<String> brews() {
        return brews;
    }

    /** How fast it has to turn to start mixing, in RPM. */
    public float leastSpeed() {
        return leastSpeed;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Mixer(this);
    }
}
