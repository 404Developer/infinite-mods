package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import org.joml.Vector3i;

/** Process the same material through the two assemblies, including interrupts at each stage. */
final class RefineryTests {
    private static final String PISTON = "Circuitry_Piston";
    private static final String POWDER = "Circuitry_Carbon_Dust";
    private static final String CRYSTAL = "Circuitry_Crystal_Copper";
    private static final String CAKE = "Circuitry_Concentrate_Copper";
    private static final String DUST = "Circuitry_Dust_Small_Gold";
    private static final String GOLD = "Ingredient_Bar_Gold";
    private static final String IRON = "Ingredient_Bar_Iron";

    private final SelfTest test;
    private final World world;
    private final ScreenTests screens;
    private final Vector3i cast;
    private final Vector3i spin;
    private long energy;
    private float progress;

    RefineryTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.screens = screens;
        cast = new Vector3i(x, y, z);
        spin = new Vector3i(x + 6, y, z);
    }

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 4, this::fitting);
        test.step(start + 43, this::lifting);
        test.step(start + 142, () -> test.expect(state(cast).equals(Assembly.BUILT) && state(spin).equals(Assembly.UNFOLD),
            "the crucible is ready while the centrifuge tests its rotor"));
        int ready = start + 185;
        test.step(ready, this::load);
        test.step(ready + 6, this::blocked);
        test.step(ready + 14, this::working);
        test.step(ready + 42, this::alloys);
        test.step(ready + 57, this::toggle);
        test.step(ready + 61, this::paused);
        test.step(ready + 74, this::resume);
        test.step(ready + 145, this::disassemble);
        test.step(ready + 149, this::rebuild);
        test.step(ready + 306, this::stillPacked);
        test.step(ready + 335, this::spinning);
        test.step(ready + 416, this::transfer);
        test.step(ready + 434, this::noEnergy);
        test.step(ready + 508, this::finished);
        return ready + 509;
    }

    private void place(Vector3i p, int dy, int dz, String id) {
        test.place(p.x + (p == cast ? -dz : 0), p.y + dy, p.z + (p == cast ? 0 : dz), id, Direction.UP);
    }

    private void clear() {
        for (Vector3i p : List.of(cast, spin)) {
            for (int dy = 0; dy < 2; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Blocks.place(world, p.x + (p == cast ? -dz : 0), p.y + dy, p.z + (p == cast ? 0 : dz), "air", Direction.UP);
                }
            }
        }
    }

    private String state(Vector3i p) {
        return Blocks.state(world, p.x, p.y, p.z);
    }

    private PoweredMachine at(Vector3i p) {
        return PoweredMachines.at(world, p.x, p.y, p.z);
    }

    private ItemPort port(Vector3i p) {
        return ItemLookup.find(world, p.x, p.y + 1, p.z, Direction.UP);
    }

    private void insert(Vector3i p, String item, int n) {
        ItemStack stack = new ItemStack(item, n);
        test.expect(port(p).insert(stack, true) == n && port(p).insert(stack, false) == n, "insert " + n + " " + item + " via the piston");
    }

    private int count(Vector3i p, String item) {
        return at(p).contents().stream().filter(stack -> item.equals(stack.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void take(Vector3i p, String item) {
        ItemStack out = port(p).extract(1, stack -> item.equals(stack.getItemId()), false);
        test.expect(out != null && out.getQuantity() == 1, "extract " + item + " through the top");
    }

    private void build() {
        place(cast, 0, 0, WorkshopPage.FOUNDRY);
        place(spin, 0, 0, WorkshopPage.CENTRIFUGE);
        Assemblies plans = Assemblies.of(world);
        test.expect(plans.missing(cast.x, cast.y, cast.z).size() == 3 && plans.missing(spin.x, spin.y, spin.z).size() == 1,
            "the foundry needs three parts and the centrifuge one");
        place(cast, 0, -1, "Circuitry_Machine_Frame");
        place(cast, 1, -1, "Circuitry_Heating_Coil");
        test.expect(port(cast) == null && plans.missing(cast.x, cast.y, cast.z).size() == 1, "no casting without the last piston");
        place(cast, 1, 0, PISTON);
        place(spin, 1, 0, PISTON);
        place(spin, 0, 1, "Signals_Lever");
    }

    private void fitting() {
        for (Vector3i p : List.of(cast, spin)) {
            test.expect(state(p).equals(Assembly.FIT) && port(p) == null, "the last piston initiates fitting");
        }
    }

    private void lifting() {
        for (Vector3i p : List.of(cast, spin)) {
            test.expect(state(p).equals(Assembly.UNFOLD) && port(p) == null, "the working mechanism rises before accepting material");
        }
    }

    private void load() {
        for (Vector3i p : List.of(cast, spin)) {
            var tap = EnergyLookup.find(world, p.x, p.y + 1, p.z, Direction.UP);
            test.expect(tap != null && tap.getCapacity() == (p == cast ? 50_000 : 10_000)
                && tap.insert(5_000, true) == (p == cast ? 1024 : 512), "the piston exposes the correct power buffer and transfer limit");
            test.expect(at(p).inputSlots() == (p == cast ? 2 : 1) && at(p).outputSlots() == (p == cast ? 1 : 2), "three tray slots in the right order");
            at(p).setEnergy(at(p).getCapacity());
        }
        test.expect(MachineRecipes.of(WorkshopPage.CENTRIFUGE).stream().filter(r -> r.getId().contains("_Separating_")).count() == 11
            && MachineRecipes.of(WorkshopPage.FOUNDRY).stream().filter(r -> r.getId().contains("_Casting_")).count() == 12,
            "all ten ore families have a separation and casting route");
        test.expect(port(spin).insert(new ItemStack(IRON, 1), true) == 0 && port(cast).insert(new ItemStack(CAKE, 1), true) == 0,
            "reject material for the wrong machine");
        insert(cast, POWDER, 1);
        insert(spin, POWDER, 1);
        at(spin).output().addItemStack(new ItemStack(IRON, 1), false, false, true);
        at(spin).output().addItemStack(new ItemStack(GOLD, 1), false, false, true);
    }

    private void blocked() {
        test.expect(at(cast).status() == PoweredMachine.Status.TOO_FEW && at(cast).getAmount() == 50_000, "a missing alloy ingredient costs nothing");
        test.expect(at(spin).status() == PoweredMachine.Status.FULL && at(spin).getAmount() == 10_000, "a full tray prevents spinning");
        screens.refinery(cast, spin);
        take(spin, IRON);
        take(spin, GOLD);
        insert(cast, IRON, 1);
    }

    private void working() {
        test.expect(state(cast).equals("Working") && state(spin).equals("Working"), "both short cycles run");
        screens.refinery(cast, spin);
    }

    private void alloys() {
        test.expect(at(cast).getAmount() == 50_000 - 16 * 128 && count(cast, "Circuitry_Ingot_Steel") == 1, "steel takes 24 ticks, with carbon first");
        take(cast, "Circuitry_Ingot_Steel");
        insert(cast, GOLD, 1);
        insert(cast, "Ingredient_Crystal_Red", 1);
        test.expect(count(spin, POWDER) == 1, "the 38-tick spin is still running");
        test.later(5, () -> {
            test.expect(at(spin).getAmount() == 10_000 - 25 * 64, "one 1.25-second carbon separation costs 1,600 E");
            take(spin, "Circuitry_Carbon_Fibre");
            at(spin).setEnergy(10_000);
            insert(spin, CAKE, 2);
        });
    }

    private void toggle() {
        test.expect(LeverInteraction.use(world, spin.x, spin.y, spin.z + 1), "switch the centrifuge input");
    }

    private void paused() {
        energy = at(spin).getAmount();
        progress = at(spin).progressShare();
        test.expect(progress > 0 && state(spin).equals(Assembly.BUILT) && at(spin).status() == PoweredMachine.Status.PAUSED,
            "a signal pauses the rotor midway through a batch");
        test.expect(state(cast).equals("WorkingLong"), "electrum uses the slower pour");
        screens.refinery(cast, spin);
    }

    private void resume() {
        test.expect(progress == at(spin).progressShare() && energy == at(spin).getAmount(), "no progress or power lost to the pause");
        toggle();
    }

    private void disassemble() {
        test.expect(at(cast).getAmount() == 50_000 - (16 + 50) * 128, "electrum used one long pour");
        take(cast, "Circuitry_Ingot_Electrum");
        test.expect(state(spin).equals("WorkingLong") && count(spin, CRYSTAL) == 1 && count(spin, DUST) == 3 && count(spin, CAKE) == 1,
            "the first job filled both trays before the second started");
        place(spin, 1, 0, "air");
    }

    private void rebuild() {
        energy = at(spin).getAmount();
        progress = at(spin).progressShare();
        test.expect(Blocks.DEFAULT_STATE.equals(state(spin)) && port(spin) == null && progress > 0,
            "the centrifuge folds up with a partial batch");
        place(spin, 1, 0, PISTON);
    }

    private void stillPacked() {
        test.expect(state(spin).equals(Assembly.UNFOLD) && energy == at(spin).getAmount() && progress == at(spin).progressShare(),
            "the full rotor test completes before work resumes");
    }

    private void spinning() {
        test.expect(state(spin).equals("WorkingLong") && progress < at(spin).progressShare(), "the rotor resumes the second batch");
        screens.refinery(cast, spin);
    }

    private void transfer() {
        test.expect(at(spin).getAmount() == 10_000 - 100 * 64 && count(spin, DUST) == 6 && count(spin, CRYSTAL) == 2,
            "two concentrates yield two matching crystals and six small dusts for exactly two jobs");
        ItemStack pair = port(spin).extract(2, stack -> CRYSTAL.equals(stack.getItemId()), false);
        at(cast).setEnergy(1280);
        test.expect(pair != null && port(cast).insert(pair, false) == 2, "the foundry takes the centrifuge's pair in one slot");
    }

    private void noEnergy() {
        test.expect(at(cast).status() == PoweredMachine.Status.NO_ENERGY && Math.abs(at(cast).progressShare() - 15f / 75) < .001f,
            "casting stops at the exact amount of work paid for");
        screens.refinery(cast, spin);
        at(cast).setEnergy(50_000);
    }

    private void finished() {
        test.expect(count(cast, "Ingredient_Bar_Copper") == 3 && count(cast, CRYSTAL) == 0 && at(cast).getAmount() == 50_000 - 40 * 128,
            "a pair of crystals makes exactly three bars, including after a power cut");
        screens.refinery(cast, spin);
    }
}
