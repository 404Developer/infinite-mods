package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.List;

/** Switch the live server between 20, 30 and 60 TPS during one authorized shot. */
record LaserRateTests(SelfTest test, World world, int x, int y, int z) {
    private static final String ORE = "Ore_Copper_Stone";
    private static final int[] RATES = {60, 60, 20, 60, 30, 60, 30, 20, 30, 60, 60, 30, 60, 20};

    void run(Runnable next) {
        int original = world.getTps();
        world.setTps(60);
        for (int dx : List.of(0, 6)) {
            test.place(x + dx, y, z, MiningMachines.LASER, Direction.UP);
            test.place(x + dx, y, z + 4, ORE, Direction.UP);
        }
        test.later(6, () -> {
            for (int dx : List.of(0, 6)) {
                for (var part : Assemblies.of(world).missing(x + dx, y, z)) {
                    test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
                }
            }
        });
        test.later(14, () -> test.when(() -> Assemblies.isReady(world, x, y, z)
                && Assemblies.isReady(world, x + 6, y, z), 10 * 60, () -> {
            test.expect(Blocks.place(world, x + 6, y, z - 1, "Circuitry_Speed_Module",
                ModulePlacement.rotation(Direction.SOUTH)), "fit Speed on the second mixed-rate laser");
            var operator = new PretendPlayer();
            operator.join();
            test.when(operator::hasJoined, 60 * 60, () -> {
                operator.keepUp(true);
                test.later(15, () -> {
                    int cost = MiningMachine.laserCost(ORE);
                    for (int dx : List.of(0, 6)) {
                        operator.stand(x + dx + .5, y + 1, z - 1.5);
                        var laser = MiningMachines.at(world, x + dx, y, z);
                        laser.setEnergy(20_000);
                        test.expect(QuarryWork.configure(world, x + dx, y, z, operator.ref(), QuarryWork.Action.START),
                            "authorize a mixed-rate laser shot at " + dx);
                    }
                    operator.stand(x - 1.5, y, z - 1.5);
                    step(0, 0, Math.ceilDiv(cost, 128), () -> {
                        world.setTps(original);
                        next.run();
                    });
                });
            });
        }));
    }

    /** Count elapsed sixtieths of a second as exact integers, independently of the controller clock. */
    private void step(int number, int previous, int required, Runnable next) {
        int rate = RATES[number % RATES.length];
        world.setTps(rate);
        test.later(1, () -> {
            int elapsed = previous + 60 / rate;
            test.expect(world.getTps() == rate, "mixed-rate world tick " + number + " at " + rate);
            for (int dx : List.of(0, 6)) {
                int divisor = dx == 0 ? 3 : 2; // 20 optical steps per second or 30 with Speed.
                if (previous / divisor >= required) continue;
                var laser = MiningMachines.at(world, x + dx, y, z);
                var target = Blocks.type(world, x + dx, y, z + 4);
                int earned = elapsed / divisor;
                if (earned < required) {
                    int actual = Math.round(laser.progressShare() * required);
                    test.expect(actual == earned && ORE.equals(target.getId()) && laser.output().isEmpty()
                            && laser.getAmount() == 20_000,
                        "laser " + dx + " earned " + earned + "/" + required + " steps after " + elapsed
                            + "/60 s at " + rate + " TPS, measured " + actual + " with " + laser.getAmount() + " E");
                } else {
                    int price = MiningMachine.laserCost(ORE);
                    int cost = dx == 0 ? price : (int) (price * 1.8 / 1.5);
                    test.expect(target == BlockType.EMPTY && laser.getAmount() == 20_000 - cost
                            && Containers.stacks(laser.output()).stream().anyMatch(s -> s.getItemId().equals("Ore_Copper")),
                        "mixed-rate laser " + dx + " completes exactly one paid shot after " + elapsed + "/60 s");
                }
            }
            if (elapsed / 3 < required) step(number + 1, elapsed, required, next);
            else next.run();
        });
    }
}
