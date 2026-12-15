package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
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
    private static final ItemStack UP = new ItemStack("Kinetic_Sliding_Elevator_Controls_Up", 1);
    private static final ItemStack DOWN = new ItemStack("Kinetic_Sliding_Elevator_Controls_Down", 1);

    private final LongOpenHashSet cables = new LongOpenHashSet();
    private final LongOpenHashSet frames = new LongOpenHashSet();
    private final LongOpenHashSet moving = new LongOpenHashSet();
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
            FRAMES.show(world, pulley, prop(PLATE, pulley, seat + .5), prop(sling, pulley, feet + 1));
            frames.add(pulley);
        }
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
        for (int bit = 0; bit < 9; bit += 2) {
            if (bit == 4) {
                continue;
            }
            long corner = ElevatorDeck.panel(deck.center(), bit);
            for (int h = 1; h <= 3; h++) {
                if (!air(deck.world(), BlockPos.x(corner), BlockPos.y(corner) + h, BlockPos.z(corner))) {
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
        if (animate) cabinFrames.show(deck, drive);
        // The moving mesh and rider follow the same continuous height. Only the
        // collision surface is rounded. Each tile keeps its slot across cell changes.
        var tiles = animate ? new ItemDisplays.Shown[9] : null;
        String sliding = ElevatorDeck.sliding(drive.step);
        int heading = drive.requests.isEmpty() ? 0 : Double.compare(drive.requests.getFirst(), feet);
        for (int bit = 0; bit < 9; bit++) {
            if ((deck.mask() & 1 << bit) == 0) {
                continue;
            }
            long pos = ElevatorDeck.panel(deck.center(), bit);
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null || !(bit == 4 ? CONTROLS : PLATFORM).equals(id(world, pos))) {
                continue;
            }
            // A replacement panel may be full height beside a stopped partial floor.
            // Do not change a player's newly placed collision surface under their feet.
            String current = state(world, pos);
            if (ElevatorDeck.height(current) != drive.step - BlockPos.y(pos) * STEPS) {
                continue;
            }
            stop.link = pulley;
            if (animate) {
                if (!sliding.equals(current) && !showState(world, pos, sliding)) {
                    continue;
                }
                masked.add(pos);
                if (stop.carrier != pulley) {
                    stop.carrier = pulley;
                    dirty(world, pos);
                }
                ItemStack cap = heading > 0 ? UP : heading < 0 ? DOWN : CABIN;
                tiles[bit] = prop(bit == 4 ? cap : PANEL, pos, feet - .5);
            } else {
                if (stop.carrier != ElevatorStop.NONE) {
                    stop.carrier = ElevatorStop.NONE;
                    dirty(world, pos);
                }
                String light = drive.floor() != 0 ? "On" : drive.choice() > feet ? "Up" : "Down";
                String target = bit == 4 && drive.stops() != 0 ? light : Blocks.DEFAULT_STATE;
                if (!target.equals(current)) {
                    showState(world, pos, target);
                }
            }
        }
        if (animate) {
            FLOORS.show(world, pulley, tiles);
            moving.add(pulley);
        }
    }

    /** Keep a partial floor safe while someone is on it even if its pulley has gone. */
    void finish(World world, long[] parts) {
        cabinFrames.finish(world);
        for (long pos : parts) {
            if (masked.contains(pos) || !state(world, pos).startsWith("Sliding")) {
                continue;
            }
            String id = id(world, pos);
            if (!CONTROLS.equals(id) && !PLATFORM.equals(id)) {
                continue;
            }
            var stop = ElevatorStop.at(world, pos);
            int height = ElevatorDeck.height(state(world, pos));
            boolean held = stop != null && stop.carrier != ElevatorStop.NONE && hasCabin(world, stop.carrier, pos);
            if (held || height < STEPS && BlockMotion.occupied(world, pos)) {
                stranded.add(pos);
                double feet = BlockPos.y(pos) + height / (double) STEPS;
                STRANDED.show(world, pos, prop(CONTROLS.equals(id) ? CABIN : PANEL, pos, feet - .5));
            } else {
                showState(world, pos, Blocks.DEFAULT_STATE);
                if (stop != null && stop.carrier != ElevatorStop.NONE) {
                    stop.carrier = ElevatorStop.NONE;
                    dirty(world, pos);
                }
            }
        }
        STRANDED.keep(world, stranded.toLongArray());
        FLOORS.keep(world, moving.toLongArray());
        FRAMES.keep(world, frames.toLongArray());
        CABLES.keep(world, cables.toLongArray());
    }

    private static boolean hasCabin(World world, long pulley, long pos) {
        String drum = id(world, pulley);
        if (drum.isEmpty()) {
            return true;
        }
        String panel = id(world, BlockPos.pack(BlockPos.x(pulley), BlockPos.y(pos), BlockPos.z(pulley)));
        return PULLEY.equals(drum) && (panel.isEmpty() || CONTROLS.equals(panel));
    }

    static List<ItemStack> floors(World world, int x, int y, int z) {
        return FLOORS.shown(world, x, y, z).stream().filter(stack -> stack != null).toList();
    }
}
