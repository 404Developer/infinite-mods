package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.IndustrialStorageTests.charged;
import static com.hytaleinfinite.selftest.IndustrialStorageTests.saved;

/** Two parallel three-pipe runs, each with a second, deliberately cut outlet behind its source. */
record StorageFlowTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FLUID = "Circuitry_Fluid_Pipe", ITEM = "Circuitry_Item_Pipe";
    // Each load takes multiple normal transfers, including a final partial transfer.
    private static final int WATER = 1_250, BARS = 13;

    void schedule() {
        test.step(6, this::build);
        test.step(13, this::stock);
        test.step(24, this::start);
        test.step(50, this::delivered);
        test.step(62, this::reverse);
        test.step(86, this::selectPipeEnds);
        test.step(112, this::finish);
    }

    private void place(int dx, String id) {
        test.place(x + dx, y, z, id, UP);
    }

    private void build() {
        place(2, PortableTank.SMALL);
        place(3, FLUID);
        place(4, PortableTank.LARGE);
        for (int i = 5; i <= 7; i++) place(i, FLUID);
        place(8, PortableTank.SMALL);

        place(10, BulkStore.SMALL);
        place(11, ITEM);
        place(12, CarryCase.ITEM);
        for (int i = 13; i <= 15; i++) place(i, ITEM);
        place(16, BulkStore.LARGE);

        place(19, CarryCase.ITEM);
        test.place(x + 20, y, z, "Circuitry_Item_Filter", WEST);
        place(21, ITEM);
        place(22, CarryCase.ITEM);
        place(23, ITEM);
        place(24, CarryCase.ITEM);
    }

    private PortableTank tank(int dx) { return PortableTank.at(world, x + dx, y, z); }
    private CarryCase tray(int dx) { return CarryCase.at(world, x + dx, y, z); }
    private BulkStore bulk(int dx) { return BulkStore.at(world, x + dx, y, z); }
    private FluidPipe fluid(int dx) { return FluidPipe.at(world, x + dx, y, z); }
    private ItemPipe item(int dx) { return ItemPipe.at(world, x + dx, y, z); }

    private void end(int dx, Direction side, String key) {
        String result = TransportTests.wrenchFromAbove(world, x + dx, y, z, side, .1);
        test.expect(key.equals(result), "pipe " + dx + " " + side + " expected " + key + ", got " + result);
    }

    private void wrench(int dx, SideMode mode) {
        var status = StorageUse.adjust(world, x + dx, y, z);
        test.expect(status != null && StorageUse.flow(world, x + dx, y, z) == mode,
            "one storage click at " + dx + " selects " + mode);
    }

    private void checkMarker(int dx, Direction side) {
        var lines = Inspector.inspect(world, x + dx, y, z);
        test.expect("Pull48".equals(Blocks.state(world, x + dx, y, z))
                && lines.stream().anyMatch(line -> line.contains(side.name())),
            "straight pipe " + dx + " marks extraction and the Probe names " + side);
    }

    private void stock() {
        end(3, EAST, "circuitry.fluidRouting.pull");
        end(3, EAST, "circuitry.routing.closed");
        end(11, EAST, "circuitry.routing.pull");
        end(11, EAST, "circuitry.routing.closed");
        test.expect(tank(4).insert("Water", WATER, false) == WATER && tray(12).insert(charged(BARS), false) == BARS
                && bulk(16).toggleLock(charged(1)), "stock both sources and reserve the exact bulk variant");
        var filter = ItemFilter.at(world, x + 20, y, z);
        filter.configure(false, true, false);
        test.expect(filter.remember(charged(1)) && tray(19).insert(new ItemStack("Ingredient_Bar_Iron", 3), false) == 3
                && tray(19).insert(charged(5), false) == 5, "stock matching and mismatched filter variants");
    }

    private void cargo(boolean atSource, String stage) {
        var full = tank(atSource ? 4 : 8);
        var empty = tank(atSource ? 8 : 4);
        test.expect(full.amount() == WATER && "Water".equals(full.fluid()) && empty.amount() == 0
                && tank(2).amount() == 0, stage + " conserves the water and bypasses the cut outlet");
        var contents = Containers.stacks(tray(12).items());
        test.expect((atSource ? contents.equals(List.of(charged(BARS))) : contents.isEmpty())
                && bulk(16).count() == (atSource ? 0 : BARS) && bulk(16).locked() && charged(1).equals(bulk(16).sample())
                && bulk(10).count() == 0, stage + " conserves the exact bars, lock and empty cut branch");
    }

    private void start() {
        cargo(true, "idle pipes");
        test.expect(!fluid(5).pulls(WEST) && !item(13).pulls(WEST) && tank(4).valve() == SideMode.BOTH
                && tray(12).automation() == SideMode.BOTH, "fresh delivery ends leave both stocked containers idle");
        wrench(4, SideMode.EXPORT);
        wrench(12, SideMode.EXPORT);
        wrench(19, SideMode.EXPORT);
    }

    private void delivered() {
        cargo(false, "container output");
        checkMarker(5, WEST);
        checkMarker(13, WEST);
        test.expect(fluid(5).pulls(WEST) && item(13).pulls(WEST) && !fluid(7).pulls(EAST) && !item(15).pulls(EAST)
                && tank(8).valve() == SideMode.BOTH && bulk(16).automation() == SideMode.BOTH,
            "one source click changes only its own open connections");
        test.expect(saved(PortableTank.CODEC, tank(4)).valve() == SideMode.EXPORT
                && saved(CarryCase.CODEC, tray(12)).automation() == SideMode.EXPORT
                && !saved(FluidPipe.CODEC, fluid(5)).pulls(WEST) && !saved(ItemPipe.CODEC, item(13)).pulls(WEST),
            "saved source overrides leave local delivery settings intact");
        test.expect(item(21).pulls(WEST) && !item(23).pulls(WEST) && tray(24).used() == 0
                && Containers.stacks(tray(19).items()).equals(List.of(new ItemStack("Ingredient_Bar_Iron", 3)))
                && Containers.stacks(tray(22).items()).equals(List.of(charged(5))),
            "storage output reaches through a filter and moves only the matching metadata");
        wrench(19, SideMode.IMPORT);
        wrench(19, SideMode.OFF);
        wrench(8, SideMode.EXPORT);
        wrench(16, SideMode.EXPORT);
    }

    private void reverse() {
        cargo(false, "two output-only stores");
        test.expect(fluid(5).pulls(WEST) && fluid(7).pulls(EAST) && item(13).pulls(WEST) && item(15).pulls(EAST),
            "opposed outputs stay independent without bouncing cargo");
        end(21, WEST, "circuitry.routing.sealed");
        test.expect(tray(19).automation() == SideMode.OFF && tray(22).automation() == SideMode.BOTH && !item(21).pulls(EAST),
            "a sealed filtered case cannot redirect a wrench click onto its receiver");
        wrench(22, SideMode.EXPORT);
        wrench(4, SideMode.IMPORT);
        wrench(12, SideMode.IMPORT);
    }

    private void selectPipeEnds() {
        cargo(true, "reversed storage");
        checkMarker(7, EAST);
        checkMarker(15, EAST);
        test.expect(!fluid(5).pulls(WEST) && !item(13).pulls(WEST) && !bulk(16).overflow()
                && "Pipe48".equals(Blocks.state(world, x + 5, y, z)) && "Pipe48".equals(Blocks.state(world, x + 13, y, z))
                && saved(BulkStore.CODEC, bulk(16)).automation() == SideMode.EXPORT,
            "bulk export survives a complete drain and does not toggle overflow");
        test.expect(item(21).pulls(EAST) && item(23).pulls(WEST) && tray(22).used() == 0
                && Containers.stacks(tray(24).items()).equals(List.of(charged(5))),
            "one case click supplies both open ends and sends the cargo once to the available receiver");
        end(21, EAST, "circuitry.routing.closed");
        wrench(8, SideMode.IMPORT);
        wrench(16, SideMode.IMPORT);
        end(5, WEST, "circuitry.routing.storagePull");
        end(13, WEST, "circuitry.routing.storagePull");
    }

    private void finish() {
        cargo(false, "one pipe click on input-only storage");
        test.expect(tank(4).valve() == SideMode.BOTH && tray(12).automation() == SideMode.BOTH
                && tank(8).valve() == SideMode.IMPORT && bulk(16).automation() == SideMode.IMPORT
                && saved(FluidPipe.CODEC, fluid(5)).pulls(WEST) && saved(ItemPipe.CODEC, item(13)).pulls(WEST),
            "pipe takeover saves only the selected pulls and preserves opposite inputs");
        test.expect(!fluid(3).open(EAST) && !item(11).open(EAST) && !saved(FluidPipe.CODEC, fluid(3)).open(EAST)
                && !saved(ItemPipe.CODEC, item(11)).open(EAST) && fluid(3).open(WEST) && item(11).open(WEST),
            "the disconnected ends stay cut through every storage change and save");
        test.expect(!item(21).open(EAST) && item(23).pulls(WEST) && tray(22).automation() == SideMode.EXPORT,
            "cutting one active output leaves the second branch and the case setting alone");
        for (int dx : new int[]{3, 5, 6, 7, 11, 13, 14, 15, 21, 23}) place(dx, "air");
    }
}
