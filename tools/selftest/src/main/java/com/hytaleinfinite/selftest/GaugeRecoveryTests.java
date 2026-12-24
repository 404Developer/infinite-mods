package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.SteamBoiler;
import com.hytaleinfinite.circuitry.machine.SteamTurbine;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.ui.FuelGeneratorPage;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import org.joml.Vector3i;

/** Recover one selected fluid, including from an automatic input-only connection. */
final class GaugeRecoveryTests {
    private static final short SLOT = 0;

    private static ItemStack tank(String id, int amount) {
        var shell = new ItemStack(PortableTank.SMALL);
        var contents = PortableTank.unpack(shell);
        if (contents.insert(id, amount, false) != amount) throw new AssertionError(id);
        return contents.write(shell);
    }

    private static boolean collect(FluidPort source, SimpleItemContainer items) {
        return FluidContainers.collect(source, items, SLOT, items.getItemStack(SLOT), items);
    }

    static void idle(SelfTest test, FluidProcessor cooler) {
        var bag = new SimpleItemContainer((short) 1);
        var feed = cooler.inlet();
        var pair = new ItemStack(FluidContainers.EMPTY, 2);
        bag.setItemStackForSlot(SLOT, pair);
        test.expect(!feed.canExtract() && feed.extract("Water", 1000, false) == 0
            && !cooler.exchange(bag, SLOT, 0) && bag.getItemStack(SLOT).equals(pair) && feed.amount() == 1000,
            "a full bag refuses a stacked Chiller return without opening the inlet to pipes");
        var spare = new SimpleItemContainer((short) 2);
        spare.setItemStackForSlot(SLOT, pair);
        test.expect(collect(cooler.feedReturn(), spare) && feed.amount() == 0
            && spare.getItemStack(SLOT).getQuantity() == 1 && FluidContainers.empty(spare.getItemStack(SLOT))
            && "Water".equals(FluidContainers.fluid(spare.getItemStack((short) 1)))
            && cooler.exchange(spare, (short) 1, 0) && feed.amount() == 1000,
            "one empty canister stays in the selected slot when a second slot takes the full return");
        bag.setItemStackForSlot(SLOT, new ItemStack(FluidContainers.EMPTY));
        test.expect(cooler.exchange(bag, SLOT, 0) && feed.amount() == 0
            && FluidContainers.WATER.equals(bag.getItemStack(SLOT).getItemId())
            && cooler.exchange(bag, SLOT, 0) && feed.amount() == 1000 && FluidContainers.empty(bag.getItemStack(SLOT)),
            "a single canister makes a lossless round trip through the Chiller feed");
        var lava = tank("Lava", 70);
        bag.setItemStackForSlot(SLOT, lava);
        test.expect(!collect(cooler.feedReturn(), bag) && feed.amount() == 1000 && lava.equals(bag.getItemStack(SLOT)),
            "a selected gauge never pours a different liquid back from the held tank");
        bag.setItemStackForSlot(SLOT, tank("Water", PortableTank.STANDARD - 400));
        test.expect(collect(cooler.feedReturn(), bag) && feed.amount() == 600
            && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == PortableTank.STANDARD,
            "the gauge tops up a compatible partly filled tank only to capacity");
        var empty = new ItemStack(FluidContainers.EMPTY);
        bag.setItemStackForSlot(SLOT, empty);
        test.expect(!cooler.exchange(bag, SLOT, 0) && feed.amount() == 600 && empty.equals(bag.getItemStack(SLOT)),
            "an incomplete canister leaves the rest of the Chiller dose alone");
        bag.setItemStackForSlot(SLOT, new ItemStack(PortableTank.SMALL));
        test.expect(!FluidContainers.collect(cooler.feedReturn(), bag, SLOT, tank("Water", 20), bag)
            && feed.amount() == 600 && collect(cooler.feedReturn(), bag) && feed.amount() == 0
            && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == 600,
            "a stale held tank cannot debit the feed and a fresh one recovers the last 600 mB");
    }

    static void paid(SelfTest test, FluidProcessor machine) {
        var bag = new SimpleItemContainer((short) 1);
        var feed = machine.inlet();
        var fluid = feed.fluid();
        double progress = machine.progressShare();
        long energy = machine.getAmount();
        bag.setItemStackForSlot(SLOT, tank(fluid, 100));
        test.expect(progress > 0 && !collect(machine.feedReturn(), bag) && feed.amount() == 1000
            && feed.insert(fluid, 500, false) == 500 && collect(machine.feedReturn(), bag)
            && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == 600 && feed.amount() == 1000
            && !collect(machine.feedReturn(), bag) && machine.progressShare() == progress && machine.getAmount() == energy,
            "a paid " + fluid + " pass reserves its own dose and returns only surplus");
    }

