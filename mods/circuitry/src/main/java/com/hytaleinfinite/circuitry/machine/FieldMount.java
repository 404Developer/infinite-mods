package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockSupportsRequiredForType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.circuitry.duct.ControlStation;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Keep the chosen face, its live support and the host behind a rack together through contact. */
record FieldMount(Direction front, RotationTuple turn, List<Cell> supports, @Nullable StockFitting.Connection connection) {
    FieldMount(Direction front, RotationTuple turn, List<Cell> supports) {
        this(front, turn, supports, null);
    }

    private static final Set<String> FACE_FIXTURES = Set.of(IndustrialLights.PANEL, IndustrialLights.HANGING,
        IndustrialLights.STATUS, IndustrialLights.WARNING, HangarDoors.ID, IndustrialDucts.COVER, IndustrialDucts.FAN,
        IndustrialDucts.FRAME, IndustrialDucts.SECTION, ControlStation.ID);

    static boolean fitting(String id) {
        return MachineModule.kind(id) != null || SteamTurbines.BOILER.equals(id);
    }

    static boolean connector(String id) {
        return id.equals("Circuitry_Item_Filter") || id.equals("Circuitry_Pipe_Booster");
    }

    /** Some structural models expose a support distance but no required faces. Native physics
     * ignores those. Grounded placement still needs its floor independently. */
    static boolean valid(World world, long pos, BlockType block, RotationTuple pose) {
        if (block.hasSupport() && block.getMaxSupportDistance() > 0) {
            var faces = block.getSupport(pose.index());
            if (faces == null || faces.isEmpty()) return true;
        }
        return PlacementSupport.valid(world, pos, block, pose);
    }

    /** A single upright model may rest on several blocks. Native physics can recheck
     * the entire floor later, e.g. on a coop's scheduled tick at dawn. */
    boolean needsFloor(BlockType block) {
        return !block.shouldIgnoreSupportWhenPlaced() && block.getBlockSupportsRequiredFor() == BlockSupportsRequiredForType.All
            && BlockMotion.needsFullFloor(block, turn);
    }

    /** Capture the rotated footprint's contacts for claim checks and revalidation at payment. */
    @Nullable
    FieldMount floor(World world, Cell at, BlockType block, List<Cell> spaces) {
        var pads = new ArrayList<Cell>();
        for (var cell : spaces) {
            if (cell.y() != at.y()) continue;
            long pos = BlockPos.offset(cell.pos(), Direction.DOWN);
            var below = FieldWork.block(world, pos);
            if (below == null || !BlockMotion.canStand(world, cell.pos(), block, turn)) return null;
            pads.add(Cell.read(world, pos, below));
        }
        return new FieldMount(front, turn, List.copyOf(pads), connection);
    }

    private static boolean accepts(World world, Cell at, Direction side, boolean filter) {
        int x = at.x() + side.dx, y = at.y() + side.dy, z = at.z() + side.dz;
        var target = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (target == null || Blocks.isClear(target) || FieldMachines.PLACER.equals(target.getId())) return false;
        if (filter) return ItemLookup.find(world, x, y, z, side.opposite()) != null;
        var items = ItemPipe.at(world, x, y, z);
        var fluid = FluidPipe.at(world, x, y, z);
        return items != null && items.open(side.opposite()) || fluid != null && fluid.open(side.opposite());
    }

