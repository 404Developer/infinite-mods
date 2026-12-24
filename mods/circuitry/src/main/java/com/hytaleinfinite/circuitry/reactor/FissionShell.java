package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Read loaded sections only. A completed machine watches section revisions instead of scanning its volume each tick. */
final class FissionShell implements FissionGrid.Reader {
    private static final int MASK = ChunkUtil.SIZE_MASK;
    private final World world;
    private final Long2ObjectOpenHashMap<BlockSection> cache = new Long2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<Part> types = new Int2ObjectOpenHashMap<>();
    private final List<Watch> watches = new ArrayList<>();
    private final LongArrayList turnedPanes = new LongArrayList();
    private boolean waitingForSection;

    FissionShell(World world) { this.world = world; }

    boolean waitingForSection() { return waitingForSection; }

    @Override @Nullable
    public Part get(int x, int y, int z) {
        if (y < 0 || y >= ChunkUtil.HEIGHT) return null;
        long key = BlockPos.pack(x & ~MASK, y & ~MASK, z & ~MASK);
        var section = cache.get(key);
        if (section == null) {
            section = Blocks.section(world, x, y, z);
            if (section == null) {
                waitingForSection = true;
                return null;
            }
            cache.put(key, section);
        }
        return read(section.get(x, y, z));
    }

    private Part read(int id) {
        if (id == BlockType.EMPTY_ID) return Part.EMPTY;
        var part = types.get(id);
        if (part == null) {
            var block = Blocks.withoutState(BlockType.getAssetMap().getAsset(id));
            part = block == null ? Part.OTHER : Part.identify(block.getId());
            types.put(id, part);
        }
        return part;
    }

    void track(FissionGrid grid) {
        long origin = grid.origin();
        int minX = BlockPos.x(origin), minY = BlockPos.y(origin), minZ = BlockPos.z(origin);
        for (int x = minX; x <= minX + grid.width() + 1; x = (x | MASK) + 1) {
            for (int y = minY; y <= minY + grid.height() + 1; y = (y | MASK) + 1) {
                for (int z = minZ; z <= minZ + grid.depth() + 1; z = (z | MASK) + 1) {
                    var section = cache.get(BlockPos.pack(x & ~MASK, y & ~MASK, z & ~MASK));
                    watches.add(new Watch(section, x, y, z, Math.min(x | MASK, minX + grid.width() + 1),
                        Math.min(y | MASK, minY + grid.height() + 1), Math.min(z | MASK, minZ + grid.depth() + 1)));
                }
            }
        }
        cache.clear();
    }

    boolean intact() {
        for (Watch watch : watches) {
            if (Blocks.section(world, watch.x, watch.y, watch.z) != watch.section || !watch.same()) return false;
        }
        return true;
    }

    void refitPanes(FissionAssembly assembly) {
        for (int i = 0; i < turnedPanes.size(); i++) assembly.refit(world, turnedPanes.getLong(i));
        turnedPanes.clear();
    }

    /** Only a changed section within the reactor box needs a comparison. Ignore a lamp or a cable outside it. */
    private final class Watch {
        final BlockSection section;
        final int x, y, z, endX, endY, endZ;
        final byte[] layout;
        short revision;

        Watch(BlockSection section, int x, int y, int z, int endX, int endY, int endZ) {
            this.section = section;
            this.x = x;
            this.y = y;
            this.z = z;
            this.endX = endX;
            this.endY = endY;
            this.endZ = endZ;
            layout = new byte[(endX - x + 1) * (endY - y + 1) * (endZ - z + 1)];
            scan(true);
        }

        boolean same() { return revision == section.getLocalChangeCounter() || scan(false); }

        boolean scan(boolean initial) {
            int n = 0;
            for (int by = y; by <= endY; by++) {
                for (int bz = z; bz <= endZ; bz++) {
                    for (int bx = x; bx <= endX; bx++) {
                        var part = read(section.get(bx, by, bz));
                        // Reserve negative entries for the orientation of a window. Turning a pane
                        // changes its outward fitting but never invalidates the simulation or ports.
                        byte type = part == Part.WINDOW
                            ? (byte) ~section.getRotationIndex(ChunkUtil.indexBlock(bx, by, bz)) : (byte) part.ordinal();
                        if (initial) layout[n] = type;
                        else if (layout[n] != type) {
                            if (type >= 0 || layout[n] >= 0) return false;
                            layout[n] = type;
                            turnedPanes.add(BlockPos.pack(bx, by, bz));
                        }
                        n++;
                    }
                }
            }
            revision = section.getLocalChangeCounter();
            return true;
        }
    }
}