    static void centrifuge(SelfTest test, PoweredMachine machine, FluidAttachment inlet, FluidPort product) {
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot(SLOT, new ItemStack(FluidContainers.EMPTY));
        test.expect(collect(machine.feedReturn(inlet), bag) && inlet.amount() == 0
            && "Water".equals(FluidContainers.fluid(bag.getItemStack(SLOT)))
            && product.amount() == 1000 && "Biofuel".equals(product.fluid()),
            "the reagent gauge returns Water while leaving the Biofuel product intact");
    }

    static void steam(SelfTest test, SteamTurbine rotor) {
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot(SLOT, new ItemStack(FluidContainers.EMPTY));
        test.expect(rotor.steam().extract("Steam", 1000, false) == 0 && collect(rotor.steamReturn(), bag)
            && "Steam".equals(FluidContainers.fluid(bag.getItemStack(SLOT))) && rotor.steam().amount() == 4572
            && rotor.water().amount() == 25, "the Steam gauge recovers a canister while its pipe remains input-only");
        bag.setItemStackForSlot(SLOT, new ItemStack(PortableTank.SMALL));
        test.expect(collect(rotor.water(), bag) && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == 25
            && rotor.water().amount() == 0 && rotor.steam().amount() == 4572,
            "the Water gauge recovers a single stroke of turbine condensate");
    }

    static void boilers(SelfTest test, FluidPort supply) {
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot(SLOT, new ItemStack(PortableTank.SMALL));
        test.expect(supply != null && supply.amount() == 2000 && collect(supply, bag)
            && supply.amount() == 0 && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == 2000
            && !collect(supply, bag), "one boiler gauge recovers both attached steam charges exactly once");
    }

    static void heating(SelfTest test, FluidPort water, SteamBoiler low, SteamBoiler high) {
        int waiting = low.water().amount() + high.water().amount();
        int reserved = 0;
        for (var jacket : new SteamBoiler[] {low, high}) {
            var data = SteamBoiler.CODEC.encode(jacket, new ExtraInfo()).asDocument();
            if (data.getInt32("Heat").getValue() > 0) reserved++;
        }
        test.expect(water != null && reserved > 0 && water.amount() == waiting - reserved
            && water.extract("Water", Integer.MAX_VALUE, true) == waiting - reserved
            && low.water().amount() + high.water().amount() == waiting && !low.water().canExtract(),
            "the paired Water gauge leaves one mB per partly heated boiler and simulates without draining");
    }

    static void fuels(SelfTest test, CompactGenerator lava, Generator large) {
        var bag = new SimpleItemContainer((short) 1);
        double burning = lava.burning();
        double diesel = large.burning();
        bag.setItemStackForSlot(SLOT, new ItemStack(PortableTank.SMALL));
        test.expect(burning > 0 && lava.fluidAmount() == 0 && !collect(lava.fuelReturn(), bag)
            && lava.fluidPort(null).insert("Lava", 101, false) == 101 && collect(lava.fuelReturn(), bag)
            && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == 101
            && lava.fluidAmount() == 0 && lava.burning() == burning, "the Lava gauge returns waiting fuel only");
        bag.setItemStackForSlot(SLOT, new ItemStack(PortableTank.SMALL));
        test.expect(diesel > 0 && large.liquid().amount() == 0 && !collect(large.liquid(), bag)
            && large.liquid().insert("Diesel", 235, false) == 235 && collect(large.liquid(), bag)
            && PortableTank.unpack(bag.getItemStack(SLOT)).amount() == 235
            && large.liquid().amount() == 0 && large.burning() == diesel, "the Large Generator gauge leaves lit diesel intact");
    }

    /** Visit the live Chiller left by FluidProcessorTests after its ice batch. */
    static void visit(SelfTest test, World world, int ox, int oz, int yard,
                      AdvancedProductionTests workshop, Runnable done) {
        int x = ox + 4, y = 45, z = oz + 25;
        var player = new PretendPlayer();
        player.join();
        test.when(player::hasJoined, 60 * world.getTps(), () -> {
            if (!test.expect(player.hasJoined(), "a player joins to collect a measured feed")) {
                done.run();
                return;
            }
            player.stand(x + .5, y + 1, z + 1.5);
            player.keepUp(true);
            var ref = player.ref().getReference();
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            short slot = bar.getActiveSlot();
            var cooler = FluidProcessors.at(world, x, y, z);
            cooler.setEnergy(0);
            // The earlier automation checks already removed the finished stack.
            cooler.output().setItemStackForSlot(SLOT, new ItemStack("Rock_Ice", 3));
            test.expect(cooler.inlet().insert("Water", 1500, false) == 1500 && !cooler.output().isEmpty(),
                "the finished Chiller has room for a new liquid");
            bar.getInventory().setItemStackForSlot(slot, tank("Water", 50));
            player.open(ProcessingPage.chiller(player.ref(), world, new Vector3i(x, y, z)));
            test.later(5, () -> player.click("CollectFeed"));
            test.later(10, () -> {
                var tank = PortableTank.unpack(bar.getInventory().getItemStack(slot));
                test.expect(tank != null && "Water".equals(tank.fluid()) && tank.amount() == 1550
                    && cooler.inlet().amount() == 0 && !cooler.output().isEmpty(),
                    "clicking the Chiller gauge tops up the active hotbar tank and leaves the ice");
                cooler.inlet().insert("Water", 125, false);
            });
            test.later(15, () -> player.click("CollectFeedLevel"));
            test.later(20, () -> {
                var tank = PortableTank.unpack(bar.getInventory().getItemStack(slot));
                test.expect(tank != null && tank.amount() == 1675 && cooler.inlet().amount() == 0,
                    "clicking the Chiller's blue level reaches the same feed as its lower readout");
                player.dismiss();
                Runnable fuel = () -> lava(test, player, world, new Vector3i(yard + 5, 142, oz + 12),
                    () -> workshop.use(player, done));
                test.later(4, () -> tower(test, player, world, new Vector3i(ox + 11, y, oz + 5),
                    () -> reagent(test, player, world, new Vector3i(ox + 2, 34, oz + 3), fuel)));
            });
        });
    }

