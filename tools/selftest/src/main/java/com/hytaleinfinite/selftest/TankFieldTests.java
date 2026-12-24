package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A section can have no local liquid or saved settings and still belong to a larger tank. */
final class TankFieldTests {
    private final SelfTest test;
    private final World world;
    private final Rig join, column, queue, fill, pipe, shutters;
    private final List<Rig> all;

    TankFieldTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        // The seed beds reuse these six columns at y=245. Keep the tank floor,
        // machine frames and upper sections clear of both those beds and y=233.
        int level = 240;
        join = survey.new Rig(5, KineticTank.CREATIVE, level);
        column = survey.new Rig(6, KineticTank.CREATIVE, level);
        queue = survey.new Rig(7, KineticTank.CREATIVE, level);
        fill = survey.new Rig(8, KineticTank.BLOCK, level);
        pipe = survey.new Rig(9, KineticTank.BLOCK, level);
        shutters = survey.new Rig(10, KineticTank.BLOCK, level);
        all = List.of(join, column, queue, fill, pipe, shutters);
    }

    void run(PretendPlayer owner, Runnable next) {
        all.forEach(r -> r.build(owner));
        test.later(6, () -> all.forEach(Rig::frame));
        test.when(() -> all.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            test.place(join.px, join.py + 1, join.pz, join.id, Direction.UP);
            test.expect(!fill.placer().takes(new ItemStack(fill.id)
                .withMetadata("KineticTankSection", KineticTank.CODEC, new KineticTank())),
                "only a plain new section can enter a placing arm");
            all.forEach(Rig::supply);
            test.later(2 * world.getTps(), () -> prepare(owner, next));
        });
    }

    private KineticTank tank(Rig r) { return KineticTank.at(world, r.px, r.py, r.pz); }

    private boolean untouched(Rig r) {
        return tank(r) != null && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty()
            && DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 1, r.pz - 1),
                new Vector3d(r.px + 2, r.py + 3, r.pz + 2)).isEmpty();
    }

    private void prepare(PretendPlayer owner, Runnable next) {
        var existing = KineticTank.at(world, join.px, join.py + 1, join.pz);
        test.expect(existing != null && KineticTank.sections(existing.fluidPort(null)) == 1
            && Blocks.type(world, join.px, join.py, join.pz) == BlockType.EMPTY && join.placer().getAmount() == 400
            && Containers.stacks(join.placer().input()).equals(List.of(new ItemStack(join.id))),
            "the Placer cannot merge into a suspended Creative tank or spend its stock");
        join.placer().setEnergy(0);
        if (!test.expect(tank(column) != null && tank(queue) != null, "two idle Creative shells ready for Dig")) {
            next.run();
            return;
        }
        test.place(column.px, column.py + 1, column.pz, column.id, Direction.UP);
        var trays = tank(queue).exchange();
        test.expect(trays != null && trays.insert(new ItemStack(FluidContainers.EMPTY), false) == 1,
            "the Creative exchange takes a single shell before Dig");
        column.breaker().setEnergy(5240);
        queue.breaker().setEnergy(5240);
        boolean placed = test.expect(tank(fill) != null && tank(pipe) != null && tank(shutters) != null,
            "fresh mechanical tank sections accept powered placement");
        if (placed) {
            test.place(pipe.px + 1, pipe.py, pipe.pz, "Circuitry_Fluid_Pipe", Direction.UP);
            test.expect(KineticTanks.wrench(world, shutters.px, shutters.py, shutters.pz), "close the tank shutters");
            for (var r : List.of(fill, pipe, shutters)) r.breaker().setEnergy(5240);
        }
        var guard = BreakGuard.observe(world, new Vector3i(fill.px, fill.py, fill.pz), () ->
            test.expect(tank(fill).fluidPort(null).insert("Water", 37, false) == 37, "37 mB arrive during the native break event"));
        test.later(5 * world.getTps(), () -> {
            guard.close();
            var upper = KineticTank.at(world, column.px, column.py + 1, column.pz);
            test.expect(untouched(column) && upper != null && KineticTank.sections(upper.fluidPort(null)) == 2,
                "even Creative Dig preserves both sections of a shared empty tank");
            var water = new ItemStack(FluidContainers.WATER);
            test.expect(untouched(queue) && water.equals(trays.extract(1, any -> true, false)),
                "a finished canister prevents pickup until withdrawn");
            if (!placed) {
                next.run();
                return;
            }
            test.expect(owner.ref().getUuid().equals(guard.actor()) && untouched(fill)
                && tank(fill).fluidPort(null).extract("Water", 37, false) == 37,
                "a last-moment fill protects the exact contents and all Dig power");
            test.expect(untouched(pipe), "the adjacent fluid pipe protects an empty section");
            test.expect(untouched(shutters) && KineticTanks.wrench(world, shutters.px, shutters.py, shutters.pz),
                "closed shutters protect an empty tank until reset");
            test.place(pipe.px + 1, pipe.py, pipe.pz, "air", Direction.UP);
            test.later(5 * world.getTps(), () -> {
                for (var r : List.of(fill, pipe, shutters, queue)) {
                    r.finish();
                    test.expect(Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))),
                        "the cleared tank yields exactly one plain shell at " + r.px + " " + r.pz);
                }
                next.run();
            });
        });
    }
}
