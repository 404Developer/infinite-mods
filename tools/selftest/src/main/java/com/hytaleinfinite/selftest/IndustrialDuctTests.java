package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.duct.ControlStation;
import com.hytaleinfinite.circuitry.duct.DuctDrive;
import com.hytaleinfinite.circuitry.duct.FixtureUse;
import com.hytaleinfinite.circuitry.machine.IndustrialDoors;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.duct.IndustrialDucts.*;

/** Real sided stores, loaded routes, manual controls, signal edges and a player in the doorway. */
record IndustrialDuctTests(SelfTest test, World world, int x, int y, int z) {
    private static final UUID OPERATOR = new UUID(17, 1);
    private static final UUID OTHER = new UUID(17, 2);
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String BATTERY = "Circuitry_Battery";

    int schedule() {
        test.step(0, this::clear);
        test.step(8, this::build);
        test.step(15, this::load);
        test.step(23, () -> {
            test.expect(!at(world, pos(3, 4)).working() && count(2, 4) == 16 && "Connected".equals(state(3, 4))
                && "Connected".equals(state(6, 4)), "duct fan and outlet extend collars but wait for power");
            key(3, 4, UP, false, false, "ALWAYS");
        });
        test.step(27, () -> {
            var sensor = SignalReadings.read(world, x + 3, y, z + 4, SignalReadings.Kind.ACTIVITY);
            test.expect(sensor != null && sensor.level() == 15 && showing(world, pos(3, 4))
                && "Working".equals(state(3, 4)) && count(2, 4) == 16 && count(7, 4) + count(5, 6) == 0,
                "duct preview moves under power while the source owns every bar");
            key(4, 4, SOUTH, true, false, "shut");
        });
        test.step(56, () -> {
            test.expect(count(2, 4) == 16 && count(7, 4) + count(5, 6) == 0
                && !showing(world, pos(3, 4)) && "ConnectedBlocked".equals(state(3, 4)),
                "closing a duct during transit cancels the delivery without taking stock");
            key(4, 4, NORTH, true, false, "open");
            test.expect(energy(2) == 930 && energy(6) == 0, "duct respects import-only source face");
            test.expect(BlockSides.setEnergy(world, x + 2, y, z + 12, EAST, SideMode.EXPORT),
                "allow the duct to draw from the battery");
        });
        test.step(112, this::branch);
        test.step(163, this::isolate);
        test.step(205, this::reset);
        test.step(234, this::checkRoutes);
        rangeLimit();
        exactBatches();
        programs();
        // The earlier door suite counts motor cues world-wide through tick 326.
        int begin = 340;
        test.step(begin, this::doors);
        test.step(begin + 10, this::lock);
        test.step(begin + 23, this::owner);
        test.step(begin + 35, this::invert);
        test.step(begin + 48, this::pulse);
        test.step(begin + 61, () -> {
            span(false);
            switchDoor(true);
        });
        test.step(begin + 73, () -> {
            span(true);
            switchDoor(false);
        });
        test.step(begin + 85, () -> {
            span(true);
            switchDoor(true);
        });
        test.step(begin + 97, () -> {
            span(false);
            switchDoor(false);
            door(true, false, "door3");
            door(false, false, "timed");
        });
        test.step(begin + 109, () -> span(true));
        int finish = begin + 110 + world.getTps() * 4;
        test.step(finish, () -> {
            span(false);
            door(true, false, "door0");
            test.expect(IndustrialDoors.access(world, pos(11, 20)).mode() == 0,
                "restoring high-opens resets every panel");
        });
        return finish + 4;
    }

    private long pos(int i, int k) { return BlockPos.pack(x + i, y, z + k); }
    private String state(int i, int k) { return Blocks.state(world, x + i, y, z + k); }
    private void put(int i, int k, String id, Direction facing) { test.place(x + i, y, z + k, id, facing); }

    private void clear() {
        for (int i = 1; i <= 23; i++) for (int k = 1; k <= 23; k++) {
            for (int j = 4; j >= -1; j--) {
                if (Blocks.type(world, x + i, y + j, z + k) != BlockType.EMPTY) {
                    Blocks.place(world, x + i, y + j, z + k, "air", UP);
                }
            }
        }
    }

