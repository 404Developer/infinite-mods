package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;
import org.joml.Vector3i;

/** Full builds, real item ports and jobs at both speeds, with a rebuild in the middle of a job. */
final class WorkshopTests {
    private static final String GRINDER = "Circuitry_Grinder";
    private static final String ASSEMBLER = "Circuitry_Assembler";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String ORE = "Ore_Copper";
    private static final String COIL = "Circuitry_Heating_Coil";
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String CAKE = "Circuitry_Concentrate_Copper";
    private static final String SMALL = "Circuitry_Concentrate_Small_Copper";
    private static final String SMALL_GOLD = "Circuitry_Concentrate_Small_Gold";
    private static final String ADAMANTITE = "Ore_Adamantite";
    private static final String SMALL_THORIUM = "Circuitry_Concentrate_Small_Thorium";

    private final SelfTest test;
    private final World world;
    private final ScreenTests screens;
    private final Vector3i mill;
    private final Vector3i secondMill;
    private final Vector3i bench;
    private long savedEnergy;
    private float savedProgress;

    WorkshopTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.screens = screens;
        mill = new Vector3i(x, y, z);
        secondMill = new Vector3i(x + 3, y, z);
        bench = new Vector3i(x + 6, y, z);
    }

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, () -> {
            build(mill, GRINDER, 7);
            build(secondMill, GRINDER, 7);
            build(bench, ASSEMBLER, 3);
        });
        test.step(start + 4, () -> {
            for (Vector3i p : List.of(mill, bench)) {
                test.expect(state(p).equals(Assembly.FIT) && port(p) == null, "the " + p.x + " machine fits its parts before taking items");
            }
        });
        test.step(start + 8, () -> Blocks.place(world, bench.x, bench.y + 1, bench.z, "air", Direction.UP));
        test.step(start + 13, () -> {
            test.expect(Blocks.DEFAULT_STATE.equals(state(bench)), "taking out the piston interrupts the first stage");
            test.place(bench.x, bench.y + 1, bench.z, "Circuitry_Piston", Direction.UP);
        });
        test.step(start + 40, () -> test.expect(state(mill).equals(Assembly.UNFOLD) && state(bench).equals(Assembly.FIT),
            "only the arm restarts its opening animation"));
        test.step(start + 56, () -> {
            for (Vector3i p : List.of(mill, bench)) {
                test.expect(state(p).equals(Assembly.UNFOLD) && port(p) == null, "the " + p.x + " machine lifts its head before taking items");
            }
        });
        test.step(start + 153, () -> test.expect(state(bench).equals(Assembly.BUILT) && state(mill).equals(Assembly.UNFOLD),
            "the arm unfolds before the mill"));
        int ready = start + 185;
        test.step(ready, this::fill);
        test.step(ready + 5, this::start);
        test.step(ready + 15, this::working);
        test.step(ready + 33, () -> screens.workshop(mill, bench, 9, 16));
        test.step(ready + 39, () -> test.expect(count(bench, COIL) == 0 && count(mill, CAKE) == 0, "neither machine finishes early"));
        test.step(ready + 43, this::coils);
        test.step(ready + 53, this::ground);
        test.step(ready + 75, this::rebuild);
        test.step(ready + 80, this::restore);
        test.step(ready + 145, this::packed);
        test.step(ready + 170, this::blocked);
        test.step(ready + 221, this::resumed);
        // The new piston starts another 4.44 second deployment before the remaining 40 ticks of work.
        int battery = ready + 80 + Math.round(4.44f * world.getTps()) + 40;
        test.step(battery + 5, this::finished);
        test.step(battery + 30, this::idle);
        // Leave them built for the player tests. The next run clears them first.
        return battery + 36;
    }

    /** Run a whole stack with no extraction. The fourth ore used to stall after both metals packed. */
    int grindStack(int start) {
        int ticks = 45;
        test.step(start, () -> insert(secondMill, ADAMANTITE, 25));
        // A full buffer lasts just over four ores.
        for (int ore = 0; ore < 25; ore += 4) {
            test.step(start + ore * ticks, () -> at(secondMill).setEnergy(50_000));
        }
        test.step(start + 4 * ticks + 3, () -> test.expect(count(secondMill, ADAMANTITE) == 21
            && count(secondMill, SMALL_THORIUM) == 12, "a fourth ore fits after packing the first three"));
        int done = start + 25 * ticks + 4;
        test.step(done, () -> {
            test.expect(at(secondMill).input().isEmpty() && count(secondMill, "Circuitry_Concentrate_Adamantite") == 33
                && count(secondMill, "Circuitry_Concentrate_Small_Adamantite") == 3 && count(secondMill, SMALL_THORIUM) == 75,
                "25 Adamantite ores yield 33 concentrates, 3 small ones and 75 small Thorium pieces without emptying the tray");
            ItemStack nine = port(secondMill).extract(9, s -> SMALL_THORIUM.equals(s.getItemId()), false);
            port(secondMill).extract(100, s -> "Circuitry_Concentrate_Adamantite".equals(s.getItemId()), false);
            test.expect(nine != null && port(secondMill).insert(nine, false) == 9, "feed nine secondary pieces back into the grinder");
        });
        test.step(done + ticks + 4, () -> test.expect(count(secondMill, "Circuitry_Concentrate_Thorium") == 1
            && count(secondMill, SMALL_THORIUM) == 66, "nine small Thorium pieces make one concentrate as a separate job"));
        return done + ticks + 5;
    }

    private void clear() {
        for (Vector3i p : List.of(mill, secondMill, bench)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 1; dy++) {
                        Blocks.place(world, p.x + dx, p.y + dy, p.z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void build(Vector3i p, String id, int parts) {
        test.place(p.x, p.y, p.z, id, Direction.UP);
        Assemblies assemblies = Assemblies.of(world);
        var missing = assemblies.missing(p.x, p.y, p.z);
        test.expect(missing.size() == parts && port(p) == null, id + " starts packed and needs " + parts + " parts");
        for (var part : missing) {
            int x = BlockPos.x(part.pos()), y = BlockPos.y(part.pos()), z = BlockPos.z(part.pos());
            test.place(x, y, z, part.part(), Direction.UP);
            test.expect(assemblies.missing(p.x, p.y, p.z).size() == --parts, id + " now lacks " + parts);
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

    private int count(Vector3i p, String id) {
        return at(p).contents().stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void insert(Vector3i p, String id, int count) {
        ItemPort port = port(p);
        ItemStack stack = new ItemStack(id, count);
        test.expect(port != null && port.insert(stack, true) == count && port.insert(stack, false) == count,
            "the top part takes " + count + " " + id);
    }

    private void fill() {
        for (Vector3i p : List.of(mill, bench)) {
            var tap = EnergyLookup.find(world, p.x, p.y + 1, p.z, Direction.UP);
            test.expect(tap != null && tap.getCapacity() == 50_000 && tap.insert(10_000, true) == (p == mill ? 2048 : 1024),
                "the machine takes power through its top part at its own rate");
        }
        test.expect(at(mill).outputSlots() == 3 && at(bench).inputSlots() == 4, "the mill has three outputs and the bench four inputs");
        test.expect(port(bench).insert(new ItemStack(ORE, 1), false) == 0, "the assembler refuses raw ore");
        insert(mill, ORE, 3);
        insert(bench, COPPER, 3);
        at(bench).setEnergy(50_000);
        test.expect(MachineRecipes.of(GRINDER).stream().filter(r -> r.getId().contains("_Grinding_Ore_")).count() == 37,
            "all ten loose ores and 27 ore blocks have grinder recipes");
        test.expect(MachineRecipes.find("Circuitry_Pulverizer", new ItemStack(CAKE, 1)) != null,
            "the pulverizer can finish the concentrate");
    }

    private void start() {
        test.expect(at(mill).status() == PoweredMachine.Status.NO_ENERGY && count(mill, ORE) == 3, "no energy costs no ore");
        test.expect(at(bench).status() == PoweredMachine.Status.TOO_FEW && at(bench).getAmount() == 50_000,
            "incomplete ingredients cost no energy");
        at(mill).setEnergy(50_000);
        insert(bench, IRON, 1);
    }

    private void working() {
        for (Vector3i p : List.of(mill, bench)) {
            test.expect(state(p).equals("Working") && at(p).progressShare() > 0, "the short job moves the head");
        }
        screens.workshop(mill, bench, 1, 8);
    }

    private void coils() {
        test.expect(count(bench, COIL) == 2 && count(bench, COPPER) == 0 && count(bench, IRON) == 0
            && at(bench).getAmount() == 50_000 - 36 * 128, "a single stack and a bar in reverse order make two coils in 1.2 s");
        test.expect(port(bench).extract(2, s -> COIL.equals(s.getItemId()), false).getQuantity() == 2, "take coils through the top");
        insert(bench, "Ingredient_Crystal_Cyan", 1);
        insert(bench, COIL, 1);
        insert(bench, COPPER, 1);
        insert(bench, FRAME, 1);
    }

    private void ground() {
        test.expect(count(mill, ORE) == 2 && count(mill, CAKE) == 1 && count(mill, SMALL) == 3
            && count(mill, SMALL_GOLD) == 3, "one ore fills the three output slots in 1.5 s");
        test.expect(state(bench).equals("WorkingLong"), "a battery takes a long cycle");
    }

    @SuppressWarnings("deprecation")
    private void rebuild() {
        var saved = PoweredMachine.CODEC.decode(PoweredMachine.CODEC.encode(at(bench)));
        test.expect(saved != null && saved.inputSlots() == 4 && saved.contents().size() == 4 && saved.getAmount() == at(bench).getAmount(),
            "a saved assembler keeps all four ingredients and its energy");
        savedEnergy = at(bench).getAmount();
        savedProgress = at(bench).progressShare();
        Blocks.place(world, bench.x, bench.y + 1, bench.z, "air", Direction.UP);
    }

    private void restore() {
        test.expect(Blocks.DEFAULT_STATE.equals(state(bench)) && port(bench) == null && at(bench).getAmount() == savedEnergy
            && at(bench).contents().size() == 4 && at(bench).progressShare() == savedProgress,
            "taking off the piston packs the arm up with the entire job inside");
        test.place(bench.x, bench.y + 1, bench.z, "Circuitry_Piston", Direction.UP);
    }

    private void packed() {
        test.expect(state(bench).equals(Assembly.UNFOLD) && port(bench) == null && at(bench).getAmount() == savedEnergy
            && at(bench).progressShare() == savedProgress, "the arm lifts before the saved job resumes");
        test.expect(count(mill, ORE) == 0 && count(mill, CAKE) == 4 && count(mill, SMALL_GOLD) == 9 && count(mill, SMALL) == 0
            && at(mill).getAmount() == 50_000 - 135 * 256, "three batches pack only copper and keep all nine small gold pieces");
        insert(mill, "Rock_Stone", 1);
        at(mill).setEnergy(50_000);
        at(mill).output().addItemStack(new ItemStack(IRON, 1), false, false, true);
    }

    private void blocked() {
        test.expect(at(mill).status() == PoweredMachine.Status.FULL && at(mill).getAmount() == 50_000 && count(mill, "Rock_Stone") == 1,
            "a blocked output keeps its stone and power");
        port(mill).extract(1, s -> IRON.equals(s.getItemId()), false);
    }

    private void resumed() {
        test.expect(state(mill).equals("WorkingLong"), "the grinder takes three seconds over a stone");
        test.expect(at(bench).progressShare() > savedProgress && at(bench).getAmount() < savedEnergy, "work resumes after the arm unfolds again");
    }

    private void finished() {
        test.expect(count(bench, "Circuitry_Battery") == 1 && at(bench).getAmount() == 50_000 - (36 + 72) * 128,
            "the four ingredients make a battery once, with no extra cost for the rebuild");
    }

    private void idle() {
        test.expect(count(mill, "Soil_Gravel") == 1 && Containers.stacks(at(mill).input()).isEmpty(), "stone becomes gravel once there's room");
        test.expect(state(bench).equals(Assembly.BUILT), "the assembler goes still");
        screens.workshop(mill, bench, 0, 0);
    }
}
