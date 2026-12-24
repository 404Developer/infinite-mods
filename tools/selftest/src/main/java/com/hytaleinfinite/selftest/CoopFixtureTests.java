package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.builtin.adventure.farming.states.CoopBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.metadata.CapturedNPCMetadata;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The same powered arm must wait for its builder and an empty catchment. Add a
 * resident in the native break callback, before the coop has produced anything. */
record CoopFixtureTests(SelfTest test, World world, Rig rig) {
    static final String ID = "Coop_Chicken";

    CoopFixtureTests(ConstructionCatalogueTests survey) {
        this(survey.test(), survey.world(), survey.new Rig(18, ID, 276));
    }

    static Vector3d attend(Rig lane) {
        var actor = lane.operator.ref().getReference();
        var start = new Vector3d(actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition());
        lane.operator.stand(lane.px + .5, lane.py, lane.pz + 2.5);
        return start;
    }

    void run(PretendPlayer visitor, Runnable next) {
        rig.build(visitor);
        rig.backing(BlockType.getAssetMap().getAsset(ID));
        test.later(6, rig::frame);
        test.when(rig::ready, 8 * world.getTps(), () -> {
            var stock = new ItemStack(ID);
            var inlet = ItemLookup.find(world, rig.px, rig.py, rig.pz - rig.reach, Direction.UP);
            if (!test.expect(rig.ready() && inlet != null && inlet.insert(stock, false) == 1,
                    "offer a fresh native chicken coop through the Placer inlet")) {
                next.run();
                return;
            }
            rig.placer().setEnergy(400);
            test.later(2 * world.getTps(), () -> {
                waiting("while the builder is out of reach");
                var start = attend(rig);
                checkFloor(() -> {
                    visitor.stand(start.x, start.y, start.z);
                    next.run();
                });
            });
        });
    }

    private void waiting(String why) {
        test.expect(Blocks.type(world, rig.px, rig.py, rig.pz) == BlockType.EMPTY
            && rig.placer().getAmount() == 400 && new ItemStack(ID).equals(rig.placer().input().getItemStack((short) 0)),
            "the coop and full placement cost stay in the arm " + why);
    }

    private void checkFloor(Runnable next) {
        int x = rig.px - 1, y = rig.py - 1, z = rig.pz - 1;
        test.place(x, y, z, "air", Direction.UP);
        test.later(2 * world.getTps(), () -> {
            waiting("with one corner missing from the six-block floor");
            boolean[] seen = {false};
            var gate = MachinePermissions.register(c -> {
                if (c.world() != world || c.kind() != MachinePermissions.Kind.USE
                        || c.x() != x || c.y() != y || c.z() != z) return MachinePermissions.Decision.PASS;
                seen[0] = true;
                return MachinePermissions.Decision.DENY;
            });
            test.place(x, y, z, "Rock_Stone", Direction.UP);
            test.later(2 * world.getTps(), () -> {
                gate.close();
                test.expect(seen[0], "the Placer checks permission at the far corner of the coop floor");
                waiting("while a corner of the coop floor is protected");
                keepBird(next);
            });
        });
    }

    private void keepBird(Runnable next) {
        int x = rig.px - 4, y = rig.py, z = rig.pz;
        test.place(x, y - 1, z, "Rock_Stone", Direction.UP);
        for (var side : java.util.List.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST))
            for (int h = 0; h < 3; h++) test.place(x + side.dx, y + h, z + side.dz, "Rock_Stone", Direction.UP);
        var store = world.getEntityStore().getStore();
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .1, z + .5), new Rotation3f());
        if (!test.expect(bird != null && bird.first().isValid(), "a chicken enters the catchment before installation")) {
            next.run();
            return;
        }
        test.later(2 * world.getTps(), () -> {
            waiting("with a nearby chicken");
            if (!test.expect(bird.first().isValid(), "the protected chicken remains in the yard")) {
                next.run();
                return;
            }
            var resident = FarmingUtil.generateCapturedNPCMetadata(store, bird.first(), "Chicken");
            store.removeEntity(bird.first(), RemoveReason.REMOVE);
            test.later(2 * world.getTps(), () -> refresh(resident, next));
        });
    }

    private void refresh(CapturedNPCMetadata bird, Runnable next) {
        // The coop's scheduled dawn tick runs native physics on all of its floor contacts.
        int x = rig.px, y = rig.py, z = rig.pz;
        var before = BlockModule.getComponent(CoopBlock.getComponentType(), world, x, y, z);
        if (before != null) Blocks.section(world, x, y, z).setTicking(x, y, z, true);
        test.later(world.getTps(), () -> {
            test.expect(before != null && before == BlockModule.getComponent(CoopBlock.getComponentType(), world, x, y, z),
                "the original paid coop survives a native block physics tick");
            occupied(bird, next);
        });
    }

    private void occupied(CapturedNPCMetadata bird, Runnable next) {
        var at = new Vector3i(rig.px, rig.py, rig.pz);
        var coop = BlockModule.getComponent(CoopBlock.getComponentType(), world, at.x, at.y, at.z);
        if (!test.expect(coop != null && !coop.hasProduce() && rig.placer().getAmount() == 0
                && rig.placer().input().isEmpty(), "the clear yard receives the paid empty coop · " + rig.placer().status() + " " + rig.placer().getAmount()
                    + " E at " + at + " " + Blocks.type(world, rig.px, rig.py, rig.pz).getId())) {
            next.run();
            return;
        }
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        var empty = CoopBlock.CODEC.encode(coop, new ExtraInfo());
        var watch = BreakGuard.observe(world, at, () ->
            test.expect(coop.tryPutResident(bird, time), "the native callback fits the first chicken before Dig"));
        rig.breaker().setEnergy(5240);
        test.later(6 * world.getTps(), () -> {
            watch.close();
            test.expect(rig.operator.ref().getUuid().equals(watch.actor())
                && BlockModule.getComponent(CoopBlock.getComponentType(), world, at.x, at.y, at.z) == coop
                && !empty.equals(CoopBlock.CODEC.encode(coop, new ExtraInfo()))
                && rig.breaker().getAmount() == 5240 && rig.breaker().output().isEmpty(),
                "a new resident protects the coop and all Dig power even without produce");
            next.run();
        });
    }
}
