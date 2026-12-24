package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.ParkedBlocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.elevator.Elevator.STEPS;
import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** One set of transient cable and cabin props for everyone in a world. */
final class ElevatorView {
    private static final ItemDisplays CABLES = new ItemDisplays();
    private static final ItemDisplays FRAMES = new ItemDisplays();
    private static final ItemDisplays FLOORS = new ItemDisplays();
    private static final ItemDisplays STRANDED = new ItemDisplays();
    private static final ItemStack CABLE = new ItemStack("Kinetic_Elevator_Cable", 1);
    private static final ItemStack END = new ItemStack("Kinetic_Elevator_Cable_End", 1);
    private static final ItemStack PLATE = new ItemStack("Kinetic_Sliding_Elevator_Anchor", 1);
    private static final ItemStack SLING = new ItemStack("Kinetic_Sliding_Elevator_Sling", 1);
    private static final ItemStack WIDE = new ItemStack("Kinetic_Sliding_Elevator_Sling_Wide", 1);
    private static final ItemStack PANEL = new ItemStack("Kinetic_Sliding_Elevator_Platform", 1);
    private static final ItemStack CABIN = new ItemStack("Kinetic_Sliding_Elevator_Controls", 1);
    private static final ItemStack ON = new ItemStack("Kinetic_Sliding_Elevator_Controls_On", 1);
    private static final ItemStack UP = new ItemStack("Kinetic_Sliding_Elevator_Controls_Up", 1);
    private static final ItemStack DOWN = new ItemStack("Kinetic_Sliding_Elevator_Controls_Down", 1);

    private final LongOpenHashSet cables = new LongOpenHashSet();
    private final LongOpenHashSet frames = new LongOpenHashSet();
    private final LongOpenHashSet displayed = new LongOpenHashSet();
    private final LongOpenHashSet masked = new LongOpenHashSet();
    private final LongOpenHashSet stranded = new LongOpenHashSet();
    private final CabinFrames cabinFrames = new CabinFrames();

    private static ItemDisplays.Shown prop(ItemStack stack, long pos, double y) {
        return new ItemDisplays.Shown(stack, new Vector3d(BlockPos.x(pos) + .5, y, BlockPos.z(pos) + .5), 0, 2f);
    }

    /** The roof socket is part of a glued build. Open decks get a matching plate
     * and tension rods for free, including cabins placed before anchors existed. */
    private void suspension(ElevatorDeck deck, Elevator drive, double feet) {
        World world = deck.world();
        long pulley = deck.pulley();
        long socket = BlockPos.offset(deck.center(), 0, 3, 0);
        boolean anchored = ElevatorDeck.ANCHOR.equals(id(world, socket));
        double seat = feet + 2;
        if (!anchored) {
            ItemStack sling = wideFrame(deck, drive) ? WIDE : SLING;
            FRAMES.showVariants(world, pulley, CabinFrames.placed(PLATE, pulley, seat + .5), prop(sling, pulley, feet + 1));
            frames.add(pulley);
        }
        cable(world, pulley, drive, seat);
    }

    void cable(World world, long pulley, Elevator drive, double seat) {
        cables.add(pulley);
        // Long stationary cables only need the periodic entity validity check.
        if (seat != drive.cableHeight || --drive.cableRefresh <= 0) {
            int count = Math.clamp((int) Math.ceil(BlockPos.y(pulley) - seat), 1, Elevator.RANGE);
            var rope = new ItemDisplays.Shown[count];
            for (int i = 0; i < count; i++) {
                rope[i] = prop(i == 0 ? END : CABLE, pulley, seat + .5 + i);
            }
            CABLES.show(world, pulley, rope);
            drive.cableHeight = seat;
            drive.cableRefresh = world.getTps();
        }
    }

