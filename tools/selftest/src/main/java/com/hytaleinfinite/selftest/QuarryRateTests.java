package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;

/** Actual eight-layer Quarry shafts. A fast drive must still authorize, reserve and pay for each cut. */
record QuarryRateTests(SelfTest test, World world, int x, int y, int z) {
    private static final int COST = 4 * 5240;
    private static final List<Integer> LANES = List.of(0, 6, 12, 18, 24);
    private static final List<Integer> RATES = List.of(20, 30, 60);

    private String material(int dx) { return dx == 6 ? "Ore_Iron_Stone" : "Rock_Stone"; }
    private FieldMachine machine(int dx) { return FieldMachines.at(world, x + dx, y, z); }

    void run(Runnable next) {
        int original = world.getTps();
        for (int dx : LANES) test.place(x + dx, y, z, FieldMachines.BREAKER, Direction.UP);
        test.later(6, () -> {
            for (int dx : LANES) for (int d : List.of(-1, 1)) {
                test.place(x + dx + d, y, z, "Circuitry_Machine_Frame", Direction.UP);
            }
        });
        test.later(12, () -> test.when(() -> LANES.stream().allMatch(dx -> Assemblies.isReady(world, x + dx, y, z)),
            original * 10, () -> {
                for (int dx : LANES) {
                    test.expect(Blocks.place(world, x + dx, y, z - 1, "Circuitry_Quarry_Module",
                            ModulePlacement.rotation(Direction.SOUTH))
                            && Blocks.place(world, x + dx + 2, y, z, "Circuitry_Specimen_Module",
                                ModulePlacement.rotation(Direction.WEST)),
                        "equip Quarry and Specimen at " + dx);
                    if (dx >= 12) test.expect(Blocks.place(world, x + dx - 2, y, z, "Circuitry_Burst_Module",
                        ModulePlacement.rotation(Direction.EAST)), "equip Burst at " + dx);
                }
                test.expect(hardness(0) == 1.5 && hardness(6) == 3, "stone and iron have distinct native hardness");
                prepare(0, () -> {
                    world.setTps(original);
                    next.run();
                });
            }));
    }

    private double hardness(int dx) {
        return BlockBreaking.hardness(BlockType.getAssetMap().getAsset(material(dx)));
    }

    private void prepare(int index, Runnable next) {
        if (index == RATES.size()) {
            next.run();
            return;
        }
        int rate = RATES.get(index);
        world.setTps(rate);
        for (int dx : LANES) {
            var head = machine(dx);
            head.setEnergy(0);
            head.output().clear();
            if (!head.crops()) head.toggleCrops();
            head.toggleCrops();
            for (int depth = 0; depth < 8; depth++) {
                if (Blocks.type(world, x + dx, y - depth, z + 1) == BlockType.EMPTY)
                    test.place(x + dx, y - depth, z + 1, material(dx), Direction.UP);
            }
        }
        test.later(rate, () -> begin(index, rate, next));
    }

    private void begin(int index, int rate, Runnable next) {
        for (short slot = 0; slot < 4; slot++) {
            machine(18).output().setItemStackForSlot(slot, new ItemStack("Soil_Dirt", 100));
        }
        var seen = new AtomicBoolean();
        var veto = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK
                    && c.x() == x + 12 && c.y() == y - 1 && c.z() == z + 1) {
                seen.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        for (int dx : LANES) {
            var head = machine(dx);
            test.expect(head.quarry() && head.digDepth() == 8 && head.speedFactor() == (dx >= 12 ? 64 : 8),
                "armed shaft " + dx + " at " + rate + " TPS");
            head.setEnergy(8 * COST);
        }
        test.later(1, () -> {
            test.expect(seen.get() && matches(12, 1), "a veto on the second same-tick cut stops Burst at " + rate + " TPS");
            test.expect(machine(18).status() == FieldMachine.Status.FULL && machine(18).getAmount() == 8 * COST
                    && material(18).equals(Blocks.type(world, x + 18, y, z + 1).getId()),
                "a full tray holds the entire Burst shaft at " + rate + " TPS");
        });
        for (int dx : List.of(0, 6, 24)) {
            // 15 move ticks and 40 work ticks per square, scaled by the head, drive and material.
            int speed = dx == 24 ? 64 : 8;
            double interval = rate * .15 * (15 + 40 * Math.sqrt(hardness(dx))) / (speed * 20);
            int finish = (int) Math.ceil(8 * interval);
            for (int t = 1; t <= finish; t++) {
                int tick = t;
                int expected = Math.min(8, (int) Math.floor(tick / interval + 1e-9));
                test.later(tick, () -> test.expect(matches(dx, expected),
                    (dx == 24 ? "Burst " : "") + "Quarry " + material(dx) + " at " + rate + " TPS, tick " + tick + " of " + finish
                        + " has " + expected + " paid cuts, measured " + (8 - machine(dx).getAmount() / COST)));
            }
        }
        test.later(rate, () -> {
            veto.close();
            test.expect(matches(12, 1) && machine(18).getAmount() == 8 * COST,
                "one paid first block and no bypass of the veto or blocked tray at " + rate + " TPS");
            machine(18).output().clear();
            test.later(rate, () -> {
                for (int dx : LANES) test.expect(matches(dx, 8)
                        && DroppedItems.within(world, new Vector3d(x + dx - 1, y - 8, z), new Vector3d(x + dx + 2, y + 2, z + 3)).isEmpty(),
                    "eight exact payments and eight intact items with no extra copies at " + dx + "/" + rate);
                prepare(index + 1, next);
            });
        });
    }

    private boolean matches(int dx, int count) {
        var head = machine(dx);
        if (head.getAmount() != (8 - count) * COST) return false;
        var expected = count == 0 ? List.<ItemStack>of() : List.of(new ItemStack(material(dx), count));
        if (!Containers.stacks(head.output()).equals(expected)) return false;
        for (int depth = 0; depth < 8; depth++) {
            var block = Blocks.type(world, x + dx, y - depth, z + 1);
            if (depth < count ? block != BlockType.EMPTY : !material(dx).equals(block.getId())) return false;
        }
        return true;
    }
}
