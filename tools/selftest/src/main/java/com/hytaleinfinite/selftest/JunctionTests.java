package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TrackBeds;
import java.util.Arrays;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Approach the same crossing from two axes, plus a scheduled left-hand departure and return. */
record JunctionTests(SelfTest test, World world, int left, int y, int z) {
    int schedule() {
        for (int gauge = COMPACT; gauge <= WIDE; gauge++) {
            var crossing = new Rig(left + 32 * gauge, gauge);
            var points = new Rig(left + 96 + 32 * gauge, gauge);
            test.step(80 + gauge, crossing::crossing);
            test.step(84 + gauge, points::turnout);
            test.step(91, points::mirror);
            test.step(97, points::leftTrack);
            test.step(105, crossing::startBoth);
            test.step(106, points::send);
            for (int tick = 107; tick <= 280; tick++) {
                test.step(tick, crossing::watch);
                test.step(tick, points::watchPoints);
            }
            test.step(281, crossing::arrived);
            test.step(285, crossing::open);
            test.step(291, crossing::turnSouth);
            for (int tick = 292; tick <= 460; tick++) test.step(tick, crossing::lockJunction);
            test.step(465, crossing::turnWest);
            test.step(645, crossing::close);
            test.step(282, points::returnTrip);
            test.step(445, points::home);
        }
        return 650;
    }

    private final class Rig {
        final int x, gauge;
        final String label;
        final ItemStack wheel;
        final ItemStack copper = new ItemStack("Ingredient_Bar_Copper", 9);
        final ItemStack iron = new ItemStack("Ingredient_Bar_Iron", 11);
        boolean along, across, clash, locked, curved;

        Rig(int x, int gauge) {
            this.x = x;
            this.gauge = gauge;
            label = "junction gauge " + gauge + " · ";
            wheel = new ItemStack(CartWorks.bogie(gauge), 1);
        }

        long p(int dx, int dz) { return pack(x + dx, y, z + dz); }
        Rail at(int dx, int dz) { return Rail.at(world, x + dx, y, z + dz); }
        void use(int dx, int dz, ItemStack item, boolean crouching, RailOrders.Result expected) {
            var hand = new SimpleItemContainer((short) 1);
            if (item != null) hand.setItemStackForSlot((short) 0, item);
            var result = RailOrders.use(world, x + dx, y, z + dz, hand, (short) 0, crouching);
            test.expect(result == expected, label + "expected " + expected + " at " + dx + "/" + dz + ", got " + result);
        }

        void lay(int dx, int dz, Direction facing, int kind) {
            int px = x + dx, pz = z + dz;
            test.place(px, y - 1, pz, "Rock_Stone", UP);
            if (!Blocks.isClear(Blocks.type(world, px, y, pz))) test.place(px, y, pz, "air", UP);
            var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == facing).findFirst().orElseThrow();
            String item = Railways.track(gauge).get(kind);
            test.expect(TrackBeds.canPlace(world, p(dx, dz), item, rotation),
                label + "placement accepts track " + kind + " at " + dx + "/" + dz);
            test.expect(Blocks.place(world, px, y, pz, item, rotation), label + "lay " + item + " at " + dx + "/" + dz);
        }

        void crossing() {
            lay(0, 0, NORTH, CROSSING);
            for (int i = 1; i <= 5; i++) {
                lay(-i, 0, EAST, i == 5 ? STOP : STRAIGHT);
                lay(i, 0, EAST, i == 5 ? POWERED : STRAIGHT);
                lay(0, i, i == 5 ? SOUTH : NORTH, i == 5 ? STOP : STRAIGHT);
                lay(0, -i, NORTH, i == 5 ? POWERED : STRAIGHT);
            }
        }

        void startBoth() {
            use(-4, 0, wheel, true, PARKED);
            use(-4, 0, copper, false, LOADED);
            use(0, 4, wheel, true, PARKED);
            use(0, 4, iron, false, LOADED);
            use(-4, 0, null, false, RELEASED);
            use(0, 4, null, false, RELEASED);
        }

        void watch() {
            if (at(-1, 0).phase() > 0 && at(0, 1).phase() > 0) clash = true;
            var joint = at(0, 0);
            if (!joint.occupied()) return;
            if (copper.equals(joint.cargo()) && joint.heading() == EAST) across = true;
            else if (iron.equals(joint.cargo()) && joint.heading() == NORTH) along = true;
            else clash = true;
        }

