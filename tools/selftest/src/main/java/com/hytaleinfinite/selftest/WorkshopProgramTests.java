package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.FurnacePage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Slow, independent deliveries must not become a cheaper component on the way to a larger assembly. */
record WorkshopProgramTests(SelfTest test, World world, int x, int y, int z) {
    private static final int SPIN = 0, MILL = 1, ASSEMBLE = 2, PAID = 3, SMELT = 4;
    private static final List<String> IDS = List.of(WorkshopPage.CENTRIFUGE, WorkshopPage.GRINDER,
        WorkshopPage.ASSEMBLER, WorkshopPage.ASSEMBLER, FurnacePage.ID);
    private int a(int i) { return x + 4 + i * 6; }
    private PoweredMachine machine(int i) { return PoweredMachines.at(world, a(i), y, z); }

    int schedule() {
        int rate = world.getTps(), ready = rate * 8 + 30, start = ready + 80;
        test.step(0, this::clear);
        test.step(3, () -> {
            for (int i = 0; i < IDS.size(); i++) test.place(a(i), y, z, IDS.get(i), UP);
        });
        test.step(10, () -> {
            for (int i = 0; i < IDS.size(); i++) {
                for (var part : Assemblies.of(world).missing(a(i), y, z)) {
                    long p = part.pos();
                    test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
                }
            }
        });
        test.step(ready - 8, () -> test.expect(Blocks.place(world, a(SPIN) - 1, y, z,
            "Circuitry_Fluid_Module", ModulePlacement.rotation(EAST)), "fit the selective Centrifuge inlet"));

        savedChest(ready - 24);
        int casings = start + rate * 3 + 20;
        if (SelfTest.productionScreens()) {
            var visitor = new PretendPlayer(163);
            test.step(20, () -> {
                visitor.join();
                test.when(visitor::hasJoined, rate * 6, () -> visitor.keepUp(true));
            });
            for (int i = SPIN; i <= ASSEMBLE; i++) screen(visitor, i, ready + i * 24, false);
            screen(visitor, ASSEMBLE, casings, true);
            screen(visitor, SMELT, casings + 24, false);
        } else {
            test.step(casings, () -> test.expect(machine(SMELT).cycleProgram(), "request Kenolite from the furnace"));
            test.step(casings, () -> test.expect(machine(ASSEMBLE).cycleProgram(), "request all four casing parts"));
            test.step(ready, () -> {
                for (int i = SPIN; i <= ASSEMBLE; i++) test.expect(machine(i).cycleProgram(), "select a program at " + i);
            });
        }
        test.step(start, this::start);
        test.step(start + 10, this::partial);
        test.step(start + rate * 3 + 15, this::first);
        test.step(start + rate * 5 + 15, this::second);
        casings(casings + 20, rate);
        stone(casings + 48, rate);
        int recovery = start + rate * 5 + 24;
        test.step(recovery - 8, () -> {
            var rig = new AddonDriveTests(test, world, x, y, z);
            test.expect(rig.mount(a(MILL) - x, 0, "Circuitry_Yield_Module", "Circuitry_Capacitor"),
                "install a Heart with Yield in one Grinder socket");
        });
        test.step(recovery, () -> {
            var m = machine(MILL);
            m.setEnergy(26_880);
            test.expect(m.yieldModules() == 1 && m.cycleProgram() && m.selective() && feed(MILL, "Circuitry_Seam_Cobalt", 1),
                "start a selective Cobalt seam with integrated Yield");
        });
        test.step(recovery + rate * 2, () -> {
            fraction("Cobalt", "Ore_Silver");
            test.expect(machine(MILL).getAmount() == 19_200 && feed(MILL, "Circuitry_Seam_Silver", 1),
                "repeat on the slower Silver seam");
        });
        test.step(recovery + rate * 5, () -> {
            fraction("Silver", "Circuitry_Prism_Dust");
            test.expect(machine(MILL).getAmount() == 7_680 && feed(MILL, "Circuitry_Seam_Uranium", 1),
                "switch from Silver to a Uranium seam");
        });
        test.step(recovery + rate * 7, () -> {
            test.expect(machine(MILL).getAmount() == 0 && collect(MILL, "Circuitry_Raw_Uranium", 3)
                    && collect(MILL, "Circuitry_Dust_Small_Plutonium", 2) && machine(MILL).contents().isEmpty(),
                "a Yield Heart doubles the plutonium trace without extra primary uranium");
        });
        return reclaimEquipment(recovery + rate * 7 + 4, rate);
    }

