package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3d;

/** Run alone in the disposable field world. These are real world tick rates and paid strokes. */
final class FieldRateTests {
    private static final int[] RATES = {20, 30, 60};
    private static final String SPECIMEN = "Circuitry_Specimen_Module";
    private enum Pass {
        NODE, REUSE_NODE, SEAM, LOOSE, REUSE_LOOSE, ROCKS_A, ROCKS_B,
        INTACT_NODE, INTACT_SEAM, REUSE_SEAM, INTACT_ROCKS_A, INTACT_ROCKS_B
    }
    private static final List<Pass> PASSES = List.of(Pass.values());
    private final List<String> natural = DrillResourceTests.naturalRocks(true);
    private final SelfTest test;
    private final World world;
    private final int y, initial;
    private final List<Rig> rigs = new ArrayList<>();
    private final Runnable next;

    FieldRateTests(SelfTest test, World world, int x, int y, int z, Runnable next) {
        this.test = test;
        this.world = world;
        this.y = y;
        this.initial = world.getTps();
        this.next = next;
        for (int i = 0; i < DrillResourceTests.METALS.size(); i++) {
            rigs.add(new Rig(x + 3 + 6 * (i % 4), z + 3 + 6 * (i / 4), i));
        }
    }

    void run() {
        String scope = System.getProperty("infinite.fieldRateScope", "all");
        if (scope.equals("ripe-load")) {
            var first = rigs.getFirst();
            test.step(20, () -> new NaturalCropTests(test, world, first.x, y, first.z).resume(next));
            return;
        }
        if (scope.equals("doses")) {
            var first = rigs.getFirst();
            test.step(2, () -> new FieldDoseTests(test, world, first.x, y + 20, first.z).run(next));
            return;
        }
        if (List.of("mushroom", "seeds", "crops", "ripe", "grove", "plates", "contacts", "limits", "links", "optics").contains(scope)) {
            var first = rigs.getFirst();
            var player = new PretendPlayer();
            test.step(2, () -> {
                player.join();
                test.when(player::hasJoined, 60 * initial, () -> {
                    player.keepUp(true);
                    player.stand(first.x - 3.5, y, first.z - 3.5);
                    if ("contacts".equals(scope) || "limits".equals(scope) || "optics".equals(scope)) {
                        var witness = new PretendPlayer(2);
                        witness.join();
                        test.when(witness::hasJoined, 60 * initial, () -> {
                            witness.keepUp(true);
                            witness.stand(first.x, y, first.z);
                            if (!"contacts".equals(scope)) {
                                Runnable limits = () -> new MiningLimitTests(test, world, first.x - 3, y + 24, first.z)
                                    .run(player, witness, () -> new LaserContactTests(test, world, first.x - 3, y + 10,
                                        first.z - 3).mixed(player, next));
                                if ("optics".equals(scope)) {
                                    new LinkMarkTests(test, world, player, BlockPos.pack(first.x, y + 4, first.z)).liveLens(limits);
                                } else limits.run();
                                return;
                            }
                            new OpticalPowerTests(test, world, first.x - 3, y + 10, first.z + 1).run(player, witness,
                                () -> new LaserCropTests(test, world, first.x - 3, y + 32, first.z - 3).run(player, next));
                        });
                    } else if ("links".equals(scope)) {
                        new LinkMarkTests(test, world, player, BlockPos.pack(first.x, y + 10, first.z)).liveLens(next);
                    } else if ("mushroom".equals(scope)) {
                        new MushroomFieldTests(test, world, first.x, y + 50, first.z).run(player, next);
                    } else if ("ripe".equals(scope)) {
                        new NaturalCropTests(test, world, first.x, y, first.z).run(player, next);
                    } else if ("crops".equals(scope)) {
                        new FieldCropTests(test, world, first.x, y, first.z).run(player, next);
                    } else if ("grove".equals(scope)) {
                        // Repeat the automation yard's exact ceiling case in this isolated world.
                        new FieldContactTests(test, world, first.x - 3 + 128, 258, first.z + 1).crowdedSapling();
                        new FieldGroveTests(test, world, first.x + 3, y + 20, first.z + 10).run(player, next);
                    } else if ("plates".equals(scope)) {
                        new PressurePlateTests(test, world, first.x - 3, y + 10, first.z - 3).run(player, next);
                    } else {
                        new ConstructionSeedTests(test, world, first.x - 3, first.z - 3).run(player, next);
                    }
                });
            });
            return;
        }
        if ("laser".equals(scope) || "quarry".equals(scope)) {
            test.step(2, () -> {
                if ("laser".equals(scope)) lasers();
                else quarries(next);
            });
            return;
        }
        if (!test.expect(natural.size() == 2 * rigs.size(), "cover 28 natural ore forms and four cracked ones")) {
            next.run();
            return;
        }
        test.step(2, () -> rigs.forEach(Rig::build));
        test.step(9, () -> rigs.forEach(Rig::fit));
        test.step(15, () -> test.when(() -> rigs.stream().allMatch(Rig::ready), 10 * initial, () -> {
            if (!test.expect(rigs.stream().allMatch(Rig::ready), "all sixteen drill and construction rigs are assembled")) {
                next.run();
                return;
            }
            rigs.forEach(Rig::prepare);
            rates(0);
        }));
    }