        void arrived() {
            test.expect(across && along && !clash && !at(0, 0).occupied(), label + "cross one train at a time on its own axis");
            test.expect(copper.equals(at(5, 0).cargo()) && iron.equals(at(0, -5).cargo())
                && at(5, 0).phase() == 0 && at(0, -5).phase() == 0,
                label + "both separate loads reach their own brakes");
        }

        void open() {
            var rail = at(0, 0);
            test.expect(!rail.junction(), label + "a crossing initially permits through routes only");
            use(0, 0, null, true, FREE_JUNCTION);
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail, new ExtraInfo()), new ExtraInfo());
            test.expect(rail.junction() && rail.clone().junction() && saved.junction(),
                label + "save a crossing with all turns enabled");
            test.expect(RailDispatch.name(world, p(-5, 0), "Hillside") && RailDispatch.name(world, p(0, 5), "Harbour"),
                label + "name the two remaining approaches");
        }

        void turnSouth() {
            test.expect("Junction".equals(Blocks.state(world, x, y, z)), label + "display the four marked exits");
            use(-5, 0, wheel, true, PARKED);
            use(-5, 0, iron, false, LOADED);
            sendTo(-5, 0, "Harbour");
        }

        void lockJunction() {
            if (!locked && at(-1, 0).phase() > 0) {
                use(0, 0, null, true, BUSY);
                locked = true;
            }
            if (at(0, 0).occupied() && at(0, 0).heading() == SOUTH) curved = true;
        }

        void turnWest() {
            test.expect(locked && curved && at(0, 5).parked() && iron.equals(at(0, 5).cargo()),
                label + "the reserved junction takes the scheduled right turn");
            sendTo(0, 5, "Hillside");
        }

        void close() {
            test.expect(at(-5, 0).parked() && at(-5, 0).heading() == WEST && iron.equals(at(-5, 0).cargo())
                && copper.equals(at(5, 0).cargo()) && iron.equals(at(0, -5).cargo()),
                label + "return on a left turn with both straight services intact");
            use(0, 0, null, true, LEVEL_CROSSING);
            test.later(3, () -> test.expect(!at(0, 0).junction() && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z)),
                label + "restore straight-only operation after the train clears"));
        }

        void turnout() {
            lay(0, 0, NORTH, SWITCH);
            for (int i = 1; i <= 4; i++) {
                lay(0, i, NORTH, i == 4 ? STOP : STRAIGHT);
                lay(0, -i, NORTH, STRAIGHT);
            }
        }

        void mirror() {
            use(0, 0, null, true, LEFT);
            use(0, 0, null, true, RIGHT);
            use(0, 0, null, true, LEFT);
        }

        void leftTrack() {
            var rail = at(0, 0);
            test.expect(rail.left() && rail.clone().left()
                && Rail.CODEC.decode(Rail.CODEC.encode(rail, new ExtraInfo()), new ExtraInfo()).left()
                && "Left".equals(Blocks.state(world, x, y, z)), label + "left-hand points survive saving and idle display");
            for (int i = 1; i <= 5; i++) lay(-i, 0, WEST, i == 5 ? STOP : STRAIGHT);
        }

        void send() {
            use(0, 0, null, true, SWITCH_ROOM);
            test.expect(RailDispatch.name(world, p(-5, 0), "West") && RailDispatch.name(world, p(0, 4), "Home"),
                label + "name west and home platforms");
            use(0, 4, wheel, true, PARKED);
            use(0, 4, copper, false, LOADED);
            sendTo(0, 4, "[Ww]*st");
        }

        void sendTo(int dx, int dz, String station) {
            var call = new RailSchedule.Visit(station, RailSchedule.Action.VISIT, 0);
            test.expect(RailDispatch.program(world, p(dx, dz), new RailSchedule(List.of(call), false)),
                label + "program " + station);
            use(dx, dz, null, false, RELEASED);
        }

        void watchPoints() {
            if (!locked && at(0, 1).phase() > 0) {
                use(0, 0, null, true, BUSY);
                locked = true;
            }
            if (at(0, 0).occupied() && "LeftTurn".equals(Blocks.state(world, x, y, z))) curved = true;
        }

        void returnTrip() {
            test.expect(locked && curved && at(-5, 0).parked() && copper.equals(at(-5, 0).cargo()),
                label + "reserve the turnout and follow the scheduled left branch");
            sendTo(-5, 0, "Home");
        }

        void home() {
            test.expect(at(0, 4).parked() && at(0, 4).heading() == SOUTH && copper.equals(at(0, 4).cargo())
                && at(0, 0).left(), label + "trailing move from the left fork returns to the same platform");
        }
    }
}
