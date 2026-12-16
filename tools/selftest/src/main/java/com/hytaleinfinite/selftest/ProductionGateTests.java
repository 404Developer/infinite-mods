package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.recipe.MachineRecipes.Heat;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import java.util.List;
import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** An available recipe must not depend on whether its neighbour was run first. */
record ProductionGateTests(SelfTest test, World world, int x, int y, int z) {
    private static final int DIRECT = 4, SHORT = 10, CASCADE = 16, FORGE = 22, ROW = 14;
    private static final String DUST = "Circuitry_Prism_Dust";
    private static final String GEL = "Circuitry_Prism_Gel";
    private static final String WAFER = "Circuitry_Prism_Wafer";
    private static final String MATRIX = "Circuitry_Prism_Matrix";
    private static final long POWER = 50_000;

    int schedule() {
        int second = world.getTps();
        int start = 4 * second + 38;
        test.step(0, this::clear);
        test.step(4, this::build);
        test.step(10, this::frames);
        test.step(18, this::kitchen);
        test.step(22, this::research);
        test.step(start, this::supply);
        test.step(start + 10, this::gates);
        test.step(start + 3 * second + 16, () -> {
            collect(SHORT, GEL, 500);
            finishForge("Circuitry_Phase_Processor");
            loadForge(0);
        });
        test.step(start + 4 * second + 10, () -> {
            collect(DIRECT, MATRIX, 0);
            feed(DIRECT, "suspend", DUST, 500);
        });
        test.step(start + 6 * second + 22, () -> {
            collect(CASCADE, WAFER, 0);
            collect(DIRECT, GEL, 0);
            feed(DIRECT, "focus", GEL, 500);
            finishForge("Circuitry_Silicon_Wafer");
        });
        int end = start + 9 * second + 34;
        test.step(end, () -> collect(DIRECT, WAFER, 0));
        test.step(end + 2, this::clear);
        return end + 3;
    }

    private void clear() {
        for (int dy = 5; dy >= 0; dy--) {
            for (int dx : List.of(DIRECT, SHORT, CASCADE, FORGE)) {
                for (int i = -1; i <= 1; i++) {
                    for (int k = -1; k <= 1; k++) {
                        int bx = x + dx + i, bz = z + ROW + k;
                        if (!Blocks.isClear(Blocks.type(world, bx, y + dy, bz))) {
                            Blocks.place(world, bx, y + dy, bz, "air", UP);
                        }
                    }
                }
            }
        }
    }

    private void build() {
        for (int dx : List.of(DIRECT, SHORT, CASCADE)) {
            test.place(x + dx, y + 1, z + ROW, FluidProcessors.REFINERY, UP);
            test.place(x + dx, y + 3, z + ROW, FluidProcessors.CHAMBER, UP);
            if (dx != SHORT) test.place(x + dx, y + 4, z + ROW, FluidProcessors.CHAMBER, UP);
        }
        test.place(x + FORGE, y + 1, z + ROW, AtomicForges.ID, UP);
    }