    @Nullable
    static FieldMount placement(World world, Cell at, BlockType block, Direction front, @Nullable UUID builder) {
        String id = block.getId();
        if (workshop(id)) return workshop(world, at, block, front, null);
        var fixture = StockFitting.of(id);
        if (fixture != null) {
            if (!fixture.clear(world, at.pos()) || !valid(world, at.pos(), block, upright(front))) return null;
            var mount = stock(world, at, front, upright(front), fixture, true);
            if (mount == null || !(fixture instanceof StockFitting.Selected selected)) return mount;
            return builder == null ? null : mount.selected(world, at, selected, builder);
        }
        var storage = BlockMotion.stockStorage(block);
        if (storage != null) return stock(world, at, front, upright(front), storage::detached, storage.collectsDrops());
        if (DriveFixtures.candidate(id)) return DriveFixtures.mount(world, at, block,
            isolated(world, at, front, upright(front), DriveFixtures.suspended(id)));
        if (fitting(id)) {
            // The placing arm is behind the target. Try independent sockets first, then its own.
            for (var side : List.of(front, Direction.of(front.dz, 0, -front.dx), Direction.of(-front.dz, 0, front.dx),
                    Direction.UP, Direction.DOWN, front.opposite())) {
                if (ModulePlacement.support(world, at.x(), at.y(), at.z(), id, side) != side) continue;
                var machine = ModulePlacement.processor(world, at.x(), at.y(), at.z(), side);
                if (machine == null || machine.canFit(id)) return attached(world, at, front, ModulePlacement.rotation(side), side);
            }
            return null;
        }
        if (connector(id)) {
            // A filter points into an inventory, a booster into an open pipe. Otherwise use the floor.
            for (var side : Direction.ALL) {
                if (accepts(world, at, side, id.equals("Circuitry_Item_Filter"))) {
                    return attached(world, at, front, RotationTuple.get(Blocks.rotationFacing(side)), side);
                }
            }
            return new FieldMount(front, RotationTuple.get(Blocks.rotationFacing(Direction.DOWN)), List.of());
        }
        var turn = switch (id) {
            case IndustrialLights.PANEL, IndustrialLights.HANGING, IndustrialLights.STATUS, IndustrialLights.WARNING ->
                IndustrialLights.rotation(Direction.DOWN, front.dx, front.dz);
            case HangarDoors.ID -> HangarDoors.rotation(Direction.DOWN, front.dx, 0, front.dz);
            default -> upright(front);
        };
        if (FieldThorns.candidate(id)) return FieldThorns.bed(world, at, block, front, turn);
        if (SurvivalFixtures.TRAP.equals(id)) return trap(world, at, block, front, turn);
        if (SimpleSignals.candidate(id) && !clearSignals(world, at, id)) return null;
        if (SimpleSignals.secured(id)) return signal(world, at, id, front, null);
        if (SimpleSignals.candidate(id) || MachineFixtures.section(id)) return isolated(world, at, front, turn);
        if (FieldFlowers.WALL_LEAF.equals(id)) {
            if (!BlockMotion.clear(world, BlockPos.offset(at.pos(), Direction.UP))) return null;
            for (var side : List.of(front, Direction.of(front.dz, 0, -front.dx), Direction.of(-front.dz, 0, front.dx))) {
                var pose = upright(side.opposite());
                var wall = FieldFlowers.wall(world, at, block, pose);
                if (wall != null) return new FieldMount(front, pose, wall);
            }
            return null;
        }
        if (!id.startsWith("Circuitry_") && (block.getFarming() == null || FieldPlants.apple(id))
                && (block.hasSupport() || BlockMotion.fixture(block))) {
            // Ladders and wall decorations need their real backing. Do not lean on the Placer itself.
            for (var direction : List.of(front, Direction.of(front.dz, 0, -front.dx),
                    Direction.of(-front.dz, 0, front.dx), front.opposite())) {
                var pose = upright(direction);
                if (!valid(world, at.pos(), block, pose)) continue;
                var side = support(world, at, block, pose);
                if (side == Direction.DOWN && floating(world, at, block, pose)) {
                    return attached(world, at, front, pose, side);
                }
                if (side == null || side == Direction.DOWN) return new FieldMount(front, pose, List.of());
                var next = Blocks.withoutState(FieldWork.block(world, BlockPos.offset(at.pos(), side)));
                // A valid fruiting leaf can be passable. It remains a real support and claim contact.
                if (next != null && next != BlockType.EMPTY && (!Blocks.isClear(next) || FieldPlants.apple(id))
                        && !FieldMachines.PLACER.equals(next.getId())) {
                    return attached(world, at, front, pose, side);
                }
            }
            return null;
        }
        return new FieldMount(front, turn, List.of());
    }

