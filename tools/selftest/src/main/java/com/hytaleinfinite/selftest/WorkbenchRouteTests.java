package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Exercise native bench eligibility, ingredient deductions and returns with an actual player inventory. */
record WorkbenchRouteTests(SelfTest test, World world, int x, int y, int z) {
    private static final int PER_TICK = 8;
    private static final String PREFIX = "Circuitry_Route_";

    int schedule() {
        var bills = MachineRecipes.crafted("Workbench").stream().filter(r -> r.getId().startsWith("Circuitry_")
            || r.getPrimaryOutput() != null && r.getPrimaryOutput().getItemId().startsWith("Circuitry_")).toList();
        test.step(1, () -> {
            test.expect(bills.stream().filter(r -> r.getId().startsWith(PREFIX)).count() >= 175,
                "alternate component, instrument, machine and construction recipes are registered");
            for (var name : List.of("Field_Winding", "Power_Pack", "Prism_Matrix", "Plant_Resin", "Steam_Boiler",
                    "Drone_Station", "Centrifuge", "Processing_Module", "Charge_Station", "Bank_Module",
                    "Crystal_Resonator", "Silver_Resonator", "Oil_Resonator", "Deep_Resonator", "Node_Resonator")) {
                test.expect(bills.stream().anyMatch(r -> r.getId().startsWith(PREFIX)
                        && ("Circuitry_" + name).equals(r.getPrimaryOutput().getItemId())),
                    "the Workbench supplies a direct route for " + name);
            }
            for (var finish : List.of("Enamel", "Graphite", "Hazard", "Jade", "Marine", "Violet")) {
                String base = "Circuitry_" + finish;
                test.expect(bills.stream().anyMatch(r -> (base + "_Pressure_Plate").equals(r.getPrimaryOutput().getItemId())
                        && counts(MachineRecipes.possible(r)).equals(Map.of(base + "_Pressure_Plate", 1))
                        && MachineRecipes.ingredients(r).size() == 1
                        && MachineRecipes.take(MachineRecipes.ingredients(r), List.of(new ItemStack(base + "_Casing", 2))) != null
                        && MachineRecipes.take(MachineRecipes.ingredients(r), List.of(new ItemStack(base + "_Casing"))) == null),
                    "two matching " + finish + " casings make one pressure plate");
            }
            for (var part : List.of("Weed_Killer", "Link_Tool", "Foundry", "Refinery", "Industrial_Chiller",
                    "Industrial_Light", "Hanging_Light", "Industrial_Door", "Hangar_Door", "Industrial_Switch",
                    "Bio_Generator", "Steam_Turbine", "Solar_Panel", "High_Capacity_Battery", "Large_Battery",
                    "Grand_Archive", "Portable_Tank", "Pipe_Booster", "Inventory_Module", "Fluid_Module",
                    "Rune_Infuser", "Brood_Beacon", "Cage_Frame", "Soul_Bloom", "Transmission_Pole",
                    "Linear_Motor", "Field_Accelerator", "Field_Channel", "Field_Detector", "Tachyon_Absorber",
                    "Paint_Industrial", "Paint_Amber", "Paint_Scarlet", "Paint_Lagoon", "Paint_Woodland",
                    "Paint_Glacier", "Paint_Amethyst", "Paint_Chalk", "Paint_Graphite", "Neutron_Reflector",
                    "Reactor_Rod", "Reactor_Double_Rod", "Reactor_Quad_Rod", "Fission_Reactor", "Reactor_Monitor",
                    "Reactor_Outlet", "Reactor_Fuel_Port", "Reactor_Coolant_Port", "Reactor_Absorber", "Reactor_Vent",
                    "Reactor_Heat_Pipe", "Fission_Charge", "Nova_Charge")) {
                test.expect(bills.stream().anyMatch(r -> r.getId().startsWith(PREFIX)
                        && ("Circuitry_" + part).equals(r.getPrimaryOutput().getItemId())),
                    "the Workbench can build " + part + " from its component kit");
            }
            for (var part : List.of("Airframe_Runners", "Airframe_Greaves", "Mining_Laser", "Grinder", "Atomic_Forge",
                    "Lava_Generator", "Large_Generator", "Fluid_Pump", "Block_Placer", "Fertilizer", "Tree_Cutter",
                    "Item_Filter", "Speed_Module", "Synergy_Module", "Burst_Module", "Efficiency_Module", "Capacitor",
                    "Acceptor_Module", "Yield_Module", "Harvest_Module", "Quarry_Module", "Hunter_Module",
                    "Control_Module", "Specimen_Module", "Augmentation_Station", "Research_Station",
                    "Quantum_Research", "Arcane_Research_Station")) {
                test.expect(bills.stream().anyMatch(r -> ("Circuitry_" + part).equals(r.getPrimaryOutput().getItemId())
                        && MachineRecipes.ingredients(r).stream().anyMatch(m -> "Circuitry_Casing".equals(m.getResourceTypeId()))),
                    "a casing of any finish can be used to build " + part);
            }
            test.expect(bills.stream().anyMatch(r -> r.getId().startsWith(PREFIX)
                    && counts(MachineRecipes.possible(r)).equals(Map.of("Circuitry_Plant_Resin", 1, "Infinite_Canister", 1))
                    && MachineRecipes.take(MachineRecipes.ingredients(r), List.of(new ItemStack("Soil_Sand", 3),
                        new ItemStack("Infinite_Canister_Naphtha"))) != null),
                "the hand resin recipe returns an empty canister");
        });
        if (!SelfTest.productionScreens()) return 2;
        int ready = world.getTps() * 8 + 20;
        var user = new PretendPlayer(261);
        var manager = new CraftingManager();
        test.step(5, () -> {
            for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) {
                for (int h = 0; h <= 2; h++) {
                    if (!Blocks.isClear(Blocks.type(world, x + a, y + h, z + b))) test.place(x + a, y + h, z + b, "air", UP);
                }
                test.place(x + a, y - 1, z + b, "Rock_Stone", UP);
            }
            test.place(x, y, z, "Bench_WorkBench", UP);
            user.join();
            test.when(user::hasJoined, world.getTps() * 6, () -> user.keepUp(true));
        });
        test.step(ready, () -> {
            if (!test.expect(user.hasJoined(), "connect the workshop crafter")) return;
            user.stand(x + .5, y + .1, z + 2.5);
            manager.setBench(world.getChunkStore(), x, y, z, Blocks.type(world, x, y, z));
            if (test.expect(manager.hasBenchSet(), "the Workbench must actually open for all crafting trials")) {
                building(user, manager, bills);
                flowers(user, manager, bills);
                var resin = bills.stream().filter(r -> (PREFIX + "Resin_Soil_Sand").equals(r.getId())).findFirst();
                if (test.expect(resin.isPresent(), "the sand and Naphtha bench recipe is available")) {
                    testCanisters(user, manager, resin.get());
                }
                var splice = bills.stream().filter(r -> (PREFIX + "Splicer").equals(r.getId())).findFirst();
                if (test.expect(splice.isPresent(), "the Workbench can make a Module Splicer using Strange Matter")) {
                    testSplicer(user, manager, splice.get());
                }
            }
        });
        int at = ready + 3;
        for (int i = 0; i < bills.size(); i += PER_TICK) {
            var group = bills.subList(i, Math.min(i + PER_TICK, bills.size()));
            test.step(at++, () -> {
                if (!manager.hasBenchSet()) return;
                for (var bill : group) craft(user, manager, bill);
            });
        }
        test.step(at, () -> {
            if (manager.hasBenchSet()) {
                var ref = user.ref().getReference();
                manager.clearBench(ref, ref.getStore());
            }
            test.place(x, y, z, "air", UP);
            for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) test.place(x + a, y - 1, z + b, "air", UP);
        });
        return at + 2;
    }

    private static TreeMap<String, Integer> counts(List<ItemStack> stacks) {
        var amounts = new TreeMap<String, Integer>();
        for (var stack : stacks) amounts.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
        return amounts;
    }

    private void building(PretendPlayer user, CraftingManager manager, List<CraftingRecipe> bills) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (var casing : WorkshopBatchTests.CASINGS) {
            String slab = casing.replace("_Casing", "_Slab");
            var cut = bills.stream().filter(r -> slab.equals(r.getPrimaryOutput().getItemId())
                && MachineRecipes.ingredients(r).size() == 1
                && casing.equals(MachineRecipes.ingredients(r).getFirst().getItemId())).findFirst().orElseThrow();
            bag.clear();
            bag.addItemStack(new ItemStack(casing, 2));
            test.expect(!manager.craftItem(ref, store, cut, 3, bag) && counts(Containers.stacks(bag)).equals(Map.of(casing, 2)),
                "a batch of six slabs leaves two casings alone " + casing);
            bag.addItemStack(new ItemStack(casing));
            test.expect(manager.craftItem(ref, store, cut, 3, bag) && counts(Containers.stacks(bag)).equals(Map.of(slab, 6)),
                "split three matching casings into six slabs " + casing);
        }
        for (var metal : List.of("Copper", "Iron")) {
            String bar = "Ingredient_Bar_" + metal;
            String block = "Circuitry_" + metal + "_Block";
            var compress = bills.stream().filter(r -> block.equals(r.getPrimaryOutput().getItemId())).findFirst().orElseThrow();
            var unpack = bills.stream().filter(r -> ("Circuitry_Unpack_" + metal).equals(r.getId())).findFirst().orElseThrow();
            bag.clear();
            bag.addItemStack(new ItemStack(bar, 17));
            test.expect(!manager.craftItem(ref, store, compress, 2, bag) && counts(Containers.stacks(bag)).equals(Map.of(bar, 17)),
                "no partial payment for two storage blocks " + metal);
            bag.addItemStack(new ItemStack(bar));
            test.expect(manager.craftItem(ref, store, compress, 2, bag) && counts(Containers.stacks(bag)).equals(Map.of(block, 2))
                && manager.craftItem(ref, store, unpack, 2, bag) && counts(Containers.stacks(bag)).equals(Map.of(bar, 18)),
                "pack and recover exactly eighteen native bars " + metal);
        }
        bag.clear();
    }

    private void flowers(PretendPlayer user, CraftingManager manager, List<CraftingRecipe> bills) {
        var direct = bills.stream().filter(r -> (PREFIX + "Bloom").equals(r.getId())).findFirst().orElseThrow();
        var bundle = bills.stream().filter(r -> (PREFIX + "Bundle").equals(r.getId())).findFirst().orElseThrow();
        var mixed = bills.stream().filter(r -> (PREFIX + "Bloom_Mixed").equals(r.getId())).findFirst().orElseThrow();
        var loose = MachineRecipes.of("Circuitry_Assembler").stream()
            .filter(r -> "Circuitry_Workshop_Assembler_Bloom".equals(r.getId())).findFirst().orElseThrow();
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        String orchid = "Plant_Flower_Orchid_Poisoned";
        String white = "Plant_Flower_Common_White", blue = "Plant_Flower_Common_Blue";
        for (int poison = 2; poison <= 5; poison++) {
            for (int common = 0; common <= 2; common++) {
                bag.clear();
                if (common >= 1) bag.addItemStack(new ItemStack(white));
                bag.addItemStack(new ItemStack(orchid, poison));
                if (common == 2) bag.addItemStack(new ItemStack(blue));
                var before = Containers.stacks(bag);
                boolean available = poison >= 3 && poison + common >= 5;
                boolean simulated = MachineRecipes.take(MachineRecipes.ingredients(loose), before) != null;
                boolean refused = !manager.craftItem(ref, store, direct, 1, bag) && before.equals(Containers.stacks(bag));
                boolean packed = manager.craftItem(ref, store, bundle, 1, bag);
                var prepared = Containers.stacks(bag);
                boolean crafted = manager.craftItem(ref, store, mixed, 1, bag);
                var after = Containers.stacks(bag);
                var left = counts(after);
                boolean correct = available ? left.getOrDefault("Circuitry_Soul_Bloom", 0) == 1
                    && after.stream().mapToInt(ItemStack::getQuantity).sum() == poison + common - 4
                    : prepared.equals(after) && (packed ? counts(prepared).getOrDefault("Circuitry_Orchid_Bundle", 0) == 1
                        : before.equals(after));
                test.expect(refused && (poison >= 3) == packed && available == simulated && crafted == available && correct,
                    "reserve three orchids and pay two other flower units, orchids " + poison + " common " + common + " left " + left);
            }
        }
        bag.clear();
    }

    private void testCanisters(PretendPlayer user, CraftingManager manager, CraftingRecipe resin) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (var wrong : List.of(FluidContainers.EMPTY, FluidContainers.SAMPLE, FluidContainers.WATER,
                "Infinite_Canister_Diesel")) {
            bag.clear();
            bag.addItemStack(new ItemStack("Soil_Sand", 3));
            bag.addItemStack(new ItemStack(wrong));
            test.expect(!manager.craftItem(ref, store, resin, 1, bag)
                    && counts(Containers.stacks(bag)).equals(Map.of("Soil_Sand", 3, wrong, 1)),
                "hand resin leaves other canisters and the sand alone " + wrong);
        }
        bag.clear();
        var mixed = List.of("Soil_Sand_White", "Soil_Sand_Ashen", "Soil_Sand_Red");
        for (var sand : mixed) bag.addItemStack(new ItemStack(sand));
        bag.addItemStack(new ItemStack("Infinite_Canister_Naphtha"));
        test.expect(manager.craftItem(ref, store, resin, 1, bag)
                && counts(Containers.stacks(bag)).equals(Map.of("Circuitry_Plant_Resin", 1, FluidContainers.EMPTY, 1)),
            "one hand resin batch can use a mix of white, ashen and red sand");
        bag.clear();
        bag.addItemStack(new ItemStack("Soil_Sand_White_Path_Half", 3));
        bag.addItemStack(new ItemStack("Infinite_Canister_Naphtha"));
        var before = Containers.stacks(bag);
        test.expect(!manager.craftItem(ref, store, resin, 1, bag) && before.equals(Containers.stacks(bag)),
            "half paths cannot replace intact sand or consume a canister");
        bag.clear();
        bag.addItemStack(new ItemStack("Soil_Sand", 7));
        for (int i = 0; i < 2; i++) bag.addItemStack(new ItemStack("Infinite_Canister_Naphtha"));
        test.expect(manager.craftItem(ref, store, resin, 2, bag)
                && counts(Containers.stacks(bag)).equals(Map.of("Soil_Sand", 1, "Circuitry_Plant_Resin", 2,
                    FluidContainers.EMPTY, 2)), "two resin batches consume two full canisters and return both empties");
        bag.clear();
    }

    private void testSplicer(PretendPlayer user, CraftingManager manager, CraftingRecipe bill) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        String cable = "Circuitry_Ultimate_Cable";
        var dose = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "StrangeMatter");
        var acid = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "SulfuricAcid");
        for (var liquid : List.of(FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "MineralSlurry"),
                new ItemStack(FluidContainers.SAMPLE), new ItemStack(FluidContainers.EMPTY), acid)) {
            bag.clear();
            bag.addItemStack(new ItemStack(MobContainer.ITEM, 6));
            bag.addItemStack(new ItemStack(cable, 2));
            bag.addItemStack(liquid);
            var before = Containers.stacks(bag);
            test.expect(!manager.craftItem(ref, store, bill, 1, bag) && before.equals(Containers.stacks(bag)),
                "only Strange Matter can pay for the cabled Splicer, refused " + liquid.getItemId() + " " + FluidContainers.fluid(liquid));
        }
        bag.clear();
        bag.addItemStack(new ItemStack(MobContainer.ITEM, 12));
        bag.addItemStack(new ItemStack(cable, 4));
        bag.addItemStack(acid);
        bag.addItemStack(dose);
        var stock = Containers.stacks(bag);
        test.expect(!manager.craftItem(ref, store, bill, 2, bag) && stock.equals(Containers.stacks(bag)),
            "a second labelled liquid never pays for a missing Strange Matter dose");
        test.expect(manager.craftItem(ref, store, bill, 1, bag)
                && counts(Containers.stacks(bag)).equals(Map.of(MobContainer.ITEM, 6, cable, 2, FluidContainers.SAMPLE, 1,
                    FluidContainers.EMPTY, 1, "Circuitry_Module_Splicer", 1)) && Containers.stacks(bag).contains(acid),
            "one Splicer returns exactly one canister, leaving the neighbouring acid sample intact");
        bag.clear();
    }

    private void craft(PretendPlayer user, CraftingManager manager, CraftingRecipe bill) {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        bag.clear();
        for (var part : MachineRecipes.ingredients(bill)) {
            String id = part.getItemId();
            if (FluidContainers.SAMPLE.equals(id)) {
                bag.addItemStack(FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "StrangeMatter"));
                continue;
            }
            boolean steel = WorkshopBatchTests.STEEL.equals(part.getResourceTypeId());
            if (id == null && (steel || "Circuitry_Casing".equals(part.getResourceTypeId()))) {
                var choices = steel ? WorkshopBatchTests.BARS.reversed() : WorkshopBatchTests.CASINGS;
                for (int i = 0; i < part.getQuantity(); i++) bag.addItemStack(new ItemStack(choices.get(i % choices.size())));
                continue;
            }
            if (id == null && "Wood_Planks".equals(part.getResourceTypeId())) id = "Wood_Hardwood_Planks";
            if (id == null && "Flowers".equals(part.getResourceTypeId())) id = "Plant_Flower_Common_White";
            if (id == null && "Sands".equals(part.getResourceTypeId())) id = "Soil_Sand_Ashen";
            if (id == null || !bag.addItemStack(new ItemStack(id, part.getQuantity()), false, false, true).succeeded()) {
                test.fail("cannot supply " + bill.getId() + " material " + part);
                return;
            }
        }
        for (var part : MachineRecipes.ingredients(bill)) {
            String id = part.getItemId();
            if (id == null) continue;
            ItemStack saved;
            if (MobContainer.ITEM.equals(id)) {
                saved = new MobContainer.Imprint("Cow", 2, 2, 3).item();
            } else if (id.equals("Circuitry_Mining_Laser") || id.equals("Circuitry_High_Capacity_Battery")
                    || id.equals("Circuitry_Battery") || id.equals("Circuitry_Large_Battery")
                    || id.startsWith("Circuitry_Airframe_") || id.equals("Circuitry_Utility_Pack")) {
                saved = ItemEnergy.with(new ItemStack(id), 713, 50_000);
            } else if (id.startsWith("Furniture_") && id.contains("_Chest")) {
                saved = new ItemStack(id).withMetadata("StoredItems", com.hypixel.hytale.codec.Codec.STRING, "reserved");
            } else if (PortableTank.SMALL.equals(id)) {
                var contents = PortableTank.unpack(new ItemStack(id));
                contents.insert("Water", 1_325, false);
                saved = contents.write(new ItemStack(id));
            } else if (id.equals("Circuitry_Fluid_Tank")) {
                var contents = new FluidStore(16_000);
                contents.set("Water", 1_325);
                saved = TankItems.packed(new ItemStack(id), contents);
            } else continue;
            for (short i = 0; i < bag.getCapacity(); i++) {
                var stock = bag.getItemStack(i);
                if (ItemStack.isEmpty(stock) || !stock.getItemId().equals(saved.getItemId())) continue;
                var original = Containers.stacks(bag);
                bag.setItemStackForSlot(i, saved);
                if (stock.getQuantity() > 1) bag.addItemStack(stock.withQuantity(stock.getQuantity() - 1));
                var before = Containers.stacks(bag);
                test.expect(!manager.craftItem(ref, store, bill, 1, bag) && before.equals(Containers.stacks(bag)),
                    "a registered factory recipe cannot consume occupied stock " + saved.getItemId());
                bag.clear();
                for (var stack : original) bag.addItemStack(stack);
                break;
            }
        }
        var expected = counts(CraftingManager.getOutputItemStacks(bill));
        boolean crafted = manager.craftItem(ref, store, bill, 1, bag);
        var after = counts(Containers.stacks(bag));
        test.expect(crafted && !expected.isEmpty() && expected.equals(after),
            "native Workbench " + bill.getId() + " gives " + expected + (expected.equals(after) ? "" : " got " + after));
        bag.clear();
    }
}
