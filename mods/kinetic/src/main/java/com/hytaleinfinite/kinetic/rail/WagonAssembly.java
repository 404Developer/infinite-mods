package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.BitSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One world-thread exchange between real building blocks and a parked wagon's manifest. */
final class WagonAssembly {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;

    private WagonAssembly() {}

    @SuppressWarnings("deprecation") // Block writes must wait until the chunk store is outside a system.
    static boolean ready(World world) {
        return world.isInThread() && !world.getChunkStore().getStore().isProcessing();
    }

    /** The anchor stays first. Remaining indices depend only on geometry, even across chunk boundaries. */
    static long[] sources(World world, long pivot) {
        long anchor = offset(pivot, Direction.UP);
        long[] group = Bonds.group(world, anchor);
        if (group.length < 2 || group.length > WagonBody.LIMIT) return group;
        LongArrays.quickSort(group, (a, b) -> {
            if (a == b) return 0;
            if (a == anchor) return -1;
            if (b == anchor) return 1;
            int cmp = Integer.compare(x(a), x(b));
            if (cmp == 0) cmp = Integer.compare(z(a), z(b));
            return cmp == 0 ? Integer.compare(y(a), y(b)) : cmp;
        });
        return group;
    }

    static int apply(World world, long pivot, boolean release) {
        if (!ready(world)) return -4;
        Rail rail = Railways.at(world, pivot);
        if (rail == null || rail.car == null || rail.car.spacer) return 0;
        Wagon car = rail.car;
        car.assembly = "";
        Train train = Train.find(world, pivot, rail);
        if (!car.parked || car.phase != 0 || car.grade != 0 || car.in != car.out.opposite()
                || train == null) return refuse(car, -1, pivot, "Park on level straight track");
        if (CartWorks.occupied(train)) return refuse(car, -4, pivot, "Let everyone step off first");
        if (car.fitting != null) return refuse(car, -4, pivot, "Remove the seat or driving stand first");
        if (release && car.body == null) return -6;
        if (!release && car.body != null) return -5;

        WagonBody body = car.body;
        if (body == null) {
            long[] sources = sources(world, pivot);
            if (sources.length == 0) return refuse(car, -4, pivot, "Waiting for the whole build to load");
            if (sources.length < 2) return refuse(car, -2, offset(pivot, Direction.UP), "Glue at least two blocks");
            if (sources.length > WagonBody.LIMIT) return refuse(car, -3, pivot, "Limit the body to " + WagonBody.LIMIT + " blocks");
            var parts = new ArrayList<WagonBody.Part>(sources.length);
            var bounds = new WagonBody.Bounds();
            for (long pos : sources) {
                int dx = x(pos) - x(pivot), dy = y(pos) - y(pivot), dz = z(pos) - z(pivot);
                if (dy < 1) return refuse(car, -3, pos, "Build above the bogie");
                if (!bounds.include(dx, dy, dz)) {
                    return refuse(car, -3, pos, "Limit each side to " + WagonBody.SPAN + " blocks");
                }
                var type = Blocks.type(world, x(pos), y(pos), z(pos));
                if (type == null) return refuse(car, -4, pos, "Waiting for blocks to load");
                var item = material(type);
                if (item == null) return refuse(car, -3, pos, "Use a plain building block");
                int rotation = Blocks.rotation(world, x(pos), y(pos), z(pos)).index();
                parts.add(new WagonBody.Part(dx, dy, dz, type.getId(), rotation, new ItemStack(item.getId(), 1)));
            }
            body = new WagonBody(car.out, parts, Bonds.capture(world, sources), 0);
            if (!body.complete()) return refuse(car, -3, pivot, "Reconnect the wagon body with glue");
        }
        int n = body.layout.size(), turns = body.turns(car.out);
        long[] positions = new long[n];
        Cell[] cells = new Cell[n];
        for (int i = 0; i < n; i++) {
            var part = body.layout.get(i);
            long pos = part.at(pivot, turns);
            if (!WagonBody.inside(x(pos) - x(pivot), y(pos) - y(pivot), z(pos) - z(pivot))) return -4;
            var type = BlockType.getAssetMap().getAsset(part.id());
            int index = BlockType.getAssetMap().getIndex(part.id());
            var item = material(type);
            if (index < 0 || item == null || !part.id().equals(type.getId()) || !part.item().getItemId().equals(item.getId())) {
                return refuse(car, -3, pos, "Building material unavailable");
            }
            if (!inBounds(world, x(pos), y(pos), z(pos))) {
                return refuse(car, -4, pos, "Outside the building area");
            }
            var section = Blocks.section(world, x(pos), y(pos), z(pos));
            if (section == null) return refuse(car, -4, pos, "Waiting for blocks to load");
            positions[i] = pos;
            cells[i] = new Cell(pos, type, index, part.turned(turns), section);
        }

        BitSet before = body.standingCells();
        if (!release) before.set(0, n);
        var footprint = new LongOpenHashSet(positions);
        if (footprint.size() != n) return refuse(car, -4, pivot, "Overlapping blocks");
        var mate = train.buddy(car);
        if (car.buddy != 0 && mate == null) return refuse(car, -4, pivot, "Waiting for the other bogie");
        if (Railways.intersects(world, pivot, mate == null ? pivot : mate.pos(), footprint)) {
            return refuse(car, -4, pivot, "Move the other wagon clear");
        }
        var networks = KineticNetworks.of(world);
        for (int i = 0; i < n; i++) {
            long pos = positions[i];
            if (networks.isSwept(x(pos), y(pos), z(pos))) return refuse(car, -4, pos, "Moving machinery");
            if (before.get(i)) {
                if (!cells[i].matches(world, true)) return refuse(car, -4, pos, "Block or orientation changed");
                long above = offset(pos, Direction.UP);
                if (!release && RailRiders.isChair(body.layout.get(i).id()) && footprint.contains(above)) {
                    return refuse(car, -4, pos, "Leave headroom above the seat");
                }
                if (BlockMotion.occupied(world, pos)
                        || !release && !footprint.contains(above) && BlockMotion.occupied(world, above)) {
                    return refuse(car, -4, pos, "Move away from the body");
                }
                if (!BlockMotion.movable(world, pos)) return refuse(car, release ? -4 : -3, pos, "Block cannot move");
                if (supports(world, cells[i], footprint)) return refuse(car, -4, pos, "Check attachments beside this block");
            } else if (!BlockMotion.clear(world, pos)) return refuse(car, -4, pos, "Clear the return space");
        }
        if (rail.car != car || Railways.at(world, pivot) != rail) return -4;
        if (!exchange(world, car, body, cells, positions, before, release)) {
            Railways.changed(world, pivot, rail);
            return refuse(car, -4, pivot, "Check the building blocks and glued faces");
        }
        car.body = release ? null : body;
        car.status = "";
        Railways.changed(world, pivot, rail);
        if (release) WagonDisplays.clearBody(world, car);
        return n;
    }