    /** Isolate sectional tanks and signal fittings from pipes, machinery, wiring and unloaded
     * boundaries. Check each solid contact on both claim and native permission paths. */
    @Nullable
    private static FieldMount isolated(World world, Cell at, Direction front, RotationTuple turn) {
        return isolated(world, at, front, turn, false);
    }

    /** Native placement can point a disconnected tool into its floor, even with a level click. */
    private static boolean angled(BlockType raw) {
        var block = Blocks.withoutState(raw);
        return DriveFixtures.angled(raw) || block != null && StockFitting.of(block.getId()) != null
            && (block.getVariantRotation() == VariantRotation.DoublePipe || block.getVariantRotation() == VariantRotation.Pipe
                || block.getVariantRotation() == VariantRotation.All);
    }

    @Nullable
    private static FieldMount isolated(World world, Cell at, Direction front, RotationTuple turn, boolean suspended) {
        if (at.y() < 2 || Blocks.rotate(turn, 0, 1, 0).y != 1 && !angled(at.block()) || at.fluid() != null
                || SignalInputs.level(world, at.x(), at.y(), at.z()) != 0) return null;
        var contacts = new LinkedHashMap<Long, Cell>();
        long floor = BlockPos.offset(at.pos(), Direction.DOWN);
        boolean wall = false;
        if (suspended) {
            // A stopped pulley can still mount its floor as cargo. Use a real wall
            // and include the unloaded hook's first two clear cells in the claim.
            if (at.y() < 3) return null;
            for (long p : new long[] {floor, BlockPos.offset(floor, Direction.DOWN)}) {
                if (plain(world, p) != BlockType.EMPTY || !BlockMotion.clear(world, p)) return null;
                contacts.put(p, Cell.read(world, p, BlockType.EMPTY));
            }
        }
        for (var side : Direction.ALL) {
            long pos = BlockPos.offset(at.pos(), side);
            var neighbour = plain(world, pos);
            if (neighbour == null) return null;
            if (suspended && neighbour != BlockType.EMPTY) {
                if (wall || side.dy != 0 || neighbour.getFallingBlockSettings() != null
                        || !FieldWork.grounded(world, at.x() + side.dx, at.y(), at.z() + side.dz, neighbour)
                        || !valid(world, pos, neighbour, Blocks.rotation(world, at.x() + side.dx, at.y(), at.z() + side.dz))) return null;
                wall = true;
            }
            if (!suspended && pos == floor && (neighbour == BlockType.EMPTY || !neighbour.isCubeDrawType() || !neighbour.isFullySupportive()
                    && !neighbour.getId().equals("Rock_Stone") && !neighbour.getId().equals("Rock_Stone_Cobble"))) return null;
            if (neighbour == BlockType.EMPTY) continue;
            contacts.put(pos, Cell.read(world, pos, neighbour));
            // A strong source can feed a receiver through a single ordinary block.
            for (var face : Direction.ALL) {
                long far = BlockPos.offset(pos, face);
                if (far == at.pos() || contacts.containsKey(far)) continue;
                var outside = plain(world, far);
                if (outside == null) return null;
                if (outside != BlockType.EMPTY) contacts.put(far, Cell.read(world, far, outside));
            }
        }
        return suspended && !wall ? null : new FieldMount(front, turn, List.copyOf(contacts.values()));
    }

    /** Both the existing anchor and its supports are real contacts. Keep their live identities
     * in the job so the ordinary policy and native Use checks also cover the selected endpoint. */
    @Nullable
    private FieldMount selected(World world, Cell at, StockFitting.Selected selected, UUID builder) {
        var choice = selected.plan(world, at.pos(), builder);
        if (choice == null || choice.target() == at.pos()) return null;
        var anchor = Cell.read(world, choice.target(), FieldWork.block(world, choice.target()));
        if (anchor.block() == null || !FieldFixtures.anchor(world, anchor, builder)) return null;
        var fitting = StockFitting.of(Blocks.withoutState(anchor.block()).getId());
        if (fitting == null || !valid(world, anchor.pos(), anchor.block(), anchor.rotation())) return null;
        var base = stock(world, anchor, front, anchor.rotation(), fitting::detached, false);
        if (base == null) return null;
        var approved = clearance(world, base, fitting, choice.clearance());
        if (approved == null) return null;
        var contacts = new LinkedHashMap<Long, Cell>();
        for (var pad : supports) contacts.put(pad.pos(), pad);
        for (var pad : approved.supports) contacts.put(pad.pos(), pad);
        if (contacts.containsKey(at.pos()) || contacts.put(anchor.pos(), anchor) != null) return null;
        return new FieldMount(front, turn, List.copyOf(contacts.values()), choice);
    }

