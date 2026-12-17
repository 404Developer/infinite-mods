package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.instruments.Instruments.Station;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.joml.Vector3d;

/** Two independent filaments. Standard numeric readings and dark cells use no entities. */
final class TubeLetters {
    private static final class Pair {
        final BlockProp[] slots = {new BlockProp(), new BlockProp()};
        final String[] glyphs = new String[2];
        int orientation;
        boolean single;
        long tick;
    }

    private final Long2ObjectOpenHashMap<Pair> cells = new Long2ObjectOpenHashMap<>();

    void show(World world, Station at, String text, int column, int width, long step) {
        long pos = at.pos();
        Pair cell = cells.computeIfAbsent(pos, unused -> new Pair());
        cell.tick = world.getTick();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        int rotation = Blocks.rotation(world, x, y, z).index();
        for (int i = 0; i < 2; i++) {
            String state = DisplayText.cell(text, 2 * column + i, width, step);
            var prop = cell.slots[i];
            if (Blocks.DEFAULT_STATE.equals(state)) {
                prop.remove(world);
                cell.glyphs[i] = null;
                continue;
            }
            state = DisplayInk.state(at.device().ink, state);
            if (cell.orientation == rotation && cell.single == (width == 1) && state.equals(cell.glyphs[i]) && prop.live(world) != null) continue;
            var type = BlockType.getAssetMap().getAsset(Instruments.TUBE).getBlockForState(state);
            if (type == null || type.isUnknown()) {
                prop.remove(world);
                cell.glyphs[i] = null;
                continue;
            }
            var face = at.front();
            // The panel ends at 8/32. Float each half a fraction above it to avoid coplanar faces.
            double across = width == 1 ? 0 : (i == 0 ? -4 : 4) / 32.0, forward = 8.6 / 32.0;
            var center = new Vector3d(x + .5 + face.dx * forward + face.dz * across,
                y + 18 / 32.0, z + .5 + face.dz * forward - face.dx * across);
            cell.glyphs[i] = prop.move(world, type.getId(), rotation, center, 0) ? state : null;
        }
        cell.orientation = rotation;
        cell.single = width == 1;
    }

    int visible(World world, long pos) {
        Pair cell = cells.get(pos);
        if (cell == null) return 0;
        int count = 0;
        for (BlockProp prop : cell.slots) if (prop.live(world) != null) count++;
        return count;
    }

    void finish(World world) {
        var iterator = cells.values().iterator();
        while (iterator.hasNext()) {
            Pair cell = iterator.next();
            if (cell.tick == world.getTick()) continue;
            for (var prop : cell.slots) prop.remove(world);
            iterator.remove();
        }
    }
}
