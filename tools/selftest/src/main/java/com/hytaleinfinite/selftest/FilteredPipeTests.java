package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.FluidValves;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Independent lines exercise splitting, a filtered loop, mixed supplies and one-way machine ports. */
record FilteredPipeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String TANK = "Kinetic_Fluid_Tank";
    private static final String SUPPLY = "Kinetic_Creative_Fluid_Tank";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String COG = "Kinetic_Cogwheel";

    int schedule() {
        test.step(0, this::clear);
        test.step(225, this::build);
        test.step(230, this::prime);
        test.step(253, this::selected);
        test.step(272, this::split);
        test.step(302, this::returned);
        test.step(315, this::blocked);
        test.step(343, this::finish);
        test.step(365, this::replaceSample);
        test.step(384, this::passed);
        test.step(390, this::fitWindow);
        test.step(399, this::flowThroughWindow);
        // The deny check holds the pump for nine ticks. Give the open route its original 30 ticks.
        test.step(429, this::removeWindow);
        return 430;
    }

    private void clear() {
        for (int i = 0; i < 12; i++) {
            for (int j = 0; j < 10; j++) {
                for (int h = 0; h < 3; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void place(int i, int j, String block) {
        test.place(x + i, y + 1, z + j, block, UP);
    }

    private void drive(int i, int j, int side, Direction axis) {
        int gx = i + side * axis.dz, gz = j + side * axis.dx;
        test.place(x + i, y + 1, z + j, MechanicalPump.BLOCK, axis);
        test.place(x + gx, y + 1, z + gz, COG, axis);
        test.place(x + gx - axis.dx, y + 1, z + gz - axis.dz, MOTOR, axis);
        // Keep the factory dry until the source selection and filter settings have been applied.
        test.expect(KineticSource.set(world, x + gx - axis.dx, y + 1, z + gz - axis.dz, 0),
            "stop the new motor before priming the filter line");
    }

    private void build() {
        // A finite supply, an intake selector and a tee with one filter on each outlet.
        place(1, 2, TANK);
        place(2, 2, FluidPipe.FILTERED);
        drive(3, 2, -1, EAST);
        place(4, 2, FluidPipe.BLOCK);
        place(5, 2, FluidPipe.FILTERED);
        place(6, 2, "Circuitry_Fluid_Tank");
        place(4, 3, FluidPipe.FILTERED);
        place(4, 4, TANK);

        // A stationary hose has one socket, even when there is no fluid at its nozzle.
        test.expect(Blocks.place(world, x + 1, y + 1, z + 4, HosePulley.BLOCK, RotationTuple.NONE),
            "place a pulley with its coupling facing south");
        place(1, 5, FluidPipe.FILTERED);
        place(2, 4, FluidPipe.FILTERED);

        // A short path and a longer one rejoin before a single tank.
        place(1, 7, SUPPLY);
        drive(2, 7, 1, EAST);
        for (int j = 6; j <= 7; j++) {
            place(3, j, FluidPipe.BLOCK);
            place(4, j, FluidPipe.FILTERED);
            place(5, j, FluidPipe.BLOCK);
        }
        place(6, 7, TANK);

        // Share a pump and valve between two fluids. Both destinations start empty.
        for (int i : new int[]{7, 11}) {
            place(i, 2, SUPPLY);
            place(i, 5, TANK);
        }
        for (int j : new int[]{2, 5}) {
            place(8, j, FluidPipe.FILTERED);
            place(9, j, FluidPipe.BLOCK);
            place(10, j, FluidPipe.FILTERED);
        }
        drive(9, 4, 1, SOUTH);
        place(9, 3, FluidValves.BLOCK);
        test.place(x + 9, y, z + 3, MOTOR, UP);

        place(7, 8, "Kinetic_Item_Drain");
        place(8, 8, FluidPipe.FILTERED);
        drive(9, 8, 1, EAST);
        place(10, 8, FluidPipe.BLOCK);
        place(11, 8, "Kinetic_Spout");
    }

    private FluidPort port(int i, int j) {
        return FluidLookup.find(world, x + i, y + 1, z + j, UP);
    }

    private int amount(int i, int j) {
        return port(i, j).amount();
    }

    private void cycle(int i, int j, int clicks) {
        for (int n = 0; n < clicks; n++) {
            var pipe = FluidPipe.at(world, x + i, y + 1, z + j);
            test.expect(MechanicalPumps.adjust(world, x + i, y + 1, z + j, pipe,
                new BlockHit(UP, 0, 10.0 / 32, 0)), "wrench center advances filter " + i + " " + j);
        }
    }

    private void prime() {
        test.expect("Any48".equals(Blocks.state(world, x + 5, y + 1, z + 2)), "new filter takes any fluid");
        test.expect(!MechanicalPumps.cycleFilter(world, x + 4, y + 1, z + 2), "an ordinary tee rejects a filter click");
        cycle(5, 2, 1);
        cycle(4, 3, 2);
        cycle(1, 5, 1);
        cycle(2, 4, 1);
        cycle(4, 7, 1);
        cycle(4, 6, 2);
        for (int j : new int[]{2, 5}) {
            cycle(8, j, 1);
            cycle(10, j, 2);
        }
        test.expect(port(1, 2).insert("Water", 160, false) == 160, "prime the split");
        KineticTanks.wrench(world, x + 1, y + 1, z + 7);
        KineticTanks.wrench(world, x + 11, y + 1, z + 2);
        if (FluidValves.axis(world, x + 9, y + 1, z + 3).axis() != SOUTH.axis()) {
            FluidValves.turn(world, x + 9, y + 1, z + 3);
        }
        KineticSource.set(world, x + 9, y, z + 3, 64);
        KineticSource.set(world, x + 2, y + 1, z + 1, -32);
        KineticSource.set(world, x + 1, y + 1, z + 8, -32);
        KineticSource.set(world, x + 10, y + 1, z + 3, -32);
        cycle(8, 8, 2);
        var grate = ItemLookup.find(world, x + 7, y + 1, z + 8, UP);
        test.expect(grate != null && grate.insert(new ItemStack(FluidContainers.WATER, 1), false) == 1,
            "load a water canister on the item drain");
        KineticSource.set(world, x + 8, y + 1, z + 9, -64);
    }

    private void selected() {
        test.expect(amount(6, 2) == 160 && amount(4, 4) == 0 && amount(1, 2) == 0,
            "a rejected branch takes none of the budget even with an empty destination");
        test.expect("Lava12".equals(Blocks.state(world, x + 4, y + 1, z + 3)),
            "two uses in the same tick select lava without changing the arms");
        test.expect(Inspector.inspect(world, x + 4, y + 1, z + 3).contains("Fluid filter · Lava"),
            "the probe reports the shared filter setting");
        cycle(4, 3, 1);
        port(1, 2).insert("Water", 128, false);

        int lava = amount(6, 7);
        test.expect(lava > 0 && "Lava".equals(port(6, 7).fluid())
            && Inspector.inspect(world, x + 4, y + 1, z + 6).stream().anyMatch(s -> s.contains("320 mB/s")),
            "lava follows the longer allowed path around the water filter, received " + lava + " "
                + port(6, 7).fluid() + " through " + Inspector.inspect(world, x + 2, y + 1, z + 7)
                + " at " + Inspector.inspect(world, x + 4, y + 1, z + 6));
        cycle(4, 6, 2);
        test.later(8, () -> {
            test.expect(amount(6, 7) == lava, "changing only a filter invalidates the live route");
            cycle(4, 6, 1);
        });

        int water = amount(7, 5), hot = amount(11, 5);
        test.expect(water > 0 && hot > 0 && "Water".equals(port(7, 5).fluid()) && "Lava".equals(port(11, 5).fluid()),
            "two supplies share a valve and reach only their own tanks");
        FluidValves.turn(world, x + 9, y + 1, z + 3);
        test.later(8, () -> {
            test.expect(amount(7, 5) == water && amount(11, 5) == hot, "a disconnected valve cuts both filtered routes");
            cycle(8, 2, 1);
            FluidValves.turn(world, x + 9, y + 1, z + 3);
            test.later(8, () -> test.expect(amount(7, 5) == water && amount(11, 5) > hot,
                "a blocked inlet cannot starve the compatible supply"));
        });
    }

    private void split() {
        test.expect(amount(6, 2) == 224 && amount(4, 4) == 64, "any and water split the second charge evenly");
        cycle(4, 3, 2);
        MechanicalPumps.reverse(world, x + 3, y + 1, z + 2);
        test.expect(FluidLookup.find(world, x + 7, y + 1, z + 8, EAST).amount() == FluidContainers.VOLUME
            && amount(11, 8) == 0, "the wrong filter leaves the whole charge in the drain");
        cycle(8, 8, 2);
    }

    private void returned() {
        test.expect("Water12".equals(Blocks.state(world, x + 1, y + 1, z + 5))
            && "Water0".equals(Blocks.state(world, x + 2, y + 1, z + 4)),
            "a filtered pipe opens opposite the hose socket and leaves its side clear");
        test.expect(amount(6, 2) == 0 && amount(4, 4) == 64 && amount(1, 2) == 224,
            "reversal applies the branch filters to the new sources");
        MechanicalPumps.reverse(world, x + 3, y + 1, z + 2);
        cycle(2, 2, 2);
        cycle(4, 3, 1);
        var pipe = FluidPipe.at(world, x + 5, y + 1, z + 2);
        test.expect(MechanicalPumps.adjust(world, x + 5, y + 1, z + 2, pipe,
            new BlockHit(UP, .45, .18, 0)), "wrench the brass collar to close only that end");
        Blocks.place(world, x + 4, y + 1, z + 7, "air", UP);
        place(4, 7, FluidPipe.BLOCK);
    }

    private void blocked() {
        test.expect(amount(1, 2) == 224 && amount(4, 4) == 64, "a blocked common intake stops delivery");
        test.expect(!MechanicalPumps.cycleFilter(world, x + 4, y + 1, z + 7)
            && Inspector.inspect(world, x + 4, y + 1, z + 7).stream().anyMatch(s -> s.contains("320 mB/s")),
            "replacing a restricted joint with plain pipe restores the short path and rejects a late filter use "
                + Inspector.inspect(world, x + 4, y + 1, z + 7));
        FluidPipe pipe = FluidPipe.at(world, x + 5, y + 1, z + 2);
        var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(pipe, new ExtraInfo()), new ExtraInfo());
        test.expect(!saved.open(EAST) && saved.filter() == FluidPipe.Filter.WATER && pipe.clone().filter() == saved.filter()
            && "Water16".equals(Blocks.state(world, x + 5, y + 1, z + 2)),
            "wrench settings and filter survive cloning and saving together");
        test.expect(MechanicalPumps.adjust(world, x + 5, y + 1, z + 2, pipe, new BlockHit(EAST, .3125, 0, 0))
            && pipe.open(EAST) && pipe.filter() == FluidPipe.Filter.WATER, "wrench the closed cap to reopen it");
        MechanicalPumps.toggle(world, x + 5, y + 1, z + 2, EAST);
        cycle(2, 2, 1);
    }

    private void finish() {
        test.expect(amount(1, 2) == 0 && amount(6, 2) == 0 && amount(4, 4) == 288,
            "reopening the intake delivers all remaining water through the open arm");
        test.expect(FluidLookup.find(world, x + 7, y + 1, z + 8, EAST).amount() == 0
            && amount(11, 8) == FluidContainers.VOLUME && "Water".equals(port(11, 8).fluid()),
            "the water filter passes exactly one charge from the item drain to the spout");
        test.expect(port(4, 4).extract("Water", 288, false) == 288
            && port(1, 2).insert("Tar_Void", 128, false) == 128, "prime a fresh charge for sample filters");
        test.expect(MechanicalPumps.sample(world, x + 2, y + 1, z + 2, "Tar_Void")
            && MechanicalPumps.sample(world, x + 4, y + 1, z + 3, "Tar")
            && !MechanicalPumps.sample(world, x + 4, y + 1, z + 2, "Tar_Void"),
            "only a filter can store a liquid sample");
    }

    private void replaceSample() {
        test.expect(amount(4, 4) == 0 && amount(1, 2) == 128
            && Inspector.inspect(world, x + 2, y + 1, z + 2).contains("Fluid filter · Void Tar")
            && "Sample48".equals(Blocks.state(world, x + 2, y + 1, z + 2)),
            "two distinct samples outside the dial presets never match");
        var pipe = FluidPipe.at(world, x + 2, y + 1, z + 2);
        var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(pipe.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect("Tar_Void".equals(saved.selected()) && MechanicalPumps.sample(world, x + 4, y + 1, z + 3, "Tar_Void"),
            "exact samples survive a clone and reload and can be copied to a live branch");
    }

    private void passed() {
        test.expect(amount(4, 4) == 128 && amount(1, 2) == 0 && "Tar_Void".equals(port(4, 4).fluid()),
            "a matching new sample reopens the route and transfers exactly once");
        cycle(2, 2, 1);
        test.expect("Any".equals(FluidPipe.at(world, x + 2, y + 1, z + 2).selected()),
            "the first center click restores the prior dial setting");
        test.expect(port(4, 4).extract("Tar_Void", 128, false) == 128, "empty the filtered outlet");
        cycle(4, 3, 1);
        place(2, 2, "air");
        place(2, 2, FluidPipe.BLOCK);
        var plain = new HandlingFilter().sample(new ItemStack("Ingredient_Stick", 1));
        var empty = new ItemStack(FluidContainers.EMPTY, 1);
        var liquids = plain.sample(FluidContainers.fill(empty, "Water")).sample(FluidContainers.fill(empty, "Lava"));
        var nested = new HandlingFilter().sample(RoutingTools.write(new ItemStack(Handling.FILTER, 1), liquids));
        test.expect(!MechanicalPumps.sampleList(world, x + 2, y + 1, z + 2, liquids)
            && !MechanicalPumps.sampleList(world, x + 4, y + 1, z + 3, plain)
            && MechanicalPumps.sampleList(world, x + 4, y + 1, z + 3, nested.change(false)),
            "only filtered pipes with liquid samples take a card");
        var valve = FluidPipe.at(world, x + 4, y + 1, z + 3);
        var copy = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(valve.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(!copy.allows("Lava") && !copy.allows("Water") && copy.allows("Milk")
            && copy.selected().startsWith("Deny "), "save a denied list of liquid names including nested samples");
    }

    private void fitWindow() {
        test.expect(!MechanicalPumps.fit(world, x + 4, y + 1, z + 2, FluidPipe.Cover.WINDOW)
            && MechanicalPumps.fit(world, x + 2, y + 1, z + 2, FluidPipe.Cover.WINDOW),
            "only the straight run takes a sight glass");
        test.expect(port(1, 2).insert("Water", 256, false) == 256, "charge the converted sight glass");
    }

    private void flowThroughWindow() {
        var pipe = FluidPipe.at(world, x + 2, y + 1, z + 2);
        var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(pipe.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(amount(1, 2) == 256 && amount(4, 4) == 0, "a denied liquid stays in its source");
        var card = new HandlingFilter().sample(new ItemStack(FluidContainers.WATER, 1))
            .sample(new ItemStack(FluidContainers.LAVA, 1));
        test.expect(MechanicalPumps.sampleList(world, x + 4, y + 1, z + 3, card),
            "switch to an allow list while the pump turns");
        test.later(9, () -> test.expect(saved.cover() == FluidPipe.Cover.WINDOW && amount(4, 4) > 0
            && amount(1, 2) + amount(4, 4) == 256
            && Blocks.state(world, x + 2, y + 1, z + 2).startsWith("Water"),
            "a saved window shows real water flowing through the revised list"));
    }

    private void removeWindow() {
        var valve = FluidPipe.at(world, x + 4, y + 1, z + 3);
        test.expect(valve.allows("Lava") && !valve.allows("Tar"), "the list keeps other liquids out");
        cycle(4, 3, 1);
        test.expect(valve.allows("Tar"), "a center tap clears the card and restores the dial");
        test.expect(amount(4, 4) == 256 && amount(1, 2) == 0
            && MechanicalPumps.fit(world, x + 2, y + 1, z + 2, FluidPipe.Cover.NONE),
            "a fitted run conserves the charge and can be uncased");
        clear();
    }
}
