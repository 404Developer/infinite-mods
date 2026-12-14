package com.hytaleinfinite.signals;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

/**
 * Ordinary building blocks have no block entity to notify the signal system. Remember only
 * positions which can change a connection, including a missing step and the space above a wire.
 * A change from one material to another with the same behaviour needs no new solve.
 */
final class SignalTerrain {
    enum Cell { UNLOADED, OPEN, INSULATOR, CONDUCTOR }

    private final Long2ObjectOpenHashMap<Cell> watched = new Long2ObjectOpenHashMap<>();

    void clear() {
        watched.clear();
    }

    boolean changed(World world) {
        var it = watched.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (read(world, entry.getLongKey()) != entry.getValue()) {
                return true;
            }
        }
        return false;
    }

    boolean conducts(World world, long pos) {
        return cell(world, pos) == Cell.CONDUCTOR;
    }

    /** What is under the high wire, provided that the low wire has room to climb. */
    Cell step(World world, long support, long overhead) {
        Cell tread = cell(world, support);
        if (tread == Cell.CONDUCTOR || tread == Cell.INSULATOR) {
            Cell roof = cell(world, overhead);
            if (roof == Cell.OPEN || roof == Cell.INSULATOR) {
                return tread;
            }
        }
        return Cell.OPEN;
    }

    private Cell cell(World world, long pos) {
        Cell cell = watched.get(pos);
        if (cell == null) {
            cell = read(world, pos);
            watched.put(pos, cell);
        }
        return cell;
    }

    private static Cell read(World world, long pos) {
        BlockType type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (type == null) {
            return Cell.UNLOADED;
        }
        if (type.getMaterial() != BlockMaterial.Solid) {
            return Cell.OPEN;
        }
        // A wire or switch on one side of a display cannot feed the far side.
        String id = Blocks.withoutState(type).getId();
        if (SignalsPlugin.DISPLAY.equals(id)) {
            return Cell.INSULATOR;
        }
        if (type.isCubeDrawType()) {
            return type.getOpacity() == Opacity.Solid ? Cell.CONDUCTOR : Cell.INSULATOR;
        }
        if ("Signals_Lamp".equals(id)) {
            return Cell.CONDUCTOR;
        }
        // Stair models can carry a rising run but do not conduct through their partial shape.
        return "Stairs".equals(type.getHitboxType()) ? Cell.INSULATOR : Cell.OPEN;
    }
}
