package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.fluid.TankUse;
import java.util.ArrayList;
import java.util.List;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Exercise the same three trays through a real page, a pipe port, save/load and removal. */
record TankExchangeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MILK = "MosshornMilk";

    void run(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        player.stand(x + .5, y + 1, z + 2.5);
        test.place(x, y, z, FluidTank.BLOCK, UP);
        test.place(x + 1, y, z, ChargeStations.ID, UP);
        for (int h = 0; h < 2; h++) {
            test.place(x + 2, y + h, z, KineticTank.CREATIVE, UP);
            test.place(x + 4, y + h, z, FluidTank.BLOCK, UP);
        }
        line(y + 4, FluidTank.BLOCK);
        line(y + 6, KineticTank.CREATIVE);
        learningLine(y + 8);
        test.later(3, this::fullness);
        test.later(4, () -> new PackExchangeTests(test, world, x, y, z).run(player));
        test.later(9, () -> fixed(player, visit));
    }

    /** Verify the real tank and its comparator across the first and last mB on each side. */
    private void fullness() {
        var tank = FluidTank.at(world, x, y, z);
        var inlet = FluidLookup.find(world, x, y, z, UP);
        int capacity = FluidTank.CAPACITY;
        for (int target : new int[]{0, 1, 37, capacity / 2, capacity - 1, capacity}) {
            if (target > inlet.amount()) inlet.insert(MILK, target - inlet.amount(), false);
            var direct = SignalReadings.read(world, x, y, z, SignalReadings.Kind.FLUID);
            var auto = SignalReadings.read(world, x, y, z, SignalReadings.Kind.AUTO);
            int expected = target == 0 ? 0 : 1 + target * 14 / capacity;
            test.expect(direct != null && direct.equals(auto) && direct.amount() == target && direct.capacity() == capacity
                    && direct.level() == expected, "stationary tank " + target + " mB reads " + expected + "/15 on both meters");
            boolean all = true;
            for (var face : Direction.ALL) {
                var port = FluidLookup.find(world, x, y, z, face);
                all &= port != null && port.amount() == target && port.capacity() == capacity
                    && port.extract(MILK, capacity, true) == target && port.insert(MILK, capacity, true) == capacity - target
                    && (target == 0 || MILK.equals(port.fluid()) && port.insert("Water", 1, false) == 0);
            }
            test.expect(all && inlet.amount() == target, "the six tank faces share exactly " + target + " mB without mixing");
        }
        var saved = FluidTank.CODEC.decode(FluidTank.CODEC.encode(tank, new ExtraInfo()), new ExtraInfo());
        var carried = TankItems.contents(TankItems.packed(new ItemStack(FluidTank.BLOCK), (FluidStore) tank.fluidPort(null)));
        test.expect(saved.fluidPort(null).amount() == capacity && MILK.equals(saved.fluidPort(null).fluid())
            && carried != null && carried.amount() == capacity && MILK.equals(carried.fluid())
            && inlet.extract(MILK, capacity, false) == capacity && inlet.amount() == 0,
            "the stationary tank saves and carries the same labelled liquid without leaking it across faces");
    }

    private void learningLine(int row) {
        test.place(x, row, z, FluidTank.BLOCK, UP);
        test.place(x + 1, row, z, "Circuitry_Fluid_Pipe", UP);
        test.place(x + 2, row, z, KineticTank.CREATIVE, UP);
        test.later(5, () -> {
            var source = FluidLookup.find(world, x, row, z, EAST);
            var tank = FluidLookup.find(world, x + 2, row, z, WEST);
            test.expect(KineticTanks.wrench(world, x + 2, row, z) && KineticTanks.wrench(world, x + 2, row, z)
                    && KineticTanks.wrench(world, x + 2, row, z, true)
                    && tank != null && !tank.canExtract() && tank.amount() == 0
                    && source != null && source.insert("Biofuel", 121, false) == 121
                    && "circuitry.fluidRouting.pull".equals(PipeInteraction.adjust(world,
                        x + 1, row, z, new BlockHit(WEST, -.45, 0, 0))),
                "feed the waiting creative inlet from a real Fluid Pipe");
        });
        test.later(44, () -> {
            var source = FluidLookup.find(world, x, row, z, EAST);
            var tank = FluidLookup.find(world, x + 2, row, z, WEST);
            var reading = SignalReadings.read(world, x + 2, row, z, SignalReadings.Kind.FLUID);
            test.expect(source != null && source.amount() == 0 && tank != null && "Biofuel".equals(tank.fluid())
                    && reading != null && reading.level() == 15 && tank.extract("Biofuel", 8100, false) == 8100,
                "the first 121 mB through a pipe powers a full creative Biofuel supply and meter");
            for (int i = 0; i < 3; i++) test.place(x + i, row, z, "air", UP);
        });
    }

    private void line(int row, String tank) {
        test.place(x, row, z, "Furniture_Crude_Chest_Small", UP);
        test.place(x + 2, row, z, tank, UP);
        test.place(x + 4, row, z, "Furniture_Crude_Chest_Small", UP);
        test.place(x + 1, row, z, "Circuitry_Item_Pipe", UP);
        test.place(x + 3, row, z, "Circuitry_Item_Pipe", UP);
        test.later(5, () -> {
            var source = ItemLookup.find(world, x, row, z, EAST);
            var liquid = FluidLookup.find(world, x + 2, row, z, UP);
            boolean creative = tank.equals(KineticTank.CREATIVE);
            var hit = new BlockHit(WEST, -.45, 0, 0);
            test.expect(source != null && source.insert(new ItemStack(FluidContainers.EMPTY, 2), false) == 2
                    && liquid != null && (creative || liquid.insert("Water", 2_037, false) == 2_037)
                    && "circuitry.routing.pull".equals(PipeInteraction.adjust(world, x + 1, row, z, hit))
                    && "circuitry.routing.pull".equals(PipeInteraction.adjust(world, x + 3, row, z, hit)),
                "start two separate Item Pipes to supply and collect at " + tank);
        });
        test.later(44, () -> {
            var target = ItemLookup.find(world, x + 4, row, z, WEST);
            var liquid = FluidLookup.find(world, x + 2, row, z, UP);
            test.expect(target != null && new ItemStack(FluidContainers.WATER, 2).equals(target.extract(8, any -> true, false))
                    && liquid != null && liquid.amount() == (tank.equals(KineticTank.CREATIVE) ? liquid.capacity() : 37),
                "unattended pipes fill a stack from " + tank + " and deliver it to the other chest");
            for (int i = 0; i < 5; i++) test.place(x + i, row, z, "air", UP);
        });
    }

    private void fixed(PretendPlayer player, StorageScreenTests.Visit visit) {
        var ref = player.ref().getReference();
        var pos = new Vector3i(x, y, z);
        var tank = FluidLookup.find(world, x, y, z, EAST);
        var items = ItemLookup.find(world, x, y, z, UP);
        var empty = new ItemStack(FluidContainers.EMPTY);
        var sample = FluidContainers.fill(empty, MILK);
        if (!test.expect(items != null && tank != null && StorageUse.use(world, ref, pos, true) && !player.hasPage()
                && StorageUse.use(world, ref, pos, false) && player.hasPage(),
                "empty-hand Use opens the stationary tank and crouched inspection keeps the page closed")) {
            cleanup(visit);
            return;
        }
        visit.give(2, empty.withQuantity(2));
        test.expect(tank.insert(MILK, 2_037, false) == 2_037 && items.insert(new ItemStack("Ingredient_Stick"), true) == 0
                && items.insert(empty, true) == 1 && items.extract(1, any -> true, false) == null
                && items.canInsertAll(List.of(empty, sample)) && !items.canInsertAll(List.of(sample, new ItemStack(LiquidMeasure.WATER)))
                && FluidTank.at(world, x, y, z).exchange().contents().isEmpty(),
            "tank item simulation leaves every tray untouched and rejects ordinary cargo");
        test.expect(ItemLookup.hand(world, x, y, z, EAST, empty) == null && ItemLookup.hand(world, x, y, z, EAST, sample) == null,
            "mechanical hands still exchange ordinary containers directly with the liquid port");
        var upper = ItemLookup.find(world, x + 4, y + 1, z, UP);
        var lower = ItemLookup.find(world, x + 4, y, z, EAST);
        var below = FluidLookup.find(world, x + 4, y, z, EAST);
        test.expect(upper != null && lower != null && upper.insert(new ItemStack(LiquidMeasure.BUCKET), false) == 1
                && FluidLookup.find(world, x + 4, y + 1, z, UP).insert("Water", 1_037, false) == 1_037,
            "queue a bucket on a gravity-fed pair");
        test.later(3, () -> {
            test.expect(player.text("Title").equals("Fluid Tank") && player.text("Volume").equals("2,037 / 256,000 mB")
                    && player.slots("Fill").size() == 1 && player.slots("Drain").size() == 1 && player.slots("Return").size() == 1,
                "the tank page binds both inputs, its return and a live millibucket reading");
            player.click("Storage", 2, true);
            test.expect(below.amount() == 37 && new ItemStack(LiquidMeasure.WATER).equals(upper.extract(1, any -> true, true))
                    && below.insert("Water", 962, false) == 962 && lower.insert(empty, false) == 1,
                "a queued container fills before the last 37 mB fall into the lower tank");
        });
        test.later(9, () -> {
            test.expect(visit.count(FluidContainers.EMPTY) == 1 && tank.amount() == 1_037
                    && player.slots("Return").equals(List.of("1 " + FluidContainers.SAMPLE))
                    && sample.equals(items.extract(1, any -> true, true)) && items.insert(sample, false) == 1,
                "one right click consumes one measure and keeps both the sample label and its liquid");
            test.expect(below.amount() == 999 && lower.extract(1, any -> true, true) == null
                    && below.insert("Water", 1, false) == 1,
                "a canister waits for the final millibucket and a pipe cannot withdraw a queued ingredient");
            test.expect(upper.insert(empty, false) == 1 && upper.insert(sample, false) == 1,
                "both incoming trays remain available with a return present");
        });
        test.later(15, () -> {
            var incoming = PortableTank.unpack(new ItemStack(PortableTank.SMALL));
            incoming.insert(MILK, 23, false);
            test.expect(tank.amount() == 1_037 && sample.equals(items.extract(1, any -> true, true))
                    && player.slots("Drain").equals(List.of("1 " + FluidContainers.SAMPLE)) && items.insert(incoming.packed(), true) == 0,
                "an incompatible return blocks the debit and keeps the complete queued container");
            saved(sample);
            test.expect(below.amount() == 0 && new ItemStack(FluidContainers.WATER).equals(lower.extract(1, any -> true, false)),
                "the final millibucket releases exactly one filled canister");
            breakQueued(upper, sample, empty);
            player.click("Return", 0, false);
        });
        test.later(21, () -> {
            test.expect(visit.count(FluidContainers.SAMPLE) == 1 && tank.amount() == 2_037
                    && empty.equals(items.extract(1, any -> true, false)) && items.extract(1, any -> true, false) == null,
                "collecting through the page resumes the blocked job once and only once");
            var partial = PortableTank.unpack(new ItemStack(PortableTank.SMALL));
            partial.insert(MILK, 400, false);
            var closed = PortableTank.CODEC.encode(partial, new ExtraInfo()).asDocument();
            closed.put("Valve", new BsonString("Off"));
            var shut = PortableTank.CODEC.decode(closed, new ExtraInfo());
            test.expect(items.insert(shut.packed(), true) == 0, "neither input queue bypasses a closed Portable Tank valve");
            visit.give(5, partial.packed());
            player.click("Partial");
            player.click("Storage", 5, false);
        });
        test.later(27, () -> {
            var product = ItemLookup.find(world, x, y, z, EAST).extract(1, any -> true, false);
            var portable = PortableTank.unpack(product);
            test.expect(portable != null && portable.amount() == 2_437 && MILK.equals(portable.fluid()) && tank.amount() == 0
                    && items.insert(product, false) == 1,
                "the page can top up a partly filled Portable Tank with an odd amount and pipes can take the result");
        });
        test.later(33, () -> {
            var drained = PortableTank.unpack(items.extract(1, any -> true, false));
            test.expect(drained != null && drained.amount() == 0 && tank.amount() == 2_437
                    && items.insert(new ItemStack(FluidTank.BLOCK), false) == 1,
                "automation empties a partial two-way reservoir and returns the same shell");
        });
        test.later(39, () -> {
            var shell = items.extract(1, any -> true, false);
            var stored = TankItems.contents(shell);
            test.expect(stored != null && MILK.equals(stored.fluid()) && stored.amount() == 2_437 && tank.amount() == 0
                    && items.insert(shell, false) == 1, "a loose Fluid Tank uses its normal saved liquid format");
        });
        var flight = PackExchangeTests.pack(Equipment.PULSE, 14_321);
        test.later(45, () -> {
            var shell = TankItems.contents(items.extract(1, any -> true, false));
            test.expect(shell != null && shell.amount() == 0 && tank.amount() == 2_437
                    && tank.extract(MILK, 2_437, false) == 2_437 && tank.insert("Turbofuel", 53, false) == 53,
                "recover every drop after the tank round trip and switch the tap to Turbofuel");
            visit.give(5, Equipment.fuelled(flight, Equipment.PULSE.fuelCapacity() - 47));
            player.click("Storage", 5, false);
        });
        test.later(51, () -> {
            var result = items.extract(1, any -> true, false);
            test.expect(PackExchangeTests.intact(flight, result, Equipment.PULSE.fuelCapacity())
                    && "Turbofuel".equals(tank.fluid()) && tank.amount() == 6,
                "the partial fill setting tops up a jetpack by just 47 mB and leaves the other 6 in the tank");
            player.stand(x + 25, y, z);
            player.click("Storage", 2, false);
        });
        test.later(57, () -> {
            test.expect(tank.amount() == 6 && !player.hasPage()
                    && visit.count(FluidContainers.EMPTY) == 1,
                "walking away closes access before another click");
            creative(player, visit);
        });
    }

    private void saved(ItemStack sample) {
        var tank = FluidTank.at(world, x, y, z);
        var data = FluidTank.CODEC.encode(tank, new ExtraInfo()).asDocument();
        var copy = FluidTank.CODEC.decode(data, new ExtraInfo()).clone();
        var items = copy.port(null);
        var fluid = copy.fluidPort(null);
        test.expect(!copy.exchange().step(fluid) && fluid.amount() == 1_037 && sample.equals(items.extract(1, any -> true, false))
                && copy.exchange().step(fluid) && fluid.amount() == 2_037 && FluidContainers.empty(items.extract(1, any -> true, false))
                && tank.fluidPort(null).amount() == 1_037 && tank.exchange().contents().size() == 2,
            "a saved and cloned blocked exchange resumes without mutating its live source");
        data.remove("Exchange");
        var old = FluidTank.CODEC.decode(data, new ExtraInfo());
        test.expect(old.exchange().contents().isEmpty() && old.fluidPort(null).amount() == 1_037,
            "an older tank save retains its liquid and acquires empty trays");
    }

    private void breakQueued(ItemPort upper, ItemStack sample, ItemStack empty) {
        var drops = new ArrayList<ItemStack>();
        test.expect(ScatterOnBreak.collect(world, BlockPos.pack(x + 4, y + 1, z),
                () -> Blocks.place(world, x + 4, y + 1, z, "air", UP), drops::add)
                && drops.size() == 3 && drops.containsAll(List.of(sample, empty, new ItemStack(LiquidMeasure.WATER)))
                && upper.extract(1, any -> true, false) == null && upper.insert(empty, false) == 0,
            "breaking a tank returns both queues and its output once and invalidates the old port");
    }

    private void creative(PretendPlayer player, StorageScreenTests.Visit visit) {
        var pos = new Vector3i(x + 2, y + 1, z);
        var ref = player.ref().getReference();
        player.stand(pos.x + .5, pos.y, pos.z + 2.5);
        var items = ItemLookup.find(world, pos.x, pos.y, pos.z, EAST);
        var other = ItemLookup.find(world, pos.x, y, pos.z, EAST);
        var fluid = FluidLookup.find(world, pos.x, y, pos.z, EAST);
        if (!test.expect(items != null && other != null && TankUse.use(world, ref, pos) && player.hasPage(),
                "empty-hand Use opens the creative section's exchange")) {
            cleanup(visit);
            return;
        }
        test.later(3, () -> {
            test.expect(player.text("Title").equals("Creative Fluid Tank") && player.text("Liquid").equals("Water")
                    && visit.deposit(FluidContainers.EMPTY), "the creative page reads its current shared source");
        });
        test.later(9, () -> {
            test.expect(new ItemStack(FluidContainers.WATER).equals(items.extract(1, any -> true, true))
                    && other.extract(1, any -> true, false) == null && fluid.amount() == fluid.capacity()
                    && items.insert(new ItemStack(LiquidMeasure.MILK), false) == 1,
                "a creative source spends one actual shell and keeps finished items local to their section");
            var saved = KineticTank.CODEC.encode(KineticTank.at(world, pos.x, pos.y, pos.z), new ExtraInfo());
            var copy = KineticTank.CODEC.decode(saved, new ExtraInfo()).clone();
            test.expect(copy.exchange().contents().size() == 2 && saved.equals(KineticTank.CODEC.encode(copy, new ExtraInfo())),
                "a creative section saves both its waiting bucket and finished canister");
            test.expect(KineticTanks.wrench(world, pos.x, y, pos.z) && KineticTanks.wrench(world, pos.x, y, pos.z)
                    && !fluid.canExtract() && fluid.canInsert(), "a wrench can select drain while the exchange is open");
        });
        test.later(15, () -> {
            test.expect(player.text("Liquid").equals("Drain") && player.slots("Drain").equals(List.of("1 " + LiquidMeasure.MILK))
                    && new ItemStack(FluidContainers.WATER).equals(items.extract(1, any -> true, false)),
                "creative disposal also waits for output space and the page tracks a preset change");
        });
        test.later(21, () -> {
            test.expect(new ItemStack(LiquidMeasure.BUCKET).equals(items.extract(1, any -> true, false))
                    && items.extract(1, any -> true, false) == null, "creative disposal returns exactly the emptied bucket");
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            var sample = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), MILK);
            bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), sample, false);
            test.expect(TankUse.use(world, ref, pos) && sample.equals(bar.getInventory().getItemStack(bar.getActiveSlot()))
                    && items.insert(new ItemStack(FluidContainers.EMPTY), false) == 1
                    && other.insert(new ItemStack(LiquidMeasure.WATER), false) == 1,
                "a creative sample remains in hand while two sections queue opposing transfers");
        });
        test.later(27, () -> {
            test.expect(MILK.equals(FluidContainers.fluid(items.extract(1, any -> true, false)))
                    && new ItemStack(LiquidMeasure.BUCKET).equals(other.extract(1, any -> true, false))
                    && MILK.equals(fluid.fluid()) && fluid.amount() == fluid.capacity()
                    && items.insert(new ItemStack(PortableTank.LARGE), false) == 1,
                "a sampled creative tank supplies labelled canisters and disposes of a different liquid simultaneously");
        });
        test.later(33, () -> {
            var tank = PortableTank.unpack(items.extract(1, any -> true, true));
            test.expect(tank != null && MILK.equals(tank.fluid()) && tank.amount() == PortableTank.REINFORCED
                    && fluid.amount() == fluid.capacity(), "creative supply fills a reservoir larger than its section volume");
            test.expect(drain(pos) && fluid.insert("Water", 12, false) == 12 && !fluid.canExtract(),
                "the original Drain preset still discards incoming liquid without learning it");
            try (var denied = denyBottom(pos)) {
                test.expect(!KineticTanks.wrench(world, pos.x, pos.y, pos.z, true) && !fluid.canExtract(),
                    "a denied lower section prevents arming Learn at the top");
            }
            test.expect(KineticTanks.wrench(world, pos.x, pos.y, pos.z, true)
                    && items.insert(new ItemStack(LiquidMeasure.MILK), false) == 1,
                "arm Learn on Drain and queue a bucket behind the full return tray");
        });
        test.later(39, () -> {
            var upper = KineticTank.at(world, pos.x, pos.y, pos.z);
            var saved = KineticTank.CODEC.encode(upper, new ExtraInfo()).asDocument();
            var copy = KineticTank.CODEC.decode(saved, new ExtraInfo()).clone();
            test.expect("Learn".equals(player.text("Liquid")) && !fluid.canExtract() && fluid.canInsert()
                    && saved.getInt32("Selection").getValue() == 9 && copy.exchange().contents().size() == 2
                    && saved.equals(KineticTank.CODEC.encode(copy, new ExtraInfo())),
                "Learn is visible, saved and unprimed while the bucket is blocked");
            test.expect(fluid.insert("SelfTest_Coolant", 91, true) == 91 && !fluid.canExtract()
                    && fluid.insert("Unknown_Example", 44, false) == 0 && fluid.amount() == 0,
                "a preview or unregistered liquid cannot prime the creative tank");
            var retained = items.extract(1, any -> true, false);
            test.expect(retained != null && PortableTank.LARGE.equals(retained.getItemId()), "clear the previous return");
        });
        test.later(46, () -> {
            test.expect(new ItemStack(LiquidMeasure.BUCKET).equals(items.extract(1, any -> true, false))
                    && "Milk".equals(fluid.fluid()) && fluid.extract("Milk", 100_000, false) == 100_000
                    && fluid.insert("Lava", 7, false) == 7 && "Milk".equals(fluid.fluid()),
                "a committed input learns once across sections and returns exactly one empty bucket");
            test.expect(drain(pos) && KineticTanks.wrench(world, pos.x, y, pos.z, true),
                "the next delivery can be selected from the opposite section");
            var pipe = new FluidStore(191);
            pipe.set("SelfTest_Coolant", 191);
            try (var denied = denyBottom(pos)) {
                test.expect(FluidLookup.move(pipe, fluid, 91) == 0 && pipe.amount() == 191 && !fluid.canExtract(),
                    "a changed claim keeps the sample in the feeding reservoir");
            }
            test.expect(FluidLookup.move(pipe, fluid, 91) == 91 && pipe.amount() == 100,
                "the first permitted pipe transfer spends precisely the 91 mB sent");
            boolean all = true;
            for (var face : Direction.ALL) {
                var side = FluidLookup.find(world, pos.x, pos.y, pos.z, face);
                all &= side != null && side.canInsert() && side.canExtract()
                    && side.extract("SelfTest_Coolant", 21_000, false) == 21_000 && side.amount() == side.capacity();
            }
            test.expect(all, "all creative faces now supply the saved add-on fluid without depletion");
        });
        test.later(52, () -> {
            var saved = KineticTank.CODEC.encode(KineticTank.at(world, pos.x, pos.y, pos.z), new ExtraInfo()).asDocument();
            test.expect("Test Coolant".equals(player.text("Liquid")) && "SelfTest_Coolant".equals(saved.getString("Sample").getValue())
                    && saved.getInt32("Selection").getValue() == 0 && KineticTanks.wrench(world, pos.x, pos.y, pos.z)
                    && "Water".equals(fluid.fluid()) && !fluid.canInsert(),
                "the exchange shows the learned liquid and one turn restores the fixed Water preset");
            player.click(BlockScreen.CLOSE);
        });
        test.later(56, () -> {
            var lower = KineticTank.at(world, pos.x, y, pos.z);
            test.expect(KineticTanks.wrench(world, pos.x, y, pos.z) && KineticTanks.wrench(world, pos.x, y, pos.z)
                    && KineticTanks.wrench(world, pos.x, y, pos.z, true), "prepare the remaining section for removal");
            int[] nested = {-1};
            try (var policy = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == pos.x && c.y() == pos.y && c.z() == pos.z && nested[0] < 0) {
                    nested[0] = 0;
                    nested[0] = fluid.insert("Water", 1, true);
                    test.place(pos.x, pos.y, pos.z, "air", UP);
                }
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(fluid.insert("Biofuel", 29, false) == 0 && nested[0] == 0 && fluid.amount() == 0
                        && KineticTank.CODEC.encode(lower, new ExtraInfo()).asDocument().getString("Sample").getValue().isEmpty(),
                    "a reentrant preview and lost section cannot prime a stale tank");
            }
        });
        test.later(60, () -> new TankRoutingTests(test, world, x + 2, y + 4, z)
            .run(player, visit, () -> new CreativeVesselTests(test, world, x, y + 4, z)
                .run(player, () -> new ChargeEquipmentTests(test, world, x, y + 4, z)
                    .run(player, () -> new RefineryReclaimTests(test).run(player, () -> cleanup(visit))))));
    }

    private boolean drain(Vector3i pos) {
        return KineticTanks.wrench(world, pos.x, pos.y, pos.z) && KineticTanks.wrench(world, pos.x, pos.y, pos.z)
            && KineticTanks.wrench(world, pos.x, pos.y, pos.z);
    }

    private MachinePermissions.Registration denyBottom(Vector3i pos) {
        return MachinePermissions.register(c -> c.world() == world && c.x() == pos.x && c.z() == pos.z
                && c.y() == y && c.kind() == MachinePermissions.Kind.USE
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private void cleanup(StorageScreenTests.Visit visit) {
        test.place(x, y, z, "air", UP);
        test.place(x + 1, y, z, "air", UP);
        test.place(x + 4, y, z, "air", UP);
        test.place(x + 4, y + 1, z, "air", UP);
        for (int h = 0; h < 2; h++) test.place(x + 2, y + h, z, "air", UP);
        test.later(2, visit::finish);
    }
}