    /** Extra contacts such as sleepers and ramp ends belong inside the marked work area too. */
    boolean fits(FieldMachine machine, String id) {
        if (!machine.framed() || StockFitting.of(id) == null) return true;
        if (connection != null && !machine.area.containsColumn(connection.target())) return false;
        for (var pad : supports) {
            if (pad.block() == BlockType.EMPTY && !machine.area.containsColumn(pad.pos())) return false;
        }
        return true;
    }

    @Nullable
    private static FieldMount stock(World world, Cell at, Direction front, RotationTuple turn,
                                    StockFitting<?> fixture, boolean placing) {
        var mount = stock(world, at, front, turn, fixture::detached, fixture.collectsDrops());
        if (mount == null) return null;
        return clearance(world, mount, fixture, fixture.clearance(world, at.pos(), turn, placing));
    }

    @Nullable
    private static FieldMount clearance(World world, FieldMount mount, StockFitting<?> fixture, @Nullable List<Long> extra) {
        if (extra == null) return null;
        if (extra.isEmpty()) return mount;
        var contacts = new ArrayList<>(mount.supports);
        for (long pos : extra) {
            if (plain(world, pos) != BlockType.EMPTY || !BlockMotion.clear(world, pos)
                    || StorageTransfer.moving(world, pos) || !fixture.detached(world, pos)) return null;
            contacts.add(Cell.read(world, pos, BlockType.EMPTY));
        }
        return new FieldMount(mount.front, mount.turn, List.copyOf(contacts));
    }

    @FunctionalInterface
    private interface Detached {
        boolean detached(World world, long pos);
    }

    @Nullable
    private static FieldMount stock(World world, Cell at, Direction front, RotationTuple turn,
                                    Detached storage, boolean collectsDrops) {
        var mount = isolated(world, at, front, turn);
        if (mount == null || StorageTransfer.moving(world, at.pos()) || !storage.detached(world, at.pos())) return null;
        for (var support : mount.supports) {
            if (StorageTransfer.moving(world, support.pos()) || !storage.detached(world, support.pos())) return null;
        }
        if (!collectsDrops) return mount;
        // Collectors reach into the air above them. No overhead work, pending collection
        // or automatic pickup through a claim boundary on installation or recovery.
        long above = BlockPos.offset(at.pos(), Direction.UP);
        int x = at.x(), y = at.y(), z = at.z();
        if (plain(world, above) != BlockType.EMPTY || plain(world, BlockPos.offset(above, Direction.UP)) == null
                || !storage.detached(world, above) || !DroppedItems.within(world,
                    new Vector3d(x, y, z), new Vector3d(x + 1, y + 1.5, z + 1)).isEmpty()) return null;
        var contacts = new ArrayList<>(mount.supports);
        contacts.add(Cell.read(world, above, BlockType.EMPTY));
        return new FieldMount(front, turn, List.copyOf(contacts));
    }