    private static void tower(SelfTest test, PretendPlayer player, World world, Vector3i pos, Runnable done) {
        var machine = FluidProcessors.at(world, pos.x, pos.y, pos.z);
        var ref = player.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        player.stand(pos.x + .5, pos.y + 1, pos.z + 1.5);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(PortableTank.SMALL));
        player.open(ProcessingPage.refinery(player.ref(), world, pos));
        test.later(5, () -> player.click("CollectMiddle"));
        test.later(10, () -> {
            var tank = PortableTank.unpack(bar.getInventory().getItemStack(slot));
            test.expect(tank != null && "Naphtha".equals(tank.fluid()) && tank.amount() == 250
                && machine.outlet(1).amount() == 0 && machine.outlet(0).amount() == 500,
                "clicking the middle gauge from the tower base collects only the 250 mB of Naphtha");
            player.dismiss();
            test.later(3, done);
        });
    }

    private static void reagent(SelfTest test, PretendPlayer player, World world, Vector3i pos, Runnable done) {
        var machine = PoweredMachines.at(world, pos.x, pos.y, pos.z);
        var ref = player.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        player.stand(pos.x + .5, pos.y + 1, pos.z + 1.5);
        var water = new ItemStack(FluidContainers.WATER);
        bar.getInventory().setItemStackForSlot(slot, water);
        test.expect(machine.exchange(bar.getInventory(), slot, water, false), "hand fill the live Centrifuge reagent tank");
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(FluidContainers.EMPTY, 2));
        player.open(WorkshopPage.centrifuge(player.ref(), world, pos));
        test.later(5, () -> player.click("CollectFeed"));
        test.later(10, () -> {
            var all = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            var selected = bar.getInventory().getItemStack(slot);
            int filled = 0;
            for (short i = 0; i < all.getCapacity(); i++) {
                var item = all.getItemStack(i);
                if ("Water".equals(FluidContainers.fluid(item))) filled += item.getQuantity();
            }
            var feed = machine.feed(world, pos.x, pos.y, pos.z);
            test.expect((feed == null || feed.inlet().amount() == 0) && filled == 1
                && FluidContainers.empty(selected) && selected.getQuantity() == 1,
                "clicking the reagent gauge leaves one empty selected and adds exactly one full canister");
            player.dismiss();
            test.later(3, done);
        });
    }

    private static void lava(SelfTest test, PretendPlayer player, World world, Vector3i pos, Runnable done) {
        var burner = CompactGenerators.at(world, pos.x, pos.y, pos.z);
        var ref = player.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        player.stand(pos.x + .5, pos.y + 1, pos.z + 1.5);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(PortableTank.SMALL));
        burner.fluidPort(null).insert("Lava", 45, false);
        player.open(FuelGeneratorPage.openLava(player.ref(), world, pos));
        test.later(5, () -> player.click("CollectFuelAmount"));
        test.later(10, () -> {
            var tank = PortableTank.unpack(bar.getInventory().getItemStack(slot));
            test.expect(tank != null && "Lava".equals(tank.fluid()) && tank.amount() == 45 && burner.fluidAmount() == 0,
                "the Lava Generator amount label returns a partial dose");
            burner.fluidPort(null).insert("Lava", 21, false);
        });
        test.later(15, () -> player.click("CollectFuel"));
        test.later(20, () -> {
            var tank = PortableTank.unpack(bar.getInventory().getItemStack(slot));
            test.expect(tank != null && tank.amount() == 66 && burner.fluidAmount() == 0,
                "the Lava Generator level tops up the same portable tank");
            player.dismiss();
            test.later(3, done);
        });
    }
}
