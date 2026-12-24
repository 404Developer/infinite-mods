package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** The first world tick after a break must show loose blocks, even midway through an animation. */
final class InstantDisassemblyTests {
    private static final String ASSEMBLER = "Circuitry_Assembler";
    private static final String COPPER = "Circuitry_Core_Copper";
    private static final String PRISM = "Circuitry_Core_Prism";
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final String EFFICIENCY = "Circuitry_Efficiency_Module";
    private static final String AIR = "air";
    private static final String STONE = "Rock_Stone";

    private final SelfTest test;
    private final World world;
    private final Rig bench;
    private final Rig turbine;
    private final Rig station;

    InstantDisassemblyTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        bench = new Rig(pack(x + 6, y, z + 8), ASSEMBLER, COPPER, PRISM);
        turbine = new Rig(pack(x + 14, y, z + 8), SteamTurbines.TURBINE, COPPER, Cores.FRAME, PRISM);
        station = new Rig(pack(x + 21, y, z + 18), Transmission.STATION, COPPER);
    }

    int schedule() {
        if (bench.parts.isEmpty() || turbine.parts.isEmpty() || station.parts.isEmpty()) {
            test.fail("the disassembly yard needs the assembler, turbine and drone station plans");
            return 0;
        }
        test.step(0, this::clear);
        interruptedTurbine();
        savedStation();
        workingAssembler();
        test.step(440, this::clear);
        return 441;
    }

    private void clear() {
        for (Rig rig : new Rig[]{bench, turbine, station}) {
            clear(rig.base);
            rig.parts.keySet().forEach(this::clear);
        }
    }

    private void clear(long pos) {
        if (block(pos) != BlockType.EMPTY) {
            put(pos, AIR);
        }
    }

    private BlockType block(long pos) {
        return Blocks.type(world, x(pos), y(pos), z(pos));
    }

    private String state(long pos) {
        return Blocks.state(world, x(pos), y(pos), z(pos));
    }

    private void put(long pos, String id) {
        if (!Blocks.place(world, x(pos), y(pos), z(pos), id, RotationTuple.NONE)) {
            test.fail("could not place " + id + " at " + x(pos) + ", " + y(pos) + ", " + z(pos));
        }
    }

    private void interruptedTurbine() {
        long outer = offset(turbine.base, -1, 0, 0);
        long top = offset(turbine.base, UP);
        test.step(6, () -> {
            turbine.parts.put(outer, AIR);
            turbine.place(true);
        });
        test.step(7, () -> {
            turbine.loose("a saved Fold with a missing frame", false);
            turbine.replace(outer, COPPER);
        });
        test.step(16, () -> {
            turbine.joined(Assembly.FIT, 0);
            turbine.replace(top, AIR);
        });
        test.step(17, () -> {
            turbine.loose("a break during Fit", false);
            turbine.replace(top, PRISM);
        });
        test.step(27, () -> turbine.joined(Assembly.FIT, 0));
        test.step(62, () -> {
            turbine.joined(Assembly.UNFOLD, 0);
            turbine.replace(outer, AIR);
        });
        test.step(63, () -> turbine.loose("a break during Unfold", false));
        test.step(122, () -> {
            turbine.loose("the cancelled animations reaching their old deadlines", false);
            turbine.replace(outer, COPPER);
        });
        test.step(129, () -> turbine.joined(Assembly.FIT, 0));
        test.step(164, () -> turbine.joined(Assembly.UNFOLD, 0));
        test.step(224, () -> {
            turbine.joined(Assembly.BUILT, 10f / 3);
            var rotor = SteamTurbines.at(world, x(outer), y(outer), z(outer));
            var inlet = FluidLookup.find(world, x(top), y(top), z(top), UP);
            test.expect(rotor != null && inlet != null && inlet.insert("Steam", 30, false) == 30
                    && rotor.steam().amount() == 30,
                "the restored turbine accepts steam through its prism core");
        });
        test.step(232, () -> breakRunningTurbine(top));
    }

    private void breakRunningTurbine(long top) {
        turbine.joined(PoweredMachines.WORKING, 10f / 3);
        long base = turbine.base;
        var rotor = SteamTurbines.at(world, x(base), y(base), z(base));
        if (!test.expect(rotor != null && rotor.working() && rotor.steam().amount() > 0
                && rotor.water().amount() > 0 && rotor.getAmount() > 0, "the turbine is generating before the break")) {
            return;
        }
        int steam = rotor.steam().amount(), water = rotor.water().amount();
        long energy = rotor.getAmount();
        turbine.replace(top, AIR);
        test.later(1, () -> {
            turbine.loose("losing the upper core while generating", false);
            var stopped = SteamTurbines.at(world, x(base), y(base), z(base));
            test.expect(stopped != null && !stopped.working() && stopped.getAmount() == energy
                    && stopped.steam().amount() == steam && stopped.water().amount() == water,
                "the loose turbine stops immediately and keeps its charge, steam and water");
            turbine.replace(top, PRISM);
        });
        test.later(10, () -> turbine.joined(Assembly.FIT, 0));
        test.later(46, () -> turbine.joined(Assembly.UNFOLD, 0));
        test.later(102, () -> turbine.joined(PoweredMachines.WORKING, 10f / 3));
        test.later(130, () -> {
            turbine.joined(Assembly.BUILT, 10f / 3);
            var done = SteamTurbines.at(world, x(top), y(top), z(top));
            test.expect(done != null && done.steam().amount() == 0 && done.water().amount() == 27 && done.getAmount() > energy,
                "the repaired turbine finishes the original 30 mB with exactly 27 mB of condensate");
        });
    }

    private void savedStation() {
        long base = station.base;
        test.step(10, () -> station.place(true));
        test.step(14, () -> station.joined(Assembly.FIT, 0));
        test.step(55, () -> station.joined(Assembly.UNFOLD, 0));
        test.step(112, () -> {
            station.joined(Assembly.BUILT, 2);
            put(base, AIR);
        });
        test.step(113, () -> {
            station.loose("removing the drone station controller", true);
            test.expect(station.parts.keySet().stream().allMatch(p -> Transmission.at(world, x(p), y(p), z(p)) == null),
                "the eleven loose copper cores have no remaining drone station");
            put(base, Transmission.STATION);
        });
        test.step(119, () -> station.joined(Assembly.FIT, 0));
        test.step(215, () -> station.joined(Assembly.BUILT, 2));
    }

    private PoweredMachine machine() {
        return PoweredMachines.at(world, x(bench.base), y(bench.base), z(bench.base));
    }

    private void workingAssembler() {
        long bottom = offset(bench.base, -1, 0, 0);
        long piston = offset(bench.base, UP);
        test.step(5, () -> bench.place(false));
        test.step(150, () -> {
            bench.joined(Assembly.BUILT, 4.5f);
            var machine = machine();
            if (test.expect(machine != null && machine.moduleLimit() == 7,
                    "copper and prism unlock seven slots before work starts")) {
                machine.setEnergy(50_000);
                machine.input().setItemStackForSlot((short) 0, new ItemStack(SPEED));
                machine.input().setItemStackForSlot((short) 1, new ItemStack(EFFICIENCY));
            }
        });
        test.step(166, () -> {
            bench.joined("WorkingLong", 4.5f);
            var running = machine();
            if (running == null) {
                test.fail("the assembler lost its component before disassembly");
                return;
            }
            long energy = running.getAmount();
            float progress = running.progressShare();
            test.expect(running.status() == PoweredMachine.Status.WORKING && progress > 0 && progress < 1
                    && energy < 50_000 && ItemLookup.find(world, x(piston), y(piston), z(piston), UP) != null,
                "the assembled workshop has paid for part of its splice before losing a core");
            bench.replace(bottom, AIR);
            test.later(1, () -> {
                bench.loose("losing a copper core while working", false);
                paused(energy, progress);
                bench.replace(piston, AIR);
            });
            test.later(2, () -> {
                bench.loose("a second break one tick later", false);
                bench.replace(bottom, PRISM);
            });
            test.later(3, () -> {
                bench.loose("replacing the core before the piston", false);
                bench.replace(piston, "Circuitry_Piston");
            });
            test.later(10, () -> {
                bench.joined(Assembly.FIT, 0);
                paused(energy, progress);
            });
            test.later(55, () -> {
                bench.joined(Assembly.UNFOLD, 0);
                paused(energy, progress);
            });
            test.later(150, () -> {
                bench.joined("WorkingLong", 7);
                test.expect(machine().moduleLimit() == 10 && machine().progressShare() > progress && machine().getAmount() < energy,
                    "the splice resumes with both prism cores and the larger module allowance");
            });
        });
        test.step(420, () -> {
            bench.joined(Assembly.BUILT, 7);
            completed();
            bench.replace(bottom, COPPER);
        });
        test.step(421, () -> {
            bench.joined(Assembly.BUILT, 4.5f);
            test.expect(machine().moduleLimit() == 7, "a direct compatible core swap updates the allowance without restarting");
            bench.replace(bottom, STONE);
        });
        test.step(422, () -> {
            bench.loose("replacing a fitted core directly with stone", false);
            completed();
            machine().output().clear();
        });
    }

    private void paused(long energy, float progress) {
        var machine = machine();
        test.expect(machine != null && machine.getAmount() == energy && machine.progressShare() == progress
                && new ItemStack(SPEED).equals(machine.input().getItemStack((short) 0))
                && new ItemStack(EFFICIENCY).equals(machine.input().getItemStack((short) 1))
                && Containers.stacks(machine.input()).size() == 2 && machine.output().isEmpty()
                && machine.moduleLimit() == 4 && ItemLookup.find(world, x(bench.base), y(bench.base), z(bench.base), UP) == null,
            "the two inputs, paid progress and charge stay fixed with no usable ports or bonus slots");
    }

    private void completed() {
        var machine = machine();
        var output = Containers.stacks(machine.output());
        test.expect(machine.input().isEmpty() && output.size() == 1 && output.getFirst().getQuantity() == 1
                && "Circuitry_Spliced_Module".equals(output.getFirst().getItemId()) && machine.getAmount() == 50_000 - 64 * 128,
            "the repaired assembler has exactly one splice and paid for a single 3.2-second cycle");
    }

    /** Keep the expected identities independently of the assembly's live ownership map. */
    private final class Rig {
        final long base;
        final String id;
        final Map<Long, String> parts = new LinkedHashMap<>();

        Rig(long base, String id, String... cores) {
            this.base = base;
            this.id = id;
            var plan = Assembly.of(BlockType.getAssetMap().getAsset(id));
            if (plan == null) {
                return;
            }
            int frame = 0;
            for (var spot : plan.blueprint().spots()) {
                String part = Cores.FRAME.equals(spot.part()) ? cores[frame++ % cores.length] : spot.part();
                parts.put(spot.at(base, RotationTuple.NONE), part);
            }
        }

        void place(boolean saved) {
            // Replay saved block IDs on this floor without unloading another test's chunk.
            for (var part : parts.entrySet()) {
                String name = part.getValue();
                if (!AIR.equals(name)) {
                    put(part.getKey(), saved ? variant(name, Assembly.BUILT) : name);
                }
            }
            put(base, saved ? variant(id, Assembly.FOLD) : id);
            if (saved) {
                test.expect(Assembly.FOLD.equals(state(base)) && parts.entrySet().stream().allMatch(part ->
                        AIR.equals(part.getValue()) || Assembly.BUILT.equals(state(part.getKey()))),
                    id + " starts with its legacy Fold model and hidden saved parts");
            }
        }

        private String variant(String name, String state) {
            return BlockType.getAssetMap().getAsset(name).getBlockForState(state).getId();
        }

        void replace(long at, String part) {
            if (parts.replace(at, part) == null) {
                test.fail(id + " has no part site at " + BlockPos.toString(at));
                return;
            }
            put(at, part);
        }

        void joined(String stage, float quality) {
            boolean ready = quality > 0;
            var controller = Blocks.withoutState(block(base));
            test.expect(controller != null && id.equals(controller.getId()) && stage.equals(state(base))
                    && Assemblies.of(world).isBuilt(x(base), y(base), z(base))
                    && Assemblies.isReady(world, x(base), y(base), z(base)) == ready
                    && Assemblies.quality(world, base) == quality && Assemblies.parts(world, base).length == parts.size(),
                id + " is in " + stage + " with verified grade " + quality + " (got " + state(base)
                    + ", grade " + Assemblies.quality(world, base) + ")");
            test.expect(parts.entrySet().stream().allMatch(entry -> {
                long p = entry.getKey();
                var type = Blocks.withoutState(block(p));
                return type != null && entry.getValue().equals(type.getId()) && state(p).startsWith(Assembly.BUILT)
                    && Blocks.base(world, x(p), y(p), z(p)) == base && Assemblies.quality(world, p) == quality;
            }), id + " owns all original parts during " + stage);
        }

        void loose(String cause, boolean removed) {
            var assemblies = Assemblies.of(world);
            test.expect(single(base, removed ? AIR : id) && !assemblies.isBuilt(x(base), y(base), z(base))
                    && Assemblies.parts(world, base).length == 0
                    && (removed || !Assemblies.isReady(world, x(base), y(base), z(base))),
                id + " has no merged model or assembly after " + cause + " (got " + state(base) + ")");
            parts.forEach((p, expected) -> test.expect(single(p, expected),
                expected + " at " + BlockPos.toString(p) + " stands alone after " + cause + " (got " + state(p) + ")"));
            var missing = assemblies.missing(x(base), y(base), z(base));
            long count = parts.values().stream().filter(name -> AIR.equals(name) || STONE.equals(name)).count();
            test.expect(missing.size() == count && missing.stream().allMatch(site ->
                    (site.clear() ? AIR : STONE).equals(parts.get(site.pos()))),
                id + " reports exactly the absent and obstructed sites after " + cause);
        }

        private boolean single(long pos, String expected) {
            BlockType actual = block(pos);
            return actual != null && actual == (AIR.equals(expected) ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(expected))
                && Blocks.DEFAULT_STATE.equals(state(pos)) && Blocks.base(world, x(pos), y(pos), z(pos)) == pos
                && Blocks.spaces(world, x(pos), y(pos), z(pos)).length == 1 && Assemblies.quality(world, pos) == 0
                && EnergyLookup.find(world, x(pos), y(pos), z(pos), UP) == null
                && ItemLookup.find(world, x(pos), y(pos), z(pos), UP) == null
                && FluidLookup.find(world, x(pos), y(pos), z(pos), UP) == null;
        }
    }
}
