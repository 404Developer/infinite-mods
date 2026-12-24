package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.events.ChunkSectionPreLoadProcessEvent;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.List;

/** Work only on ignition or shutoff. A shell can contain over a quarter million rod blocks. */
final class RodLights {
    private static final String HOT = "Working";
    private record Visual(Part part, String state) {}
    private static final List<Visual> VOLATILE = visuals();
    private static final WorldCache<Object2ObjectLinkedOpenHashMap<Stack, Burn>> QUEUES = new WorldCache<>();
    private static final int MAX_BLOCKS = 512;

    private RodLights() {}

    private static List<Visual> visuals() {
        List<Visual> visuals = new ArrayList<>();
        for (var part : Part.values()) {
            if (part.rods != 0) visuals.add(new Visual(part, HOT));
            if (part.shell() && part != Part.PANEL) visuals.add(new Visual(part, "Unfold"));
        }
        for (var face : Direction.ALL) {
            visuals.add(new Visual(Part.WINDOW, "Mounted" + FissionAssembly.suffix(face)));
            visuals.add(new Visual(Part.WINDOW, "Unfold" + FissionAssembly.suffix(face)));
        }
        return List.copyOf(visuals);
    }

    /** Clear transient fittings even if their controller no longer loads. Relighting still requires paid fuel. */
    static void setup(JavaPlugin plugin) {
        plugin.getEventRegistry().registerGlobal(ChunkSectionPreLoadProcessEvent.class, event -> {
            if (event.isNewlyGenerated()) return;
            var holder = event.getHolder();
            var blocks = holder.getComponent(BlockSection.getComponentType());
            if (blocks == null || blocks.isSolidAir()) return;
            var types = BlockType.getAssetMap();
            Int2IntOpenHashMap reset = null;
            for (var visual : VOLATILE) {
                var base = types.getAsset(visual.part.id);
                var active = base == null ? null : base.getBlockForState(visual.state);
                if (active == null) continue;
                int on = types.getIndexOrDefault(active.getId(), -1);
                if (on <= BlockType.EMPTY_ID || !blocks.contains(on)) continue;
                int off = types.getIndexOrDefault(visual.part.id, -1);
                if (off <= BlockType.EMPTY_ID || off == on) continue;
                if (reset == null) reset = new Int2IntOpenHashMap();
                reset.put(on, off);
            }
            if (reset == null) return;
            boolean changed = false;
            for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
                int off = reset.get(blocks.get(i));
                if (off > BlockType.EMPTY_ID) changed |= blocks.set(i, off, blocks.getRotationIndex(i), blocks.getFiller(i));
            }
            if (changed) {
                blocks.invalidateLocalLight();
                blocks.invalidateGlobalLight();
                var region = holder.getComponent(ChunkSection.getComponentType());
                if (region != null) region.markNeedsSaving();
            }
        });
    }

    static void change(World world, long panel, FissionGrid grid, int index, boolean burning) {
        // Merge changes for identical rods. A shorter replacement must leave the old top's shutoff queued.
        var stack = new Stack(grid.cell(index), grid.height(), grid.part(index));
        QUEUES.computeIfAbsent(world, ignored -> new Object2ObjectLinkedOpenHashMap<>())
            .putAndMoveToLast(stack, burning ? new Burn(panel, grid, index) : null);
    }

    static void tick(World world) {
        var queue = QUEUES.get(world);
        if (queue == null) return;
        int remaining = MAX_BLOCKS;
        while (!queue.isEmpty() && queue.firstKey().height <= remaining) {
            var stack = queue.firstKey();
            var burn = queue.removeFirst();
            remaining -= stack.height;
            stack.show(world, burn != null && burn.current(world));
        }
    }

    private record Burn(long panel, FissionGrid grid, int index) {
        boolean current(World world) {
            var plant = FissionPlants.reactor(world, BlockPos.x(panel), BlockPos.y(panel), BlockPos.z(panel));
            return plant != null && plant.grid() == grid && grid.lit(index);
        }
    }

    private record Stack(long base, int height, Part part) {
        void show(World world, boolean on) {
            var rod = BlockType.getAssetMap().getAsset(part.id);
            if (rod == null) return;
            var expected = on ? rod : rod.getBlockForState(HOT);
            if (expected == null) return;
            int x = BlockPos.x(base), z = BlockPos.z(base), y = BlockPos.y(base);
            for (int layer = 0; layer < height; layer++) {
                // A removed, replaced or unloaded rod is no longer ours to change.
                if (Blocks.type(world, x, y + layer, z) == expected) {
                    Blocks.setState(world, x, y + layer, z, on ? HOT : Blocks.DEFAULT_STATE);
                }
            }
        }
    }
}