    private void lasers() {
        var first = rigs.getFirst();
        new LaserRateTests(test, world, first.x, y + 20, first.z).run(next);
    }

    private void quarries(Runnable done) {
        var first = rigs.getFirst();
        new QuarryRateTests(test, world, first.x, y + 40, first.z).run(done);
    }

    private void rates(int index) {
        if (index == RATES.length) {
            world.setTps(initial);
            quarries(this::lasers);
            return;
        }
        int rate = RATES[index];
        world.setTps(rate);
        test.later(8, () -> {
            test.expect(world.getTps() == rate, "the dedicated field world runs at " + rate + " TPS");
            for (var rig : rigs) rig.drill(rate);
            test.later(rate + 2, () -> {
                for (var rig : rigs) rig.delivery(rate);
                stroke(index, 0);
            });
        });
    }

    private void stroke(int index, int number) {
        if (number == PASSES.size()) {
            for (var rig : rigs) rig.unfit();
            rates(index + 1);
            return;
        }
        var pass = PASSES.get(number);
        int rate = RATES[index];
        String at = rate + " TPS " + pass;
        if (pass == Pass.INTACT_NODE) for (var rig : rigs) rig.fitSpecimen();
        for (var rig : rigs) rig.stock(pass, at);
        int placement = Math.ceilDiv(rate * 3, 4), recovery = Math.ceilDiv(rate * 11, 4);
        test.later(placement - 1, () -> test.expect(rigs.stream().allMatch(Rig::placing),
            "nothing placed before " + placement + " ticks at " + at));
        test.later(placement, () -> {
            for (var rig : rigs) rig.take(pass, at);
            test.later(recovery - 1, () -> test.expect(rigs.stream().allMatch(Rig::digging),
                "nothing dug before " + recovery + " ticks at " + at));
            test.later(recovery, () -> {
                for (var rig : rigs) rig.check(pass, at);
                test.later(2, () -> stroke(index, number + 1));
            });
        });
    }

    private final class Rig {
        final int x, z, lane;
        final String node, seam, product;
        final int floor = y + 8;
        ItemStack source = ItemStack.EMPTY;

        Rig(int x, int z, int lane) {
            this.x = x;
            this.z = z;
            this.lane = lane;
            var key = DrillResourceTests.METALS.get(lane);
            product = DrillResourceTests.product(key);
            node = "Circuitry_Resource_Node_" + key;
            seam = "Circuitry_Seam_" + key;
        }

