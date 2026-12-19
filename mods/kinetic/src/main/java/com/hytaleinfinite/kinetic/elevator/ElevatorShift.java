package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.ArrayList;
import java.util.BitSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.elevator.ElevatorCabin.carries;
import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** One world-thread transaction for the floor and all bonded pieces, including overlapping columns. */
final class ElevatorShift {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
    private static final Block AIR = new Block(BlockType.EMPTY, 0, null);

    private ElevatorShift() {}

    /** The recessed safety lip travels below its owner. Never place filler blocks
     * there, or remove the cell below a departing platform when changing shape. */
    static boolean supportState(World world, long pos, String state) {
        var before = Elevators.type(world, pos);
        if (before == null) return false;
        if (!state.startsWith("SlidingRide") && !Elevators.state(world, pos).startsWith("SlidingRide")) {
            return Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), state);
        }
        var after = before.getBlockForState(state);
        if (after == before) return true;
        if (after == null || Blocks.withoutState(before) != Blocks.withoutState(after)) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.sectionRef(world, x, y, z);
        int index = BlockType.getAssetMap().getIndex(after.getId());
        return section != null && index >= 0 && BlockOperations.setBlock(world.getChunkStore(), section, x, y, z,
            index, after, Blocks.rotation(world, x, y, z).index(), FillerBlockUtil.NO_FILLER,
            FLAGS | SetBlockSettings.NO_UPDATE_STATE);
    }

    private record Panel(long carrier, long link, int glue, boolean high, String original, int rotation,
                         int layer, BitSet custom) {
        static Panel read(ElevatorStop stop) {
            return new Panel(stop.carrier, stop.link, stop.glue, stop.high, stop.original, stop.rotation,
                stop.layer, stop.custom);
        }

        boolean matches(ElevatorStop stop) {
            return stop != null && stop.carrier == carrier && stop.link == link && stop.glue == glue
                && stop.high == high && original.equals(stop.original) && stop.rotation == rotation
                && stop.layer == layer && stop.custom.equals(custom);
        }

        boolean restore(World world, long pos) {
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null) {
                return false;
            }
            stop.link = link;
            if (!matches(stop)) {
                stop.carrier = carrier;
                stop.glue = glue;
                stop.high = high;
                stop.original = original;
                stop.rotation = rotation;
                stop.layer = layer;
                stop.custom = custom;
                BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
            return true;
        }
    }

    private record Block(BlockType type, int rotation, @Nullable Panel panel, @Nullable BlockMotion.Settings fitting, int filler) {
        Block(BlockType type, int rotation, @Nullable Panel panel, @Nullable BlockMotion.Settings fitting) {
            this(type, rotation, panel, fitting, FillerBlockUtil.NO_FILLER);
        }
        Block(BlockType type, int rotation, @Nullable Panel panel) { this(type, rotation, panel, null); }

        @Nullable
        static Block read(World world, long pos) {
            BlockType type = Elevators.type(world, pos);
            if (type == null || type.isUnknown()) {
                return null;
            }
            if (type == BlockType.EMPTY) {
                return AIR;
            }
            String name = Blocks.withoutState(type).getId();
            Panel panel = null;
            if (CONTROLS.equals(name) || PLATFORM.equals(name)) {
                ElevatorStop stop = ElevatorStop.at(world, pos);
                if (stop == null) {
                    return null;
                }
                panel = Panel.read(stop);
            }
            int rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index();
            if (BlockMotion.furniture(name)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var section = Blocks.section(world, x, y, z);
                if (section == null) return null;
                int filler = section.getFiller(x, y, z);
                if (filler != FillerBlockUtil.NO_FILLER) return new Block(type, rotation, null, null, filler);
            }
            if (MobileWorkshop.head(name)) {
                var snapshot = CabinWorkshop.capture(world, pos, name);
                return snapshot == null ? null : new Block(type, rotation, null, snapshot);
            }
            if (MountedControl.handles(name)) {
                var snapshot = MountedControl.capture(world, pos);
                return snapshot == null ? null : new Block(type, rotation, null, snapshot);
            }
            var capture = BlockMotion.fitting(name);
            if (capture != null && panel == null && BlockMotion.storageCapacity(type) == 0) {
                var snapshot = capture.capture(world, pos);
                return snapshot == null ? null : new Block(type, rotation, null, snapshot);
            }
            return new Block(type, rotation, panel);
        }

        boolean matches(World world, long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var section = Blocks.section(world, x, y, z);
            return section != null && Elevators.type(world, pos) == type && section.getFiller(x, y, z) == filler
                && (type == BlockType.EMPTY || rotation == section.getRotationIndex(x, y, z))
                && (panel == null || panel.matches(ElevatorStop.at(world, pos)));
        }

        boolean write(World world, long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            BlockType before = Elevators.type(world, pos);
            if (before == null) {
                return false;
            }
            if (fitting != null && matches(world, pos)) return true;
            // A door can move into its own upper cell. The server ignores filler-only changes
            // for equal block types, so vacate that cell inside this rollback-protected edit.
            if (type == before && type != BlockType.EMPTY && BlockMotion.furniture(Blocks.withoutState(type).getId())) {
                var section = Blocks.section(world, x, y, z);
                if (section == null || section.getFiller(x, y, z) != filler && !AIR.write(world, pos)) return false;
            }
            if (panel != null && Blocks.withoutState(before) == Blocks.withoutState(type)
                && rotation == Blocks.rotation(world, x, y, z).index()) {
                if (!supportState(world, pos, type.isState() ? type.getCurrentInteractionState() : Blocks.DEFAULT_STATE)) {
                    return false;
                }
            } else {
                var ref = Blocks.sectionRef(world, x, y, z);
                int index = type == BlockType.EMPTY ? BlockType.EMPTY_ID : BlockType.getAssetMap().getIndex(type.getId());
                if (ref == null || index < 0 || !BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z,
                    index, type, rotation, filler, FLAGS)) {
                    return false;
                }
            }
            return (panel == null || panel.restore(world, pos)) && matches(world, pos);
        }
    }

    private record Edit(long pos, Block before, Block after) {}

    /** Capture all cells before changing any. Each position is written at most once per step. */
    static boolean apply(ElevatorDeck deck, BitSet load, int dy, int next, int glue, BitSet custom) {
        World world = deck.world();
        ElevatorStop center = ElevatorStop.at(world, deck.center());
        if (center == null) return false;
        // The first fraction can move less than one support step. Hide upper cells
        // at the same time as the floor, then leave them alone until a cell change.
        boolean boarding = center.custom.isEmpty() && !custom.isEmpty();
        boolean upper = dy != 0 || boarding;
        String support = deck.support(next);
        int count = load.cardinality();
        long[] fromCells = dy == 0 ? null : new long[count];
        long[] toCells = dy == 0 ? null : new long[count];
        var edits = new ArrayList<Edit>();
        var clear = new ArrayList<Edit>();
        var cargo = new java.util.HashMap<Long, Long>();
        var captured = new java.util.HashMap<Long, Block>();
        var columns = deck.floor().columns();
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            long floor = ElevatorDeck.panel(deck.center(), bit);
            int top = upper ? CabinCells.top(load) : 0;
            for (int h = upper ? CabinCells.bottom(load) : 0; h <= top; h++) {
                if (h != 0 && (!carries(load, bit, h) || dy == 0 && !custom.get(CabinCells.slot(bit, h)))) {
                    continue;
                }
                long from = BlockPos.offset(floor, 0, h, 0);
                long to = BlockPos.offset(from, 0, dy, 0);
                // A destination can itself be another source. Capture its component just once.
                Block source = captured.computeIfAbsent(from, key -> Block.read(world, key));
                Block previous = from == to ? source : captured.computeIfAbsent(to, key -> Block.read(world, key));
                boolean occupied = h + dy == 0 || carries(load, bit, h + dy);
                if (source == null || previous == null || source == AIR || occupied != (previous != AIR)) {
                    return false;
                }
                Block after = source;
                if (custom.get(CabinCells.slot(bit, h))) {
                    BlockType base = BlockType.getAssetMap().getAsset(PLATFORM);
                    String state = h == 0 ? support : "Sliding";
                    BlockType shape = base == null ? null : base.getBlockForState(state);
                    if (shape == null) return false;
                    String original = source.panel == null ? source.type.getId() : source.panel.original;
                    int rotation = source.panel == null ? source.rotation : source.panel.rotation;
                    if (original.isEmpty()) return false;
                    Panel panel = new Panel(deck.pulley(), deck.pulley(), 0, false, original, rotation, h, new BitSet(0));
                    after = new Block(shape, RotationTuple.NONE_INDEX, panel);
                } else if (h == 0) {
                    BlockType shape = Blocks.withoutState(source.type).getBlockForState(support);
                    if (shape == null || source.panel == null) {
                        return false;
                    }
                    Panel panel = new Panel(deck.pulley(), deck.pulley(), bit == 4 ? glue : 0, source.panel.high,
                        "", 0, 0, bit == 4 ? custom : new BitSet(0));
                    after = new Block(shape, source.rotation, panel);
                }
                if (dy != 0) {
                    if (BlockMotion.storageCapacity(source.type) > 0) cargo.put(from, to);
                    fromCells[edits.size()] = from;
                    toCells[edits.size()] = to;
                }
                edits.add(new Edit(to, previous, after));
                if (h - dy != 0 && !carries(load, bit, h - dy)) {
                    clear.add(new Edit(from, source, AIR));
                }
            }
        }
        edits.addAll(clear);
        var fittings = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (Edit edit : edits) if (edit.before.fitting != null || edit.after.fitting != null) fittings.add(edit.pos);
        var targets = new java.util.HashMap<Long, Long>();
        if (!fittings.isEmpty()) {
            if (dy == 0) return false;
            for (int i = 0; i < count; i++) targets.put(fromCells[i], toCells[i]);
            for (var edit : edits) if (edit.before.fitting != null && !edit.before.fitting.canMove(targets)) return false;
            fittings.addAll(targets.keySet());
            fittings.addAll(targets.values());
        }
        if (!StorageTransfer.carry(world, cargo,
            () -> exchange(world, edits, fittings, targets, true),
            () -> exchange(world, edits, fittings, targets, false))) return false;
        if (dy != 0) {
            Bonds.relocate(world, fromCells, toCells);
            if (!fittings.isEmpty()) {
                WorkshopStep.arrived(world, toCells);
            } else for (long pos : cargo.values()) {
                var type = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
                var device = type == null ? null : BlockMotion.activeStorage(type.getId());
                if (device != null) device.arrived(world, pos);
            }
        } else if (boarding) {
            rebind(world, edits);
        }
        return true;
    }

    /** Resolve by saved name because registry indexes can change on reload. */
    @Nullable
    static BlockType original(ElevatorStop stop) {
        if (stop.original.isEmpty() || stop.rotation < 0 || stop.rotation >= RotationTuple.VALUES.length) {
            return null;
        }
        BlockType block = BlockType.getAssetMap().getAsset(stop.original);
        return block != null && block != BlockType.EMPTY && !block.isUnknown() && stop.original.equals(block.getId())
            && block.getBlockEntity() == null && Blocks.withoutState(block).getBlockEntity() == null ? block : null;
    }

    @Nullable
    private static Edit release(World world, long pos, ElevatorStop stop) {
        BlockType material = original(stop);
        Block before = Block.read(world, pos);
        if (material == null || before == null || before.panel == null || !PLATFORM.equals(id(world, pos))
            || !state(world, pos).startsWith("Sliding")) return null;
        return new Edit(pos, before, new Block(material, stop.rotation, null));
    }

    /** Return every surviving custom cell as one transaction, even on a last substep
     * where the physical support was already at the destination. */
    static boolean dock(ElevatorDeck deck) {
        World world = deck.world();
        ElevatorStop center = ElevatorStop.at(world, deck.center());
        if (center == null || center.custom.isEmpty()) return true;
        if (center.carrier != ElevatorStop.NONE && center.carrier != deck.pulley()) return false;
        var edits = new ArrayList<Edit>();
        for (int index = center.custom.nextSetBit(0); index >= 0; index = center.custom.nextSetBit(index + 1)) {
            if (index >= CabinCells.SIZE || index == 4) return false;
            long floor = ElevatorDeck.panel(deck.center(), CabinCells.column(index));
            long pos = BlockPos.offset(floor, 0, CabinCells.layer(index), 0);
            BlockType current = Elevators.type(world, pos);
            if (current == null || current.isUnknown()) return false;
            // The mask is only an index. A missing tile must never be recreated from it.
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null || stop.carrier != deck.pulley() || stop.original.isEmpty()) continue;
            if (stop.layer != CabinCells.layer(index)) return false;
            if (occupiedPartial(world, pos, stop)) return false;
            Edit edit = release(world, pos, stop);
            if (edit == null) return false;
            edits.add(edit);
        }
        if (!commit(world, edits)) return false;
        rebind(world, edits);
        center.custom.clear();
        dirty(world, deck.center());
        return true;
    }

    /** A sleeping pulley or an unloaded controls chunk must not dismantle a car. */
    static boolean held(World world, long pos, ElevatorStop stop) {
        if (stop.carrier == ElevatorStop.NONE) return false;
        String drum = id(world, stop.carrier);
        if (drum.isEmpty()) return true;
        if (!PULLEY.equals(drum)) return false;
        long center = center(pos, stop);
        String floor = id(world, center);
        if (floor.isEmpty()) return true;
        if (!CONTROLS.equals(floor)) return false;
        Elevator lift = at(world, stop.carrier);
        return lift == null || !lift.connected || lift.locked != 0 || lift.phase != 0
            || lift.step % Elevator.STEPS != 0;
    }

    private static long center(long pos, ElevatorStop stop) {
        return BlockPos.pack(BlockPos.x(stop.carrier), BlockPos.y(pos) - stop.layer, BlockPos.z(stop.carrier));
    }

    private static boolean occupiedPartial(World world, long pos, ElevatorStop stop) {
        return stop.layer == 0 && ElevatorDeck.height(state(world, pos)) < Elevator.STEPS
            && BlockMotion.occupied(world, pos);
    }

    /** A lone support is its own recovery record if the pulley or controls disappear. */
    static boolean restore(World world, long pos) {
        ElevatorStop stop = ElevatorStop.at(world, pos);
        if (stop == null || stop.original.isEmpty() || held(world, pos, stop)) return false;
        if (occupiedPartial(world, pos, stop)) return false;
        long center = center(pos, stop);
        ElevatorStop controls = stop.carrier != ElevatorStop.NONE && CONTROLS.equals(id(world, center))
            ? ElevatorStop.at(world, center) : null;
        if (controls != null && !controls.custom.isEmpty() && PULLEY.equals(id(world, stop.carrier))) {
            return dock(new ElevatorDeck(world, stop.carrier, center, 0));
        }
        Edit edit = release(world, pos, stop);
        if (edit == null) return false;
        var edits = new ArrayList<Edit>(1);
        edits.add(edit);
        if (!commit(world, edits)) return false;
        Bonds.rebind(world, pos);
        if (controls != null && !controls.custom.isEmpty()
            && (controls.carrier == stop.carrier || controls.carrier == ElevatorStop.NONE)) {
            int dx = BlockPos.x(pos) - BlockPos.x(center);
            int dz = BlockPos.z(pos) - BlockPos.z(center);
            int column = CabinCells.column(dx, dz);
            if (column >= 0 && CabinCells.within(stop.layer)) {
                controls.custom.clear(CabinCells.slot(column, stop.layer));
                dirty(world, center);
            }
        }
        return true;
    }

    private static void rebind(World world, ArrayList<Edit> edits) {
        for (Edit edit : edits) {
            if (Blocks.withoutState(edit.before.type) != Blocks.withoutState(edit.after.type)) {
                Bonds.rebind(world, edit.pos);
            }
        }
    }

    private static boolean exchange(World world, ArrayList<Edit> edits, it.unimi.dsi.fastutil.longs.LongSet fittings,
                                    java.util.Map<Long, Long> targets, boolean forward) {
        if (fittings.isEmpty()) return forward ? commit(world, edits) : rollback(world, edits, edits.size(), 0, 0);
        return StorageTransfer.during(world, fittings::contains, () -> forward
            ? commit(world, edits, targets) : rollback(world, edits, edits.size(), edits.size(), edits.size()));
    }

    private static boolean commit(World world, ArrayList<Edit> edits) {
        return commit(world, edits, java.util.Map.of());
    }

    private static boolean commit(World world, ArrayList<Edit> edits, java.util.Map<Long, Long> targets) {
        int touched = 0, lifted = 0, installed = 0;
        boolean complete = false;
        try {
            if (!targets.isEmpty()) for (var edit : edits) {
                if (edit.before.fitting != null && !edit.before.fitting.lift(world, edit.pos)) return false;
                lifted++;
            }
            for (var edit : edits) {
                if (!edit.before.matches(world, edit.pos)) return false;
                touched++;
                if (!edit.before.equals(edit.after) && !edit.after.write(world, edit.pos)) return false;
            }
            for (var edit : edits) if (!edit.after.matches(world, edit.pos)) return false;
            // Restore components only after every support and orientation has landed.
            // Identical neighbouring machines can trade cells without a visible block change.
            if (!targets.isEmpty()) for (var edit : edits) {
                installed++;
                if (edit.after.fitting != null && !edit.after.fitting.restoreMoved(world, edit.pos, targets)) return false;
            }
            complete = true;
            return true;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("Elevator travel stopped in %s", world.getName());
            return false;
        } finally {
            if (!complete) rollback(world, edits, touched, lifted, installed);
        }
    }

    private static boolean rollback(World world, ArrayList<Edit> edits, int touched, int lifted, int installed) {
        while (installed > 0) {
            var edit = edits.get(--installed);
            try {
                if (edit.after.fitting != null) edit.after.fitting.withdraw(world, edit.pos);
            } catch (RuntimeException failure) {
                LOGGER.atSevere().withCause(failure).log("Could not withdraw fitting at %s", BlockPos.toString(edit.pos));
            }
        }
        while (touched > 0) {
            var edit = edits.get(--touched);
            try {
                if (!edit.before.matches(world, edit.pos) && !edit.before.write(world, edit.pos))
                    LOGGER.atSevere().log("Could not restore cabin at %s", BlockPos.toString(edit.pos));
            } catch (RuntimeException failure) {
                LOGGER.atSevere().withCause(failure).log("Cabin restoration failed at %s", BlockPos.toString(edit.pos));
            }
        }
        for (int i = 0; i < lifted; i++) {
            var edit = edits.get(i);
            try {
                if (edit.before.fitting != null && !edit.before.fitting.restore(world, edit.pos))
                    LOGGER.atSevere().log("Could not restore fitting at %s", BlockPos.toString(edit.pos));
            } catch (RuntimeException failure) {
                LOGGER.atSevere().withCause(failure).log("Fitting restoration failed at %s", BlockPos.toString(edit.pos));
            }
        }
        return false;
    }
}