    private int reclaimEquipment(int at, int rate) {
        test.step(at, () -> {
            machine(ASSEMBLE).setEnergy(12_288);
            test.expect(feed(ASSEMBLE, "Ingredient_Leather_Heavy", 4) && feed(ASSEMBLE, "Circuitry_Power_Pack", 1)
                    && feed(ASSEMBLE, "Ingredient_Bar_Onyxium", 9)
                    && feed(ASSEMBLE, "Circuitry_Ingot_Silvered_Adamantite", 1),
                "assemble a new Onyxium Pickaxe from processed stock");
        });
        test.step(at + rate * 5, () -> {
            var out = ItemLookup.find(world, a(ASSEMBLE), y, z, DOWN);
            var pick = out.outputsOnly().extract(1, tool -> "Tool_Pickaxe_Onyxium".equals(tool.getItemId()), false);
            var mill = ItemLookup.find(world, a(MILL), y, z, UP);
            machine(MILL).setEnergy(15_360);
            test.expect(!ItemStack.isEmpty(pick) && pick.getDurability() > 1 && machine(ASSEMBLE).getAmount() == 0
                    && machine(ASSEMBLE).contents().isEmpty() && mill.insert(pick.withDurability(1), false) == 1,
                "transfer the worn pick to a Grinder fitted with a Yield Heart");
        });
        test.step(at + rate * 8 + 3, () -> {
            test.expect(machine(MILL).getAmount() == 0 && collect(MILL, "Circuitry_Dust_Onyxium", 1)
                    && machine(MILL).contents().isEmpty(), "equipment gives a single dust even with Yield");
            clear();
        });
        return at + rate * 8 + 5;
    }

