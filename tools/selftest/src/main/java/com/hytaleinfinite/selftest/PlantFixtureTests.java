package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Separate real direct block stock from seed packets, with a native farm and the actual break drops. */
record PlantFixtureTests(ConstructionCatalogueTests survey) {
    private static final String APPLE = "Plant_Crop_Apple_Block", WALL = APPLE + "_Wall";
    private static final String MUSHROOM = "Plant_Crop_Mushroom_Block";
    private static final List<String> IDS = roots();

    private static List<String> roots() {
        var ids = new ArrayList<String>();
        for (var seed : ConstructionSeedTests.crops()) ids.add(seed.planted());
        ids.addAll(List.of("Plant_Lavender_Block", "Plant_Lavender_Stage_0", "Plant_Sunflower_Block",
            "Plant_Crop_Berry_Block", "Plant_Crop_Berry_Wet_Block", "Plant_Crop_Berry_Winter_Block", APPLE, WALL, MUSHROOM));
        return List.copyOf(ids);
    }

    static boolean stock(String id) { return IDS.contains(id); }

    void run(PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 64);
        var loaded = PeerWorld.prepare(world, plot.x(), 196, plot.z(), () -> true);
        test.when(loaded::isDone, 8 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the direct planting lanes")) {
                next.run();
                return;
            }
            var ref = visitor.ref().getReference();
            var start = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
            visitor.stand(plot.x() + 1.5, 222, plot.z() + 1.5);
            test.later(12, () -> plant(plot, visitor, () -> {
                visitor.stand(start.x, start.y, start.z);
                next.run();
            }));
        });
    }

    private void plant(ConstructionCatalogueTests plot, PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var rigs = new ArrayList<Rig>();
        for (String id : IDS) {
            int i = rigs.size();
            var r = plot.new Rig(i, id, 196 + 10 * (i / 20));
            r.build(visitor);
            rigs.add(r);
            support(r);
            if (plantingOnly(r)) sideHead(visitor, r);
        }
        test.later(6, () -> {
            for (var r : rigs) {
                r.frame();
                if (plantingOnly(r)) r.frame(r.px - 1, r.py, r.pz);
            }
        });
        test.when(() -> rigs.stream().allMatch(r -> r.ready() && (!plantingOnly(r)
            || Assemblies.isReady(world, r.px - 1, r.py, r.pz))), 8 * world.getTps(),
            () -> feed(visitor, rigs, () -> guards(plot, visitor, next)));
    }

    private static boolean plantingOnly(Rig r) {
        return r.id.equals(APPLE) || r.id.equals(WALL) || r.id.equals(MUSHROOM);
    }

    // Aim at the bud or spore bed itself, never through the leaves or into the dirt below.
    private void sideHead(PretendPlayer visitor, Rig r) {
        var east = java.util.Arrays.stream(RotationTuple.VALUES).filter(pose ->
            Blocks.rotate(pose, 0, 0, 1).x == 1 && Blocks.rotate(pose, 0, 1, 0).y == 1).findFirst().orElseThrow();
        var pos = new Vector3i(r.px - 1, r.py, r.pz);
        if (!visitor.place(new ItemStack(FieldMachines.BREAKER), pos, east))
            throw new IllegalStateException("plant Dig head at " + pos);
    }

    private void challenge(Rig r, FarmingBlock planted) {
        var test = survey.test();
        var world = survey.world();
        var head = FieldMachines.at(world, r.px - 1, r.py, r.pz);
        if (head.crops()) head.toggleCrops();
        head.cycleMode();
        head.setEnergy(5240);
        // Observe a live refusal first. A native mushroom bed can disperse before a full Dig stroke elapses.
        test.later(world.getTps() / 2, () -> test.expect(head.digDepth() == 1 && head.size() == 1
                && head.status() == FieldMachine.Status.IDLE && head.getAmount() == 5240
                && BlockEntities.get(FarmingBlock.getComponentType(), world, r.px, r.py, r.pz) == planted,
            "powered Dig leaves the live start idle for " + r.id));
        test.later(4 * world.getTps() - 1, () -> {
            var root = Blocks.type(world, r.px, r.py, r.pz);
            var loose = DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 1, r.pz - 1),
                new Vector3d(r.px + 2, r.py + 3, r.pz + 2));
            test.expect(Assemblies.isReady(world, r.px - 1, r.py, r.pz)
                    && (root == BlockType.getAssetMap().getAsset(r.id) || r.id.equals(MUSHROOM) && root == BlockType.EMPTY)
                    && head.status() == FieldMachine.Status.IDLE && head.getAmount() == 5240
                    && head.output().isEmpty() && loose.isEmpty(),
                "catalogue placement only " + r.id + " no Dig payout or charge");
            head.setEnergy(0);
        });
    }

    private void support(Rig r) {
        var test = survey.test();
        int x = r.px, y = r.py, z = r.pz;
        String id = r.id;
        if (id.equals(APPLE) || id.equals(WALL)) {
            int h = id.equals(WALL) ? 0 : 1;
            int dx = h == 0 ? 1 : 0;
            test.place(x + dx + 1, y - 1, z, "Soil_Dirt", Direction.UP);
            for (int k = 0; k <= h; k++) test.place(x + dx + 1, y + k, z, "Wood_Oak_Trunk", Direction.UP);
            test.place(x + dx, y + h, z, "Plant_Leaves_Oak", Direction.UP);
            return;
        }
        // A direct third-tier item uses its native attachment without the packet's crystal soil.
        if (id.contains("Health3")) {
            test.place(x, y - 1, z, "air", Direction.UP);
            for (int h = 0; h < 2; h++) test.place(x + 1, y + h, z, "Rock_Stone", Direction.UP);
            return;
        }
        if (id.contains("Stamina3")) {
            test.place(x, y - 1, z, "Ore_Gold_Stone", Direction.UP);
            return;
        }
        if (id.contains("Mana3")) {
            test.place(x, y - 1, z, "air", Direction.UP);
            test.place(x, y - 2, z, "Rock_Stone", Direction.UP);
            for (var side : Direction.ALL) {
                if (side.dy == 0 && side.dx != -1) test.place(x + side.dx, y - 1, z + side.dz, "Rock_Stone", Direction.UP);
            }
            Fluids.set(survey.world(), x, y - 1, z, "Water_Source", 8);
            return;
        }
        String floor = ConstructionSeedTests.crops().stream().filter(s -> s.planted().equals(id))
            .map(ConstructionSeedTests.Seed::floor).findFirst().orElse("Soil_Dirt");
        test.place(x, y - 1, z, floor, Direction.UP);
        if (id.equals(MUSHROOM)) {
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                if (dx != 0 || dz != 0) test.place(x + dx, y - 1, z + dz, "Soil_Dirt", Direction.UP);
        }
    }

    private void feed(PretendPlayer visitor, List<Rig> rigs, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var head = rigs.getFirst().placer();
        test.expect("Lavender".equals(HarvestCrops.name("Plant_Flower_Tall_Purple"))
                && "Sunflower".equals(HarvestCrops.name("Plant_Flower_Tall_Yellow")),
            "choose ripened flowers by the name of the planted stock");
        for (String id : List.of("Plant_Test_Tree_Block", "Template_Crop_Berry_Block", "Template_Crop_Block", "Tree_Sap_Glob"))
            test.expect(!head.takes(new ItemStack(id)), "refuse development and template stock " + id);
        test.expect(IDS.size() == 48 && IDS.stream().noneMatch(id -> head.takes(
            new ItemStack(id).withMetadata("GrowthProgress", Codec.FLOAT, .75f))), "reject all 48 forged farm stages");
        var contacts = new HashMap<Long, Rig>();
        for (var r : rigs) {
            var pos = switch (r.id) {
                case APPLE -> BlockPos.pack(r.px, r.py + 1, r.pz);
                case WALL -> BlockPos.pack(r.px + 1, r.py, r.pz);
                case "Plant_Crop_Health3_Block" -> BlockPos.pack(r.px + 1, r.py + 1, r.pz);
                case MUSHROOM -> BlockPos.pack(r.px + 2, r.py - 1, r.pz);
                case "Plant_Crop_Berry_Block", "Plant_Lavender_Block", "Plant_Crop_Mana3_Block",
                    "Plant_Crop_Stamina3_Block" -> BlockPos.pack(r.px, r.py - 1, r.pz);
                default -> null;
            };
            if (pos != null) contacts.put(pos, r);
            offer(r, "catalogue inlet ");
        }
        var started = new HashSet<String>();
        var denied = new HashSet<String>();
        boolean[] withdraw = {false};
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            var rig = contacts.get(BlockPos.pack(c.x(), c.y(), c.z()));
            if (rig == null || !rig.id.equals(c.product())) return MachinePermissions.Decision.PASS;
            if (!withdraw[0]) {
                started.add(rig.id);
                return MachinePermissions.Decision.PASS;
            }
            denied.add(rig.id);
            return MachinePermissions.Decision.DENY;
        });
        test.later(world.getTps() / 3, () -> withdraw[0] = true);
        test.later(2 * world.getTps(), () -> {
            policy.close();
            for (var r : contacts.values()) test.expect(started.contains(r.id) && denied.contains(r.id) && waiting(r),
                "losing support permission before contact preserves " + r.id);
            test.later(2 * world.getTps(), () -> check(rigs, next));
        });
    }

    private void offer(Rig r, String label) {
        var port = ItemLookup.find(survey.world(), r.px, r.py, r.pz - r.reach, Direction.UP);
        if (survey.test().expect(port != null && port.insert(new ItemStack(r.id), false) == 1, label + r.id))
            r.placer().setEnergy(400);
    }

    private boolean waiting(Rig r) {
        return Blocks.type(survey.world(), r.px, r.py, r.pz) == BlockType.EMPTY && r.placer().getAmount() == 400
            && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id)));
    }

    private void check(List<Rig> rigs, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var fresh = new ArrayList<Rig>();
        for (var r : rigs) {
            var type = Blocks.type(world, r.px, r.py, r.pz);
            var turn = Blocks.rotation(world, r.px, r.py, r.pz);
            var farm = BlockEntities.get(FarmingBlock.getComponentType(), world, r.px, r.py, r.pz);
            boolean passive = plantingOnly(r);
            if (!test.expect(type == BlockType.getAssetMap().getAsset(r.id) && r.placer().getAmount() == 0
                    && r.placer().input().isEmpty() && farm != null && farm.getGeneration() == 0
                    && PlacementSupport.valid(world, BlockPos.pack(r.px, r.py, r.pz), type, turn),
                    (passive ? "catalogue install " : "direct stock has a real paid root ") + r.id + " at "
                        + r.px + " " + r.py + " " + r.pz + " got " + type.getId() + " " + turn.index()
                        + " " + r.placer().status() + " fluid " + Fluids.level(world, r.px, r.py, r.pz)
                        + "/" + Fluids.level(world, r.px + 1, r.py, r.pz))) continue;
            if (passive) {
                challenge(r, farm);
                continue;
            }
            r.startDig();
            fresh.add(r);
        }
        test.later(4 * world.getTps(), () -> {
            fresh.forEach(Rig::finish);
            next.run();
        });
    }

    private void guards(ConstructionCatalogueTests plot, PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var stone = plot.new Rig(9, "Plant_Lavender_Block", 216);
        var late = plot.new Rig(10, "Plant_Crop_Berry_Block", 216);
        var swap = plot.new Rig(11, "Plant_Sunflower_Block", 216);
        var unbound = plot.new Rig(12, "Plant_Crop_Wheat_Block", 216);
        var unsupported = List.of(plot.new Rig(13, "Plant_Crop_Health3_Block", 216),
            plot.new Rig(14, "Plant_Crop_Stamina3_Block", 216), plot.new Rig(15, "Plant_Crop_Mana3_Block", 216));
        var tending = List.of(plot.new Rig(8, "Plant_Crop_Stamina3_Block", 216),
            plot.new Rig(16, "Plant_Crop_Health3_Block", 216), plot.new Rig(17, "Plant_Crop_Mana3_Block", 216));
        var controls = new ArrayList<>(List.of(stone, late, swap, unbound));
        controls.addAll(unsupported);
        controls.addAll(tending);
        for (var r : controls) {
            r.build(visitor, r != unbound);
            if (unsupported.contains(r)) test.place(r.px, r.py - 1, r.pz, "Soil_Dirt_Crystal", Direction.UP);
            else if (tending.contains(r)) trellis(r, visitor);
            else if (r != stone) support(r);
        }
        test.later(6, () -> controls.forEach(Rig::frame));
        test.when(() -> controls.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            for (var r : controls) offer(r, "offer guarded ");
            test.later(2 * world.getTps(), () -> {
                test.expect(waiting(stone), "bare stone is not a lavender bed");
                stone.placer().setEnergy(0);
                for (var r : unsupported) {
                    test.expect(waiting(r), "crystal dirt alone cannot anchor a direct " + r.id);
                    r.placer().setEnergy(0);
                }
                var farm = FarmingBlock.getComponentType();
                var bush = BlockEntities.get(farm, world, late.px, late.py, late.pz);
                var ref = BlockModule.getBlockEntity(world, swap.px, swap.py, swap.pz);
                if (!test.expect(bush != null && ref != null, "a fresh bush and a second sunflower are present")) {
                    next.run();
                    return;
                }
                var copy = (FarmingBlock) ref.getStore().getComponent(ref, farm).clone();
                ref.getStore().putComponent(ref, farm, copy);
                var watch = BreakGuard.observe(world, new Vector3i(late.px, late.py, late.pz),
                    () -> bush.setGrowthProgress(.25f));
                var protectedBeds = List.of(late, swap, unbound);
                for (var r : protectedBeds) r.breaker().setEnergy(5240);
                fertilize(tending, visitor, next);
                test.later(4 * world.getTps(), () -> {
                    watch.close();
                    test.expect(visitor.ref().getUuid().equals(watch.actor()) && bush.getGrowthProgress() == .25f
                            && ref.isValid() && ref.getStore().getComponent(ref, farm) == copy,
                        "growth at contact and a copied farming component invalidate their original quotes");
                    for (var r : protectedBeds) {
                        test.expect(BlockEntities.get(farm, world, r.px, r.py, r.pz) != null
                                && r.breaker().output().isEmpty() && r.breaker().getAmount() == 5240,
                            "protected Dig retains the crop and power for " + r.id);
                        r.breaker().setEnergy(0);
                    }
                });
            });
        });
    }

    private void trellis(Rig r, PretendPlayer visitor) {
        var test = survey.test();
        int x = r.px, y = r.py, z = r.pz;
        test.place(x, y - 1, z, "Soil_Dirt_Crystal", Direction.UP);
        test.expect(visitor.place(new ItemStack(FieldMachines.FERTILIZER), new Vector3i(x - 1, y, z),
            FieldCropTests.face(1, 0)), "mount fertilizer beside " + r.id);
        if (r.id.contains("Health3")) {
            for (int h = 0; h < 2; h++) test.place(x + 1, y + h, z, "Rock_Stone", Direction.UP);
        } else if (r.id.contains("Stamina3")) {
            test.place(x + 1, y, z, "Ore_Gold_Stone", Direction.UP);
        } else {
            // A shallow channel ends at the side so the mature plant can keep its dry soil below.
            for (int dx = 1; dx <= 9; dx++) {
                test.place(x + dx, y - 1, z, "Rock_Stone", Direction.UP);
                test.place(x + dx, y, z - 1, "Rock_Stone", Direction.UP);
                test.place(x + dx, y, z + 1, "Rock_Stone", Direction.UP);
            }
            test.place(x + 10, y, z, "Rock_Stone", Direction.UP);
            Fluids.set(survey.world(), x + 9, y, z, "Water_Source", 1);
            for (int dx = 8; dx > 0; dx--) Fluids.set(survey.world(), x + dx, y, z, "Water", dx);
        }
    }

    private FieldMachine feeder(Rig r) {
        return FieldMachines.at(survey.world(), r.px - 1, r.py, r.pz);
    }

    private void fertilize(List<Rig> rigs, PretendPlayer visitor, Runnable done) {
        var test = survey.test();
        var world = survey.world();
        var started = new HashSet<String>();
        var denied = new HashSet<String>();
        boolean[] block = {false};
        var claim = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.USE && FieldMachines.FERTILIZER.equals(c.action())
                    && visitor.ref().getUuid().equals(c.builder())) {
                for (var r : rigs) {
                    if (c.x() != r.px + 1 || c.z() != r.pz || c.y() != r.py + (r.id.contains("Health3") ? 1 : 0)) continue;
                    if (!block[0]) started.add(r.id);
                    else {
                        denied.add(r.id);
                        return MachinePermissions.Decision.DENY;
                    }
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        for (var r : rigs) {
            feeder(r).inlet().insert("Water", 4_000, false);
            feeder(r).setEnergy(60_000);
        }
        test.later(world.getTps() / 2, () -> block[0] = true);
        test.later(2 * world.getTps(), () -> {
            claim.close();
            for (var r : rigs) test.expect(started.contains(r.id) && denied.contains(r.id)
                    && Blocks.type(world, r.px, r.py, r.pz) == BlockType.getAssetMap().getAsset(r.id)
                    && feeder(r).getAmount() == 60_000 && feeder(r).inlet().amount() == 4_000,
                "a withdrawn side contact protects the dose and power for " + r.id);
            test.later(6 * world.getTps(), () -> {
                for (var r : rigs) {
                    test.expect(r.id.replace("_Block", "").equals(Blocks.type(world, r.px, r.py, r.pz).getId())
                            && feeder(r).getAmount() == 60_000 - 3 * 2_640
                            && feeder(r).inlet().amount() == 4_000 - 3 * FieldMachine.DOSE,
                        "restored side access ripens " + r.id + " with three paid doses");
                    feeder(r).setEnergy(0);
                }
                done.run();
            });
        });
    }
}