        private MiningMachine drill() { return MiningMachines.at(world, x, y + 1, z + 1); }
        private FieldMachine placer() { return FieldMachines.at(world, x, floor, z - 1); }
        private FieldMachine breaker() { return FieldMachines.at(world, x, floor + 3, z - 1); }
        private BlockType target() { return Blocks.type(world, x, floor, z); }

        void build() {
            test.place(x, y, z, node, Direction.UP);
            test.place(x, y + 1, z + 1, MiningMachines.DRILL, Direction.UP);
            test.place(x, floor - 1, z, "Rock_Stone", Direction.UP);
            test.place(x, floor, z - 1, FieldMachines.PLACER, Direction.UP);
            test.place(x, floor + 3, z - 1, FieldMachines.BREAKER, Direction.UP);
        }

        void frame(int cy, int cz) {
            for (var part : Assemblies.of(world).missing(x, cy, cz)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        }

        void fit() {
            frame(y + 1, z + 1);
            frame(floor + 3, z - 1);
        }

        boolean ready() {
            return Assemblies.isReady(world, x, y + 1, z + 1) && Assemblies.isReady(world, x, floor + 3, z - 1);
        }

        void prepare() {
            if (breaker().crops()) breaker().toggleCrops();
            breaker().cycleMode();
            breaker().cycleMode();
            test.expect(Blocks.place(world, x, floor + 3, z - 2, "Circuitry_Yield_Module",
                ModulePlacement.rotation(Direction.SOUTH)), "fit a Yield Module above " + node);
        }

        void fitSpecimen() {
            test.expect(Blocks.place(world, x + 2, floor + 3, z - 1, SPECIMEN, ModulePlacement.rotation(Direction.WEST)),
                "mount Specimen on the right frame above " + node);
        }

        void unfit() {
            // Reset the test rig directly. A normal player break would leave the fitting itself
            // beside the next sample, where the loose item check must remain sensitive to all drops.
            boolean removed = Blocks.place(world, x + 2, floor + 3, z - 1, "air", Direction.UP);
            var rack = UpgradeRack.scan(world, BlockPos.pack(x, floor + 3, z - 1), 4, 32);
            test.expect(removed && !rack.specimen() && rack.yield() == 1, "reset the rig to Yield only above " + node);
        }

        // Deliver a fixed 20,480 E per second, rounding only cumulative whole energy.
        void drill(int rate) {
            var rig = drill();
            rig.output().clear();
            final int budget = 20 * 1024;
            for (int n = 0; n < rate; n++) {
                int required = budget * n / rate;
                int due = budget * (n + 1) / rate - required;
                Runnable pulse = () -> {
                    if (!rig.output().isEmpty() || rig.getAmount() != required % 1024
                            || Math.round(rig.progressShare() * 20) != required / 1024
                            || rig.insert(due, false) != due) test.fail("incorrect drill step " + required + " " + node
                                + " at " + rate + " TPS · " + rig.status() + " " + rig.progressShare() + " " + rig.getAmount());
                };
                if (n == 0) pulse.run();
                else test.later(n, pulse);
            }
        }

        void delivery(int rate) {
            var rig = drill();
            test.expect(world.getTps() == rate && rig.getAmount() == 0 && rig.progressShare() == 0
                    && Containers.stacks(rig.output()).equals(List.of(new ItemStack(product)))
                    && Blocks.type(world, x, y, z).getId().equals(node),
                "one second at 20,480 E/s produces one " + product + " at " + rate + " TPS and retains " + node);
            test.expect(UpgradeRack.scan(world, BlockPos.pack(x, floor + 3, z - 1), 4, 32).yield() == 1,
                "Yield is active for " + product + " at " + rate + " TPS");
        }

        void stock(Pass pass, String at) {
            source = switch (pass) {
                case NODE, INTACT_NODE -> new ItemStack(node);
                case SEAM, INTACT_SEAM -> new ItemStack(seam);
                case ROCKS_A, INTACT_ROCKS_A -> new ItemStack(natural.get(lane));
                case ROCKS_B, INTACT_ROCKS_B -> new ItemStack(natural.get(lane + rigs.size()));
                case REUSE_NODE, REUSE_SEAM, LOOSE, REUSE_LOOSE -> source;
            };
            var port = ItemLookup.find(world, x, floor, z - 1, Direction.UP);
            boolean loose = pass == Pass.LOOSE || pass == Pass.REUSE_LOOSE;
            if (loose && !source.getItem().hasBlockType()) {
                test.expect(port.insert(source, false) == 0 && placer().input().isEmpty() && target() == BlockType.EMPTY,
                    "the Placer cannot turn a loose " + product + " into a renewable source at " + at);
                return;
            }
            test.expect(!ItemStack.isEmpty(source) && port.insert(source, false) == 1 && placer().getAmount() == 0,
                "offer one " + source.getItemId() + " at " + at);
            placer().setEnergy(400);
        }

        boolean skip() { return !source.getItem().hasBlockType(); }
        boolean placing() { return skip() || target() == BlockType.EMPTY && placer().getAmount() == 400; }

        void take(Pass pass, String at) {
            if (skip()) return;
            if (pass == Pass.INTACT_NODE) {
                var rack = UpgradeRack.scan(world, BlockPos.pack(x, floor + 3, z - 1), 4, 32);
                test.expect(rack.yield() == 1 && rack.specimen(), "resolve Specimen alongside Yield on " + node);
            }
            test.expect(source.getItemId().equals(target().getId()) && placer().input().isEmpty() && placer().getAmount() == 0,
                "one 400 E stroke places " + source.getItemId() + " at " + at + " got " + placer().status());
            breaker().setEnergy(5240);
        }

        boolean digging() { return skip() || target() != BlockType.EMPTY && breaker().getAmount() == 5240; }

        void check(Pass pass, String at) {
            if (skip()) return;
            var expected = switch (pass) {
                case SEAM -> List.of(new ItemStack(product, 2));
                case ROCKS_A, ROCKS_B -> expectedRock(source.getItemId());
                default -> List.of(new ItemStack(source.getItemId()));
            };
            var actual = sorted(Containers.stacks(breaker().output()));
            boolean ok = target() == BlockType.EMPTY && breaker().getAmount() == 0 && actual.equals(expected)
                && DroppedItems.within(world, new Vector3d(x - 1, floor - 2, z - 1),
                    new Vector3d(x + 2, floor + 3, z + 2)).isEmpty();
            test.expect(ok, "one 5,240 E stroke on " + source.getItemId() + " at " + at + " gives "
                + expected + " with no loose duplicate"
                + (ok ? "" : " got " + actual + " " + breaker().status() + " " + breaker().getAmount() + " E"));
            if (pass == Pass.NODE || pass == Pass.SEAM || pass == Pass.LOOSE || pass == Pass.INTACT_SEAM) {
                var item = breaker().output().getItemStack((short) 0);
                if (!ItemStack.isEmpty(item)) source = item.withQuantity(1);
            }
            breaker().output().clear();
        }
    }

    private static List<ItemStack> sorted(List<ItemStack> stacks) {
        return stacks.stream().sorted(Comparator.comparing(ItemStack::getItemId)).toList();
    }

    private static List<ItemStack> expectedRock(String id) {
        if (id.equals("Circuitry_Uranium_Ore")) return List.of(new ItemStack("Circuitry_Raw_Uranium", 2));
        var parts = id.split("_");
        var stone = new ItemStack(switch (parts[2]) {
            case "Calcite" -> "Rock_Calcite";
            case "Magma" -> "Rock_Magma_Cooled";
            case "Mud" -> "Soil_Dirt";
            default -> "Rock_" + parts[2] + "_Cobble";
        });
        return id.endsWith("_Cracked") ? List.of(stone)
            : sorted(List.of(stone, new ItemStack("Ore_" + parts[1], 2)));
    }
}
