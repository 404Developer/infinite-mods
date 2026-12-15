package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import org.joml.Vector3d;

/** In transit the physical frame keeps its collision while its model travels with the floor. */
public final class CabinFrames {
    private static final Map<String, ItemStack> MODELS = Map.of(
        ElevatorDeck.ANCHOR, new ItemStack("Kinetic_Sliding_Elevator_Anchor"),
        "Kinetic_Elevator_Post", new ItemStack("Kinetic_Sliding_Elevator_Post"),
        "Kinetic_Elevator_Girder", new ItemStack("Kinetic_Sliding_Elevator_Girder"));
    private static final ItemDisplays FRAMES = new ItemDisplays();
    private static final Map<World, LongOpenHashSet> PREVIOUS = Collections.synchronizedMap(new WeakHashMap<>());
    private final LongOpenHashSet hidden = new LongOpenHashSet();
    private final LongOpenHashSet moving = new LongOpenHashSet();

    CabinFrames() {}

    public static Set<String> parts() {
        return MODELS.keySet();
    }

    public static void setup() {
        parts().forEach(BlockMotion::registerRebuildable);
    }

    /** Saved in transit, possibly with the shaft in a section that has not loaded yet. */
    public static void recovered(World world, long pos) {
        PREVIOUS.computeIfAbsent(world, ignored -> new LongOpenHashSet()).add(pos);
    }

    void show(ElevatorDeck deck, Elevator lift) {
        if (lift.bonded <= 0) return;
        World world = deck.world();
        var pieces = new ItemDisplays.Shown[27];
        for (int bits = lift.bonded; bits != 0; bits &= bits - 1) {
            int bit = Integer.numberOfTrailingZeros(bits);
            int layer = bit / 9;
            long panel = ElevatorDeck.panel(deck.center(), bit % 9);
            long pos = BlockPos.offset(panel, 0, layer + 1, 0);
            ItemStack model = MODELS.get(Elevators.id(world, pos));
            if (model == null || !Elevators.showState(world, pos, "Sliding")) continue;
            hidden.add(pos);
            var center = new Vector3d(BlockPos.x(pos) + .5, lift.height() + layer + .5, BlockPos.z(pos) + .5);
            pieces[bit] = new ItemDisplays.Shown(model, center, 0, 2f);
        }
        moving.add(deck.pulley());
        FRAMES.show(world, deck.pulley(), pieces);
    }

    void finish(World world) {
        var last = PREVIOUS.put(world, hidden);
        if (last != null) {
            for (long pos : last) {
                if (hidden.contains(pos)) continue;
                // The last integral move may have landed this same tick, one cell above or below.
                for (int dy = -1; dy <= 1; ++dy) {
                    long end = BlockPos.offset(pos, 0, dy, 0);
                    if (!hidden.contains(end) && "Sliding".equals(Elevators.state(world, end))
                        && MODELS.containsKey(Elevators.id(world, end))) {
                        Elevators.showState(world, end, Blocks.DEFAULT_STATE);
                    }
                }
            }
        }
        FRAMES.keep(world, moving.toLongArray());
    }
}
