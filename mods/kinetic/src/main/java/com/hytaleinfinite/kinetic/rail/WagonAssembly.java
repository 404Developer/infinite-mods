package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.energy.CarriedPower;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.MovementRules;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.belt.FunnelTransit;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.machine.ShaftTool;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Arrays;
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

    /** A fixture can ride its backing without creating any new glue on set-down. */
    static long[] fittings(World world, long[] glued) {
        var found = new LongOpenHashSet(glued);
        var result = new LongArrayList(glued);
        for (int i = 0; i < result.size(); i++) {
            long backing = result.getLong(i);
            for (var side : Direction.ALL) {
                long p = offset(backing, side);
                if (found.contains(p) || !BlockMotion.attachedTo(world, p, backing)) continue;
                // Never take a fixture away from a different glued structure.
                if (Bonds.group(world, p).length != 1) return null;
                found.add(p);
                result.add(p);
                if (result.size() > WagonBody.LIMIT) return result.toLongArray();
            }
        }
        return result.toLongArray();
    }

    private static long[] bonded(long[] positions, WagonBody body) {
        int n = body.glued();
        return n == positions.length ? positions : Arrays.copyOf(positions, n);
    }

    static int apply(World world, long pivot, boolean release) {
        return apply(world, pivot, release, null);
    }

    static int apply(World world, long pivot, boolean release, @Nullable WagonRecovery recovery) {
        var batch = new Batch(world, release);
        int count = batch.plan(pivot, recovery);
        return count <= 0 || batch.commit() ? count : -4;
    }

    private record Change(long pivot, Rail rail, Wagon car, WagonBody body, Cell[] cells, long[] positions,
                          BitSet before, ArrayList<BlockMotion.Surface> cover, @Nullable WagonRecovery recovery,
                          BitSet omitted) {}

    /** Prepare on the world thread and commit in the same tick. No cargo or block moves during planning. */
    static final class Batch {
        private final World world;
        private final boolean release;
        private final long tick;
        private final LongOpenHashSet occupied = new LongOpenHashSet();
        private final ArrayList<Change> changes = new ArrayList<>();
        private boolean failed, used;

        Batch(World world, boolean release) {
            this.world = world;
            this.release = release;
            tick = world.getTick();
        }

        int plan(long pivot, @Nullable WagonRecovery recovery) {
            return plan(pivot, recovery, null);
        }

        int plan(long pivot, @Nullable WagonRecovery recovery, @Nullable Train.Car mate) {
            if (used || recovery != null && !changes.isEmpty()
                    || !changes.isEmpty() && changes.getFirst().recovery != null) {
                failed = true;
                return -4;
            }
            int result = prepare(world, pivot, release, recovery, this, mate);
            if (result <= 0) failed = true;
            return result;
        }

        boolean commit() {
            if (used || failed || changes.isEmpty() || !ready(world) || world.getTick() != tick) return false;
            used = true;
            for (var change : changes) {
                if (change.rail.car != change.car || Railways.at(world, change.pivot) != change.rail
                    || change.car.body != (release ? change.body : null)) return false;
            }
            boolean success = StorageTransfer.during(world, occupied::contains, this::write);
            for (var change : changes) {
                if (success) {
                    change.car.body = release ? null : change.body;
                    change.car.status = "";
                }
                Railways.changed(world, change.pivot, change.rail);
            }
            if (success) for (var change : changes) {
                if (release) WagonDisplays.clearBody(world, change.car);
                for (var surface : change.cover) surface.drops(world);
            }
            return success;
        }

        private boolean write() {
            var cleared = new ArrayList<BlockMotion.Surface>();
            var undo = new ArrayList<Runnable>();
            var finish = new ArrayList<Runnable>();
            boolean complete = false;
            try {
                for (var change : changes) {
                    for (var surface : change.cover) {
                        cleared.add(surface);
                        if (!surface.clear(world)) {
                            refuse(change.car, -4, change.pivot, "Check the return space");
                            return false;
                        }
                    }
                    if (!exchange(world, change.car, change.body, change.cells, change.positions, change.before,
                            release, change.cover, change.recovery, change.omitted, undo, finish)) {
                        refuse(change.car, -4, change.pivot, "Check the building blocks and glued faces");
                        return false;
                    }
                }
                // A hold or port must remain recoverable until the last carriage has succeeded.
                for (var commit : finish) commit.run();
                complete = true;
                return true;
            } finally {
                if (!complete) {
                    for (var restore : undo.reversed()) restore.run();
                    for (var surface : cleared.reversed()) surface.restore(world);
                }
            }
        }
    }

    private static int prepare(World world, long pivot, boolean release, @Nullable WagonRecovery recovery,
                               Batch batch, @Nullable Train.Car proposedMate) {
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
        if (release ? !RailWorkshopCargo.matches(car.body, car.workshop) : car.workshop != null) {
            return refuse(car, -4, pivot, "Check the stored equipment on this wagon");
        }

        WagonBody body = car.body;
        if (body == null) {
            long[] glued = sources(world, pivot);
            if (glued.length == 0) return refuse(car, -4, pivot, "Waiting for the whole build to load");
            if (glued.length == 1 && !CartWorks.cart(car))
                return refuse(car, -2, offset(pivot, Direction.UP), "Glue at least two blocks");
            long[] sources = glued.length > WagonBody.LIMIT ? glued : fittings(world, glued);
            if (sources == null) return refuse(car, -4, pivot, "A fitting belongs to another build");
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
                if (MovementRules.current().fixed(type)) return refuse(car, -3, pos, "Server settings keep this block in place");
                // A full tank or a working head keeps its base item. The cargo owns its live state.
                var base = Blocks.withoutState(type);
                if (base != null && !WagonFurniture.tier(type) && RailWorkshopCargo.attachment(base.getId())) type = base;
                var item = material(type);
                if (item == null) return refuse(car, -3, pos, "Use a building block or mobile attachment");
                int rotation = Blocks.rotation(world, x(pos), y(pos), z(pos)).index();
                parts.add(new WagonBody.Part(dx, dy, dz, type.getId(), rotation, new ItemStack(item.getId(), quantity(type))));
            }
            body = new WagonBody(car.out, parts, Bonds.capture(world, glued), 0);
            if (body.glued() != glued.length || !body.complete()) return refuse(car, -3, pivot, "Reconnect the wagon body with glue");
        }
        int n = body.layout.size(), turns = body.turns(car.bodyFacing());
        if (recovery != null && (!release || body != recovery.body() || pivot != recovery.pivot()
            || car != recovery.owner() || turns != recovery.turns() || body.standing != 0)) return -4;
        var omitted = recovery == null ? new BitSet() : recovery.blocked();
        long[] positions = new long[n];
        Cell[] cells = new Cell[n];
        for (int i = 0; i < n; i++) {
            var part = body.layout.get(i);
            long pos = part.at(pivot, turns);
            if (release && CoachFittings.projects(part.id()) && CoachFittings.active(car, part))
                return refuse(car, -4, pos, "Close the door or gate before setting down");
            if (!WagonBody.inside(x(pos) - x(pivot), y(pos) - y(pivot), z(pos) - z(pivot))) return -4;
            var type = BlockType.getAssetMap().getAsset(part.id());
            int index = BlockType.getAssetMap().getIndex(part.id());
            var item = material(type);
            if (index < 0 || item == null || !part.id().equals(type.getId()) || !part.item().getItemId().equals(item.getId())
                    || part.item().getQuantity() != quantity(type)) {
                return refuse(car, -3, pos, "Building material unavailable");
            }
            if (!inBounds(world, x(pos), y(pos), z(pos))) {
                return refuse(car, -4, pos, "Outside the building area");
            }
            var section = Blocks.section(world, x(pos), y(pos), z(pos));
            if (section == null) return refuse(car, -4, pos, "Waiting for blocks to load");
            positions[i] = pos;
            int rotation = part.turned(turns);
            cells[i] = new Cell(pos, type, index, rotation, section, WagonFurniture.shape(part.id(), rotation));
        }

        BitSet before = body.standingCells();
        if (!release) before.set(0, n);
        var footprint = new LongOpenHashSet(positions);
        var cover = new ArrayList<BlockMotion.Surface>();
        if (footprint.size() != n) return refuse(car, -4, pivot, "Overlapping blocks");
        // Reserve every projecting cell before checking neighbouring supports, including rotated furniture.
        for (Cell cell : cells) for (long extra : cell.shape) {
            if (extra == 0) continue;
            long slot = cell.at(extra);
            if (!WagonBody.inside(x(slot) - x(pivot), y(slot) - y(pivot), z(slot) - z(pivot))
                    || !inBounds(world, x(slot), y(slot), z(slot)) || !footprint.add(slot)
                    || footprint.size() > WagonBody.LIMIT || KineticNetworks.of(world).isSwept(x(slot), y(slot), z(slot)))
                return refuse(car, -4, slot, "Leave space for the whole fitting");
        }
        for (int i = 0; i < n; i++) {
            Cell cell = cells[i];
            if (omitted.get(i)) {
                for (long extra : cell.shape) footprint.remove(cell.at(extra));
                continue;
            }
            for (long extra : cell.shape) {
                if (extra == 0) continue;
                long slot = cell.at(extra);
                if (!before.get(i) && !landing(world, slot, cover))
                    return refuse(car, -4, slot, cell.door() ? "Clear the full height of the door" : "Clear the return space");
                if (before.get(i) && (BlockMotion.occupied(world, slot) || !Bonds.selectable(world, cell.pos)
                        || Fluids.fluid(world, x(cell.pos), y(cell.pos), z(cell.pos)) != null
                        || Fluids.fluid(world, x(slot), y(slot), z(slot)) != null
                        || supports(world, slot, cell.type, footprint)))
                    return refuse(car, -4, slot, "Check the full fitting and its surroundings");
            }
        }
        var mate = proposedMate == null ? train.buddy(car) : proposedMate;
        if (car.buddy != 0 && mate == null) return refuse(car, -4, pivot, "Waiting for the other bogie");
        if (Railways.intersects(world, pivot, mate == null ? pivot : mate.pos(), footprint)) {
            return refuse(car, -4, pivot, "Move the other wagon clear");
        }
        var networks = KineticNetworks.of(world);
        for (int i = 0; i < n; i++) {
            if (omitted.get(i)) continue;
            long pos = positions[i];
            if (networks.isSwept(x(pos), y(pos), z(pos))) return refuse(car, -4, pos, "Moving machinery");
            if (WagonFurniture.accepts(cells[i].type) && cells[i].type.hasSupport()) {
                var rotation = RotationTuple.get(cells[i].rotation);
                for (long extra : cells[i].shape) {
                    if (y(extra) != 0) continue;
                    long foot = cells[i].at(extra);
                    if (!footprint.contains(offset(foot, Direction.DOWN))
                            || before.get(i) && !BlockMotion.canStand(world, foot, cells[i].type, rotation))
                        return refuse(car, -3, foot, "Glue a full floor under the furniture");
                }
            }
            if (BlockMotion.fixture(cells[i].type)) {
                boolean existing = before.get(i);
                if (!BlockMotion.backed(cells[i].type, RotationTuple.get(cells[i].rotation), pos,
                        backing -> footprint.contains(backing) && (!existing || BlockMotion.attachedTo(world, pos, backing))))
                    return refuse(car, -3, pos, "Glue the backing to the fitting");
            }
            if (BlockMotion.storageTemplate(cells[i].type) != null && !footprint.contains(offset(pos, Direction.DOWN)))
                return refuse(car, -3, pos, "Glue a full floor under the chest");
            if (before.get(i)) {
                if (!cells[i].matches(world, true)) return refuse(car, -4, pos, "Block or orientation changed");
                long above = offset(pos, Direction.UP);
                if (!release && RailRiders.isChair(body.layout.get(i).id()) && footprint.contains(above)
                        && Blocks.origin(world, x(above), y(above), z(above)) != pos) {
                    return refuse(car, -4, pos, "Leave headroom above the seat");
                }
                if (BlockMotion.occupied(world, pos)
                        || !release && !footprint.contains(above) && BlockMotion.occupied(world, above)) {
                    return refuse(car, -4, pos, "Move away from the body");
                }
                if (BlockMotion.storageTemplate(cells[i].type) != null
                        && !BlockMotion.canStand(world, pos, cells[i].type, RotationTuple.get(cells[i].rotation)))
                    return refuse(car, -3, pos, "Glue a full floor under the chest");
                String issue = movementIssue(world, pos, body.layout.get(i).id());
                if (issue != null) return refuse(car, release ? -4 : -3, pos, issue);
                if (supports(world, cells[i].pos, cells[i].type, footprint)) return refuse(car, -4, pos, "Check attachments beside this block");
            } else if (!landing(world, pos, cover)) return refuse(car, -4, pos, "Clear the return space");
        }
        if (rail.car != car || Railways.at(world, pivot) != rail) return -4;
        for (long block : footprint) {
            if (batch.occupied.contains(block)) return refuse(car, -4, block, "Two carriages overlap here");
        }
        batch.occupied.addAll(footprint);
        batch.changes.add(new Change(pivot, rail, car, body, cells, positions, before, cover, recovery, omitted));
        return n;
    }

    /** Take flowers, grass and shallow snow only after every cell passes its preview. */
    private static boolean landing(World world, long pos, ArrayList<BlockMotion.Surface> cover) {
        if (BlockMotion.clear(world, pos)) return true;
        if (Fluids.fluid(world, x(pos), y(pos), z(pos)) != null || Bonds.group(world, pos).length != 1) return false;
        var surface = BlockMotion.surface(world, pos);
        if (surface == null || !surface.covered()) return false;
        cover.add(surface);
        return true;
    }

    private static int refuse(Wagon car, int result, long pos, String reason) {
        car.assembly = reason + " · " + BlockPos.toString(pos);
        return result;
    }

    /** Two joined half blocks have one model and still recover as two paid items. */
    static int quantity(@Nullable BlockType type) {
        return com.hytaleinfinite.kinetic.building.Masonry.pair(type) ? 2 : 1;
    }

    /** Resolve the base item without losing the block's exact build state. */
    @Nullable
    static Item material(@Nullable BlockType type) {
        if (type == null || type.isUnknown()) return null;
        // Keep the actual lamp or brazier state for the model and landing. Recover only its base item.
        boolean fixture = BlockMotion.fixture(type) && type.getBlockEntity() == null;
        boolean transmission = EnclosedDrives.transmission(type);
        if (fixture || transmission || WagonFurniture.tier(type) || type.isState() && BlockMotion.buildingShape(type))
            type = Blocks.withoutState(type);
        if (type.isState() || !WagonFurniture.accepts(type)
                && (type.getBlockEntity() != null && !transmission && !RailWorkshopCargo.attachment(type.getId())
                || !fixture && type.hasSupport() && !type.shouldIgnoreSupportWhenPlaced()
                    && BlockMotion.storageTemplate(type) == null)) return null;
        Item item = Item.getAssetMap().getAsset(type.getId());
        if (item == null) item = type.getItem();
        return item != null && !item.isState() && item.hasBlockType() && type.getId().equals(item.getBlockId()) ? item : null;
    }

    /** Check closed storage, work heads and ordinary blocks against their own movement rules. */
    @Nullable
    private static String movementIssue(World world, long pos, String id) {
        if (CoachFittings.projects(id) && Blocks.state(world, x(pos), y(pos), z(pos)).startsWith("OpenDoor"))
            return "Close the door or gate first";
        if (WagonFurniture.accepts(BlockType.getAssetMap().getAsset(id)))
            return WagonFurniture.issue(world, pos, id);
        if (CoachFittings.handles(id))
            return BlockMotion.carryable(world, pos) && CoachFittings.capture(world, pos, id) >= 0
                ? null : "Check the fitting and switch state";
        if (Gadgets.DOOR.equals(id))
            return WorkshopDoor.travelMode(world, pos) >= 0 ? null : "Close the workshop door first";
        if (MountedControl.handles(id))
            return BlockMotion.carryable(world, pos) && MountedControl.capture(world, pos) != null
                ? null : "Check the control and its mounting";
        if (FunnelTransit.funnel(id))
            return BlockMotion.carryable(world, pos) && FunnelTransit.matches(id, FunnelTransit.at(world, pos))
                ? null : "Check the funnel and its mounting";
        if (CarriedPower.handles(id)) {
            if (GantryDisplays.mounted(world, pos)) return "Detach the equipment from its carriage first";
            return BlockMotion.carryable(world, pos) && CarriedPower.capture(world, pos, id) != null
                ? null : "Check the electrical equipment and its mounting";
        }
        if (CarriedProduction.handles(id)) {
            if (GantryDisplays.mounted(world, pos)) return "Detach the equipment from its carriage first";
            return BlockMotion.carryable(world, pos) && CarriedProduction.capture(world, pos, id) != null
                ? null : "Check the machine and its mounting";
        }
        if (KineticTank.BLOCK.equals(id))
            return BlockMotion.carryable(world, pos) && KineticTank.at(world, x(pos), y(pos), z(pos)) != null
                ? null : "Check the fluid tank section";
        if (RailWorkshopCargo.ordinary(id))
            return BlockMotion.storage(world, pos) != null ? null : "Kinetic_Depot".equals(id)
                ? "Wait for the machine to finish using the depot" : "Close the chest and collect any pending loot";
        if (MountedMachines.standard(id)) {
            if (GantryDisplays.mounted(world, pos)) return "Detach the equipment from its carriage first";
            if (MountedMachines.SAW.equals(id) && !MountedMachines.emptySaw(world, pos)) return "Empty the saw table first";
            return BlockMotion.carryable(world, pos) && ShaftTool.capture(world, pos, id) != null
                ? null : "Check the shaft machine and its mounting";
        }
        if ("Rail".equals(id) && NativeRail.carry(world, pos) == null) return "Clear the straight Rail first";
        if (BlockMotion.fixture(BlockType.getAssetMap().getAsset(id)))
            return BlockMotion.carryable(world, pos) ? null : "Check the fitting and its backing";
        if (!MobileWorkshop.attachment(id) && !RailWorkshopCargo.BURNER.equals(id))
            return BlockMotion.movable(world, pos) ? null : "Block cannot move";
        if (GantryDisplays.mounted(world, pos)) return "Detach the equipment from its carriage first";
        if (!Bonds.selectable(world, pos)) return "Check for damaged or moving equipment";
        int x = x(pos), y = y(pos), z = z(pos);
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) return "Waiting for equipment to load";
        var fluids = ref.getStore().getComponent(ref, FluidSection.getComponentType());
        if (fluids != null && fluids.getFluidId(x, y, z) != Fluid.EMPTY_ID) return "Clear fluid around the equipment";
        if (RailWorkshopCargo.BURNER.equals(id))
            return Burners.at(world, x, y, z) == null ? "Waiting for the burner to load" : null;
        if (MobileWorkshop.tool(id)) {
            if (MobileTool.at(world, pos) == null) return "Waiting for the work head to load";
            return BlockMotion.movable(world, pos) ? null : "Work head cannot move";
        }
        if (Assemblies.base(world, pos) != pos || Assemblies.parts(world, pos).length != 0) {
            return "Detach storage from the other machine first";
        }
        var hold = MobileHold.at(world, x, y, z);
        if (hold == null || hold.tank() != MobileWorkshop.TANK.equals(id)) return "Waiting for storage to load";
        if (hold.tank() ? hold.fluidPort(null) == null : hold.port(null) == null) return "Storage is already in transit";
        return null;
    }

    private static boolean inBounds(World world, int x, int y, int z) {
        return y >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
            ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    /** Leave surrounding fixtures intact. An unloaded neighbour may be supported by this build. */
    private static boolean supports(World world, long pos, BlockType type, LongSet footprint) {
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            int a = x(pos) - d.x(), b = y(pos) - d.y(), c = z(pos) - d.z();
            if (footprint.contains(pack(a, b, c)) || !inBounds(world, a, b, c)) continue;
            var other = Blocks.type(world, a, b, c);
            if (other == null || other.isUnknown() || other.hasSupport()
                    && BlockMotion.dependsOn(other, Blocks.rotation(world, a, b, c).index(), face, type)) return true;
        }
        return false;
    }

    /** Keep the section for this exchange only. A replacement section can never be a rollback target. */
    private record Cell(long pos, BlockType type, int index, int rotation, BlockSection section, long[] shape) {
        long at(long extra) { return offset(pos, x(extra), y(extra), z(extra)); }

        boolean door() { return Gadgets.DOOR.equals(type.getId()) || CoachFittings.door(type.getId()); }

        boolean present() {
            int actual = section.get(x(pos), y(pos), z(pos));
            return actual == index || RailWorkshopCargo.attachment(type.getId())
                && Blocks.withoutState(BlockType.getAssetMap().getAsset(actual)) == type;
        }

        boolean matches(World world, boolean built) {
            for (long extra : shape) {
                if (extra == 0) continue;
                long slot = at(extra);
                var other = Blocks.type(world, x(slot), y(slot), z(slot));
                if (built ? other != type && Blocks.withoutState(other) != type || Blocks.origin(world, x(slot), y(slot), z(slot)) != pos
                          : other != BlockType.EMPTY) return false;
            }
            return Blocks.section(world, x(pos), y(pos), z(pos)) == section
                && section.getFiller(x(pos), y(pos), z(pos)) == FillerBlockUtil.NO_FILLER
                && (built ? present() && section.getRotationIndex(x(pos), y(pos), z(pos)) == rotation
                          : section.get(x(pos), y(pos), z(pos)) == BlockType.EMPTY_ID);
        }

        boolean write(World world, boolean built) {
            var ref = Blocks.sectionRef(world, x(pos), y(pos), z(pos));
            return ref != null && BlockOperations.setBlock(world.getChunkStore(), ref, x(pos), y(pos), z(pos),
                built ? index : BlockType.EMPTY_ID, built ? type : BlockType.EMPTY, built ? rotation : RotationTuple.NONE_INDEX,
                FillerBlockUtil.NO_FILLER, shape.length > 1 ? FLAGS & ~(SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER)
                    : FLAGS) && matches(world, built);
        }
    }

    private static boolean exchange(World world, Wagon car, WagonBody body, Cell[] cells, long[] positions,
                                    BitSet before, boolean release, ArrayList<BlockMotion.Surface> cover,
                                    @Nullable WagonRecovery recovery, BitSet omitted,
                                    ArrayList<Runnable> undo, ArrayList<Runnable> finish) {
        int[] edges = body.bonds();
        var touched = new BitSet(cells.length);
        var cargo = new RailWorkshopCargo.Transfer(car.workshop, body, positions, omitted);
        try {
            // Remove exactly this graph while all its vertices can still be identified.
            if (!release && edges.length > 0 && Bonds.release(world, bonded(positions, body), edges) < 0) return false;
            boolean complete = true;
            for (int i = 0; i < cells.length; i++) {
                boolean built = before.get(i);
                if (built == release || omitted.get(i)) continue;
                if (!cells[i].matches(world, built)
                        || !release && !cargo.take(world, positions[i], body.layout.get(i))) {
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
                for (int i = 0; i < cells.length; i++) {
                    if (!omitted.get(i) && !cells[i].matches(world, release)) {
                        complete = false;
                        break;
                    }
                }
            }
            // Keep every hold empty until all geometry is present and verified. A later block
            // write must never be able to break an already filled tank and also recall its cargo.
            if (complete && release && car.workshop != null) {
                for (int i = touched.nextSetBit(0); i >= 0; i = touched.nextSetBit(i + 1)) {
                    if (BlockMotion.storageTemplate(cells[i].type) != null
                            && !BlockMotion.canStand(world, positions[i], cells[i].type, RotationTuple.get(cells[i].rotation))
                            || !cargo.put(world, positions[i], body.layout.get(i))) {
                        complete = false;
                        break;
                    }
                }
            }
            if (complete) for (var surface : cover) surface.replaced(world);
            if (complete && (!release || edges.length == 0 || (recovery == null ? Bonds.restore(world, bonded(positions, body), edges)
                    : recovery.glue(world, positions, edges)) >= 0)) {
                undo.add(() -> {
                    if (release && edges.length > 0) Bonds.release(world, bonded(positions, body), edges);
                    rollback(world, car, body, cells, positions, before, touched, release, cargo);
                });
                finish.add(() -> {
                    if (recovery != null) cargo.recovered();
                    cargo.commit(car, body);
                });
                return true;
            }
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("Stopped a wagon body exchange in %s", world.getName());
        }
        rollback(world, car, body, cells, positions, before, touched, release, cargo);
        return false;
    }

    private static void rollback(World world, Wagon car, WagonBody body, Cell[] cells, long[] positions,
                                 BitSet before, BitSet touched, boolean release, RailWorkshopCargo.Transfer cargo) {
        var standing = (BitSet) before.clone();
        for (int i = touched.length() - 1; i >= 0; i = touched.previousSetBit(i - 1)) {
            Cell cell = cells[i];
            var part = body.layout.get(i);
            try {
                if (cell.matches(world, release) && (!release || cargo.take(world, cell.pos, part))) {
                    cell.write(world, !release);
                }
            } catch (RuntimeException failure) {
                LOGGER.atWarning().withCause(failure).log("Wagon restoration interrupted at %s", cell.pos);
            }
            // Even a rotated block in the original section still owns its building item.
            boolean placed = cell.present();
            if (placed) {
                try {
                    placed = cargo.put(world, cell.pos, part);
                } catch (RuntimeException failure) {
                    placed = false;
                    LOGGER.atWarning().withCause(failure).log("Equipment restoration interrupted at %s", cell.pos);
                }
            }
            standing.set(i, placed);
        }
        if (!standing.equals(before)) {
            car.body = body.withStanding(standing);
            cargo.commit(car, body);
            car.status = "Restoration interrupted · Use Assembly Glue while crouching to retry";
            LOGGER.atWarning().log("Retained unplaced wagon blocks during restoration in %s", world.getName());
        } else if (!release && body.glued() > 1 && Bonds.restore(world, bonded(positions, body), body.bonds()) < 0) {
            LOGGER.atWarning().log("Restored wagon blocks without glue in %s", world.getName());
        }
    }
}
