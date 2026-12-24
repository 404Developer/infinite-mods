package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Compare individual passes with continuous runs, including interruptions between chambers. */
record AdvancedProductionTests(SelfTest test, World world, int x, int y, int z) {
    private static final String GREEN = "Ingredient_Crystal_Green";
    private static final String DUST = "Circuitry_Prism_Dust";
    private static final String GEL = "Circuitry_Prism_Gel";
    private static final String WAFER = "Circuitry_Prism_Wafer";
    private static final String MATRIX = "Circuitry_Prism_Matrix";
    private static final String STICK = "Ingredient_Stick";
    private static final long START = 50_000;
    private static final List<String> FITTINGS = List.of("Spliced", "Drive", "Reserve", "Dynamo");

    int schedule() {
        int tps = world.getTps();
        test.step(0, this::clear);
        test.step(4, this::build);
        test.step(10, this::frames);
        int start = 4 * tps + 38;
        test.step(start - 12, this::mount);
        test.step(start, this::supply);
        test.step(start + 10, this::gates);
        test.step(start + 2 * tps + 8, this::interrupted);
        test.step(start + 2 * tps + 16, this::transfer);
        test.step(start + 2 * tps + 22, this::restore);
        test.step(start + 5 * tps + 6, this::jam);
        test.step(start + 5 * tps + 18, this::resume);
        int last = start + 12 * tps + 36;
        test.step(last, this::finished);
        return last + 1;
    }

