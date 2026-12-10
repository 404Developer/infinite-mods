package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "InfiniteCable": makes a block a cable, carrying energy between the blocks round it and the rest
 * of its network (see {@link EnergyNetworks}), and holding a little itself. Its settings always come
 * from the block's type, so when an update changes them, cables that are already placed change too.
 *
 * <p>A cable shows which of its sides join something, and whether there's energy in its network, by
 * its state: {@code Sides_} and a letter for each joined side, in the order of {@link Direction},
 * or {@code Live_} and the same while there's energy; {@code Sides_None} when nothing joins it. Its
 * default state is what it looks like in a player's hand. A cable without one of these states shows
 * its sides unlit, or stays as it is.
 */
public final class EnergyCable implements Component<ChunkStore> {
    public static final String ID = "InfiniteCable";
    /** How many different sets of sides a cable can join. */
    public static final int SIDE_SETS = 1 << Direction.ALL.length;

    public static final BuilderCodec<EnergyCable> CODEC = BuilderCodec.builder(EnergyCable.class, EnergyCable::new)
        .documentation("Makes a block a cable, carrying energy between the blocks round it and the rest of its network.")
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (c, v) -> c.maxTransfer = v, c -> c.maxTransfer)
        .documentation("Most energy a block can put in at once.")
        .add()
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (c, v) -> c.capacity = v, c -> c.capacity)
        .documentation("Most energy each cable holds, for when nothing its network joins has room for more.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (c, v) -> c.energy = v, c -> c.energy)
        .documentation("Energy held now.")
        .add()
        .build();

    private static final String SIDES = "Sides_";
    private static final String LIVE = "Live_";
    private static final String NO_SIDES = "None";
    /** A letter for each side, in the order of {@link Direction}. */
    private static final String LETTERS = "DUNSWE";
    private static final String[] SIDES_STATES = new String[SIDE_SETS];
    private static final String[] LIVE_STATES = new String[SIDE_SETS];
    private static final Map<String, Integer> SIDES_OF = new HashMap<>();

    static {
        for (int sides = 0; sides < SIDE_SETS; sides++) {
            StringBuilder letters = new StringBuilder();
            for (Direction side : Direction.ALL) {
                if ((sides & bit(side)) != 0) {
                    letters.append(LETTERS.charAt(side.ordinal()));
                }
            }
            SIDES_STATES[sides] = SIDES + (sides == 0 ? NO_SIDES : letters);
            // A cable nothing joins has no core to light.
            LIVE_STATES[sides] = sides == 0 ? SIDES_STATES[0] : LIVE + letters;
            SIDES_OF.put(SIDES_STATES[sides], sides);
            SIDES_OF.put(LIVE_STATES[sides], sides);
        }
    }

    private static ComponentType<ChunkStore, EnergyCable> componentType;

    private long maxTransfer = 25_000;
    private long capacity = 200;
    private long energy;

    public EnergyCable() {}

    static void setComponentType(@Nonnull ComponentType<ChunkStore, EnergyCable> type) {
        componentType = type;
    }

    @Nonnull
    public static ComponentType<ChunkStore, EnergyCable> getComponentType() {
        return componentType;
    }

    /** What makes this type of block a cable, or null if it isn't one. */
    @Nullable
    public static EnergyCable of(@Nullable BlockType type) {
        return Blocks.template(type, componentType);
    }

    /** Most energy a block can put in at once. */
    public long maxTransfer() {
        return maxTransfer;
    }

    /** Most energy each cable holds. */
    public long capacity() {
        return capacity;
    }

    /** Energy this one holds. */
    long energy() {
        return energy;
    }

    void hold(long energy) {
        this.energy = energy;
    }

    /** A side's bit in a set of sides. */
    public static int bit(@Nonnull Direction side) {
        return 1 << side.ordinal();
    }

    /** The state of a cable joined on these sides (see {@link #bit}), in its model's own space. */
    @Nonnull
    public static String state(int sides, boolean live) {
        return (live ? LIVE_STATES : SIDES_STATES)[sides];
    }

    /** The sides a state shows joined, or -1 if it isn't a state that shows any. */
    static int sides(@Nonnull String state) {
        return SIDES_OF.getOrDefault(state, -1);
    }

    @Override
    public Component<ChunkStore> clone() {
        EnergyCable copy = new EnergyCable();
        copy.maxTransfer = maxTransfer;
        copy.capacity = capacity;
        copy.energy = energy;
        return copy;
    }
}