    private void build() {
        put(2, 4, CHEST, UP);
        put(3, 4, FAN, EAST);
        put(4, 4, SECTION, EAST);
        // A rotated junction with two equal outlets and a loop on its unused side.
        put(5, 4, FRAME, SOUTH);
        put(5, 3, FRAME, UP);
        put(5, 2, FRAME, UP);
        put(6, 2, FRAME, UP);
        put(6, 3, FRAME, UP);
        put(6, 4, COVER, WEST);
        put(7, 4, CHEST, UP);
        put(5, 5, COVER, SOUTH);
        put(5, 6, CHEST, UP);
        for (int k : new int[]{9, 12}) {
            put(2, k, k == 9 ? TANK : BATTERY, UP);
            put(3, k, FAN, k == 9 ? WEST : EAST);
            put(4, k, SECTION, WEST);
            put(5, k, COVER, EAST);
            put(6, k, k == 9 ? TANK : BATTERY, UP);
        }
        put(3, 10, ControlStation.ID, SOUTH);
        put(10, 10, ControlStation.ID, DOWN);
        put(13, 10, FRAME, WEST);
    }

    private static ItemStack sample(int n) {
        return new ItemStack("Ingredient_Bar_Iron", n).withMetadata("DuctLot", Codec.STRING, "Mill 2");
    }

    private int count(int i, int k) {
        var port = ItemLookup.find(world, x + i, y, z + k, UP);
        if (port == null) return -1;
        var stack = port.extract(64, any -> true, true);
        if (ItemStack.isEmpty(stack)) return 0;
        return stack.equals(sample(stack.getQuantity())) ? stack.getQuantity() : -1;
    }

    private void supply(int n) {
        var source = ItemLookup.find(world, x + 2, y, z + 4, EAST);
        test.expect(source != null && source.insert(sample(n), false) == n, "stock the duct with tagged bars");
    }

