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

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** One set of transient cable and cabin props for everyone in a world. */
final class ElevatorView {
    private static final ItemDisplays CABLES = new ItemDisplays();
    private static final ItemDisplays FLOORS = new ItemDisplays();
    private static final ItemDisplays STRANDED = new ItemDisplays();
    private static final ItemStack CABLE = new ItemStack("Kinetic_Elevator_Cable", 1);
    private static final ItemStack END = new ItemStack("Kinetic_Elevator_Cable_End", 1);
    private static final ItemStack PANEL = new ItemStack("Kinetic_Sliding_Elevator_Platform", 1);
    private static final ItemStack CABIN = new ItemStack("Kinetic_Sliding_Elevator_Controls", 1);
    private static final ItemStack UP = new ItemStack("Kinetic_Sliding_Elevator_Controls_Up", 1);
    private static final ItemStack DOWN = new ItemStack("Kinetic_Sliding_Elevator_Controls_Down", 1);

    private final LongOpenHashSet cables = new LongOpenHashSet();
    private final LongOpenHashSet moving = new LongOpenHashSet();
    private final LongOpenHashSet masked = new LongOpenHashSet();
    private final LongOpenHashSet stranded = new LongOpenHashSet();

    private static ItemDisplays.Shown prop(ItemStack stack, long pos, double y) {
        return new ItemDisplays.Shown(stack, new Vector3d(BlockPos.x(pos) + .5, y, BlockPos.z(pos) + .5), 0, 2f);
    }

    void show(ElevatorDeck deck, Elevator drive, boolean clear) {
        World world = deck.world();
        long pulley = deck.pulley();
        double feet = drive.height();
        if (!clear) {
            drive.cableHeight = Double.NaN;
        } else {
            cables.add(pulley);
        }
        // Long stationary cables only need the periodic entity validity check.
        if (clear && (feet != drive.cableHeight || --drive.cableRefresh <= 0)) {
            int count = Math.clamp((int) Math.ceil(BlockPos.y(pulley) - feet - 2), 1, Elevator.RANGE);
            var rope = new ItemDisplays.Shown[count];
            for (int i = 0; i < count; i++) {
                rope[i] = prop(i == 0 ? END : CABLE, pulley, feet + 2.5 + i);
            }
            CABLES.show(world, pulley, rope);
            drive.cableHeight = feet;
            drive.cableRefresh = world.getTps();
        }

        boolean animate = (drive.quarter & 3) != 0 || drive.phase != 0 || drive.velocity > 0;
        var tiles = new ItemDisplays.Shown[Integer.bitCount(deck.mask())];
        int index = 0;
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
            if (ElevatorDeck.height(state(world, pos)) != drive.quarter - BlockPos.y(pos) * 4) {
                continue;
            }
            stop.link = pulley;
            if (animate) {
                masked.add(pos);
                showState(world, pos, ElevatorDeck.sliding(drive.quarter));
                if (stop.carrier != pulley) {
                    stop.carrier = pulley;
                    dirty(world, pos);
                }
                ItemStack cap = heading > 0 ? UP : heading < 0 ? DOWN : CABIN;
                tiles[index++] = prop(bit == 4 ? cap : PANEL, pos, feet - .5);
            } else {
                if (stop.carrier != ElevatorStop.NONE) {
                    stop.carrier = ElevatorStop.NONE;
                    dirty(world, pos);
                }
                String light = drive.floor() != 0 ? "On" : drive.choice() > feet ? "Up" : "Down";
                showState(world, pos, bit == 4 && drive.stops() != 0 ? light : Blocks.DEFAULT_STATE);
            }
        }
        if (animate) {
            FLOORS.show(world, pulley, tiles);
            moving.add(pulley);
        }
    }

    /** Keep a partial floor safe while someone is on it even if its pulley has gone. */
    void finish(World world, long[] parts) {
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
            if (held || height < 4 && BlockMotion.occupied(world, pos)) {
                stranded.add(pos);
                STRANDED.show(world, pos, prop(CONTROLS.equals(id) ? CABIN : PANEL, pos, BlockPos.y(pos) + height * .25 - .5));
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
