package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

/** The same real, multi-product ore through two machines, with individual and spliced fittings. */
record HarvestTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<Integer> RIGS = List.of(3, 8, 13, 18, 23);
    private static final String SOURCE = "Ore_Copper_Stone", ORE = "Ore_Copper", COBBLE = "Rock_Stone_Cobble";
    private static final String YIELD = "Circuitry_Yield_Module", SPECIMEN = "Circuitry_Specimen_Module";
    private static final String HEART = "Circuitry_Heart_Module", HARVEST = "Circuitry_Harvest_Module";
    private static final int LASER = 4, BREAKER = 14, PRESS = 23;

    void run(PretendPlayer visitor, Runnable next) {
        for (int dx : RIGS) {
            put(dx, LASER, MiningMachines.LASER);
            put(dx, LASER + 4, SOURCE);
            put(dx, BREAKER, FieldMachines.BREAKER);
            put(dx, BREAKER + 1, SOURCE);
            if (dx != 3) put(dx, PRESS, PoweredMachine.SPLICER);
        }
        test.later(6, () -> {
            for (int dx : RIGS) {
                for (int row : List.of(LASER, BREAKER, PRESS)) {
                    if (dx == 3 && row == PRESS) continue;
                    for (var part : Assemblies.of(world).missing(x + dx, y, z + row)) {
                        test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
                    }
                }
            }
        });
        test.later(15, () -> {
            for (int dx : RIGS) {
                if (dx == 3) continue;
                var machine = press(dx);
                var tray = machine.input();
                tray.setItemStackForSlot((short) 0, new ItemStack(YIELD, 2));
                if (dx == 8 || dx == 13) tray.setItemStackForSlot((short) 1, new ItemStack(HARVEST));
                if (dx >= 18) tray.setItemStackForSlot((short) 1, new ItemStack(SPECIMEN));
                if (dx == 23) tray.setItemStackForSlot((short) 2, new ItemStack(HEART));
                machine.setEnergy(100_000);
            }
            test.later(3 * world.getTps(), () -> fit(visitor, next));
        });
    }

    private PoweredMachine press(int dx) { return PoweredMachines.at(world, x + dx, y, z + PRESS); }
    private MiningMachine lens(int dx) { return MiningMachines.at(world, x + dx, y, z + LASER); }
    private FieldMachine head(int dx) { return FieldMachines.at(world, x + dx, y, z + BREAKER); }
    private void put(int dx, int dz, String id) { test.place(x + dx, y, z + dz, id, Direction.UP); }

    /** An accepted event can still fail to create a block. Never give its contents to the next placement. */
    private void retryEmpty(PretendPlayer visitor) {
        var pos = new Vector3i(x + 3, y, z + LASER - 1);
        visitor.stand(pos.x + .5, pos.y, pos.z - 1.5);
        var player = visitor.ref().getReference();
        var first = new PlaceBlockEvent(world.getChunkStore(), press(8).output().getItemStack((short) 0), pos, RotationTuple.NONE);
        player.getStore().invoke(player, first);
        var drops = new ArrayList<ItemStack>();
        test.expect(!first.isCancelled() && visitor.place(new ItemStack(HEART), pos, RotationTuple.NONE)
            && ScatterOnBreak.collect(world, BlockPos.pack(pos.x, pos.y, pos.z),
                () -> BlockBreaking.shatter(world, pos.x, pos.y, pos.z), drops::add)
            && drops.equals(List.of(new ItemStack(HEART))),
            "a bare Heart placed and removed in the same tick cannot inherit an unspent placement, got " + drops);
    }

    private void fit(PretendPlayer visitor, Runnable next) {
        retryEmpty(visitor);
        for (int row : List.of(LASER, BREAKER)) {
            for (int dx : RIGS) {
                if (dx == 3) continue;
                int press = dx == 18 ? row == LASER ? 8 : 13 : row == LASER ? 18 : 23;
                var fitting = dx == 8 ? new ItemStack(YIELD) : dx == 13 ? new ItemStack(SPECIMEN)
                    : press(press).output().getItemStack((short) 0);
                if (!test.expect(!ItemStack.isEmpty(fitting) && (dx < 18 || HEART.equals(fitting.getItemId())
                        && press(press).input().isEmpty()), "splicer consumes exactly the offered fittings for " + dx + "/" + row)) continue;
                var pos = new Vector3i(x + dx, y, z + row - 1);
                visitor.stand(pos.x + .5, pos.y, pos.z - 1.5);
                if (test.expect(visitor.place(fitting, pos, RotationTuple.NONE),
                        "ordinary placement fits " + fitting.getItemId() + " at " + dx + "/" + row) && dx >= 18) {
                    press(press).output().clear();
                }
            }
        }
        test.later(8, () -> start(visitor, next));
    }

    private void start(PretendPlayer visitor, Runnable next) {
        for (int dx : RIGS) {
            for (int row : List.of(LASER, BREAKER)) {
                var rack = UpgradeRack.scan(world, BlockPos.pack(x + dx, y, z + row), 1, 29);
                if (dx == 18) test.expect(rack.harvest(), "a Yield Heart carries Harvest at row " + row);
                test.expect(rack.yield() == (dx == 8 ? 1 : dx >= 18 ? 2 : 0) && rack.specimen() == (dx == 13 || dx == 23),
                    "resolve real fittings " + dx + "/" + row + " got " + rack.yield() + "/" + rack.specimen());
            }
            var laser = lens(dx);
            if (dx == 3) {
                laser.output().setItemStackForSlot((short) 0, new ItemStack("Rock_Stone", 100));
                laser.output().setItemStackForSlot((short) 1, new ItemStack("Soil_Dirt", 100));
            }
            visitor.stand(x + dx + .5, y + 1, z + LASER - 1.5);
            laser.setEnergy(MiningMachine.laserCost(SOURCE));
            test.expect(QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
                "start the harvesting laser " + dx);
            var head = head(dx);
            if (head.crops()) head.toggleCrops();
            head.cycleMode();
            head.setEnergy(5240);
        }
        visitor.stand(x + .5, y, z + 1.5);
        test.later(world.getTps(), () -> {
            test.expect(lens(3).status() == MiningMachine.Status.FULL && lens(3).running()
                && lens(3).getAmount() == MiningMachine.laserCost(SOURCE)
                && SOURCE.equals(Blocks.type(world, x + 3, y, z + LASER + 4).getId()),
                "one open slot cannot hold both the ore and stone, so the laser waits before charging or cutting");
            lens(3).output().clear();
        });
        test.later(5 * world.getTps(), () -> verify(visitor, next));
    }

    private void verify(PretendPlayer visitor, Runnable next) {
        for (int dx : RIGS) {
            for (int row : List.of(LASER, BREAKER)) {
                boolean laser = row == LASER;
                var tray = laser ? lens(dx).output() : head(dx).output();
                var source = Blocks.type(world, x + dx, y, z + row + (laser ? 4 : 1));
                var amount = laser ? lens(dx).getAmount() : head(dx).getAmount();
                int ore = dx == 3 ? 1 : dx == 8 ? 2 : dx == 18 ? 3 : 0;
                test.expect(amount == 0 && source == BlockType.EMPTY && count(tray, ORE) == ore
                    && count(tray, SOURCE) == (ore > 0 ? 0 : 1) && count(tray, COBBLE) == (ore > 0 ? 1 : 0)
                    && Containers.stacks(tray).size() == (ore > 0 ? 2 : 1),
                    "one paid harvest at " + dx + "/" + row + " returns the full expected loot, got " + Containers.stacks(tray)
                        + " remaining " + amount + " " + (laser ? lens(dx).status() : head(dx).status()));
                if (dx == 18 && laser || dx == 23 && !laser) dismantle(dx, row);
            }
        }
        moreProducts(visitor, next);
    }

    private void dismantle(int dx, int row) {
        var parts = new ArrayList<ItemStack>();
        var target = BlockPos.pack(x + dx, y, z + row - 1);
        boolean removed = ScatterOnBreak.collect(world, target,
            () -> BlockBreaking.shatter(world, x + dx, y, z + row - 1), parts::add);
        var ids = parts.stream().map(ItemStack::getItemId).sorted().toList();
        var expected = dx == 18
            ? List.of(HARVEST, YIELD, YIELD)
            : (row == LASER ? List.of(SPECIMEN, YIELD, YIELD) : List.of(HEART, SPECIMEN, YIELD, YIELD));
        test.expect(removed && ids.equals(expected),
            "remove the Heart and recover only paid parts at " + dx + "/" + row + " got " + ids);
    }

    private void moreProducts(PretendPlayer visitor, Runnable next) {
        var breaker = head(18);
        breaker.toggleCrops();
        breaker.output().clear();
        test.place(x + 18, y - 1, z + BREAKER + 1, "Soil_Dirt_Tilled", Direction.UP);
        put(18, BREAKER + 1, "Plant_Crop_Wheat_Block_Eternal");
        test.expect(Blocks.setState(world, x + 18, y, z + BREAKER + 1, "StageFinal"), "ripen the wheat for the Yield Heart");
        breaker.setEnergy(5240);
        var specimen = head(13);
        specimen.output().clear();
        put(13, BREAKER + 1, "Circuitry_Seam_Diamond");
        specimen.setEnergy(5240);
        var yieldHead = head(8);
        yieldHead.output().clear();
        put(8, BREAKER + 1, "Circuitry_Seam_Diamond");
        var gem = new ItemStack("Rock_Gem_Diamond");
        yieldHead.output().setItemStackForSlot((short) 0, gem.withQuantity(gem.getItem().getMaxStack() - 1), false);
        for (short slot = 1; slot < yieldHead.output().getCapacity(); slot++)
            yieldHead.output().setItemStackForSlot(slot, new ItemStack("Rock_Stone", 100), false);
        yieldHead.setEnergy(5240);

        var laser = lens(3);
        visitor.stand(x + 3.5, y + 1, z + LASER - 1.5);
        if (laser.running()) QuarryWork.configure(world, x + 3, y, z + LASER, visitor.ref(), QuarryWork.Action.STOP);
        laser.output().clear();
        test.place(x + 3, y - 1, z + LASER + 4, "Rock_Stone", Direction.UP);
        put(3, LASER + 4, "Soil_Gravel");
        laser.setEnergy(MiningMachine.laserCost("Soil_Gravel"));
        test.expect(QuarryWork.configure(world, x + 3, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
            "start a fresh cut of a block with a random quantity");
        visitor.stand(x + .5, y, z + 1.5);
        test.later(4 * world.getTps(), () -> {
            int wheat = count(breaker.output(), "Plant_Crop_Wheat_Item");
            test.expect(wheat >= 3 && wheat <= 4 && breaker.getAmount() == 0
                && "Stage1".equals(Blocks.state(world, x + 18, y, z + BREAKER + 1)),
                "two Yield fittings in a Heart increase the crop harvest without uprooting it, got " + Containers.stacks(breaker.output()));
            int stones = count(laser.output(), "Rubble_Stone");
            test.expect(stones >= 1 && stones <= 2 && Containers.stacks(laser.output()).size() == 1
                && laser.getAmount() == 0 && Blocks.type(world, x + 3, y, z + LASER + 4) == BlockType.EMPTY,
                "one paid gravel cut rolls its native 1-2 rubble, got " + Containers.stacks(laser.output()) + " " + laser.status());
            dismantle(18, BREAKER);
            test.expect(specimen.getAmount() == 0 && Blocks.type(world, x + 13, y, z + BREAKER + 1) == BlockType.EMPTY
                    && Containers.stacks(specimen.output()).equals(List.of(new ItemStack("Circuitry_Seam_Diamond"))),
                "the Breaker can recover intact diamond seam stock for milling");
            test.expect(yieldHead.getAmount() == 5240 && yieldHead.status() == FieldMachine.Status.FULL
                    && "Circuitry_Seam_Diamond".equals(Blocks.type(world, x + 8, y, z + BREAKER + 1).getId()),
                "one free gem space cannot pay for a diamond seam and its Yield bonus");
            yieldHead.output().clear();
            var controls = List.of("Rock_Gem_Diamond", "Rock_Gem_Emerald", "Ingredient_Charcoal");
            var finished = new boolean[1];
            loose(controls, 0, () -> finished[0] = true);
            deposits(visitor, 0, () -> test.when(() -> finished[0], 20 * world.getTps(), () -> {
                test.expect(finished[0], "the loose material controls finish");
                new FieldFixtureTests(test, world, x, y + 8, z).run(visitor, next);
            }));
        });
    }

    /** The first diamond came from rock. All other samples are the loose material itself. */
    private void loose(List<String> controls, int index, Runnable next) {
        var machine = head(8);
        test.when(() -> machine.getAmount() == 0, 5 * world.getTps(), () -> {
            var expected = new ItemStack(controls.get(Math.max(0, index - 1)), index == 0 ? 2 : 1);
            var result = Containers.stacks(machine.output());
            test.expect(machine.getAmount() == 0 && Blocks.type(world, x + 8, y, z + BREAKER + 1) == BlockType.EMPTY
                    && result.equals(List.of(expected)),
                "the Breaker distinguishes one mined seam from loose items · expected " + expected + " got " + result);
            if (index == controls.size()) {
                next.run();
                return;
            }
            machine.output().clear();
            if (index == 0) test.place(x + 8, y - 1, z + BREAKER + 1, "Rock_Stone", Direction.UP);
            put(8, BREAKER + 1, controls.get(index));
            machine.setEnergy(5240);
            loose(controls, index + 1, next);
        });
    }

    /** Four independent paid beams. The spliced Heart also contains two Yield fittings:
     * it must return exactly one intact source, never the material as well. */
    private void deposits(PretendPlayer visitor, int index, Runnable next) {
        if (index == DrillResourceTests.METALS.size()) {
            dismantle(23, LASER);
            removeOptics(visitor, next);
            return;
        }
        String resource = DrillResourceTests.METALS.get(index);
        String seam = "Circuitry_Seam_" + resource, node = "Circuitry_Resource_Node_" + resource;
        var shots = List.of(3, 8, 13, 23);
        for (int dx : shots) {
            String target = dx == 3 || dx == 13 ? seam : node;
            var laser = lens(dx);
            visitor.stand(x + dx + .5, y + 1, z + LASER - 1.5);
            if (laser.running()) QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.STOP);
            laser.output().clear();
            put(dx, LASER + 4, target);
            laser.setEnergy(MiningMachine.laserCost(target));
            test.expect(QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
                "authorize the " + target + " extraction at laser " + dx);
        }
        visitor.stand(x + .5, y, z + 1.5);
        test.when(() -> shots.stream().allMatch(dx -> lens(dx).getAmount() == 0), 5 * world.getTps(), () -> {
            for (int dx : shots) {
                var laser = lens(dx);
                String id = dx == 13 ? seam : dx == 23 ? node : DrillResourceTests.product(resource);
                var expected = new ItemStack(id, dx == 8 ? 2 : 1);
                var result = Containers.stacks(laser.output());
                test.expect(laser.getAmount() == 0 && Blocks.type(world, x + dx, y, z + LASER + 4) == BlockType.EMPTY
                        && result.equals(List.of(expected)),
                    "laser " + dx + " spends one " + resource + " source for " + expected.getQuantity() + " " + id
                        + " got " + result + " " + laser.status());
            }
            test.later(2, () -> deposits(visitor, index + 1, next));
        });
    }

    /** Permission grants never authorize a harvest with hardware removed by the listener. */
    private void removeOptics(PretendPlayer visitor, Runnable next) {
        String source = "Circuitry_Seam_Diamond";
        var heads = List.of(8, 13);
        var changed = new java.util.HashSet<Integer>();
        for (int dx : heads) {
            var laser = lens(dx);
            visitor.stand(x + dx + .5, y + 1, z + LASER - 1.5);
            if (laser.running()) QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.STOP);
            laser.output().clear();
            put(dx, LASER + 4, source);
            laser.setEnergy(MiningMachine.laserCost(source));
            test.expect(QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
                "start a diamond cut before removing the laser fitting " + dx);
        }
        visitor.stand(x + .5, y, z + 1.5);
        var listener = MachinePermissions.register(c -> {
            int dx = c.x() - x;
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK && c.y() == y
                    && c.z() == z + LASER + 4 && heads.contains(dx) && changed.add(dx)) put(dx, LASER - 1, "air");
            return MachinePermissions.Decision.PASS;
        });
        test.when(() -> heads.stream().allMatch(dx -> !lens(dx).running()), 5 * world.getTps(), () -> {
            listener.close();
            for (int dx : heads) {
                var laser = lens(dx);
                test.expect(changed.contains(dx) && !laser.running() && laser.getAmount() == MiningMachine.laserCost(source)
                        && laser.output().isEmpty() && source.equals(Blocks.type(world, x + dx, y, z + LASER + 4).getId()),
                    "removing " + (dx == 8 ? "Yield" : "Specimen")
                        + " at laser contact prevents the stale operation with all power retained");
                laser.setEnergy(0);
                put(dx, LASER + 4, "air");
            }
            next.run();
        });
    }

    private static int count(SimpleItemContainer tray, String item) {
        return Containers.stacks(tray).stream().filter(s -> s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }
}
