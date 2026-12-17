package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * A crushing wheel. Two with the same axis, a block apart across it, make a gap between them: the
 * one on the gap's west, lower or north side keeps what's in the gap ({@link Crushers}).
 */
public final class CrushingWheel implements Component<ChunkStore> {
    public static final String ID = "KineticCrushingWheel";

    public static final BuilderCodec<CrushingWheel> CODEC = BuilderCodec.builder(CrushingWheel.class, CrushingWheel::new)
        .documentation("Crushes what goes between it and another crushing wheel a block away, while they turn toward each other.")
        .append(new KeyedCodec<>("East", Gap.CODEC), (w, v) -> w.gaps[0] = v, w -> w.kept(0))
        .documentation("What's in the gap to its east, if it keeps one there.")
        .add()
        .append(new KeyedCodec<>("Up", Gap.CODEC), (w, v) -> w.gaps[1] = v, w -> w.kept(1))
        .documentation("What's in the gap over it, if it keeps one there.")
        .add()
        .append(new KeyedCodec<>("South", Gap.CODEC), (w, v) -> w.gaps[2] = v, w -> w.kept(2))
        .documentation("What's in the gap to its south, if it keeps one there.")
        .add()
        .build();

    /** The gaps it keeps, by side: east, up and south ({@link Crushers#SIDES}). */
    final Gap[] gaps = new Gap[Crushers.SIDES.length];

    public CrushingWheel() {}

    @Nullable
    private Gap kept(int side) {
        Gap gap = gaps[side];
        return gap == null || gap.isEmpty() ? null : gap;
    }

    /** All that's in its gaps. */
    @Nonnull
    public List<ItemStack> contents() {
        List<ItemStack> all = new ArrayList<>();
        for (int side = 0; side < gaps.length; side++) {
            all.addAll(contents(side));
        }
        return all;
    }

    /** What's in its gap on a side ({@link Crushers#SIDES}). */
    @Nonnull
    List<ItemStack> contents(int side) {
        Gap gap = gaps[side];
        List<ItemStack> all = new ArrayList<>();
        if (gap != null) {
            all.addAll(Containers.stacks(gap.input));
            all.addAll(Containers.stacks(gap.output));
        }
        return all;
    }

    @Override
    public Component<ChunkStore> clone() {
        CrushingWheel copy = new CrushingWheel();
        for (int i = 0; i < gaps.length; i++) {
            copy.gaps[i] = gaps[i] == null ? null : new Gap(gaps[i]);
        }
        return copy;
    }

    /** The gap between two crushing wheels, and what's in it. */
    static final class Gap {
        static final short OUTPUT_SLOTS = 32;

        static final BuilderCodec<Gap> CODEC = BuilderCodec.builder(Gap.class, Gap::new)
            .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.input), g -> g.input)
            .documentation("What it's crushing.")
            .add()
            .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (g, v) -> Containers.copy(v, g.output), g -> g.output)
            .documentation("What it's crushed, to come out.")
            .add()
            .append(new KeyedCodec<>("Left", Codec.FLOAT), (g, v) -> g.left = v, g -> g.left)
            .documentation("How much is left of its work at what it's crushing.")
            .add()
            .append(new KeyedCodec<>("Crushed", Codec.BOOLEAN), (g, v) -> g.crushed = v, g -> g.crushed)
            .documentation("Whether what it's crushing has been crushed, and only has to come out.")
            .add()
            .build();

        final SimpleItemContainer input = new SimpleItemContainer((short) 1);
        final SimpleItemContainer output = new SimpleItemContainer(OUTPUT_SLOTS);
        /** How much is left of its work at what it holds, in steps at the least speed's worth. */
        float left;
        /** Whether what it holds has been crushed. */
        boolean crushed;

        /** The dropped item it's drawing in, and where it's drawing it. */
        @Nullable
        Ref<EntityStore> drawing;
        /** Loose items seen on the output side last tick. Never saved or shared across loads. */
        final Set<Ref<EntityStore>> rim = new HashSet<>();
        @Nullable
        Vector3d drawnTo;
        /** The players and creatures it holds, and the steps until it next hurts each. */
        final Map<Ref<EntityStore>, Integer> holding = new HashMap<>();
        /** Steps in which what falls into it is let through: after it's killed someone, for what they drop. */
        int letThrough;
        /** The time since its last step, in seconds. */
        double since;
        /** Steps until it next throws up bits of what it's crushing. */
        int bits;

        Gap() {}

        Gap(Gap other) {
            Containers.copy(other.input, input);
            Containers.copy(other.output, output);
            left = other.left;
            crushed = other.crushed;
        }

        /** Whether it holds nothing. */
        boolean isEmpty() {
            return input.isEmpty() && output.isEmpty();
        }

        /** Whether it's busy: with something drawn in, crushed or to come out. Then nothing more goes in. */
        boolean isBusy() {
            return drawing != null || !isEmpty();
        }
    }
}
