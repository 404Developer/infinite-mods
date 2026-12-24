package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Powered plantings with native collision and growth. Work in pairs within one builder's reach. */
final class ThornFixtureTests {
    private static final int HEIGHT = 308;
    static final List<String> IDS = List.of("Plant_Bramble_Dead_Lavathorn", "Plant_Bramble_Dead_Twisted",
        "Plant_Bramble_Dry_Magic", "Plant_Bramble_Dry_Sandthorn", "Plant_Bramble_Dry_Twisted",
        "Plant_Bramble_Moss_Twisted", "Plant_Bramble_Winter", "Plant_Bush_Bramble", "Plant_Cactus_1",
        "Plant_Cactus_2", "Plant_Cactus_Ball_1", "Plant_Cactus_Flat_1", "Plant_Cactus_Flat_2", "Plant_Cactus_Flat_3");

    private final List<Rig> lanes = new ArrayList<>();
    private final Rig growing, foreign;
    private final SelfTest test;
    private final World world;

    ThornFixtureTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        growing = survey.new Rig(18, "Plant_Cactus_1", HEIGHT);
        foreign = survey.new Rig(19, "Plant_Cactus_2", HEIGHT);
        for (int i = 0; i < IDS.size(); i++) lanes.add(survey.new Rig(i + i / 4, IDS.get(i), HEIGHT));
    }

    void run(PretendPlayer visitor, Runnable next) {
        var actor = visitor.ref().getReference();
        var start = new Vector3d(actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition());
        visitor.stand(lanes.getFirst().px, 282, lanes.getFirst().pz);
        growing.build(visitor);
        foreign.build(visitor, false);
        for (var lane : lanes) {
            lane.build(visitor);
            if (lane.id.startsWith("Plant_Cactus_Flat") || lane.id.startsWith("Plant_Cactus_Ball")) {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
                    if (dx != 0 || dz != 0) test.place(lane.px + dx, lane.py - 1, lane.pz + dz, "Soil_Dirt", Direction.UP);
            }
        }
        test.later(6, () -> {
            growing.frame();
            foreign.frame();
            lanes.forEach(Rig::frame);
        });
        test.when(() -> growing.ready() && foreign.ready() && lanes.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            var head = lanes.getFirst().placer();
            test.expect(!head.takes(new ItemStack("Plant_Cactus_1").withMetadata("GrowthProgress", Codec.FLOAT, .5f))
                    && !head.takes(new ItemStack("Deco_Fire"))
                    && !head.takes(new ItemStack("Plant_Crop_Mushroom_Boomshroom_Small"))
                    && !head.takes(new ItemStack("Plant_Crop_Mushroom_Boomshroom_Large"))
                    && !head.takes(new ItemStack("Plant_Crop_Mushroom_Glowing_Orange")),
                "planting cannot import progress or substitute fire or explosive crops");
            lanes.forEach(Rig::supply);
            test.later(2 * world.getTps(), () -> {
                test.expect(lanes.stream().allMatch(this::waiting), "unattended thorns retain stock and all energy");
                nearby(visitor, () -> paired(visitor, 0, () -> active(visitor, () -> {
                    visitor.stand(start.x, start.y, start.z);
                    lanes.forEach(Rig::finish);
                    next.run();
                })));
            });
        });
    }

    private boolean waiting(Rig r) {
        return Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY && r.placer().getAmount() == 400
            && new ItemStack(r.id).equals(r.placer().input().getItemStack((short) 0));
    }

    private void nearby(PretendPlayer visitor, Runnable next) {
        var thorn = lanes.getFirst();
        var wrong = lanes.get(1);
        test.place(wrong.px, wrong.py - 1, wrong.pz, "Rock_Stone", Direction.UP);
        visitor.stand(thorn.px + 1.5, thorn.py, thorn.pz + .5);
        test.later(2 * world.getTps(), () -> {
            test.expect(waiting(thorn), "the builder is too close to a damaging bramble");
            int x = thorn.px, y = thorn.py, z = thorn.pz + 1;
            test.place(x, y - 1, z, "Rock_Stone", Direction.UP);
            for (var side : List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
                if (side.dz != -1) for (int h = 0; h < 2; h++) test.place(x + side.dx, y + h, z + side.dz, "Rock_Stone", Direction.UP);
            }
            // Put a chicken beside the site. The cage keeps it there through the native contact.
            var store = world.getEntityStore().getStore();
            var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .1, z + .5), new Rotation3f());
            visitor.stand(thorn.px + 3.5, thorn.py + 3.5, thorn.pz + .5);
            test.later(2 * world.getTps(), () -> {
                test.expect(bird != null && bird.first().isValid() && waiting(thorn), "a nearby bird vetoes the damaging hedge");
                if (bird != null && bird.first().isValid()) store.removeEntity(bird.first(), RemoveReason.REMOVE);
                test.expect(waiting(wrong), "stone cannot support this soil-only bramble");
                test.place(wrong.px, wrong.py - 1, wrong.pz, "Soil_Dirt", Direction.UP);
                next.run();
            });
        });
    }

    private void paired(PretendPlayer visitor, int first, Runnable next) {
        if (first == lanes.size()) {
            next.run();
            return;
        }
        var lane = lanes.get(first);
        visitor.stand(lane.px + 3.5, lane.py + 3.5, lane.pz + .5);
        var pair = lanes.subList(first, first + 2);
        Runnable plant = () -> test.when(() -> pair.stream().allMatch(r -> r.placer().getAmount() == 0), 2 * world.getTps(), () -> {
            for (var r : pair) {
                if (r.id.startsWith("Plant_Cactus")) {
                    var farm = BlockEntities.get(FarmingBlock.getComponentType(), world, r.px, r.py, r.pz);
                    test.expect(farm != null && farm.getGeneration() == 0 && farm.getGrowthProgress() == 0,
                        "the arm preserves the native starting cactus stage of " + r.id);
                }
                r.startDig();
            }
            paired(visitor, first + 2, next);
        });
        if (first != 8 && first != 12) {
            plant.run();
            return;
        }
        var other = pair.getLast();
        boolean[] denied = new boolean[2];
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() != world || !visitor.ref().getUuid().equals(contact.builder())) return MachinePermissions.Decision.PASS;
            boolean across = first == 12;
            if (contact.kind() == (across ? MachinePermissions.Kind.USE : MachinePermissions.Kind.ATTACK)
                    && contact.x() == lane.px && contact.z() == lane.pz + (across ? 2 : 0)
                    && contact.y() == lane.py - (across ? 1 : 0)) denied[0] = true;
            else if (contact.kind() == MachinePermissions.Kind.PLACE && contact.x() == other.px
                    && contact.y() == other.py + (across ? 0 : 1) && contact.z() == other.pz + (across ? 1 : 0)
                    && contact.product().equals(across ? "Plant_Cactus_Flat_1" : "Plant_Cactus_Flower")) denied[1] = true;
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(denied[0] && denied[1] && pair.stream().allMatch(this::waiting), first == 8
                ? "a damage veto or a blocked flower above keeps both cacti in stock"
                : "blocked soil or a neighboring growth veto leaves both flat cacti in stock");
            plant.run();
        });
    }

    private void active(PretendPlayer visitor, Runnable next) {
        visitor.stand(growing.px + 3.5, growing.py + 3.5, growing.pz + .5);
        for (var r : List.of(growing, foreign)) {
            var port = ItemLookup.find(world, r.px, r.py, r.pz - 1, Direction.UP);
            test.expect(port != null && port.insert(new ItemStack(r.id), false) == 1, "power a second cactus " + r.id);
            r.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            var farm = BlockEntities.get(FarmingBlock.getComponentType(), world, growing.px, growing.py, growing.pz);
            if (farm == null) {
                test.expect(false, "a second cactus has a native clock");
                next.run();
                return;
            }
            var watch = BreakGuard.observe(world, new Vector3i(growing.px, growing.py, growing.pz), () -> farm.setGrowthProgress(.25f));
            growing.breaker().setEnergy(5240);
            foreign.breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> {
                watch.close();
                test.expect(visitor.ref().getUuid().equals(watch.actor()) && farm.getGrowthProgress() == .25f,
                    "growth advances at Dig contact");
                for (var r : List.of(growing, foreign)) {
                    test.expect(BlockEntities.get(FarmingBlock.getComponentType(), world, r.px, r.py, r.pz) != null
                            && r.breaker().output().isEmpty() && r.breaker().getAmount() == 5240,
                        "no power or plant lost to " + (r == growing ? "stale growth" : "an unbound Breaker"));
                    r.breaker().setEnergy(0);
                }
                next.run();
            });
        });
    }
}