    /** Stay inside the center panel on small decks or when the car has walls. */
    private static boolean wideFrame(ElevatorDeck deck, Elevator drive) {
        if (deck.mask() != 0x1ff || drive.bonded > 0) {
            return false;
        }
        if (drive.bonded == 0) {
            return true;
        }
        // A gate or crate in the middle of an edge also belongs to the cabin. Looking at
        // just the corners swaps the sling's width on the first and last ticks of the ride.
        for (int bit = 0; bit < 9; bit++) {
            long panel = ElevatorDeck.panel(deck.center(), bit);
            for (int h = 1; h <= 3; h++) {
                if (!air(deck.world(), BlockPos.x(panel), BlockPos.y(panel) + h, BlockPos.z(panel))) {
                    return false;
                }
            }
        }
        return true;
    }

    void show(ElevatorDeck deck, Elevator drive, boolean clear) {
        World world = deck.world();
        long pulley = deck.pulley();
        double feet = drive.height();
        if (clear) {
            suspension(deck, drive, feet);
        } else {
            drive.cableHeight = Double.NaN;
        }
        boolean animate = drive.locked != 0 || drive.step % STEPS != 0 || drive.phase != 0 || drive.velocity > 0;
        ParkedBlocks parked = null;
        if (animate) {
            cabinFrames.show(deck, drive, masked);
        } else if (ElevatorShift.dock(deck)) {
            // Restore the physical deck first, even when the last substep did not move a cell.
            parked = cabinFrames.park(deck);
        }
        // The moving mesh and its hard contact plane share a continuous height.
        // The backup under the car retains the saved block and step.
        var columns = deck.floor().columns();
        var tiles = animate || parked != null ? new ItemDisplays.Shown[Math.max(9, columns.length())] : null;
        String sliding = deck.support(drive.step);
        int heading = drive.requests.isEmpty() ? 0 : Double.compare(drive.requests.getFirst(), feet);
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            long pos = ElevatorDeck.panel(deck.center(), bit);
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null || stop.layer != 0 || !(bit == 4 ? CONTROLS : PLATFORM).equals(id(world, pos))) {
                continue;
            }
            boolean custom = !stop.original.isEmpty();
            // A still-masked custom tile is either waiting to recover or belongs
            // to another car. Never erase its payload by resetting the panel.
            if (custom && (!animate || stop.carrier != pulley)) continue;
            // A replacement panel may be full height beside a stopped partial floor.
            // Do not change a player's newly placed collision surface under their feet.
            String current = state(world, pos);
            if (ElevatorDeck.height(current) != drive.step - BlockPos.y(pos) * STEPS) {
                continue;
            }
            stop.link = pulley;
            if (animate) {
                if (!sliding.equals(current) && !ElevatorShift.supportState(world, pos, sliding)) {
                    continue;
                }
                masked.add(pos);
                if (stop.carrier != pulley) {
                    stop.carrier = pulley;
                    dirty(world, pos);
                }
                if (custom && cabinFrames.tile(world, pulley, CabinCells.slot(bit, 0), pos, feet - .5, stop)) continue;
                ItemStack cap = heading > 0 ? UP : heading < 0 ? DOWN : CABIN;
                tiles[bit] = CabinFrames.placed(bit == 4 ? cap : PANEL, pos, feet - .5);
            } else {
                if (stop.carrier != ElevatorStop.NONE) {
                    stop.carrier = ElevatorStop.NONE;
                    dirty(world, pos);
                }
                String light = drive.floor() != 0 ? "On" : drive.choice() > feet ? "Up" : "Down";
                String target = bit == 4 && drive.stops() != 0 ? light : Blocks.DEFAULT_STATE;
                if (!target.equals(current) && !ElevatorShift.supportState(world, pos, target)) continue;
                if (parked != null && ParkedBlocks.skin(world, pos) >= 0) {
                    ItemStack cap = switch (target) {
                        case "On" -> ON;
                        case "Up" -> UP;
                        case "Down" -> DOWN;
                        default -> CABIN;
                    };
                    tiles[bit] = CabinFrames.placed(bit == 4 ? cap : PANEL, pos, feet - .5);
                }
            }
        }
        if (tiles != null) {
            FLOORS.showVariants(world, pulley, tiles);
            displayed.add(pulley);
            if (parked != null) {
                for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
                    if (tiles[bit] == null) continue;
                    long pos = ElevatorDeck.panel(deck.center(), bit);
                    parked.add(world, pos, ParkedBlocks.skin(world, pos), FLOORS.live(world, pulley, bit));
                }
            }
        }
    }

    /** Keep a partial floor safe while someone is on it even if its pulley has gone. */
    void finish(World world, long[] parts) {
        for (long pos : parts) {
            if (masked.contains(pos)) continue;
            String shape = state(world, pos);
            if (!shape.startsWith("Sliding")) continue;
            String id = id(world, pos);
            if (!CONTROLS.equals(id) && !PLATFORM.equals(id)) {
                continue;
            }
            var stop = ElevatorStop.at(world, pos);
            if (stop != null && !stop.original.isEmpty()) {
                if (!ElevatorShift.restore(world, pos)) {
                    // A sleeping pulley or occupied support still owns its original
                    // material. Keep it visible until safe restoration is possible.
                    if (shape.startsWith("SlidingRide")) {
                        ElevatorShift.supportState(world, pos, ElevatorDeck.sliding(ElevatorDeck.height(shape)));
                    }
                    double y = strandedCenter(world, pos, stop);
                    if (!cabinFrames.tile(world, pos, -1, pos, y, stop)) {
                        stranded.add(pos);
                        STRANDED.show(world, pos, CabinFrames.placed(PANEL, pos, y));
                    }
                }
                continue;
            }
            int height = ElevatorDeck.height(shape);
            boolean held = stop != null && stop.carrier != ElevatorStop.NONE && hasCabin(world, stop.carrier, pos);
            if (held || height < STEPS && BlockMotion.occupied(world, pos)) {
                if (shape.startsWith("SlidingRide")) ElevatorShift.supportState(world, pos, ElevatorDeck.sliding(height));
                stranded.add(pos);
                double feet = BlockPos.y(pos) + height / (double) STEPS;
                STRANDED.show(world, pos, CabinFrames.placed(CONTROLS.equals(id) ? CABIN : PANEL, pos, feet - .5));
            } else {
                ElevatorShift.supportState(world, pos, Blocks.DEFAULT_STATE);
                if (stop != null && stop.carrier != ElevatorStop.NONE) {
                    stop.carrier = ElevatorStop.NONE;
                    dirty(world, pos);
                }
            }
        }
        cabinFrames.finish(world);
        STRANDED.keep(world, stranded.toLongArray());
        FLOORS.keep(world, displayed.toLongArray());
        FRAMES.keep(world, frames.toLongArray());
        CABLES.keep(world, cables.toLongArray());
    }

    private static double strandedCenter(World world, long pos, ElevatorStop stop) {
        var lift = at(world, stop.carrier);
        int floor = BlockPos.y(pos) - stop.layer;
        if (lift != null && ElevatorDeck.cell(lift.step) == floor) {
            return lift.height() + stop.layer - .5;
        }
        long panel = BlockPos.offset(pos, 0, -stop.layer, 0);
        int height = ElevatorDeck.height(state(world, panel));
        return BlockPos.y(pos) + height / (double) STEPS - .5;
    }

    private static boolean hasCabin(World world, long pulley, long pos) {
        String drum = id(world, pulley);
        if (drum.isEmpty()) {
            return true;
        }
        String panel = id(world, BlockPos.pack(BlockPos.x(pulley), BlockPos.y(pos), BlockPos.z(pulley)));
        return PULLEY.equals(drum) && (panel.isEmpty() || CONTROLS.equals(panel));
    }

    /** A floor slot can hold a dedicated panel mesh or a native building block. */
    static List<String> floors(World world, int x, int y, int z) {
        long pulley = BlockPos.pack(x, y, z);
        var panels = FLOORS.shown(world, x, y, z);
        var ids = new ArrayList<String>(9);
        for (int bit = 0; bit < Math.max(9, panels.size()); bit++) {
            if (bit < panels.size() && panels.get(bit) != null) {
                ids.add(panels.get(bit).getItemId());
            } else {
                var ref = CabinFrames.custom(world, pulley, CabinCells.slot(bit, 0));
                if (ref == null) continue;
                var block = ref.getStore().getComponent(ref, BlockEntity.getComponentType());
                if (block != null) ids.add(block.getBlockTypeKey());
            }
        }
        return ids;
    }
}
