package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "KineticBelt": one block of a belt. The first block of each belt holds the things that ride it.
 * See {@link Belts}.
 */
public final class Belt implements Component<ChunkStore>, BlockConfigSync.Configurable<Belt> {
    public static final String ID = "KineticBelt";

    /** Which part of a belt a block is. */
    public enum Kind {
        /** Where it starts, round a shaft. */
        START,
        /** In between, with no shaft. */
        MIDDLE,
        /** In between, with a shaft that turns with it. */
        PULLEY,
        /** Where it ends, round a shaft. */
        END;

        public boolean hasShaft() {
            return this != MIDDLE;
        }

        /** As blocks write it: "Start". */
        private String written() {
            return name().charAt(0) + name().substring(1).toLowerCase(Locale.ROOT);
        }
    }

    public static final BuilderCodec<Belt> CODEC = BuilderCodec.builder(Belt.class, Belt::new)
        .documentation("A block of a belt, which runs between two shafts.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (b, v) -> b.kind = Kind.valueOf(v.trim().toUpperCase(Locale.ROOT)), b -> b.kind.written())
        .documentation("Which part of a belt it is: Start, Middle, Pulley (with a shaft, between its ends) or End.")
        .add()
        .append(new KeyedCodec<>("Slope", Codec.BOOLEAN), (b, v) -> b.slope = v, b -> b.slope)
        .documentation("Whether it's one for a belt that slopes up toward its end.")
        .add()
        .append(new KeyedCodec<>("Index", Codec.INTEGER), (b, v) -> b.index = v, b -> b.index)
        .documentation("Which of its belt's blocks it is, from 0 at the start.")
        .add()
        .append(new KeyedCodec<>("Length", Codec.INTEGER), (b, v) -> b.length = v, b -> b.length)
        .documentation("How many blocks its belt has.")
        .add()
        .append(new KeyedCodec<>("Things", new ArrayCodec<>(BeltThing.CODEC, BeltThing[]::new)), Belt::setThings, b -> b.things.toArray(BeltThing[]::new))
        .documentation("What rides the belt, if this is its first block.")
        .add()
        .build();

    private Kind kind = Kind.MIDDLE;
    private boolean slope;
    private int index;
    private int length;
    /** What rides the belt, from its start to its end. Only its first block holds any. */
    final List<BeltThing> things = new ArrayList<>();

    /** Where the belt runs, once it's been worked out. */
    @Nullable
    private BeltPath path;
    /** Which way the belt went last: 1 toward its end, -1 toward its start. */
    int way = 1;
    /** Whether the belt's being taken apart, or this block of it changed for another. */
    boolean gone;

    public Belt() {}

    private Belt(Belt other) {
        copySettingsFrom(other);
        index = other.index;
        length = other.length;
        way = other.way;
        other.things.forEach(thing -> things.add(thing.copy()));
    }

    @Override
    public void copySettingsFrom(@Nonnull Belt template) {
        kind = template.kind;
        slope = template.slope;
    }

    @Nonnull
    public Kind kind() {
        return kind;
    }

    /** Whether it's for a belt on a slope. */
    boolean slope() {
        return slope;
    }

    /** Which of its belt's blocks it is, from 0 at the start. */
    public int index() {
        return index;
    }

    /** How many blocks its belt has. */
    public int length() {
        return length;
    }

    /** Makes it part of a belt. */
    void join(int index, int length) {
        this.index = index;
        this.length = length;
        path = null;
    }

    /** Where the belt runs, of which this is the block at x, y, z; null if it isn't part of one. */
    @Nullable
    public BeltPath path(@Nonnull World world, int x, int y, int z) {
        if (path == null && length > 1) {
            path = BeltPath.of(x, y, z, Blocks.rotation(world, x, y, z), slope, index, length);
        }
        return path;
    }

    /** As {@link #path}, if that's been asked for before. */
    @Nullable
    BeltPath path() {
        return path;
    }

    private void setThings(BeltThing[] loaded) {
        things.clear();
        for (BeltThing thing : loaded) {
            if (thing != null && !ItemStack.isEmpty(thing.items)) {
                things.add(thing);
            }
        }
    }

    /** Puts something on the belt, behind whatever's just where it goes. */
    void add(@Nonnull BeltThing thing) {
        int i = 0;
        while (i < things.size() && (way > 0 ? things.get(i).at < thing.at : things.get(i).at <= thing.at)) {
            i++;
        }
        things.add(i, thing);
    }

    /** Puts something on the belt just ahead of something else that's on it. */
    void addAhead(@Nonnull BeltThing of, @Nonnull BeltThing thing) {
        int i = things.indexOf(of);
        things.add(way > 0 ? i + 1 : Math.max(i, 0), thing);
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Belt(this);
    }
}
