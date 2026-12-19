package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.ControllerRail;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;

import static com.hytaleinfinite.api.world.Direction.*;

record ControllerRailTests(SelfTest test, World world, int x, int y, int z) {
    private Rail at(int i) { return Rail.at(world, x + i, y, z); }
    private int level(int i) { return ControllerRail.level(world, BlockPos.pack(x + i, y, z)); }
    private void feed(int i, int value) { Controls.configure(world, x + i, y, z + 1, value); }
    private void flip(int i) {
        test.expect(RailOrders.wrench(world, x + i, y, z, false) == RailOrders.Result.CONTROLLER_FLIPPED,
            "flip controller arrows at " + i);
    }

    void tuning() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, () -> feed(9, 11));
        test.step(22, () -> {
            test.expect(level(4) == 0 && level(5) == 11 && level(13) == 11 && level(14) == 0,
                "the configured controller feed reaches exactly four rails on both sides");
            test.expect("Active".equals(Blocks.state(world, x + 13, y, z))
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 14, y, z)),
                "controller power visuals respect the configured boundary");
            feed(9, 0);
        });
        test.step(32, () -> {
            test.expect(level(5) == 0 && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 13, y, z)),
                "removing a feed clears all affected controller rails");
            clear();
        });
    }

    void schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, () -> {
            feed(1, 3);
            feed(17, 12);
        });
        test.step(17, () -> {
            test.expect(level(2) == 4 && level(9) == 8 && level(16) == 12 && level(18) == 12,
                "two feeds sixteen apart blend to the far edge of each range and round up");
            feed(17, 0);
            feed(9, 11);
        });
        test.step(22, () -> {
            var sample = SignalReadings.read(world, x + 5, y, z, SignalReadings.Kind.AUTO);
            test.expect(level(1) == 3 && level(4) == 6 && level(5) == 7 && level(9) == 11
                && level(17) == 11 && level(18) == 0 && sample != null && sample.level() == 7,
                "two feeds interpolate across eight controller rails with proportional comparator output · "
                + level(1) + "/" + level(4) + "/" + level(5) + "/" + level(9) + "/" + level(17) + "/" + level(18));
            flip(4);
        });
        test.step(25, () -> {
            test.expect(level(3) == 3 && level(4) == 0 && level(5) == 11 && at(4).mode()
                && "Reverse".equals(Blocks.state(world, x + 4, y, z)),
                "reversing one unpowered controller separates both neighbouring feeds");
            feed(4, 8);
        });
        test.step(28, () -> {
            test.expect(level(3) == 3 && level(4) == 8 && level(5) == 11
                && "ReverseActive".equals(Blocks.state(world, x + 4, y, z)),
                "a reversed controller accepts its own feed without passing it to opposing arrows");
            feed(4, 0);
            test.place(x + 14, y, z, "air", UP);
            flip(4);
            feed(1, 0);
            feed(9, 0);
        });
        test.step(32, () -> {
            test.expect(level(5) == 0 && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 5, y, z)), "a depowered controller clears");
            var slot = new SimpleItemContainer((short) 1);
            slot.setItemStackForSlot((short) 0, new ItemStack(CartWorks.bogie(Rail.COMPACT), 1));
            test.expect(RailOrders.use(world, x + 5, y, z, slot, (short) 0, false) == RailOrders.Result.PLACED,
                "place a free-running cart on a brake");
        });
        test.step(39, () -> {
            test.expect(at(5).occupied() && at(5).phase() == 0 && at(5).speed() == 0, "an unpowered controller holds the centre");
            feed(1, 1);
        });
        test.step(45, () -> {
            double expected = KineticSettings.current().railSpeed() / 15.0;
            test.expect(at(5).occupied() && at(5).heading() == EAST && Math.abs(at(5).speed() - expected) < .001,
                "one point of power sets one fifteenth speed · " + at(5).speed() + " expected " + expected);
            feed(9, 1);
            flip(6);
            feed(6, 1);
        });
        test.step(66, () -> {
            boolean reversed = false;
            for (int i = 0; i <= 8; i++) if (at(i).occupied() && at(i).heading() == WEST) reversed = true;
            test.expect(reversed, "the next controller sends the cart back along its approach");
            test.expect(level(13) == 1 && level(15) == 0, "a removed rail breaks conduction across the gap");
            feed(1, 0);
            feed(6, 0);
            feed(9, 0);
        });
        test.step(96, () -> {
            var hand = new SimpleItemContainer((short) 1);
            boolean recovered = false;
            for (int i = 0; i <= 8; i++) if (at(i).occupied()) {
                recovered = RailOrders.use(world, x + i, y, z, hand, (short) 0, true) == RailOrders.Result.RECOVERED;
            }
            test.expect(recovered, "recover the stopped controller bogie before lifting the track");
            clear();
        });
    }

    private void build() {
        var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
        for (int i = 0; i <= 20; i++) {
            test.place(x + i, y - 1, z, "Rock_Stone", UP);
            test.expect(Blocks.place(world, x + i, y, z, Railways.TRACK.get(Rail.CONTROLLER), east), "controller rail " + i);
        }
        for (int i : new int[]{1, 4, 6, 9, 17}) test.place(x + i, y, z + 1, "Kinetic_Analog_Lever", UP);
        for (int gauge : new int[]{Rail.STANDARD, Rail.WIDE}) {
            test.place(x + 3, y, z + 6 * gauge, Railways.track(gauge).get(Rail.CONTROLLER), UP);
            var rail = Rail.at(world, x + 3, y, z + 6 * gauge);
            test.expect(rail != null && rail.gauge() == gauge && rail.kind() == Rail.CONTROLLER, "controller gauge " + gauge);
        }
    }

    private void clear() {
        for (int i = 0; i <= 20; i++) for (int j : new int[]{0, 1, 6, 12}) {
            Blocks.place(world, x + i, y, z + j, "air", UP);
            Blocks.place(world, x + i, y - 1, z + j, "air", UP);
        }
    }
}
