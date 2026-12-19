package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import java.util.ArrayDeque;
import java.util.BitSet;
import javax.annotation.Nullable;

/** Quick glue covers three layers above the deck. Face bonds can extend above or below them. */
final class ElevatorCabin {
    private static final int LAYER = (1 << 9) - 1;

    private ElevatorCabin() {}

    static boolean carries(BitSet load, int panel, int h) {
        return h != 0 && CabinCells.within(h) && load.get(CabinCells.slot(panel, h));
    }

    /** Only the lowest layer can bond directly to a panel. Elsewhere one sticky face suffices. */
    static int connected(int occupied, int adhesive) {
        return connected(occupied, adhesive, 0, 0);
    }

    private static int connected(int occupied, int adhesive, int glue, int joined) {
        int last, load = joined | occupied & (adhesive | glue) & LAYER;
        do {
            last = load;
            load |= occupied & (neighbours(load & adhesive) | neighbours(load) & (adhesive | glue));
        } while (load != last);
        return load;
    }

    private static int layers(int row) {
        return row | row << 9 | row << 18;
    }

    private static int neighbours(int bits) {
        return (bits & layers(0b011011011)) << 1 | (bits & layers(0b110110110)) >>> 1
            | (bits & layers(0b000111111)) << 3 | (bits & layers(0b111111000)) >>> 3
            | bits << 9 | bits >>> 9;
    }

    /** Add exactly the blocks selected by Assembly Glue. A single unsupported selection
     * stops the lift before the first write, including one crossing the edge of a loaded area. */
    private static boolean group(World world, long center, long start, BitSet joined) {
        long[] members = Bonds.group(world, start);
        if (members.length <= 1) return true;
        for (long member : members) {
            int dx = BlockPos.x(member) - BlockPos.x(center);
            int dz = BlockPos.z(member) - BlockPos.z(center);
            int dy = BlockPos.y(member) - BlockPos.y(center);
            int column = CabinCells.column(dx, dz);
            if (column < 0 || !CabinCells.within(dy) || column == 4 && dy > 3) return false;
            joined.set(CabinCells.slot(column, dy));
        }
        return true;
    }

    /** Walk adjacent floor panels and selected flooring. Ordinary landing paving is never a seed. */
    @Nullable static ElevatorDeck find(World world, long pulley, long center) {
        var columns = new BitSet();
        var joined = new BitSet();
        var pending = new ArrayDeque<Integer>();
        for (int bit = 0; bit < 9; bit++) {
            long pos = CabinCells.floor(center, bit);
            String id = Elevators.id(world, pos);
            if (id.isEmpty() || bit != 4 && Elevators.CONTROLS.equals(id)
                    || BlockPos.x(pos) - BlockPos.x(center) != CabinCells.x(bit)
                    || BlockPos.z(pos) - BlockPos.z(center) != CabinCells.z(bit)) return null;
        }
        columns.set(4);
        pending.add(4);
        while (!pending.isEmpty()) {
            int bit = pending.removeFirst();
            long pos = CabinCells.floor(center, bit);
            int cell = CabinCells.slot(bit, 0);
            if (bit == 4 || Elevators.PLATFORM.equals(Elevators.id(world, pos))) {
                var panel = ElevatorStop.at(world, pos);
                if (panel == null || panel.layer != 0
                        || panel.carrier != ElevatorStop.NONE && panel.carrier != pulley) return null;
            }
            if (!joined.get(cell) && !group(world, center, pos, joined))
                return new ElevatorDeck(world, pulley, center, new CabinFloor(columns), null);
            for (var direction : Direction.ALL) {
                if (direction.dy != 0) continue;
                int next = CabinCells.column(CabinCells.x(bit) + direction.dx, CabinCells.z(bit) + direction.dz);
                if (next < 0 || columns.get(next)) continue;
                long floor = CabinCells.floor(center, next);
                if (!joined.get(CabinCells.slot(next, 0))) {
                    if (!Elevators.PLATFORM.equals(Elevators.id(world, floor))) continue;
                    var part = ElevatorStop.at(world, floor);
                    if (part != null && part.layer != 0) continue;
                }
                columns.set(next);
                pending.addLast(next);
            }
        }
        for (int slot = joined.nextSetBit(0); slot >= 0; slot = joined.nextSetBit(slot + 1)) {
            if (!columns.get(CabinCells.column(slot))) return new ElevatorDeck(world, pulley, center, new CabinFloor(columns), null);
        }
        return new ElevatorDeck(world, pulley, center, new CabinFloor(columns), joined);
    }

    private static final String OUTSIDE = "Keep glue within 15 blocks of the controls, aligned with the deck and clear of the cable";
    private static final String DISCONNECTED = "Glue the walls and roof to the deck and centre the anchor above the controls";

