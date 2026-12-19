package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instrument.Mode;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basins;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** Data behind six real links, including frame ordering, physical filters and the pause input. */
record DisplaySourceTests(SelfTest test, World world, int x, int y, int z) {
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String STICK = "Ingredient_Stick";
    int schedule() {
        test.step(0, this::clear);
        test.step(228, this::build);
        test.step(234, this::configure);
        test.step(248, this::read);
        test.step(250, this::send);
        test.step(254, () -> test.expect(at(24).value() == 6
            && Instrument.at(world, x + 24, y, z + 1).output() == 15,
            "six filtered items count as six and briefly pulse the observer"));
        test.step(266, this::filtered);
        test.step(280, this::pause);
        test.step(299, this::resume);
        test.step(309, this::reset);
        test.step(310, () -> {
            mode(24, Mode.PER_MINUTE);
            InstrumentUse.adjust(world, x + 24, y, z + 2, false, null, true);
        });
        int rate = world.getTps();
        for (int i = 0; i < 12; i++) test.step(314 + i * rate, () -> {
            var inlet = ItemLookup.find(world, x + 24, y, z, UP);
            test.expect(inlet != null && inlet.insert(new ItemStack(COPPER), false) == 1, "one delivery per second");
        });
        for (int i = 0; i <= rate; i++) test.step(318 + 10 * rate + i, () ->
            test.expect(at(24).value() == 60, "steady flow stays at 60 items per minute on every tick · " + at(24).value()));
        int end = 324 + 12 * rate;
        test.step(end, this::clear);
        return end + 1;
    }
    private void clear() {
        Blocks.place(world, x + 24, y - 1, z, "air", UP);
        Blocks.place(world, x + 4, y, z - 2, "air", UP);
        for (int i = 0; i <= 24; i++) for (int j = -1; j < 4; j++) Blocks.place(world, x + i, y, z + j, "air", UP);
    }
    private void build() {
        test.place(x, y, z, "Kinetic_Basin", UP);
        test.place(x, y, z + 1, OBSERVER, UP);
        test.place(x + 4, y, z + 1, OBSERVER, UP);
        test.place(x + 4, y, z - 1, "Kinetic_Depot", UP);
        test.place(x + 4, y, z - 2, Handling.EJECTOR, UP);
        test.place(x + 4, y, z, "Kinetic_Depot", UP);
        test.place(x + 8, y, z + 1, CLOCK, UP);
        test.place(x + 12, y, z + 1, "Kinetic_Factory_Gauge", UP);
        test.place(x + 16, y, z + 1, "Kinetic_Creative_Motor", EAST);
        test.place(x + 20, y, z + 1, "Kinetic_Basin", UP);
        test.place(x + 24, y - 1, z, "Furniture_Crude_Chest_Small", UP);
        test.expect(Blocks.place(world, x + 24, y, z, "Kinetic_Filtered_Funnel", GatePlacement.towards(DOWN)),
            "fit a receiving gate for the display");
        test.place(x + 24, y, z + 1, OBSERVER, UP);
        for (int i = 0; i <= 24; i += 4) test.place(x + i, y, z + 2, LINK, UP);
    }
    private Instrument at(int i) { return Instrument.at(world, x + i, y, z + 2); }
    private void mode(int i, Mode mode) {
        test.expect(Instruments.configure(world, x + i, y, z + 2, 15, Instrument.Port.REAR, mode, 0, "", ""),
            "program report " + mode);
    }
    private void configure() {
        var basin = Basins.at(world, x, y, z);
        basin.insert(new ItemStack(COPPER, 6), false);
        basin.insert(new ItemStack(STICK, 3), false);
        Depots.at(world, x + 4, y, z).port(UP).insert(Parcel.seal(List.of(new ItemStack(COPPER)), "North Yard"), false);
        Depots.at(world, x + 4, y, z - 1).port(UP).insert(new ItemStack(STICK), false);
        var spring = ItemLookup.find(world, x + 4, y, z - 2, UP);
        test.expect(spring != null && spring.insert(new ItemStack(COPPER), false) == 1
            && ItemLookup.find(world, x + 4, y, z - 2, SOUTH) == null,
            "load a spring with its closed launching face toward the display");
        KineticSource.set(world, x + 16, y, z + 1, 64);
        for (var port : FluidLookup.findAll(world, x + 20, y, z + 1, SOUTH)) {
            if (port.insert("Water", 500, false) != 0) break;
        }
        for (var port : FluidLookup.findAll(world, x + 20, y, z + 1, SOUTH)) {
            if (port.insert("Lava", 250, false) != 0) break;
        }
        mode(0, Mode.ITEM_LIST);
        mode(4, Mode.ADDRESS);
        mode(8, Mode.STOPWATCH);
        mode(12, Mode.GAUGE);
        mode(16, Mode.CAPACITY);
        mode(20, Mode.FLUID_LIST);
        InstrumentUse.adjust(world, x + 24, y, z + 1, false, new ItemStack(COPPER), false);
        mode(24, Mode.PASSED);
    }
    private void send() {
        test.expect(at(24).value() == 0, "simulating a transfer never increments the count");
        var inlet = ItemLookup.find(world, x + 24, y, z, UP);
        test.expect(inlet != null && inlet.insert(new ItemStack(COPPER, 6), false) == 6,
            "deliver a batch past the smart observer");
    }
    private void read() {
        var inlet = ItemLookup.find(world, x + 24, y, z, UP);
        test.expect(inlet != null && inlet.insert(new ItemStack(COPPER, 6), true) == 6, "preview the funnel batch");
        test.expect(at(0).value() == 9 && at(0).text().startsWith("6 ") && at(0).text().contains("|3 "),
            "the stock list sees the basin behind the observer and sorts by count · " + at(0).text());
        test.expect("NORTH YARD".equals(at(4).text()), "the observer relays the actual parcel address from the first depot · " + at(4).text());
        test.expect(at(12).text().startsWith("NO ITEM|0/"), "an unset factory gauge reports its target and status");
        test.expect(at(16).value() > 0, "read the creative motor's stress capacity");
        test.expect(at(20).value() == 750 && at(20).text().equals("500MB WATER|250MB LAVA"),
            "the fluid list shows each input separately · " + at(20).text());
        var card = new ItemStack(Handling.FILTER);
        InstrumentUse.adjust(world, x, y, z + 1, false, RoutingTools.write(card,
            HandlingFilter.read(card).sample(new ItemStack(STICK))), false);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(COPPER));
        var gauge = StockMarket.at(world, x + 12, y, z + 1);
        gauge.act(world, x + 12, y, z + 1, hand, (short) 0, java.util.UUID.randomUUID(), "Sample", gauge.quote());
        mode(12, Mode.GAUGE_ROW);
        mode(4, Mode.NAMES);
        mode(16, Mode.STRESS_BAR);
    }
    private void filtered() {
        test.expect(Instrument.at(world, x + 24, y, z + 1).output() == 0, "the four-step funnel pulse expires");
        var inlet = ItemLookup.find(world, x + 24, y, z, UP);
        test.expect(inlet != null && inlet.insert(new ItemStack(STICK, 3), false) == 3, "pass a nonmatching batch");
        mode(24, Mode.PER_MINUTE);
        test.expect(at(0).value() == 3 && at(0).text().startsWith("3 ") && !at(0).text().contains("|"),
            "a filter card restricts a stock list to the three sticks");
        test.expect(at(4).text().split("[|]").length == 3 && at(4).value() == 3,
            "the same observer reads past two depots to the loaded spring · " + at(4).text());
        test.expect(at(16).text().contains("........") && at(16).value() == 0, "an idle stress bar has eight empty cells");
        test.expect(at(12).value() == 0 && at(12).text().startsWith("0 LOW ") && at(12).text().contains("COPPER")
            && !at(12).text().contains("|"), "compact gauge reports fit one row · " + at(12).text());
        InstrumentUse.adjust(world, x + 4, y, z + 1, false, Parcel.tune(new ItemStack(Parcel.TAG), "N* Yard"), false);
        mode(0, Mode.ITEMS);
        mode(16, Mode.FREE);
    }
    private void pause() {
        test.expect(at(4).value() == 1 && !at(4).text().contains("|"),
            "the address filter on an observer counts only the matching parcel along the entire row");
        test.expect(at(24).value() > 0, "a nonzero average is reported per minute");
        mode(24, Mode.PER_HOUR);
        test.later(7, () -> {
            test.expect(at(24).value() >= 3600, "scale a short count to items per hour");
            mode(24, Mode.PER_SECOND);
        });
        test.later(15, () -> {
            test.expect(at(24).value() > 0 && at(24).value() <= 6, "report current items per second");
            mode(24, Mode.PASSED);
        });
        test.expect(at(0).value() == 3 && at(16).value() > 0, "filtered plain counts and available stress");
        test.expect(at(8).value() >= 1 && at(8).text().startsWith("00:00:"), "a clock drives a seconds timer");
        test.place(x + 8, y, z + 3, "Signals_Constant", UP);
        test.later(5, () -> {
            long paused = at(8).value();
            test.later(11, () -> test.expect(at(8).value() == paused, "the opposite face freezes a display report"));
        });
    }
    private void resume() { Blocks.place(world, x + 8, y, z + 3, "air", UP); }
    private void reset() {
        test.expect(at(8).value() == 0, "releasing the pause signal resets elapsed time");
        test.expect(at(24).value() == 6, "switching rate units preserves totals and ignores the rejected item type");
    }
}
