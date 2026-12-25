package com.hytaleinfinite.signals;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/**
 * Ordinary building blocks have no block entity to notify the signal system. Remember only
 * positions which can change a connection, including a missing step and the space above a wire.
 * A change from one material to another with the same behaviour needs no new solve.
 */
final class SignalTerrain {
    enum Cell { UNLOADED, OPEN, INSULATOR, CONDUCTOR }

    private final Long2ObjectOpenHashMap<Cell> watched = new Long2ObjectOpenHashMap<>();
    // A rotation with NO_UPDATE_STATE leaves the component in place. Such an edit
    // has no block entity event, but changes local ports and sometimes the backing.
    private final Long2IntOpenHashMap orientations = new Long2IntOpenHashMap();

    void trackRotation(World world, long pos, boolean enabled) {
        if (enabled) {
            orientations.put(pos, rotation(world, pos));
        } else {
            orientations.remove(pos);
        }
    }

    private static int rotation(World world, long pos) {
        return Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index();
    }

    // A plate may rely on an individual face of a model. Shape and rotation matter here,
    // even if its ability to conduct power through the block did not change.
    private final Long2ObjectOpenHashMap<Backing> backings = new Long2ObjectOpenHashMap<>();

    private static final class Backing {
        final BlockType block;
        final int rotation;
        int neighbours;

        Backing(World world, long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            block = Blocks.type(world, x, y, z);
            rotation = block == null || block.isCubeDrawType() ? -1 : Blocks.rotation(world, x, y, z).index();
        }

        boolean changed(World world, long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            return Blocks.type(world, x, y, z) != block
                || rotation >= 0 && Blocks.rotation(world, x, y, z).index() != rotation;
        }
    }

    void watch(World world, long pos, Direction fromBacking) {
        Backing backing = backings.get(pos);
        if (backing == null) {
            backing = new Backing(world, pos);
            backings.put(pos, backing);
        }
        backing.neighbours |= SurfaceWires.bit(fromBacking);
    }

    boolean clearCorner(World world, long pos, Direction towardWire) {
        watch(world, pos, towardWire);
        return Blocks.isClear(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
    }

    void clear() {
        watched.clear();
        backings.clear();
    }

    /** Parts turned in place since their last reading. */
    void turned(World world, LongOpenHashSet edits) {
        var fittings = orientations.long2IntEntrySet().fastIterator();
        while (fittings.hasNext()) {
            var entry = fittings.next();
            long pos = entry.getLongKey();
            if (!edits.contains(pos) && rotation(world, pos) != entry.getIntValue()) {
                edits.add(pos);
            }
        }
    }

    boolean changed(World world, LongOpenHashSet edits) {
        boolean dirty = false;
        var faces = backings.long2ObjectEntrySet().fastIterator();
        while (faces.hasNext()) {
            var entry = faces.next();
            Backing backing = entry.getValue();
            long pos = entry.getLongKey();
            if (backing.changed(world, pos)) {
                for (Direction normal : Direction.ALL) {
                    if ((backing.neighbours & SurfaceWires.bit(normal)) != 0) {
                        edits.add(BlockPos.offset(pos, normal));
                    }
                }
                dirty = true;
            }
        }

        var it = watched.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (read(world, entry.getLongKey()) != entry.getValue()) {
                return true;
            }
        }
        return dirty;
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

    /** A block that carries power through itself, asked for once. */
    static boolean solid(World world, long pos) {
        return read(world, pos) == Cell.CONDUCTOR;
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
        if (SignalsPlugin.DISPLAY.equals(id) || SignalFixtures.TOGGLE_LAMP.equals(id)) {
            return Cell.INSULATOR;
        }
        if (type.isCubeDrawType()) {
            return type.getOpacity() == Opacity.Solid ? Cell.CONDUCTOR : Cell.INSULATOR;
        }
        if ("Signals_Lamp".equals(id)) {
            return Cell.CONDUCTOR;
        }
        // Stairs and half blocks can carry a rising run but do not conduct through their partial
        // shape. The upper wire already needs a flush face, so only an upside-down half fits here.
        String shape = type.getHitboxType();
        return "Block_Half".equals(shape) || shape != null && shape.startsWith("Stairs") ? Cell.INSULATOR : Cell.OPEN;
    }
}