    private void clear() {
        for (int dy = 3; dy >= 0; dy--) {
            for (int dx = 2; dx <= 25; dx++) {
                for (int dz = 1; dz <= 23; dz++) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void build() {
        for (int dx : List.of(4, 10, 16, 22)) {
            for (int dz : List.of(4, 10)) {
                test.place(x + dx, y, z + dz, FluidProcessors.REFINERY, UP);
                int decks = dz == 10 ? 2 : Math.min(2, dx / 6);
                for (int i = 1; i <= decks; i++) {
                    test.place(x + dx, y + 1 + i, z + dz, FluidProcessors.CHAMBER, UP);
                }
            }
            test.place(x + dx, y, z + 16, dx == 4 ? FluidProcessors.REFINERY : PulverizerPage.ID, UP);
            test.place(x + dx, y, z + 22, FluidProcessors.CHILLER, UP);
        }
        var support = Blocks.type(world, x + 22, y - 1, z + 11);
        if (support == null || !"Rock_Stone".equals(support.getId())) {
            test.place(x + 22, y - 1, z + 11, "Rock_Stone", UP);
        }
        test.place(x + 22, y, z + 11, "Signals_Lever", UP);
    }

    private void frames() {
        for (int dx : List.of(4, 10, 16, 22)) {
            for (int dz : List.of(4, 10, 16, 22)) {
                for (int dy : List.of(0, 2, 3)) {
                    if (FluidProcessors.at(world, x + dx, y + dy, z + dz) != null || dy > 0 && dz <= 10
                            && !Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        for (var spot : Assemblies.of(world).missing(x + dx, y + dy, z + dz)) {
                            test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), spot.part(), UP);
                        }
                    }
                }
            }
        }
    }

    private void mount() {
        for (int i = 0; i < FITTINGS.size(); i++) {
            mount(6 + 6 * i, 22, FITTINGS.get(i));
        }
        mount(11, 16, "Drive");
    }

    private void mount(int dx, int dz, String name) {
        String id = "Circuitry_" + name + "_Module";
        test.expect(ModulePlacement.support(world, x + dx, y, z + dz, id, WEST) == WEST
            && Blocks.place(world, x + dx, y, z + dz, id, ModulePlacement.rotation(WEST)), "mount " + name + " in one socket");
    }

    private FluidProcessor at(int dx, int dz) { return FluidProcessors.at(world, x + dx, y, z + dz); }
    private PoweredMachine mill(int dx) { return PoweredMachines.at(world, x + dx, y, z + 16); }

    private void run(int dx, int dz, String plan, String ingredient, int water) {
        var p = at(dx, dz);
        var port = ItemLookup.find(world, x + dx, y, z + dz, WEST);
        var liquid = FluidLookup.find(world, x + dx, y, z + dz, WEST);
        p.setEnergy(START);
        test.expect(p.select(plan) && liquid != null && liquid.insert("Water", water, false) == water && port != null
            && port.insert(new ItemStack(ingredient), true) == 1 && port.insert(new ItemStack(ingredient), false) == 1,
            "supply " + plan + " by pipe at " + dx + "/" + dz);
    }

    private void supply() {
        run(4, 4, "suspend", DUST, 500);
        run(10, 4, "suspend", DUST, 500);
        run(16, 4, "focus", GEL, 500);
        run(22, 4, "weave", WAFER, 1000);
        run(10, 10, "matrix", DUST, 500);
        run(16, 10, "wafer", DUST, 1000);
        run(22, 10, "matrix", DUST, 2000);
        at(22, 10).output().setItemStackForSlot((short) 0, new ItemStack(STICK));
        var p = mill(10);
        test.expect(p.speedModules() == 1 && p.capacitors() == 1 && p.moduleCount() == 1, "one drive gives speed and storage");
        p.setEnergy(START);
        for (short i = 0; i < 2; i++) {
            p.output().setItemStackForSlot(i, new ItemStack(STICK));
        }
        test.expect(p.port(UP).insert(new ItemStack(GREEN), false) == 1, "pulverizer takes a green crystal");
        mill(16).setEnergy(24_000);
        test.expect(mill(16).port(UP).insert(new ItemStack("Circuitry_Crystal_Copper", 3), false) == 3,
            "wash crystals have a dry route back into the furnace line");
        test.expect(MachineRecipes.of(PulverizerPage.ID).size() >= 200 && MachineRecipes.find(PulverizerPage.ID,
            new ItemStack("Circuitry_Concentrate_Small_Copper")).getOutputs()[0].getItemId().equals("Circuitry_Dust_Small_Copper")
            && MachineRecipes.find(PulverizerPage.ID, new ItemStack("Circuitry_Ingot_Rose_Gold")).getOutputs().length == 2,
            "powder recovery includes loose fines and both alloy constituents");
        for (String ingredient : List.of(GEL, WAFER, MATRIX)) {
            test.expect(MachineRecipes.of("Circuitry_Assembler").stream()
                .anyMatch(job -> MachineRecipes.ingredients(job).stream().anyMatch(in -> ingredient.equals(in.getItemId()))),
                ingredient + " continues into an assembly job");
        }
    }

    private void gates() {
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot((short) 0, new ItemStack("Infinite_Canister_Water", 2));
        var spare = new FluidProcessor();
        test.expect(spare.select("matrix") && !spare.exchange(bag, (short) 0, 0)
            && spare.inlet().amount() == 0 && bag.getItemStack((short) 0).getQuantity() == 2,
            "a full inventory holds both canisters until it has space for the empty");
        var idle = at(4, 4);
        test.expect(idle.status() == FluidProcessor.Status.NEED_CHAMBER && idle.getAmount() == START && !idle.input().isEmpty()
            && idle.inlet().amount() == 500 && idle.output().isEmpty(), "no work below the minimum tower height");
        var p = mill(10);
        test.expect(p.status() == PoweredMachine.Status.FULL && p.getAmount() == START && !p.input().isEmpty(),
            "blocked pulverizer conserves power and its crystal");
        p.output().clear();
        for (int i = 0; i < FITTINGS.size(); i++) {
            var chiller = at(4 + 6 * i, 22);
            int speed = i == 2 ? 0 : 1, economy = i == 1 ? 0 : 1, cell = i == 0 ? 0 : 1;
            long base = speed == 0 ? 26 : economy == 0 ? 57 : 48;
            test.expect(chiller.speedModules() == speed && chiller.efficiencyModules() == economy && chiller.capacitors() == cell
                && chiller.workCost() == (chiller.cold() ? base / 2 : base) && chiller.inputLimit() == 256 + cell * 2000,
                "chiller applies every effect of " + FITTINGS.get(i));
        }
    }

    private static FluidProcessor reload(FluidProcessor p) {
        return FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(p, new ExtraInfo()), new ExtraInfo());
    }