    private void frames() {
        for (int dx : List.of(DIRECT, SHORT, CASCADE, FORGE)) {
            for (int dy : List.of(1, 3, 4)) {
                if (dx == FORGE && dy > 1 || dx == SHORT && dy == 4) continue;
                for (var spot : Assemblies.of(world).missing(x + dx, y + dy, z + ROW)) {
                    long p = spot.pos();
                    test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), spot.part(), UP);
                }
            }
        }
    }

    private FluidProcessor tower(int dx) {
        return FluidProcessors.at(world, x + dx, y + 1, z + ROW);
    }

    private void feed(int dx, String recipe, String item, int water) {
        var machine = tower(dx);
        machine.setEnergy(POWER);
        test.expect(machine.select(recipe) && machine.inlet().insert("Water", water, false) == water
            && machine.port(UP).insert(new ItemStack(item), false) == 1,
            "load " + recipe + " with " + item + " in tower " + dx);
    }

    private void supply() {
        // The last single pass must work on a fresh tower, even without the earlier passes.
        feed(DIRECT, "weave", WAFER, 1_000);
        for (int dx : List.of(SHORT, CASCADE)) {
            feed(dx, "suspend", DUST, 1_000);
            var machine = tower(dx);
            machine.cycleRecipe();
            test.expect("wafer".equals(machine.selection()) && !machine.select("focus"),
                "skip incompatible rows and select the next dust recipe with both inlets loaded at " + dx);
        }
        loadForge(1);
    }

    private void gates() {
        var shortTower = tower(SHORT);
        test.expect(shortTower.chambers() == 1 && shortTower.status() == FluidProcessor.Status.NEED_CHAMBER
            && shortTower.getAmount() == POWER && shortTower.inlet().amount() == 1_000
            && single(shortTower.input().getItemStack((short) 0), DUST) && shortTower.output().isEmpty(),
            "one chamber cannot start the longer recipe or spend its ingredients");
        test.expect(shortTower.select("suspend"), "return to the earlier valid recipe without unloading");
        var tall = tower(CASCADE);
        test.expect(tall.chambers() == 2 && tall.working() && tall.getAmount() < POWER && !tall.select("suspend")
            && "wafer".equals(tall.selection()), "second chamber enables the cascade and protects paid work");
        var forge = AtomicForges.at(world, x + FORGE, y + 1, z + ROW);
        test.expect(forge.busy() && !forge.select(0) && forge.selected() == 1,
            "forge cannot redirect heat from the second recipe to the first");
    }

    private static boolean single(ItemStack stack, String id) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && id.equals(stack.getItemId());
    }

    private void collect(int dx, String product, int remaining) {
        var machine = tower(dx);
        var made = machine.port(UP).extract(1, item -> true, false);
        test.expect(single(made, product) && machine.output().isEmpty() && machine.input().isEmpty()
            && !machine.hasIntermediate() && machine.inlet().amount() == remaining && machine.getAmount() < POWER,
            "tower " + dx + " delivers exactly one " + product + " after changing recipe, got " + machine.status());
    }

    private void loadForge(int index) {
        var forge = AtomicForges.at(world, x + FORGE, y + 1, z + ROW);
        if (!test.expect(forge.select(index), "fresh or empty forge accepts recipe " + index)) return;
        var recipe = forge.recipe();
        for (short i = 0; i < 3; i++) {
            forge.input().setItemStackForSlot(i, new ItemStack(recipe.ingredient(i), recipe.quantity(i)));
        }
        test.expect(!forge.select(1 - index) && forge.fluidPort(WEST).insert("Water", recipe.water(), false) == recipe.water(),
            "forge keeps supplied inputs on an incompatible choice");
        forge.setEnergy(recipe.energy());
    }

    private void finishForge(String product) {
        var forge = AtomicForges.at(world, x + FORGE, y + 1, z + ROW);
        var made = forge.port(DOWN).extract(1, item -> true, false);
        test.expect(single(made, product) && forge.input().isEmpty() && forge.output().isEmpty()
            && forge.water() == 0 && forge.getAmount() == 0 && !forge.busy(),
            "complete " + product + " with exact water and power, got " + forge.status());
    }

    private void research() {
        var fresh = new AugmentProfile();
        var magnet = learned(Augment.MAGNET);
        var prospector = learned(Augment.PROSPECTOR);
        research(Augment.MAGNET, fresh, true);
        research(Augment.PROSPECTOR, magnet, true);
        research(Augment.RECYCLER, fresh, false);
        research(Augment.RECYCLER, prospector, false);
        research(Augment.RECYCLER, magnet, true);
        research(Augment.RESERVE, magnet, false);
        research(Augment.RESERVE, prospector, true);
    }

    private static AugmentProfile learned(Augment design) {
        var names = new BsonArray(List.of(new BsonString(design.name())));
        return AugmentProfile.CODEC.decode(new BsonDocument("Learned", names), new ExtraInfo());
    }

    private void research(Augment design, AugmentProfile profile, boolean allowed) {
        var lab = Lab.CODEC.decode(new BsonDocument("Research", BsonBoolean.TRUE), new ExtraInfo());
        var parts = design.ingredients();
        lab.setEnergy(design.cost());
        for (short i = 0; i < 2; i++) lab.input().setItemStackForSlot(i, parts[i]);
        test.expect(!lab.startResearch(design, profile) && !lab.busy(), "missing third component blocks " + design);
        lab.input().setItemStackForSlot((short) 2, parts[2]);
        test.expect(lab.startResearch(design, profile) == allowed && lab.job() == (allowed ? design : null)
            && lab.getAmount() == design.cost() && lab.output().isEmpty(),
            design + " with supplied parts, Magnet=" + profile.unlocked(Augment.MAGNET)
                + ", Prospector=" + profile.unlocked(Augment.PROSPECTOR) + ", expected allowed=" + allowed);
        for (short i = 0; i < 3; i++) {
            var held = lab.input().getItemStack(i);
            test.expect(!ItemStack.isEmpty(held) && held.getItemId().equals(parts[i].getItemId())
                && held.getQuantity() == parts[i].getQuantity(), "research selection preserves " + design + " tray " + i);
        }
    }

    private void kitchen() {
        String stew = "Kinetic_Root_Stew", box = "Kinetic_Harvest_Box";
        var recipes = Mixes.of(new Mixer());
        var hot = recipes.stream().filter(m -> m.made().stream().anyMatch(s -> stew.equals(s.getItemId()))).findFirst();
        var cold = recipes.stream().filter(m -> m.made().stream().anyMatch(s -> box.equals(s.getItemId()))).findFirst();
        if (!test.expect(hot.isPresent() && cold.isPresent(), "load both cooking recipes")) return;
        var rows = List.of(hot.get(), cold.get());
        var basin = new Basin();
        for (String id : List.of("Plant_Crop_Carrot_Item", "Plant_Crop_Carrot_Item", "Plant_Crop_Turnip_Item",
                "Plant_Crop_Potato_Item", "Ingredient_Salt", "Kinetic_Orchard_Tart", "Kinetic_Grain_Roll", stew)) {
            test.expect(basin.insert(new ItemStack(id), false) == 1, "load cooking ingredient " + id);
        }
        test.expect(!Mixes.make(hot.get(), basin, Heat.NONE) && Mixes.find(rows, basin, Heat.NONE) == cold.get()
            && Mixes.make(cold.get(), basin, Heat.NONE) && amount(basin, box) == 2 && amount(basin, stew) == 0,
            "a cold basin skips the first fully supplied heated recipe and packs the meal once");
        test.expect(Mixes.find(rows.reversed(), basin, Heat.NONE) == null
            && Mixes.find(rows.reversed(), basin, Heat.HEATED) == hot.get()
            && Mixes.make(hot.get(), basin, Heat.HEATED) && amount(basin, stew) == 2 && amount(basin, box) == 2
            && Mixes.find(rows, basin, Heat.HEATED) == null, "heating enables the untouched earlier meal exactly once");
    }

    private static int amount(Basin basin, String id) {
        return basin.contents().stream().filter(item -> id.equals(item.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }
}
