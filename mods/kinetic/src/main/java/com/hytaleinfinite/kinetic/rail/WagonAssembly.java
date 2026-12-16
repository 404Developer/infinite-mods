package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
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
    static int apply(World world, long pivot, boolean release) {
        if (!world.isInThread() || world.getChunkStore().getStore().isProcessing()) return -4;
        Rail rail = Railways.at(world, pivot);
        if (rail == null || rail.car == null) return 0;
        Wagon car = rail.car;
        car.assembly = "";
        Train train = Train.find(world, pivot, rail);
        if (!car.parked || car.phase != 0 || car.in != car.out.opposite()
                || train == null) return refuse(car, -1, pivot, "Park on straight track");
        if (CartWorks.occupied(train)) return refuse(car, -4, pivot, "Let everyone step off first");
        if (car.fitting != null) return refuse(car, -4, pivot, "Remove the seat or driving stand first");
        if (release && car.body == null) return -6;
        if (!release && car.body != null) return -5;

        WagonBody body = car.body;
        if (body == null) {
            long[] sources = Bonds.group(world, offset(pivot, Direction.UP));
            if (sources.length < 2) return refuse(car, -2, offset(pivot, Direction.UP), "Glue at least two blocks");
            if (sources.length > WagonBody.LIMIT) return refuse(car, -3, pivot, "Limit the body to 32 blocks");
            var parts = new ArrayList<WagonBody.Part>(sources.length);
            for (long pos : sources) {
                int dx = x(pos) - x(pivot), dy = y(pos) - y(pivot), dz = z(pos) - z(pivot);
                if (!WagonBody.inside(dx, dy, dz)) return refuse(car, -3, pos, "Outside the 5 × 5 × 4 build area");
                var type = Blocks.type(world, x(pos), y(pos), z(pos));
                if (type == null) return refuse(car, -4, pos, "Waiting for blocks to load");
                var item = material(type);
                if (item == null) return refuse(car, -3, pos, "Use a plain building block");
                if (!BlockMotion.movable(world, pos)) return refuse(car, -3, pos, "This block cannot travel");
                int rotation = Blocks.rotation(world, x(pos), y(pos), z(pos)).index();
                parts.add(new WagonBody.Part(dx, dy, dz, type.getId(), rotation, new ItemStack(item.getId(), 1)));
            }
            body = new WagonBody(car.out, parts, Bonds.capture(world, sources), 0);
            if (!body.complete()) return refuse(car, -3, pivot, "Reconnect the wagon body with glue");
            for (var part : parts) {
                if (!RailRiders.isSeat(part.id())) continue;
                for (var other : parts) {
                    if (other.dx() == part.dx() && other.dz() == part.dz() && other.dy() == part.dy() + 1) {
                        return refuse(car, -4, part.at(pivot, 0), "Leave headroom above the seat");
                    }
                }
            }
        }
        int n = body.layout.size(), turns = body.turns(car.out);
        long[] positions = new long[n];
        Cell[] cells = new Cell[n];
        for (int i = 0; i < n; i++) {
            var part = body.layout.get(i);
            long pos = part.at(pivot, turns);
            if (!WagonBody.inside(x(pos) - x(pivot), y(pos) - y(pivot), z(pos) - z(pivot))) return -4;
            var type = BlockType.getAssetMap().getAsset(part.id());
            var item = material(type);
            if (item == null || !part.id().equals(type.getId()) || !part.item().getItemId().equals(item.getId())) {
                return refuse(car, -3, pos, "Building material unavailable");
            }
            positions[i] = pos;
            cells[i] = new Cell(pos, type, part.turned(turns));
        }

        int before = release ? body.standing : -1 >>> (32 - n);
        var footprint = new LongOpenHashSet(positions);
        if (Railways.intersects(world, pivot, pivot, footprint)) return refuse(car, -4, pivot, "Move the other wagon clear");
        for (int i = 0; i < n; i++) {
            long pos = positions[i];
            if (KineticNetworks.of(world).isSwept(x(pos), y(pos), z(pos))) return refuse(car, -4, pos, "Moving machinery");
            if ((before & (1 << i)) != 0) {
                if (!cells[i].matches(world, true)) return refuse(car, -4, pos, "Block or orientation changed");
                long above = offset(pos, Direction.UP);
                if (BlockMotion.occupied(world, pos)
                        || !release && !footprint.contains(above) && BlockMotion.occupied(world, above)) {
                    return refuse(car, -4, pos, "Move away from the body");
                }
                if (!BlockMotion.movable(world, pos)) return refuse(car, -4, pos, "Block cannot move");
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

    /** Leave surrounding fixtures intact. An unloaded neighbour may be supported by this build. */
    private static boolean supports(World world, Cell cell, LongSet footprint) {
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            int a = x(cell.pos) - d.x(), b = y(cell.pos) - d.y(), c = z(cell.pos) - d.z();
            if (footprint.contains(pack(a, b, c))) continue;
            var other = Blocks.type(world, a, b, c);
            if (other == null || other.isUnknown() || other.hasSupport()
                    && BlockMotion.dependsOn(other, Blocks.rotation(world, a, b, c).index(), face, cell.type)) return true;
        }
        return false;
    }

    private record Cell(long pos, BlockType type, int rotation) {
        boolean matches(World world, boolean built) {
            var section = Blocks.section(world, x(pos), y(pos), z(pos));
            return section != null && section.getFiller(x(pos), y(pos), z(pos)) == FillerBlockUtil.NO_FILLER
                && Blocks.type(world, x(pos), y(pos), z(pos)) == (built ? type : BlockType.EMPTY)
                && (!built || section.getRotationIndex(x(pos), y(pos), z(pos)) == rotation);
        }

        boolean write(World world, boolean built) {
            var ref = Blocks.sectionRef(world, x(pos), y(pos), z(pos));
            int index = built ? BlockType.getAssetMap().getIndex(type.getId()) : BlockType.EMPTY_ID;
            return ref != null && index >= 0 && BlockOperations.setBlock(world.getChunkStore(), ref, x(pos), y(pos), z(pos),
                index, built ? type : BlockType.EMPTY, built ? rotation : RotationTuple.NONE_INDEX,
                FillerBlockUtil.NO_FILLER, FLAGS) && matches(world, built);
        }
    }

    private static boolean exchange(World world, Wagon car, WagonBody body, Cell[] cells, long[] positions,
                                    int before, boolean release) {
        int[] edges = body.bonds();
        int touched = 0;
        try {
            // Remove exactly this graph while all its vertices can still be identified.
            if (!release && Bonds.release(world, positions[0]) != edges.length / 2) {
                Bonds.restore(world, positions, edges);
                return false;
            }
            boolean complete = true;
            for (int i = 0; i < cells.length; i++) {
                boolean built = (before & (1 << i)) != 0;
                if (built == release) continue;
                if (!cells[i].matches(world, built)) {
                    complete = false;
                    break;
                }
                touched |= 1 << i; // A setter is allowed to report failure after it changed a cell.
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
                                 int before, int touched, boolean release) {
        int standing = before;
        for (int i = cells.length - 1; i >= 0; i--) {
            if ((touched & (1 << i)) == 0) continue;
            Cell cell = cells[i];
            try {
                if (!cell.matches(world, !release) && cell.matches(world, release)) cell.write(world, !release);
            } catch (RuntimeException failure) {
                LOGGER.atWarning().withCause(failure).log("Wagon restoration interrupted at %s", cell.pos);
            }
            // A different orientation still owns its building item. Never pay for that cell again.
            if (Blocks.type(world, x(cell.pos), y(cell.pos), z(cell.pos)) == cell.type) standing |= 1 << i;
            else standing &= ~(1 << i);
        }
        if (standing != before) {
            car.body = new WagonBody(body.forward(), body.layout, body.bonds(), standing);
            car.status = "Restoration interrupted · Use Assembly Glue while crouching to retry";
            LOGGER.atWarning().log("Retained unplaced wagon blocks during restoration in %s", world.getName());
        } else if (!release && Bonds.restore(world, positions, body.bonds()) < 0) {
            LOGGER.atWarning().log("Restored wagon blocks without glue in %s", world.getName());
        }
    }
}