    private void savedChest(int at) {
        var chest = new ItemStack("Furniture_Temple_Wind_Chest_Small")
            .withMetadata("StoredItems", com.hypixel.hytale.codec.Codec.STRING, "saved inventory");
        test.step(at, () -> {
            var mill = machine(MILL);
            mill.setEnergy(15_360);
            mill.input().setItemStackForSlot((short) 0, chest, false);
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(a(MILL), y, z),
                ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID), null),
                "restore a tagged chest directly in the mill");
        });
        test.step(at + 12, () -> {
            var mill = machine(MILL);
            test.expect(mill.getAmount() == 15_360 && mill.progressShare() == 0 && mill.output().isEmpty()
                    && chest.equals(mill.input().getItemStack((short) 0)),
                "a restored chest with cargo stays untouched before the first payment");
            mill.input().clear();
            mill.setEnergy(0);
        });
    }

    private void fraction(String metal, String bonus) {
        test.expect(collect(MILL, "Ore_" + metal, 2) && collect(MILL, bonus, 2)
            && collect(MILL, "Circuitry_Concentrate_Small_" + metal, 1) && machine(MILL).contents().isEmpty(),
            "a Yield Heart doubles the secondary and returns one fine fraction of " + metal);
    }

    private void clear() {
        for (int i = 0; i < IDS.size(); i++) for (int j = y + 2; j >= y; j--) {
            for (int bx = a(i) - 2; bx <= a(i) + 2; bx++) for (int bz = z - 2; bz <= z + 2; bz++) {
                if (!Blocks.isClear(Blocks.type(world, bx, j, bz))) test.place(bx, j, bz, "air", UP);
            }
        }
    }

    private void casings(int at, int rate) {
        test.step(at, () -> test.expect(machine(ASSEMBLE).minimumParts() == 4
            && feed(ASSEMBLE, "Circuitry_Ingot_Spring_Steel", 1) && feed(ASSEMBLE, "Ingredient_Bar_Iron", 1)
            && feed(ASSEMBLE, "Circuitry_Plastic", 1), "send the three ingredients shared with a frame"));
        test.step(at + rate, () -> {
            var assembler = machine(ASSEMBLE);
            test.expect(assembler.getAmount() == 6_928 && assembler.progressShare() == 0 && !assembler.cycleProgram()
                && assembler.contents().size() == 3 && CabinGlueTests.reload(world, BlockPos.pack(a(ASSEMBLE), y, z),
                    ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID), null),
                "save three staged ingredients without making a frame or paying for one");
        });
        test.step(at + rate + 6, () -> test.expect(machine(ASSEMBLE).minimumParts() == 4
            && machine(ASSEMBLE).getAmount() == 6_928 && feed(ASSEMBLE, "Circuitry_Ingot_Steel", 1),
            "reload the four-part program and accept a late ordinary bar"));
        test.step(at + rate * 4 + 6, () -> test.expect(collect(ASSEMBLE, "Circuitry_Enamel_Casing", 8)
            && machine(ASSEMBLE).getAmount() == 784 && machine(ASSEMBLE).contents().isEmpty()
            && machine(ASSEMBLE).cycleProgram() && machine(ASSEMBLE).minimumParts() == 0,
            "mixed steel yields eight casings once for 6,144 E and allows returning to Any recipe"));
    }

    private void stone(int at, int rate) {
        int ticks = Math.ceilDiv(rate, 4);
        test.step(at, () -> {
            var furnace = machine(SMELT);
            furnace.setEnergy(320);
            test.expect(furnace.selective() && feed(SMELT, "Rock_Aqua_Cobble", 1)
                && !furnace.cycleProgram(), "one stone locks the selected furnace bill");
        });
        test.step(at + 5, () -> {
            var state = PoweredMachine.CODEC.encode(machine(SMELT), new ExtraInfo()).asDocument();
            state.remove("Selective");
            var old = PoweredMachine.CODEC.decode(state, new ExtraInfo());
            test.expect(!old.selective() && "Rock_Aqua".equals(old.singleRecipe(new ItemStack("Rock_Aqua_Cobble", 2))
                .getPrimaryOutput().getItemId()), "old furnaces keep the native Aqua Stone choice");
            test.expect(machine(SMELT).getAmount() == 320 && CabinGlueTests.reload(world,
                BlockPos.pack(a(SMELT), y, z), ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID), null),
                "the short stone order stays unpaid across unload");
        });
        test.step(at + 12, () -> test.expect(machine(SMELT).selective() && feed(SMELT, "Rock_Aqua_Cobble", 1),
            "the saved furnace accepts the second cobble after reload"));
        test.step(at + 15 + ticks, () -> test.expect(collect(SMELT, "Rock_Kenolite", 1) && machine(SMELT).getAmount() == 160
            && machine(SMELT).cycleProgram() && !machine(SMELT).selective() && feed(SMELT, "Rock_Aqua_Cobble", 2),
            "collect one Kenolite Rock then switch the same machine back to Aqua Stone"));
        test.step(at + 18 + 2 * ticks, () -> test.expect(collect(SMELT, "Rock_Aqua", 1) && machine(SMELT).getAmount() == 0
            && machine(SMELT).contents().isEmpty(), "four Aqua Cobble buy exactly two different rocks for 320 E"));
    }

    private void screen(PretendPlayer visitor, int i, int at, boolean four) {
        test.step(at, () -> {
            visitor.stand(a(i) + .5, y, z + 2.5);
            var pos = new Vector3i(a(i), y, z);
            visitor.open(switch (i) {
                case SMELT -> FurnacePage.open(visitor.ref(), world, pos);
                case ASSEMBLE -> WorkshopPage.assembler(visitor.ref(), world, pos);
                case MILL -> WorkshopPage.grinder(visitor.ref(), world, pos);
                default -> WorkshopPage.centrifuge(visitor.ref(), world, pos);
            });
        });
        test.step(at + 7, () -> {
            test.expect(visitor.hasPage() && (i == SMELT ? "Aqua Stone" : four ? "3+ parts" : i == ASSEMBLE ? "Any recipe" : "Standard").equals(visitor.text("ProgramText")),
                IDS.get(i) + " presents the original program");
            visitor.click("Program");
        });
        test.step(at + 14, () -> {
            test.expect(visitor.hasPage() && (i == SMELT ? "Kenolite" : four ? "4 parts" : i == ASSEMBLE ? "3+ parts" : "Selective").equals(visitor.text("ProgramText")),
                IDS.get(i) + " displays the actual selection");
            visitor.click(BlockScreen.CLOSE);
        });
    }

    private boolean feed(int i, String item, int amount) {
        var port = ItemLookup.find(world, a(i), y, z, UP);
        return port != null && port.insert(new ItemStack(item, amount), false) == amount;
    }

    private void start() {
        for (int i = 0; i < IDS.size(); i++) machine(i).setEnergy(i == MILL ? 11_520 : 10_000);
        var water = FluidLookup.find(world, a(SPIN) - 1, y, z, WEST);
        test.expect(water != null && water.insert("Water", 500, false) == 500 && feed(SPIN, "Circuitry_Bio_Briquette", 4),
            "meter two small Raw Resin doses over a full bulk stack");
        test.expect(feed(MILL, "Ore_Silver", 1), "queue a silver separation");
        for (int i : new int[]{ASSEMBLE, PAID}) {
            test.expect(feed(i, "Ingredient_Bar_Copper", 1) && feed(i, "Circuitry_Ingot_Steel", 1)
                && !machine(i).cycleProgram(), "a loaded Assembler keeps its program at " + i);
        }
    }

    private void partial() {
        for (int i = SPIN; i <= ASSEMBLE; i++) {
            var formatter = PoweredMachine.CODEC;
            var state = formatter.encode(machine(i), new ExtraInfo()).asDocument();
            var saved = formatter.decode(state, new ExtraInfo());
            state.remove("MinimumParts");
            state.remove("Selective");
            var legacy = formatter.decode(state, new ExtraInfo());
            test.expect(!legacy.selective() && legacy.minimumParts() == 0 && !saved.cycleProgram()
                && saved.getAmount() == machine(i).getAmount() && (i == ASSEMBLE
                    ? saved.minimumParts() == 3 && saved.getAmount() == 10_000 && saved.input().getItemStack((short) 0) != null
                    : saved.selective() && saved.getAmount() < (i == MILL ? 11_520 : 10_000) && !machine(i).cycleProgram()),
                IDS.get(i) + " retains selected mode, stock and payment through the codec, with safe legacy defaults");
        }
        test.expect(machine(PAID).progressShare() > 0 && feed(ASSEMBLE, "Ingredient_Bar_Cobalt", 2)
                && feed(PAID, "Ingredient_Bar_Cobalt", 2),
            "late cobalt reaches a waiting and an already paid bill");
    }

    private boolean collect(int i, String id, int count) {
        var port = ItemLookup.find(world, a(i), y, z, DOWN);
        if (port == null) return false;
        var got = port.outputsOnly().extract(100, item -> id.equals(item.getItemId()), false);
        return !ItemStack.isEmpty(got) && got.getQuantity() == count;
    }

    private void first() {
        test.expect(collect(ASSEMBLE, "Circuitry_Field_Winding", 6) && machine(ASSEMBLE).getAmount() == 6_928
            && machine(ASSEMBLE).contents().isEmpty() && machine(ASSEMBLE).minimumParts() == 3,
            "3+ waits for both cobalt bars then delivers six windings for 3,072 E");
        test.expect(collect(PAID, "Circuitry_Machine_Frame", 2) && machine(PAID).getAmount() == 3_856
            && machine(PAID).output().isEmpty() && machine(PAID).contents().size() == 1
            && machine(PAID).contents().getFirst().getItemId().equals("Ingredient_Bar_Cobalt")
            && machine(PAID).contents().getFirst().getQuantity() == 2,
            "late stock never converts a paid frame into windings");
        test.expect(collect(MILL, "Circuitry_Prism_Dust", 1) && collect(MILL, "Circuitry_Concentrate_Silver", 1)
            && collect(MILL, "Circuitry_Concentrate_Small_Silver", 3) && machine(MILL).contents().isEmpty() && machine(MILL).getAmount() == 0
            && machine(MILL).cycleProgram() && !machine(MILL).selective(), "selective silver pays Prism Dust once");
        test.expect(collect(SPIN, "Circuitry_Raw_Resin", 1), "a full stack did not force a bucket wash");
    }

    private void second() {
        var m = machine(SPIN);
        test.expect(collect(SPIN, "Circuitry_Raw_Resin", 1) && m.getAmount() == 3_600 && m.contents().size() == 1
            && m.contents().getFirst().getQuantity() == 2 && !m.cycleProgram(),
            "two 250 mB washes use 6,400 E then wait with two solid doses left");
    }
}