    private void interrupted() {
        var dry = at(10, 10);
        var saved = reload(dry);
        test.expect(dry.status() == FluidProcessor.Status.NEED_FLUID && saved.hasIntermediate() && saved.input().isEmpty()
            && saved.inlet().amount() == 0 && saved.progressShare() == dry.progressShare() && saved.outlet(0).amount() == 250
            && !saved.select("wafer") && saved.recover() && !saved.recover() && output(saved, GEL),
            "a reload exactly between passes preserves the held gel for a single recovery");
        test.expect(dry.recover() && output(dry, GEL) && !dry.recover(), "recover stops only the current run");
        var p = at(16, 10);
        var copy = reload(p);
        test.expect(p.working() && p.hasIntermediate() && p.port(UP).extract(1, stack -> true, false) == null
            && !p.select("suspend") && p.select("auto") && p.recipe().id().equals("wafer")
            && copy.progressShare() == p.progressShare() && copy.getAmount() == p.getAmount()
            && copy.stage(copy.recipe()).outputItem().equals(WAFER)
            && Inspector.inspect(world, x + 16, y, z + 10).stream().anyMatch(line -> line.contains("2/2")),
            "changing to auto keeps the current run and its second pass private");
        test.place(x + 17, y + 3, z + 10, "air", UP);
    }

    private void transfer() {
        var p = at(4, 10);
        var dust = mill(10).port(UP).extract(1, stack -> stack.getItemId().equals(DUST), false);
        p.setEnergy(START);
        test.expect(dust != null && dust.getQuantity() == 1 && mill(10).input().isEmpty()
            && Containers.stacks(mill(10).output()).getFirst().getQuantity() == 1
            && p.select("matrix") && p.port(UP).insert(dust, false) == 1 && p.inlet().insert("Water", 2000, false) == 2000
            && !p.takes(new ItemStack(GEL)), "route one of two ground dusts to the full tower");
        var paused = at(16, 10);
        long energy = paused.getAmount();
        float progress = paused.progressShare();
        test.expect(paused.status() == FluidProcessor.Status.NEED_CHAMBER && paused.hasIntermediate()
            && paused.inlet().amount() == 500, "removing the second deck stops after the paid work");
        test.later(4, () -> test.expect(at(16, 10).getAmount() == energy && at(16, 10).progressShare() == progress,
            "the broken tower keeps its transfer and uses no energy"));
    }

    private void restore() {
        test.place(x + 17, y + 3, z + 10, "Circuitry_Machine_Frame", UP);
    }

    private void jam() {
        var p = at(22, 10);
        test.expect(p.status() == FluidProcessor.Status.FULL && !p.recover() && p.hasIntermediate()
            && p.getAmount() == START - 5L * 64 * 20 && p.inlet().amount() == 1000
            && p.outlet(0).amount() == 250 && p.outlet(1).amount() == 250 && p.outlet(2).amount() == 0,
            "a blocked final slot protects the wafer and the third dose");
        test.expect(LeverInteraction.use(world, x + 22, y, z + 11), "pause the final pass");
    }

    private void resume() {
        var p = at(22, 10);
        test.expect(p.status() == FluidProcessor.Status.PAUSED && p.hasIntermediate() && !p.output().isEmpty()
            && p.outlet(2).amount() == 0, "the signal can hold a jammed job");
        p.output().clear();
        test.expect(LeverInteraction.use(world, x + 22, y, z + 11), "resume after freeing the tray");
    }

    private static boolean output(FluidProcessor p, String item) {
        var stack = p.output().getItemStack((short) 0);
        return stack != null && item.equals(stack.getItemId()) && stack.getQuantity() == 1;
    }

    private void finished() {
        for (var run : List.of(new Result(10, 4, GEL, 2), new Result(16, 4, WAFER, 3), new Result(22, 4, MATRIX, 4),
                new Result(4, 10, MATRIX, 9), new Result(16, 10, WAFER, 5), new Result(22, 10, MATRIX, 9))) {
            var p = at(run.dx, run.dz);
            test.expect(output(p, run.item) && p.input().isEmpty() && !p.hasIntermediate() && p.inlet().amount() == 0
                && p.getAmount() == START - run.seconds * 64L * 20 && p.progressShare() == 0,
                "single payment and exact yield at " + run.dx + "/" + run.dz);
        }
        var p = at(4, 10);
        for (int i = 0; i < 3; i++) {
            int height = i == 0 ? 0 : i + 1;
            String liquid = List.of("Water", "Steam", "Biofuel").get(i);
            var port = FluidLookup.find(world, x + 4, y + height, z + 10, i == 0 ? UP.opposite() : UP);
            test.expect(port != null && p.outlet(i).fluid().equals(liquid) && port.extract(liquid, 500, false) == 250
                && port.extract(liquid, 1, false) == 0, "collect the " + liquid + " fraction exactly once at outlet " + i);
        }
        var packed = Containers.stacks(mill(16).output());
        test.expect(packed.size() == 1 && packed.getFirst().getItemId().equals("Circuitry_Dust_Copper")
            && packed.getFirst().getQuantity() == 4, "nine recovered fines pack into a fourth powder");
    }