    private static int refuse(Wagon car, int result, long pos, String reason) {
        car.assembly = reason + " · " + BlockPos.toString(pos);
        return result;
    }

    /** Require a one-to-one building item for emergency recovery when the track is broken. */
    @Nullable
    private static Item material(@Nullable BlockType type) {
        if (type == null || type.isUnknown() || type.isState() || type.getBlockEntity() != null
                || type.hasSupport() && !type.shouldIgnoreSupportWhenPlaced()) return null;
        Item item = Item.getAssetMap().getAsset(type.getId());
        if (item == null) item = type.getItem();
        return item != null && !item.isState() && item.hasBlockType() && type.getId().equals(item.getBlockId()) ? item : null;
    }

    private static boolean inBounds(World world, int x, int y, int z) {
        return y >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
            ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    /** Leave surrounding fixtures intact. An unloaded neighbour may be supported by this build. */
    private static boolean supports(World world, Cell cell, LongSet footprint) {
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            int a = x(cell.pos) - d.x(), b = y(cell.pos) - d.y(), c = z(cell.pos) - d.z();
            if (footprint.contains(pack(a, b, c)) || !inBounds(world, a, b, c)) continue;
            var other = Blocks.type(world, a, b, c);
            if (other == null || other.isUnknown() || other.hasSupport()
                    && BlockMotion.dependsOn(other, Blocks.rotation(world, a, b, c).index(), face, cell.type)) return true;
        }
        return false;
    }