    @Nullable
    private static BlockType plain(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.isUnknown() || BlockMotion.occupied(world, pos) || type.getId().startsWith("Signals_")
                || SignalInputs.receiver(type) != null || SignalOutputs.source(type) != null
                || SignalInputs.level(world, x, y, z) != 0 || !FieldFixtures.noData(world, x, y, z)
                || Blocks.base(world, x, y, z) != pos || Fluids.fluid(world, x, y, z) != null
                || type != BlockType.EMPTY && !WorkBlocks.ordinary(type)) return null;
        return type;
    }

    static final String WORKSHOP_DOOR = "Kinetic_Workshop_Door";

    static boolean workshop(String id) {
        return WORKSHOP_DOOR.equals(id) || "Kinetic_Timer".equals(id);
    }

    static boolean singleDoor(String id) {
        return WORKSHOP_DOOR.equals(id) || SignalStock.of(id) == SignalStock.DOOR;
    }

    /** A workshop panel can link across either edge. A Timer starts pulsing as
     * soon as it is installed, even without the optional wiring provider. */
    @Nullable
    private static FieldMount workshop(World world, Cell at, BlockType block, Direction front,
                                       @Nullable RotationTuple placed) {
        var fixture = StockFitting.of(block.getId());
        boolean door = WORKSHOP_DOOR.equals(block.getId());
        if (!door && (placed != null || SignalOutputs.source(block) == null)) return null;
        var turn = placed == null ? upright(front) : placed;
        if (fixture == null || at.y() < 2 || at.fluid() != null || Direction.UP.toWorld(turn) != Direction.UP
                || !valid(world, at.pos(), block, turn) || !fixture.clear(world, at.pos())
                || !fixture.detached(world, at.pos()) || StorageTransfer.moving(world, at.pos())
                || SignalInputs.level(world, at.x(), at.y(), at.z()) != 0) return null;
        var extra = fixture.clearance(world, at.pos(), turn, placed == null);
        if (extra == null || !extra.isEmpty()) return null;
        if (WireFaces.provider() instanceof WireFaces.Routes routes && (!routes.clear(world, at.pos())
                || door && !routes.clear(world, BlockPos.offset(at.pos(), Direction.UP)))) return null;
        var contacts = new ArrayList<Cell>();
        if (door && !upperLeaf(world, at, placed, contacts)) return null;
        for (var side : Direction.ALL) {
            if (door && side == Direction.UP) continue;
            long pos = BlockPos.offset(at.pos(), side);
            var other = plain(world, pos);
            if (other == null || side != Direction.DOWN && other != BlockType.EMPTY) return null;
            var cell = Cell.read(world, pos, other);
            if (side == Direction.DOWN && (other == BlockType.EMPTY || !other.isCubeDrawType()
                    || other.getFallingBlockSettings() != null || !FieldWork.grounded(world, cell.x(), cell.y(), cell.z(), other)
                    || !valid(world, pos, other, cell.rotation()))) return null;
            contacts.add(cell);
            for (var face : Direction.ALL) {
                if (door && face == Direction.UP || face == side.opposite() || face.ordinal() < side.ordinal()) continue;
                long far = BlockPos.offset(pos, face);
                var outside = plain(world, far);
                if (outside == null) return null;
                if (outside != BlockType.EMPTY) contacts.add(Cell.read(world, far, outside));
            }
        }
        for (var cell : contacts)
            if (StorageTransfer.moving(world, cell.pos()) || !fixture.detached(world, cell.pos())) return null;
        return new FieldMount(front, turn, List.copyOf(contacts));
    }

    /** The native upper filler shares the door's payment. Its five exposed faces need
     * their own claim and isolation checks, including the signal routes above the frame. */
    private static boolean upperLeaf(World world, Cell at, @Nullable RotationTuple placed, List<Cell> contacts) {
        long top = BlockPos.offset(at.pos(), Direction.UP);
        int x = at.x(), y = at.y() + 1, z = at.z();
        if (placed == null) {
            if (plain(world, top) != BlockType.EMPTY) return false;
        } else if (Blocks.type(world, x, y, z) != at.block() || Blocks.origin(world, x, y, z) != at.pos()
                || !placed.equals(Blocks.rotation(world, x, y, z)) || !FieldFixtures.noData(world, x, y, z)
                || SignalInputs.level(world, x, y, z) != 0 || Fluids.fluid(world, x, y, z) != null
                || BlockMotion.occupied(world, top)) return false;
        if (StorageTransfer.moving(world, top)) return false;
        for (var side : Direction.ALL) {
            if (side == Direction.DOWN) continue;
            long near = BlockPos.offset(top, side);
            if (plain(world, near) != BlockType.EMPTY) return false;
            contacts.add(Cell.read(world, near, BlockType.EMPTY));
            for (var other : Direction.ALL) {
                if (other == Direction.DOWN || other == side.opposite() || other.ordinal() < side.ordinal()) continue;
                long far = BlockPos.offset(near, other);
                var outside = plain(world, far);
                if (outside == null) return false;
                if (outside != BlockType.EMPTY) contacts.add(Cell.read(world, far, outside));
            }
        }
        return true;
    }

    /** Crossed tripwires and post spans can be active without occupying a terrain cell. */
    private static boolean clearSignals(World world, Cell at, String id) {
        return WireFaces.provider() instanceof WireFaces.Routes routes && routes.clear(world, at.pos())
            && (SignalStock.of(id) != SignalStock.DOOR || routes.clear(world, BlockPos.offset(at.pos(), Direction.UP)));
    }

    /** Check all six neighbours, twelve corner routes and the six possible contacts
     * through a solid. Only a hopper needs two surfaces, a dry floor and a sealed intake. */
    @Nullable
    private static FieldMount signal(World world, Cell at, String id, Direction front, @Nullable RotationTuple placed) {
        var wiring = WireFaces.provider();
        if (wiring == null || at.y() < 2 || at.fluid() != null
                || SignalInputs.level(world, at.x(), at.y(), at.z()) != 0) return null;
        var target = new Vector3i(at.x(), at.y(), at.z());
        var contacts = new ArrayList<Cell>();
        var stock = SignalStock.of(id);
        boolean hopper = stock == SignalStock.HOPPER, capped = false;
        if (stock == SignalStock.DOOR && !upperLeaf(world, at, placed, contacts)) return null;
        Direction backing = null;
        for (var side : Direction.ALL) {
            if (stock == SignalStock.DOOR && side == Direction.UP) continue;
            long pos = BlockPos.offset(at.pos(), side);
            var near = plain(world, pos);
            if (near == null) return null;
            if (near != BlockType.EMPTY) {
                var pad = Cell.read(world, pos, near);
                if (hopper ? !SignalStock.sealed(world, pad, side) : backing != null) return null;
                if (!wiring.supported(world, target, side) || near.getFallingBlockSettings() != null
                        || !FieldWork.grounded(world, pad.x(), pad.y(), pad.z(), near)
                        || !valid(world, pos, near, pad.rotation())) return null;
                contacts.add(pad);
                if (hopper && side == Direction.UP) capped = true;
                else backing = side;
            } else if (stock != null && stock.checkFaces()) {
                contacts.add(Cell.read(world, pos, near));
            }
            for (var other : Direction.ALL) {
                if (other == side.opposite() || other.ordinal() < side.ordinal()) continue;
                long far = BlockPos.offset(pos, other);
                var outside = plain(world, far);
                if (outside == null) return null;
                if (outside != BlockType.EMPTY) contacts.add(Cell.read(world, far, outside));
            }
        }
        if (backing == null || hopper && !capped || stock != null && !stock.site(world, at, backing)) return null;
        if (placed != null && stock == SignalStock.OBSERVER) return Direction.UP.toWorld(placed) != backing
            ? new FieldMount(front, placed, List.copyOf(contacts)) : null;
        if (placed != null) return Direction.DOWN.toWorld(placed) == backing
            ? new FieldMount(front, placed, List.copyOf(contacts)) : null;
        // Aim the tap along the stroke, or straight up on a head-on wall.
        var tip = front.axis() == backing.axis() ? Direction.UP : front;
        for (var pose : RotationTuple.VALUES) {
            if (Direction.DOWN.toWorld(pose) == backing && Direction.SOUTH.toWorld(pose) == tip)
                return new FieldMount(front, pose, List.copyOf(contacts));
        }
        return null;
    }

    /** A trap stands in dry air over a separate, undisturbed native water cell. */
    @Nullable
    private static FieldMount trap(World world, Cell at, BlockType block, Direction front, RotationTuple turn) {
        long pos = BlockPos.offset(at.pos(), Direction.DOWN);
        if (FieldWork.block(world, pos) != BlockType.EMPTY) return null;
        var water = Cell.read(world, pos, BlockType.EMPTY);
        if (water.fluid() == null || water.level() <= 0
                || !("Water_Source".equals(water.fluid().getId()) || "Water".equals(water.fluid().getId()))
                || Blocks.base(world, water.x(), water.y(), water.z()) != pos
                || !FieldFixtures.noData(world, water.x(), water.y(), water.z())
                || !valid(world, at.pos(), block, turn)) return null;
        return new FieldMount(front, turn, List.of(water));
    }

    /** A water plant needs a real, unchanged source below it. Treat that source as a
     * mounting contact without granting the arm permission to consume or displace it. */
    private static boolean floating(World world, Cell at, BlockType block, RotationTuple pose) {
        var rules = block.hasSupport() ? block.getSupport(pose.index()) : null;
        var down = rules != null && rules.size() == 1 ? rules.get(BlockFace.DOWN) : null;
        if (down == null || down.length != 1 || down[0].getFluidId() == null) return false;
        var source = Fluids.fluid(world, at.x(), at.y() - 1, at.z());
        return source != null && source.getId().equals(down[0].getFluidId())
            && FieldWork.block(world, BlockPos.offset(at.pos(), Direction.DOWN)) == BlockType.EMPTY;
    }

    /** Native fittings with a single required face include ladders, suspended lights and roots. */
    @Nullable
    static Direction support(World world, Cell at, BlockType block, RotationTuple pose) {
        var id = Blocks.withoutState(block).getId();
        if (id.startsWith("Circuitry_")) {
            if (PressurePlate.IDS.contains(id)) return Direction.DOWN;
            // The filter and booster point into the host. Modules and industrial fixtures
            // point away from it. An inverted machine alone does not imply a ceiling mount.
            if (connector(id)) return Direction.of(Blocks.rotate(pose, 0, 1, 0));
            return fitting(id) || FACE_FIXTURES.contains(id) ? Direction.of(Blocks.rotate(pose, 0, -1, 0)) : null;
        }
        // Only a sealed, upright hopper has a required overhead contact. Its floor
        // and intake are rechecked together in signal() when planning and at contact.
        if (SignalStock.of(id) == SignalStock.HOPPER)
            return Direction.UP.toWorld(pose) == Direction.UP ? Direction.UP : null;
        if (SignalStock.of(id) == SignalStock.OBSERVER) return Direction.DOWN;
        if (SimpleSignals.secured(id)) return Direction.DOWN.toWorld(pose);
        var side = BlockMotion.mount(block, pose);
        if (!block.hasSupport() || block.shouldIgnoreSupportWhenPlaced()) return side;
        var rules = block.getSupport(pose.index());
        if (rules == null || rules.isEmpty()) return side;
        if (rules.size() > 1) {
            // A shelf, sign or platform may have several allowed directions. The first authored
            // face is not necessarily the one that has a wall on this particular installation.
            for (var rule : rules.keySet()) {
                var dir = rule.getDirection();
                var face = Direction.of(dir.x(), dir.y(), dir.z());
                if (face == null) continue;
                var neighbour = FieldWork.block(world, BlockPos.offset(at.pos(), face));
                if (neighbour != null && neighbour != BlockType.EMPTY && !neighbour.isUnknown()
                        && !FieldMachines.PLACER.equals(Blocks.withoutState(neighbour).getId())
                        && Blocks.base(world, at.x() + face.dx, at.y() + face.dy, at.z() + face.dz) != at.pos()
                        && BlockMotion.dependsOn(block, pose.index(), rule, neighbour)) return face;
            }
            return side;
        }
        if (side != null) return side;
        var face = rules.keySet().iterator().next().getDirection();
        return Direction.of(face.x(), face.y(), face.z());
    }

    static boolean attached(World world, Cell at) {
        var id = Blocks.withoutState(at.block()).getId();
        if (DriveFixtures.candidate(id) || StockFitting.of(id) != null || BlockMotion.stockStorage(at.block()) != null) return true;
        if (fitting(id) || connector(id) || PressurePlate.IDS.contains(id) || FieldThorns.candidate(id)
                || SurvivalFixtures.ITEMS.contains(id) || SimpleSignals.candidate(id) || MachineFixtures.section(id)) return true;
        var side = support(world, at, at.block(), at.rotation());
        return side != null && (side != Direction.DOWN || floating(world, at, at.block(), at.rotation()));
    }

    @Nullable
    static FieldMount removal(World world, Cell at, Direction front) {
        var block = Blocks.withoutState(at.block());
        String id = block.getId();
        if (workshop(id)) return workshop(world, at, block, front, at.rotation());
        var fixture = StockFitting.of(id);
        if (fixture != null) return fixture.clear(world, at.pos())
            && valid(world, at.pos(), Blocks.withoutState(at.block()), at.rotation())
            ? stock(world, at, front, at.rotation(), fixture, false) : null;
        var storage = BlockMotion.stockStorage(at.block());
        if (storage != null) return stock(world, at, front, at.rotation(), storage::detached, storage.collectsDrops());
        if (DriveFixtures.candidate(id)) return DriveFixtures.mount(world, at, Blocks.withoutState(at.block()),
            isolated(world, at, front, at.rotation(), DriveFixtures.suspended(id)));
        if (FieldThorns.candidate(id)) return FieldThorns.bed(world, at, at.block(), front, at.rotation());
        if (FieldPlants.STARTS.contains(id)) return FieldPlants.bed(world, at, at.block(),
            new FieldMount(front, at.rotation(), List.of()), false);
        if (SurvivalFixtures.TRAP.equals(id)) return trap(world, at, at.block(), front, at.rotation());
        if (SimpleSignals.candidate(id) && !clearSignals(world, at, id)) return null;
        if (SimpleSignals.secured(id)) return signal(world, at, id, front, at.rotation());
        if (SimpleSignals.candidate(id) || MachineFixtures.section(id)) return isolated(world, at, front, at.rotation());
        if (SurvivalFixtures.FLOORED.contains(id)) {
            long pos = BlockPos.offset(at.pos(), Direction.DOWN);
            var floor = FieldWork.block(world, pos);
            if (floor == null || !FieldWork.grounded(world, at.x(), at.y() - 1, at.z(), floor)) return null;
            return new FieldMount(front, at.rotation(), List.of(Cell.read(world, pos, floor)));
        }
        var side = support(world, at, at.block(), at.rotation());
        if (side == null) return null;
        return attached(world, at, front, at.rotation(), side);
    }

    @Nullable
    private static FieldMount attached(World world, Cell at, Direction front, RotationTuple turn, Direction side) {
        var support = BlockPos.offset(at.pos(), side);
        var contacts = new ArrayList<Cell>();
        // Include the physical contact, any intervening extenders, and the controller behind a frame.
        for (int depth = 0; depth <= 7; depth++) {
            var type = FieldWork.block(world, support);
            if (type == null || type.isUnknown()) return null;
            var cell = Cell.read(world, support, type);
            contacts.add(cell);
            if (!UpgradeRack.extendsRack(MachineModule.kind(Blocks.withoutState(type).getId()))) {
                long base = Blocks.base(world, cell.x(), cell.y(), cell.z());
                if (base != support) {
                    var host = FieldWork.block(world, base);
                    if (host == null || host.isUnknown()) return null;
                    contacts.add(Cell.read(world, base, host));
                }
                return new FieldMount(front, turn, List.copyOf(contacts));
            }
            support = BlockPos.offset(support, MachineModule.outward(world, cell.x(), cell.y(), cell.z()).opposite());
        }
        return null;
    }

    private static RotationTuple upright(Direction front) {
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(rotation, 0, 0, 1)) == front) {
                return rotation;
            }
        }
        return RotationTuple.NONE;
    }
}