    private record Result(int dx, int dz, String item, int seconds) {}

    void use(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + 4.5, y, z + 17.5);
        var ref = visitor.ref().getReference();
        var bag = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        bag.setItemStackForSlot((short) 0, new ItemStack("Infinite_Canister_Water"));
        visitor.open(ProcessingPage.refinery(visitor.ref(), world, new Vector3i(x + 4, y, z + 16)));
        test.later(6, () -> visitor.click("Plans"));
        test.later(12, () -> visitor.click("Advanced"));
        test.later(18, () -> {
            test.expect(visitor.seen().contains("#Catalogue") && visitor.text("Detail5").contains("Matrix")
                && visitor.slots("Sample5").equals(List.of("1 " + MATRIX)), "preview the complete chain on the Prism page");
            visitor.click("Plan5");
        });
        test.later(24, () -> {
            test.expect(at(4, 16).selection().equals("matrix") && visitor.seen().contains("#Inventory")
                && visitor.text("RecipeText").contains("1/3") && visitor.text("Status").contains("2"),
                "select a cascade on a short tower and see the required height");
            visitor.click("Storage", 0, false);
        });
        test.later(30, () -> {
            test.expect(at(4, 16).inlet().amount() == 1000 && visitor.slots("Storage").getFirst().equals("1 Infinite_Canister"),
                "clicking one water canister in the refinery returns its empty and delivers one measure");
            visitor.click(BlockScreen.CLOSE);
        });
        test.later(34, () -> {
            visitor.stand(x + 22.5, y, z + 17.5);
            bag.setItemStackForSlot((short) 0, new ItemStack(GREEN, 2));
            visitor.open(PulverizerPage.open(visitor.ref(), BlockModule.getBlockEntity(world, x + 22, y, z + 16)));
        });
        test.later(40, () -> visitor.click("Alloys"));
        test.later(46, () -> {
            test.expect(mill(22).powderAlloys() && "Powder".equals(visitor.text("AlloysText")),
                "the Pulverizer can keep alloys intact for automated delivery");
            visitor.click("Alloys");
        });
        test.later(52, () -> {
            var press = mill(22);
            var sample = new ItemStack("Circuitry_Ingot_Spring_Steel");
            var saved = PoweredMachine.CODEC.decode(PoweredMachine.CODEC.encode(press, new com.hypixel.hytale.codec.ExtraInfo()),
                new com.hypixel.hytale.codec.ExtraInfo());
            test.expect(press.dealloying() && "Steel".equals(visitor.text("AlloysText")) && press.clone().dealloying()
                    && saved.dealloying() && saved.singleRecipe(sample) != null
                    && "Circuitry_Dust_Steel".equals(saved.singleRecipe(sample).getPrimaryOutput().getItemId()),
                "select ordinary Steel recovery for Spring Steel and preserve that choice on reload");
            visitor.click("Alloys");
        });
        test.later(58, () -> {
            test.expect(!mill(22).powderAlloys() && "Recycle".equals(visitor.text("AlloysText")), "cycle back to Recycle");
            visitor.click("Alloys");
        });
        test.later(64, () -> {
            visitor.click("Plans");
        });
        test.later(70, () -> {
            test.expect(visitor.slots("Sample0").equals(List.of("1 " + GREEN)) && visitor.text("Yield0").contains("Prism Dust"),
                "the pulverizer previews a green crystal and both dusts");
            visitor.click("Plan0");
        });
        test.later(76, () -> {
            test.expect(visitor.slots("Input").equals(List.of("1 " + GREEN)) && visitor.slots("Storage").getFirst().equals("1 " + GREEN)
                && visitor.seen().contains("#Inventory"), "loading a job takes exactly one real crystal from the visitor");
            visitor.click("Alloys");
        });
        test.later(82, () -> {
            test.expect(mill(22).powderAlloys() && "Powder".equals(visitor.text("AlloysText")),
                "a queued batch locks the selected program");
            visitor.click(BlockScreen.CLOSE);
        });
        test.later(86, then);
    }
}