    /** Keep the section for this exchange only. A replacement section can never be a rollback target. */
    private record Cell(long pos, BlockType type, int index, int rotation, BlockSection section) {
        boolean present() {
            return section.get(x(pos), y(pos), z(pos)) == index;
        }

        boolean matches(World world, boolean built) {
            return Blocks.section(world, x(pos), y(pos), z(pos)) == section
                && section.getFiller(x(pos), y(pos), z(pos)) == FillerBlockUtil.NO_FILLER
                && section.get(x(pos), y(pos), z(pos)) == (built ? index : BlockType.EMPTY_ID)
                && (!built || section.getRotationIndex(x(pos), y(pos), z(pos)) == rotation);
        }

        boolean write(World world, boolean built) {
            var ref = Blocks.sectionRef(world, x(pos), y(pos), z(pos));
            return ref != null && BlockOperations.setBlock(world.getChunkStore(), ref, x(pos), y(pos), z(pos),
                built ? index : BlockType.EMPTY_ID, built ? type : BlockType.EMPTY, built ? rotation : RotationTuple.NONE_INDEX,
                FillerBlockUtil.NO_FILLER, FLAGS) && matches(world, built);
        }
    }

    private static boolean exchange(World world, Wagon car, WagonBody body, Cell[] cells, long[] positions,
                                    BitSet before, boolean release) {
        int[] edges = body.bonds();
        var touched = new BitSet(cells.length);
        try {
            // Remove exactly this graph while all its vertices can still be identified.
            if (!release && Bonds.release(world, positions, edges) < 0) return false;
            boolean complete = true;
            for (int i = 0; i < cells.length; i++) {
                boolean built = before.get(i);
                if (built == release) continue;
                if (!cells[i].matches(world, built)) {
                    complete = false;
                    break;
                }
                touched.set(i); // A setter is allowed to report failure after it changed a cell.
                if (!cells[i].write(world, release)) {
                    complete = false;
                    break;
                }
            }
            if (complete) {
                for (Cell cell : cells) {
                    if (!cell.matches(world, release)) {
                        complete = false;
                        break;
                    }
                }
            }
            if (complete && (!release || Bonds.restore(world, positions, edges) >= 0)) return true;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("Stopped a wagon body exchange in %s", world.getName());
        }
        rollback(world, car, body, cells, positions, before, touched, release);
        return false;
    }

    private static void rollback(World world, Wagon car, WagonBody body, Cell[] cells, long[] positions,
                                 BitSet before, BitSet touched, boolean release) {
        var standing = (BitSet) before.clone();
        for (int i = touched.length() - 1; i >= 0; i = touched.previousSetBit(i - 1)) {
            Cell cell = cells[i];
            try {
                if (!cell.matches(world, !release) && cell.matches(world, release)) cell.write(world, !release);
            } catch (RuntimeException failure) {
                LOGGER.atWarning().withCause(failure).log("Wagon restoration interrupted at %s", cell.pos);
            }
            // Even a rotated block in the original section still owns its building item.
            standing.set(i, cell.present());
        }
        if (!standing.equals(before)) {
            car.body = body.withStanding(standing);
            car.status = "Restoration interrupted · Use Assembly Glue while crouching to retry";
            LOGGER.atWarning().log("Retained unplaced wagon blocks during restoration in %s", world.getName());
        } else if (!release && Bonds.restore(world, positions, body.bonds()) < 0) {
            LOGGER.atWarning().log("Restored wagon blocks without glue in %s", world.getName());
        }
    }
}
