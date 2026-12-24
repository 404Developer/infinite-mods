package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.fluid.TankUse;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record FluidHandTests(SelfTest test, World world, int x, int y, int z) {
    private void reservoirs(PretendPlayer visitor, Vector3i source, FluidPort creative) {
        var ref = visitor.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var shell = PackExchangeTests.labelled(new ItemStack(PortableTank.LARGE));
        var vessel = PortableTank.unpack(shell);
        vessel.insert("SelfTest_Coolant", 1, false);
        var sample = vessel.write(shell);
        var data = PortableTank.CODEC.encode(vessel, new ExtraInfo()).asDocument();
        for (var mode : new String[]{"Off", "Import"}) {
            data.put("Valve", new org.bson.BsonString(mode));
            var locked = PortableTank.CODEC.decode(data, new ExtraInfo()).write(shell);
            items.setItemStackForSlot(slot, locked, false);
            test.expect(!TankUse.use(world, ref, source) && "Poison".equals(creative.fluid())
                    && locked.equals(items.getItemStack(slot)), mode + " cannot program the shared supply");
        }
        items.setItemStackForSlot(slot, sample, false);
        boolean[] seen = {false, false};
        try (var rule = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == source.x && c.y() == y && c.z() == z) {
                seen[0] = visitor.ref().getUuid().equals(c.builder()) && c.kind() == MachinePermissions.Kind.USE;
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(!TankUse.use(world, ref, source) && seen[0] && "Poison".equals(creative.fluid())
                    && sample.equals(items.getItemStack(slot)), "a protected base vetoes a handheld sample at the top");
            items.setItemStackForSlot(slot, shell, false);
            test.expect(!TankUse.use(world, ref, source) && shell.equals(items.getItemStack(slot)),
                "a protected base vetoes filling a held reservoir at the top");
        }
        items.setItemStackForSlot(slot, sample, false);
        try (var rule = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == source.x && c.y() == source.y && c.z() == z && !seen[1]) {
                seen[1] = true;
                items.setItemStackForSlot(slot, shell, false);
            }
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(!TankUse.use(world, ref, source) && seen[1] && "Poison".equals(creative.fluid())
                    && shell.equals(items.getItemStack(slot)), "changing hands during permission leaves the sample unchanged");
        }
        items.setItemStackForSlot(slot, sample, false);
        boolean[] nested = {false};
        try (var rule = MachinePermissions.register(c -> {
            if (!nested[0] && c.world() == world && c.x() == source.x && c.y() == source.y && c.z() == z) {
                nested[0] = true;
                test.expect(!TankUse.use(world, ref, source) && "Poison".equals(creative.fluid()),
                    "a recursive Use during permission cannot preset a sample");
            }
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(TankUse.use(world, ref, source) && nested[0] && sample.equals(items.getItemStack(slot))
                    && "SelfTest_Coolant".equals(creative.fluid()), "one held mB programs every section without spending it");
        }
        items.setItemStackForSlot(slot, shell, false);
        boolean filled = TankUse.use(world, ref, source);
        var result = PortableTank.unpack(items.getItemStack(slot));
        test.expect(filled && result != null && result.amount() == PortableTank.REINFORCED
                && "SelfTest_Coolant".equals(result.fluid()) && PackExchangeTests.named(items.getItemStack(slot)),
            "an empty named tank draws the entire supply in one hand operation");
        var pack = Equipment.charged(new ItemStack(Equipment.PULSE.id()), 725);
        var fuel = Equipment.fuelled(pack, 1);
        items.setItemStackForSlot(slot, fuel, false);
        test.expect(TankUse.use(world, ref, source) && fuel.equals(items.getItemStack(slot))
                && "Turbofuel".equals(creative.fluid()), "a held pack's liquid can serve as the sample");
        items.setItemStackForSlot(slot, pack, false);
        test.expect(TankUse.use(world, ref, source) && Equipment.energy(items.getItemStack(slot)) == 725
                && Equipment.fuel(items.getItemStack(slot)) == Equipment.PULSE.fuelCapacity(),
            "a held jetpack refills without changing its charge");
        items.setItemStackForSlot(slot, FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "Poison"), false);
        test.expect(TankUse.use(world, ref, source) && "Poison".equals(creative.fluid()),
            "a one-measure sample still replaces a reservoir selection");
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, ref, store);
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var backup = new SimpleItemContainer(inventory.getCapacity());
        Containers.copy(inventory, backup);
        new CanisterTests(test, world, x, y, z + 4).run(visitor);
        visitor.stand(x + .5, y, z + 2.5);
        for (int h = 0; h < 2; h++) {
            test.place(x, y + h, z, "Kinetic_Fluid_Tank", UP);
            test.place(x + 2, y + h, z, "Kinetic_Creative_Fluid_Tank", UP);
        }
        test.place(x + 3, y, z, "Kinetic_Item_Drain", UP);
        test.place(x + 4, y, z, "Kinetic_Spout", UP);
        test.place(x + 5, y, z, "Kinetic_Industrial_Filter", UP);
        test.later(4, () -> {
            var tank = FluidLookup.find(world, x, y, z, UP);
            var creative = FluidLookup.find(world, x + 2, y, z, UP);
            var target = new Vector3i(x, y + 1, z);
            var source = new Vector3i(x + 2, y + 1, z);
            var items = bar.getInventory();
            short slot = bar.getActiveSlot();
            var empty = new ItemStack(FluidContainers.EMPTY);
            var poison = FluidContainers.fill(empty, "Poison");
            inventory.clear();
            items.setItemStackForSlot(slot, poison, false);
            test.expect(TankUse.use(world, ref, target) && "Poison".equals(tank.fluid()) && tank.amount() == 1_000
                && FluidContainers.empty(items.getItemStack(slot)), "pour a full canister into the upper part of a tank");
            items.setItemStackForSlot(slot, new ItemStack(FluidContainers.WATER), false);
            test.expect(!TankUse.use(world, ref, target) && tank.amount() == 1_000
                && "Water".equals(FluidContainers.fluid(items.getItemStack(slot))), "an incompatible tank leaves the canister in hand");
            for (short i = 0; i < inventory.getCapacity(); i++)
                inventory.setItemStackForSlot(i, new ItemStack("Ingredient_Stick"), false);
            items.setItemStackForSlot(slot, new ItemStack(FluidContainers.EMPTY, 2), false);
            test.expect(!TankUse.use(world, ref, target) && tank.amount() == 1_000 && items.getItemStack(slot).getQuantity() == 2,
                "no room for a second canister means no debit");
            items.setItemStackForSlot(slot, empty, false);
            test.expect(TankUse.use(world, ref, target) && tank.amount() == 0 && poison.equals(items.getItemStack(slot)),
                "a single canister changes in place even with a full inventory");
            test.expect(TankUse.use(world, ref, source) && poison.equals(items.getItemStack(slot))
                && creative.canInsert() && creative.canExtract() && "Poison".equals(creative.fluid()),
                "a creative sample changes every section without spending the canister");
            test.expect(creative.insert("Water", 3_000, false) == 3_000 && creative.extract("Poison", 3_000, false) == 3_000
                && "Poison".equals(creative.fluid()) && creative.amount() == 16_000, "sampled supply also disposes of incoming fluid");
            var part = KineticTank.at(world, x + 2, y, z);
            var data = KineticTank.CODEC.encode(part, new ExtraInfo());
            var restored = KineticTank.CODEC.decode(data, new ExtraInfo());
            test.expect("Poison".equals(data.asDocument().getString("Sample").getValue())
                && data.equals(KineticTank.CODEC.encode(restored.clone(), new ExtraInfo())),
                "the selected liquid survives saving and cloning");
            inventory.clear();
            items.setItemStackForSlot(slot, new ItemStack(FluidContainers.EMPTY, 2), false);
            test.expect(TankUse.use(world, ref, source) && items.getItemStack(slot).getQuantity() == 1
                && inventory.countItemStacks(poison::equals) == 1, "a stack keeps the remainder and receives one filled canister");
            var drain = new Vector3i(x + 3, y, z);
            var spout = new Vector3i(x + 4, y, z);
            var milk = new ItemStack(LiquidMeasure.MILK);
            items.setItemStackForSlot(slot, milk, false);
            test.expect(TankUse.use(world, ref, drain) && LiquidMeasure.BUCKET.equals(items.getItemStack(slot).getItemId())
                && FluidLookup.find(world, x + 3, y, z, UP.opposite()).amount() == 1_000
                && TankUse.use(world, ref, drain) && milk.equals(items.getItemStack(slot)),
                "direct drain use exchanges milk instantly and returns its proper bucket");
            test.expect(TankUse.use(world, ref, spout) && TankUse.use(world, ref, spout) && milk.equals(items.getItemStack(slot)),
                "a spout exchanges a full measure in both directions by hand");
            test.expect(TankUse.use(world, ref, new Vector3i(x + 5, y, z)) && milk.equals(items.getItemStack(slot))
                && "Milk".equals(FluidPipe.at(world, x + 5, y, z).selected()),
                "a filled bucket programs an industrial filter without being spent");
            var coolant = FluidContainers.fill(empty, "SelfTest_Coolant");
            items.setItemStackForSlot(slot, coolant, false);
            test.expect(TankUse.use(world, ref, drain) && TankUse.use(world, ref, drain)
                && TankUse.use(world, ref, spout) && TankUse.use(world, ref, spout) && coolant.equals(items.getItemStack(slot)),
                "an add-on liquid transfers through the drain and spout without a world asset");
            test.expect(TankUse.use(world, ref, new Vector3i(x + 5, y, z))
                && "SelfTest_Coolant".equals(FluidPipe.at(world, x + 5, y, z).selected())
                && TankUse.use(world, ref, source) && "SelfTest_Coolant".equals(creative.fluid()),
                "an add-on canister programs the filter and the entire creative supply");
            items.setItemStackForSlot(slot, poison, false);
            test.expect(TankUse.use(world, ref, source) && "Poison".equals(creative.fluid()),
                "switch the creative supply from an add-on to a tinted sample");
            reservoirs(visitor, source, creative);
            items.setItemStackForSlot(slot, empty, false);
            visitor.stand(x + 24, y, z + 1);
            test.expect(!TankUse.use(world, ref, source) && FluidContainers.empty(items.getItemStack(slot)), "reject remote tank use");
            test.later(4, () -> {
                test.expect("Poison".equals(Blocks.state(world, x + 2, y + 1, z))
                    && KineticTanks.wrench(world, x + 2, y + 1, z) && !creative.canInsert() && "Water".equals(creative.fluid()),
                    "a wrench leaves sample mode and restores the original water preset");
                inventory.clear();
                Containers.copy(backup, inventory);
                visitor.stand(origin.x, origin.y, origin.z);
                for (int h = 0; h < 2; h++) {
                    Blocks.place(world, x, y + h, z, "air", UP);
                    Blocks.place(world, x + 2, y + h, z, "air", UP);
                }
                Blocks.place(world, x + 3, y, z, "air", UP);
                Blocks.place(world, x + 4, y, z, "air", UP);
                Blocks.place(world, x + 5, y, z, "air", UP);
                test.later(2, () -> new TankExchangeTests(test, world, x, y, z).run(visitor,
                    () -> new LayerTests(test, world, x, y, z).run(visitor,
                        () -> new FluidSprayTests(test, world, x, y, z).run(visitor,
                            () -> new FluidDepositTests(test, world, x, y + 18, z).run(visitor,
                                () -> new ChamberDepositTests(test, world, x + 5, y + 10, z + 15).run(visitor, then))))));
            });
        });
    }
}
