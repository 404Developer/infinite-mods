package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch.Unit;
import com.hytaleinfinite.kinetic.mixing.Basins;

import static com.hytaleinfinite.api.world.Direction.*;

/** Mixed, partial and non-matching loads through real output faces. */
record ThresholdUnitTests(SelfTest test, World world, int x, int y, int z) {
    private static final String COPPER = "Ingredient_Bar_Copper";
    private ThresholdSwitch at(int offset) { return ThresholdSwitch.at(world, x + offset, y, z + 1); }
    private int power(int offset) { return SignalInputs.level(world, x + offset + 1, y, z + 1); }
    private ItemContainer chest() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z).getItemContainer();
    }
    private void copper(int count) {
        var bar = new ItemStack(COPPER);
        for (short i = 0; i <= 1; i++) {
            int amount = Math.min(count, bar.getItem().getMaxStack());
            chest().setItemStackForSlot(i, amount == 0 ? null : bar.withQuantity(amount));
            count -= amount;
        }
    }
    void schedule() {
        test.step(0, this::clear);
        test.step(242, this::place);
        test.step(248, this::fill);
        test.step(257, this::partial);
        test.step(266, this::high);
        test.step(275, this::hold);
        test.step(284, this::low);
        test.step(293, this::stacks);
        test.step(302, this::last);
        test.step(311, this::clear);
    }
    private void clear() {
        for (int i = 0; i < 10; i++) for (int j = 0; j < 2; j++) Blocks.place(world, x + i, y, z + j, "air", UP);
    }
    private void place() {
        test.place(x, y, z, "Furniture_Crude_Chest_Small", UP);
        test.place(x + 4, y, z, "Circuitry_Fluid_Tank", UP);
        test.place(x + 8, y, z, "Kinetic_Basin", UP);
        for (int i : new int[]{0, 4, 8}) {
            test.place(x + i, y, z + 1, "Kinetic_Threshold_Switch", NORTH);
            test.place(x + i + 1, y, z + 1, "Signals_Display", UP);
        }
    }
    private void fill() {
        copper(9);
        chest().setItemStackForSlot((short) 2, new ItemStack("Ingredient_Stick", 12));
        at(0).configure(5, 10, false, Kind.AUTO, Unit.ITEMS);
        test.expect(at(0).filter(new ItemStack(COPPER)), "set a copper sample for a mixed chest");
        at(4).configure(1, 2, false, Kind.AUTO, Unit.BUCKETS);
        at(4).filter(new ItemStack(LiquidMeasure.WATER));
        FluidLookup.find(world, x + 4, y, z, SOUTH).insert("Water", 1999, false);
        at(8).configure(125, 250, false, Kind.FLUID, Unit.MB);
        at(8).filter(new ItemStack(FluidContainers.LAVA));
        var basin = Basins.at(world, x + 8, y, z);
        basin.fluidPort(SOUTH).insert("Water", 500, false);
    }
    private void partial() {
        test.expect(power(0) == 0 && at(0).reading() != null && at(0).reading().amount() == 9,
            "the chest sees nine matching bars and ignores twelve sticks");
        test.expect(power(4) == 0 && "1.999".equals(at(4).amountText()),
            "one mB below two buckets does not trip a two-bucket limit");
        test.expect(power(8) == 0 && "0".equals(at(8).amountText()), "a lava sample rejects basin water");
        copper(10);
        FluidLookup.find(world, x + 4, y, z, SOUTH).insert("Water", 1, false);
        for (var port : FluidLookup.findAll(world, x + 8, y, z, SOUTH)) {
            if (port.insert("Lava", 250, false) == 250) break;
        }
    }
    private void high() {
        test.expect(power(0) == 15 && power(4) == 15 && power(8) == 15 && "250".equals(at(8).amountText()),
            "inclusive counts across a chest, filled-bucket sample and the second basin input");
        var copy = ThresholdSwitch.CODEC.decode(ThresholdSwitch.CODEC.encode(at(8), new ExtraInfo()), new ExtraInfo());
        test.expect(copy != null && copy.high() == 250 && copy.low() == 125 && copy.unit() == Unit.MB
            && copy.latched() && "Lava".equals(copy.description("en-US")), "absolute units and exact sample survive saving");
        copper(6);
        FluidLookup.find(world, x + 4, y, z, SOUTH).extract("Water", 999, false);
    }
    private void hold() {
        test.expect(power(0) == 15 && power(4) == 15, "item and bucket thresholds hold between their limits");
        copper(5);
        FluidLookup.find(world, x + 4, y, z, SOUTH).extract("Water", 1, false);
    }
    private void low() {
        test.expect(power(0) == 0 && power(4) == 0, "item and bucket limits switch off at equality");
        var filter = new ItemStack(Handling.FILTER);
        test.expect(!at(0).filter(filter) && at(0).filtered(), "a blank card cannot erase a working sample");
        var card = RoutingTools.write(filter, HandlingFilter.read(filter).sample(new ItemStack(COPPER)));
        at(0).configure(0, 1, false, Kind.ITEMS, Unit.STACKS);
        test.expect(at(0).filter(card), "use a completed card without removing it");
        int max = new ItemStack(COPPER).getItem().getMaxStack();
        chest().setItemStackForSlot((short) 0, new ItemStack(COPPER, max / 2));
        chest().setItemStackForSlot((short) 1, new ItemStack(COPPER, max - max / 2));
    }
    private void stacks() {
        test.expect(power(0) == 15 && "1".equals(at(0).amountText()), "two matching half stacks add to one full stack");
        copper(0);
        at(8).configure(0, 1, true, Kind.AUTO, Unit.ITEMS);
        at(8).filter(new ItemStack(COPPER));
        Basins.at(world, x + 8, y, z).insert(new ItemStack("Ingredient_Stick"), false);
    }
    private void last() {
        test.expect(power(0) == 0 && chest().getItemStack((short) 2).getQuantity() == 12,
            "filtered counting never moves or consumes the remaining sticks");
        test.expect(power(8) == 15 && at(8).inverted() && "0".equals(at(8).amountText()),
            "an inverted item filter reads a basin independently of its liquid reservoirs");
    }
}