    private void exactBatches() {
        test.step(8, () -> {
            put(10, 4, CHEST, UP);
            put(11, 4, FAN, EAST);
            put(12, 4, SECTION, EAST);
            put(13, 4, COVER, WEST);
            put(14, 4, "Circuitry_Item_Filter", EAST);
            put(16, 4, CHEST, UP);
            test.expect(Blocks.place(world, x + 15, y, z + 4, "Kinetic_Filtered_Funnel", GatePlacement.towards(EAST)),
                "install a collecting funnel beyond a filtered duct outlet");
        });
        test.step(18, () -> {
            var from = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 10, y, z + 4).getItemContainer();
            from.setItemStackForSlot((short) 0, sample(3));
            from.setItemStackForSlot((short) 1, sample(8));
            ItemFilter.at(world, x + 14, y, z + 4).remember(sample(1));
            var gate = BeltGate.at(world, x + 15, y, z + 4);
            gate.flow(BeltGate.Flow.COLLECT);
            gate.amount(9);
            if (!gate.exact()) gate.toggleExact();
            key(11, 4, UP, false, false, "ALWAYS");
            int rate = world.getTps();
            test.later(rate, () -> {
                var fan = at(world, pos(11, 4));
                test.expect(!fan.working() && count(16, 4) == 0 && sample(3).equals(from.getItemStack((short) 0))
                        && sample(8).equals(from.getItemStack((short) 1)),
                    "an exact nine-item request exceeds the industrial duct's eight-item budget");
                gate.amount(4);
                boolean[] veto = {false};
                var policy = MachinePermissions.register(c -> {
                    if (c.world() == world && c.kind() == MachinePermissions.Kind.USE && fan.working()
                            && c.x() == x + 16 && c.y() == y && c.z() == z + 4) {
                        veto[0] = true;
                        return MachinePermissions.Decision.DENY;
                    }
                    return MachinePermissions.Decision.PASS;
                });
                test.later(2 * rate, () -> {
                    try (policy) {
                        test.expect(veto[0] && fan.contents().isEmpty() && count(16, 4) == 0
                                && sample(3).equals(from.getItemStack((short) 0)) && sample(8).equals(from.getItemStack((short) 1)),
                            "a receiving chest denial during flight cancels a duct's exact batch without taking any stock");
                    }
                });
            });
            test.later(5 * rate, () -> {
                test.expect(sample(3).equals(from.getItemStack((short) 0)) && ItemStack.isEmpty(from.getItemStack((short) 1))
                        && count(16, 4) == 8 && at(world, pos(11, 4)).contents().isEmpty(),
                    "a released duct skips the short slot and delivers both tagged lots of four");
                gate.amount(3);
            });
            test.later(7 * rate, () -> {
                test.expect(from.isEmpty() && count(16, 4) == 11, "a shorter duct lot delivers the last tagged stack exactly once");
                key(11, 4, UP, false, false, "STOP");
            });
        });
    }

    private void rangeLimit() {
        test.step(12, () -> {
            put(2, 15, CHEST, UP);
            put(3, 15, FAN, EAST);
            for (int i = 4; i < 23; i++) put(i, 15, SECTION, EAST);
            put(23, 15, FRAME, UP);
            for (int k = 14; k > 2; k--) put(23, k, SECTION, NORTH);
            put(23, 2, COVER, SOUTH);
            put(23, 1, CHEST, UP);
        });
        test.step(26, () -> {
            var source = ItemLookup.find(world, x + 2, y, z + 15, EAST);
            test.expect(source != null && source.insert(sample(3), false) == 3, "stock the long duct");
            key(3, 15, UP, false, false, "ALWAYS");
        });
        test.step(62, () -> {
            var fan = at(world, pos(3, 15));
            test.expect(fan != null && fan.status().contains("32 blocks") && !fan.working()
                && count(2, 15) == 3 && count(23, 1) == 0, "duct refuses a 33-step bend without losing stock");
            put(23, 3, "air", UP);
            put(23, 2, "air", UP);
        });
        test.step(69, () -> {
            put(23, 3, COVER, SOUTH);
            put(23, 2, CHEST, UP);
        });
        test.step(79 + 5 * world.getTps(), () -> {
            test.expect(count(2, 15) == 0 && count(23, 2) == 3 && count(23, 1) == 0,
                "shortening the bend to exactly 32 steps restores the duct");
            key(3, 15, UP, false, false, "STOP");
        });
    }

    private long energy(int i) { return EnergyLookup.find(world, x + i, y, z + 12, UP).getAmount(); }

    private void key(int i, int k, Direction face, boolean wrench, boolean crouch, String expected) {
        String result = adjust(world, pos(i, k), face, wrench, crouch);
        test.expect(expected.equals(result), "duct " + i + "/" + k + " selects " + expected + " (got " + result + ")");
    }

    private void load() {
        supply(16);
        var tank = FluidLookup.find(world, x + 2, y, z + 9, EAST);
        test.expect(tank != null && tank.insert("Water", 1375, false) == 1375, "prime reversed fluid duct");
        var battery = EnergyLookup.find(world, x + 2, y, z + 12, UP);
        test.expect(battery != null && battery.insert(930, false) == 930, "prime energy duct");
        key(3, 12, UP, true, false, "FLUID");
        key(3, 12, UP, true, false, "POWER");
        key(3, 12, UP, false, false, "ALWAYS");
        key(3, 9, UP, true, false, "FLUID");
        key(3, 9, UP, true, true, "reverse");
        var d = at(world, pos(3, 9));
        var copy = DuctDrive.CODEC.decode(DuctDrive.CODEC.encode(d, new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.load() == DuctDrive.Load.FLUID && copy.run() == DuctDrive.Run.SIGNAL
            && copy.reversed() && !copy.working() && d.clone().reversed(), "duct codec keeps reverse and profile without a phantom delivery");
        test.expect("switchOn".equals(ControlStation.adjust(world, pos(3, 10), OPERATOR, false, false)),
            "start fluid duct from a wall switch");
    }

    private void branch() {
        test.expect(count(2, 4) == 0 && count(7, 4) == 8 && count(5, 6) == 8,
            "the loop terminates and equal duct branches each get eight matching bars");
        key(5, 4, SOUTH, true, false, "lined");
        test.expect("Panels2".equals(state(5, 4)), "the SOUTH face maps to local UP on the rotated junction");
        supply(8);
        var left = FluidLookup.find(world, x + 2, y, z + 9, EAST);
        var right = FluidLookup.find(world, x + 6, y, z + 9, WEST);
        test.expect(SignalInputs.level(world, x + 3, y, z + 9) == 15 && left.amount() == 0
            && right.amount() == 1375 && "Water".equals(right.fluid()),
            "signal powers a reverse fan and delivers the partial last measure");
        test.expect(energy(2) == 0 && energy(6) == 930, "energy duct conserves every unit through a sided port");
        for (var face : ALL) key(13, 10, face, true, false, "lined");
        test.expect("Panels63".equals(state(13, 10)), "six wrench presses enclose a frame");
        key(13, 10, WEST, true, false, "exposed");
        key(13, 10, DOWN, true, true, "clear");
        test.expect(Blocks.DEFAULT_STATE.equals(state(13, 10)), "crouched wrench retracts all cladding");
    }

    private void isolate() {
        test.expect(count(2, 4) == 0 && count(7, 4) == 16 && count(5, 6) == 8,
            "a fitted panel stops only its branch");
        key(6, 4, WEST, true, false, "shut");
        supply(3);
    }

    private void reset() {
        test.expect(count(2, 4) == 3 && "ConnectedBlocked".equals(state(3, 4))
            && "ConnectedShut".equals(state(6, 4)), "both isolated outlets leave stock untouched");
        key(5, 4, EAST, true, true, "clear");
    }

    private void checkRoutes() {
        test.expect(count(2, 4) == 0 && count(7, 4) == 16 && count(5, 6) == 11,
            "removing the panel restores only the available outlet");
        key(3, 4, UP, false, false, "STOP");
        key(3, 4, UP, false, false, "SIGNAL");
        key(3, 12, UP, false, false, "STOP");
        key(3, 12, UP, true, false, "ITEMS");
        ControlStation.adjust(world, pos(3, 10), OPERATOR, false, false);
    }

    private void station(boolean wrench, boolean crouch, String expected) {
        var value = ControlStation.adjust(world, pos(10, 10), OPERATOR, wrench, crouch);
        test.expect(expected.equals(value), "station selects " + expected + " (got " + value + ")");
    }

    private void programs() {
        int second = world.getTps();
        test.step(30, () -> {
            station(false, true, "level1");
            station(false, true, "level5");
            station(true, false, "switch1");
            station(true, true, "private");
            station(false, false, "switchOn");
            var s = ControlStation.at(world, pos(10, 10));
            var copy = ControlStation.CODEC.decode(ControlStation.CODEC.encode(s, new ExtraInfo()), new ExtraInfo());
            test.expect(copy != null && copy.output() == 5 && copy.secured() && s.clone().output() == 5
                && "LockedOn".equals(state(10, 10)), "station saves its owner, strength and running timer");
            test.expect("denied".equals(ControlStation.adjust(world, pos(10, 10), OTHER, true, true))
                && "denied".equals(ControlStation.adjust(world, pos(10, 10), OTHER, false, false)),
                "a second operator cannot unlock or stop the station");
        });
        test.step(36 + second, () -> {
            test.expect("Locked".equals(state(10, 10)), "the one-second pulse ends under lock");
            station(true, true, "public");
            station(true, false, "switch2");
            station(true, false, "switch3");
            station(false, false, "switchOn");
        });
        test.step(41 + 2 * second, () -> test.expect("Armed".equals(state(10, 10)), "repeat station shows the rest interval"));
        test.step(41 + 4 * second, () -> {
            test.expect(ControlStation.at(world, pos(10, 10)).output() == 5, "repeat station starts its next pulse");
            station(true, false, "switch4");
            station(false, false, "switchOn");
        });
        test.step(41 + 7 * second, () -> {
            var station = ControlStation.at(world, pos(10, 10));
            var encoded = ControlStation.CODEC.encode(station, new ExtraInfo()).asDocument();
            var copy = ControlStation.CODEC.decode(encoded, new ExtraInfo());
            double seconds = encoded.getNumber("Remaining").doubleValue();
            test.expect(station.output() == 5 && copy.output() == 5 && station.clone().output() == 5
                    && encoded.getNumber("Mode").intValue() == 4 && Math.abs(seconds - 1) <= 1.1 / second,
                "four-second switch saves one remaining second at the selected strength · " + seconds);
        });
        test.step(39 + 8 * second, () -> test.expect(ControlStation.at(world, pos(10, 10)).output() == 5,
            "four-second switch holds power through the last interval"));
        test.step(43 + 8 * second, () -> {
            test.expect(ControlStation.at(world, pos(10, 10)).output() == 0 && Blocks.DEFAULT_STATE.equals(state(10, 10)),
                "four-second switch returns to idle on its own");
            station(true, false, "switch0");
        });
    }

    private void doors() {
        for (int i = 8; i <= 12; i++) for (int k = 19; k <= 23; k++) {
            test.place(x + i, y - 1, z + k, "Rock_Stone", UP);
        }
        for (int i = 10; i <= 11; i++) for (int h : new int[]{0, 2}) {
            test.place(x + i, y + h, z + 20, IndustrialDoors.DOOR, UP);
        }
        put(9, 20, ControlStation.ID, UP);
    }

    private void span(boolean open) {
        boolean ok = true;
        for (int i = 10; i <= 11; i++) for (int h : new int[]{0, 2}) {
            String current = Blocks.state(world, x + i, y + h, z + 20);
            ok &= current.startsWith(h == 0 ? "Lower" : "Upper") && current.endsWith(open ? "Open" : "Closed");
        }
        test.expect(ok, "joined access shutter is " + (open ? "open" : "closed") + " at all four bases");
    }

    private void door(boolean wrench, boolean crouch, String expected) {
        String value = IndustrialDoors.operate(world, pos(10, 20), OPERATOR, wrench, crouch);
        test.expect(expected.equals(value), "door control selects " + expected + " (got " + value + ")");
    }

    private void switchDoor(boolean high) {
        test.expect((high ? "switchOn" : "switchOff").equals(ControlStation.adjust(world, pos(9, 20), OPERATOR, false, false)),
            "door station output " + high);
    }

    private void lock() {
        span(false);
        door(true, true, "private");
        long opposite = BlockPos.pack(x + 11, y + 2, z + 20);
        var access = IndustrialDoors.access(world, opposite);
        var codec = IndustrialDoors.Access.CODEC;
        var copy = codec.decode(codec.encode(access, new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.secured() && access.clone().secured() && copy.mode() == 0
            && "denied".equals(IndustrialDoors.operate(world, opposite, OTHER, false, false))
            && "denied".equals(IndustrialDoors.operate(world, opposite, OTHER, true, true)),
            "opposite upper door saves and enforces the same owner");
        switchDoor(true);
    }

    private void owner() {
        span(false);
        test.expect(SignalInputs.level(world, x + 10, y, z + 20) > 0, "secure shutter ignores a live station");
        door(true, false, "unlockFirst");
        door(false, false, "raised");
    }

    private void invert() {
        span(true);
        door(true, true, "public");
        door(true, false, "door1");
    }

    private void pulse() {
        span(false);
        switchDoor(false);
        test.later(6, () -> {
            span(true);
            door(true, false, "door2");
        });
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var station = new Vector3i(x + 9, y, z + 20);
        var header = new Vector3i(x + 11, y + 3, z + 20);
        visitor.stand(x + 10.5, y, z + 22.5);
        test.expect(!FixtureUse.operate(world, store, ref, new Vector3i(x + 3, y, z + 4), true),
            "a remote player cannot reconfigure a duct");
        test.expect(FixtureUse.operate(world, store, ref, station, false), "visitor presses the door station");
        test.later(10, () -> {
            span(true);
            visitor.stand(x + 10.9, y, z + 20.5);
        });
        test.later(16, () -> test.expect(FixtureUse.operate(world, store, ref, station, false),
            "visitor requests closing from inside the doorway"));
        test.later(26, () -> {
            span(true);
            visitor.stand(x + 10.5, y, z + 22.5);
        });
        test.later(36, () -> {
            span(false);
            test.expect(FixtureUse.operate(world, store, ref, header, false),
                "a manual press on the upper filler finds its panel");
        });
        test.later(46, () -> {
            span(true);
            visitor.stand(before.x, before.y, before.z);
            clear();
            then.run();
        });
    }
}