    /** Inspect the complete standing and roof space. The cable stays over the central column. */
    @Nullable static String scan(ElevatorDeck deck, int glue, BitSet load) {
        if (deck.joined() == null) return OUTSIDE;
        var world = deck.world();
        var columns = deck.floor().columns();
        var occupied = new BitSet();
        var adhesive = new BitSet();
        var anchors = new BitSet();
        var quick = new BitSet();
        CabinCells.readCore(quick, (long) glue << 9);
        load.or(deck.joined());
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            long floor = CabinCells.floor(deck.center(), bit);
            int bottom = CabinCells.slot(bit, 0);
            occupied.set(bottom);
            load.set(bottom);
            for (int h = 1; h <= 3; h++) {
                long pos = BlockPos.offset(floor, 0, h, 0);
                BlockType type = Elevators.type(world, pos);
                if (type == null || type.isUnknown()) return "Waiting for the cabin to load";
                if (type == BlockType.EMPTY) continue;
                int slot = CabinCells.slot(bit, h);
                String name = Blocks.withoutState(type).getId();
                if (Elevators.PLATFORM.equals(name)) {
                    String source = ElevatorStop.original(world, pos);
                    if (!source.isEmpty()) name = source;
                }
                boolean anchor = ElevatorDeck.ANCHOR.equals(name);
                if (bit == 4 && !anchor || anchor && h != 3) return DISCONNECTED;
                if (anchor) anchors.set(slot);
                if (Elevators.GATE.equals(name)) {
                    if (CabinCells.x(bit) != 0 && CabinCells.z(bit) != 0 || h > 2
                            || h == 2 && !Elevators.GATE.equals(Elevators.id(world, BlockPos.offset(pos, Direction.DOWN))))
                        return DISCONNECTED;
                    load.set(slot);
                }
                occupied.set(slot);
                if (LinearMotion.ADHESIVE.equals(name)) adhesive.set(slot);
                if (h == 1 && (adhesive.get(slot) || quick.get(slot))) load.set(slot);
            }
        }
        if (!extensions(deck, load, occupied)) return OUTSIDE;
        var visited = (BitSet) deck.joined().clone();
        var pending = new ArrayDeque<Integer>();
        for (int slot = load.nextSetBit(0); slot >= 0; slot = load.nextSetBit(slot + 1)) {
            if (!occupied.get(slot)) return DISCONNECTED;
            if (CabinCells.layer(slot) > 0) pending.add(slot);
        }
        while (!pending.isEmpty()) {
            int slot = pending.removeFirst();
            int bit = CabinCells.column(slot), h = CabinCells.layer(slot);
            if (!visited.get(slot)) {
                long pos = BlockPos.offset(CabinCells.floor(deck.center(), bit), 0, h, 0);
                var extra = new BitSet();
                if (!group(world, deck.center(), pos, extra)) return OUTSIDE;
                visited.or(extra);
                extra.andNot(load);
                if (!extensions(deck, extra, occupied)) return OUTSIDE;
                for (int other = extra.nextSetBit(0); other >= 0; other = extra.nextSetBit(other + 1)) {
                    if (!occupied.get(other)) return OUTSIDE;
                    load.set(other);
                    pending.addLast(other);
                }
            }
            for (var direction : Direction.ALL) {
                int column = CabinCells.column(CabinCells.x(bit) + direction.dx, CabinCells.z(bit) + direction.dz);
                int layer = h + direction.dy;
                if (column < 0 || layer < 1 || layer > 3) continue;
                int other = CabinCells.slot(column, layer);
                if (!occupied.get(other) || load.get(other)) continue;
                if (adhesive.get(slot) || adhesive.get(other) || quick.get(other)) {
                    load.set(other);
                    pending.addLast(other);
                }
            }
        }
        quick.and(occupied);
        quick.andNot(load);
        anchors.andNot(load);
        if (!quick.isEmpty() || !anchors.isEmpty()) return DISCONNECTED;
        if (!furniture(deck, load)) return "Include the entire door or furnishing over the moving deck";
        if (load.cardinality() > KineticSettings.current().movingBlocks()) return "Cabin exceeds the moving block limit";
        return null;
    }

    /** Native furniture is bonded at its owner. Record the other spaces separately so
     * collision checks and the rollback cover every cell, while only the owner holds data. */
    private static boolean furniture(ElevatorDeck deck, BitSet load) {
        var world = deck.world();
        var extra = new BitSet();
        for (int slot = load.nextSetBit(0); slot >= 0; slot = load.nextSetBit(slot + 1)) {
            int h = CabinCells.layer(slot);
            if (h == 0) continue;
            long pos = BlockPos.offset(CabinCells.floor(deck.center(), CabinCells.column(slot)), 0, h, 0);
            String name = Elevators.id(world, pos);
            if (!BlockMotion.furniture(name)) continue;
            long root = Blocks.origin(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            int origin = slot(deck, root);
            if (origin < 0 || !load.get(origin) || !name.equals(Elevators.id(world, root))) return false;
            if (root != pos) continue;
            var type = Elevators.type(world, root);
            var rotation = Blocks.rotation(world, BlockPos.x(root), BlockPos.y(root), BlockPos.z(root));
            if (!BlockMotion.collectFurniture(world, root, name, cell -> {
                int id = slot(deck, cell);
                int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
                if (id < 0 || Blocks.origin(world, x, y, z) != root || type != Elevators.type(world, cell)
                    || rotation.index() != Blocks.rotation(world, x, y, z).index()) return false;
                extra.set(id);
                return true;
            })) return false;
        }
        load.or(extra);
        return true;
    }

    private static int slot(ElevatorDeck deck, long pos) {
        int bit = CabinCells.column(BlockPos.x(pos) - BlockPos.x(deck.center()), BlockPos.z(pos) - BlockPos.z(deck.center()));
        int h = BlockPos.y(pos) - BlockPos.y(deck.center());
        if (bit < 0 || !deck.floor().columns().get(bit) || h == 0 || h > 0 && bit == 4 || !CabinCells.within(h)) return -1;
        return CabinCells.slot(bit, h);
    }

    /** Do not annex the roof of the shaft or a landing below the car. Only explicitly
     * bonded cells travel outside the normal three-layer passenger compartment. */
    private static boolean extensions(ElevatorDeck deck, BitSet selected, BitSet occupied) {
        for (int slot = selected.nextSetBit(0); slot >= 0; slot = selected.nextSetBit(slot + 1)) {
            int h = CabinCells.layer(slot);
            if (h >= 0 && h <= 3) continue;
            int column = CabinCells.column(slot);
            if (!deck.floor().columns().get(column)) return false;
            long pos = BlockPos.offset(CabinCells.floor(deck.center(), column), 0, h, 0);
            String name = Elevators.id(deck.world(), pos);
            if (name.isEmpty() || BlockType.EMPTY_KEY.equals(name) || Elevators.GATE.equals(name)
                || ElevatorDeck.ANCHOR.equals(name) || Elevators.CONTROLS.equals(name)) return false;
            occupied.set(slot);
        }
        return true;
    }

    /** A moving floor must have the same solid footprint as its substitute panel. */
    static boolean full(World world, long pos) {
        var boxes = Blocks.boxes(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (boxes.length != 1) return false;
        var b = boxes[0];
        return Math.abs(b.min.x) < 1e-7 && Math.abs(b.min.y) < 1e-7 && Math.abs(b.min.z) < 1e-7
            && Math.abs(b.max.x - 1) < 1e-7 && Math.abs(b.max.y - 1) < 1e-7 && Math.abs(b.max.z - 1) < 1e-7;
    }

    /** A closed single-cell store needs a real panel or a full supporting tile in the moving load. */
    static boolean storage(World world, long pos) {
        var block = Elevators.type(world, pos);
        long floor = BlockPos.offset(pos, Direction.DOWN);
        return BlockMotion.storageCapacity(block) > 0
            && (Elevators.PLATFORM.equals(Elevators.id(world, floor)) || full(world, floor))
            && BlockMotion.storage(world, pos) != null;
    }

    static boolean decoration(World world, long pos) {
        var type = Elevators.type(world, pos);
        return BlockMotion.fixture(type) && BlockMotion.carryable(world, pos);
    }

    /** The cabin gate has a transient shaft link. Powered controls need a full settings snapshot. */
    static boolean movable(World world, long pos) {
        BlockType type = Elevators.type(world, pos);
        return type != null && (!type.hasSupport() || type.shouldIgnoreSupportWhenPlaced())
            && !KineticNetworks.of(world).isSwept(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
            && (Elevators.GATE.equals(Blocks.withoutState(type).getId())
                ? ElevatorStop.at(world, pos) != null
                : MobileWorkshop.head(Blocks.withoutState(type).getId())
                ? BlockMotion.carryable(world, pos) && CabinWorkshop.capture(world, pos, Blocks.withoutState(type).getId()) != null
                : MountedControl.handles(Blocks.withoutState(type).getId())
                ? BlockMotion.carryable(world, pos) && MountedControl.capture(world, pos) != null
                : type.getBlockEntity() == null && Blocks.withoutState(type).getBlockEntity() == null
                    && BlockMotion.movable(world, pos));
    }
}
