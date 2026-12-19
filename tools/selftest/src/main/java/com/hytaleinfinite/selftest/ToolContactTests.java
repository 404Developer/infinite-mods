package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.TrainJobs;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

record ToolContactTests(SelfTest test, World world, int x, int y, int z) {
    private void canvas(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        var states = com.hytaleinfinite.api.entity.Pushing.states(store, ref);
        boolean crouch = states.crouching;
        states.crouching = false;
        player.forgetPushes();
        test.place(x, y, z, "Kinetic_Sail", UP);
        player.stand(x + .5, y + 19.0 / 32, z + .5);
        float before = stats.get(health).get();
        var cause = DamageCause.getAssetMap().getAsset("Fall");
        var fall = new Damage(Damage.NULL_SOURCE, cause, 12);
        DamageSystems.executeDamage(ref, store, fall);
        test.later(4, () -> {
            test.expect(fall.isCancelled() && stats.get(health).get() == before
                    && player.pushes().stream().anyMatch(v -> v.y > 1),
                "a stopped canvas cancels fall damage and returns a small upward impulse · " + player.pushes());
            player.forgetPushes();
            player.stand(x + .5, y + 19.0 / 32, z + .5);
            states.crouching = true;
            var soft = new Damage(Damage.NULL_SOURCE, cause, 10);
            DamageSystems.executeDamage(ref, store, soft);
            test.later(4, () -> {
                test.expect(soft.isCancelled() && stats.get(health).get() == before && player.pushes().isEmpty(),
                    "a crouching builder lands without bouncing");
                states.crouching = crouch;
                test.place(x, y, z, "Kinetic_Sail_Frame", UP);
                var frame = new Damage(Damage.NULL_SOURCE, cause, 6);
                DamageSystems.executeDamage(ref, store, frame);
                test.later(4, () -> {
                    test.expect(!frame.isCancelled() && stats.get(health).get() < before,
                        "a bare frame cannot cushion the same fall");
                    stats.maximizeStatValue(health);
                    player.stand(x + 3.5, y, z + .5);
                    test.place(x, y, z, "air", UP);
                    then.run();
                });
            });
        });
    }

    private void roller(PretendPlayer player, long tool, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        boolean creative = Creatures.isCreative(store, ref);
        float before = stats.get(health).get();
        player.forgetPushes();
        var pass = TrainJobs.begin(world, EAST, LongSet.of(tool), LongSet.of(), List.of(), 4);
        pass.contact(new TrainJobs.Head(tool, MobileWorkshop.HARVESTER, EAST, new MobileTool()));
        test.later(3, () -> {
            test.expect(stats.get(health).get() == before && player.pushes().isEmpty(),
                "a passing harvester does not hurt or throw a creature");
            pass.contact(new TrainJobs.Head(tool, MobileWorkshop.ROLLER, DOWN, new MobileTool()));
            test.later(3, () -> {
                test.expect(Math.abs(before - stats.get(health).get() - (creative ? 0 : 4)) < .01
                        && player.pushes().stream().anyMatch(v -> v.x > 1 && v.y > 1) != creative,
                    "a downward roller strikes the lane ahead of the carriage");
                stats.maximizeStatValue(health);
                player.stand(x + 3.5, y, z + .5);
                test.place(x, y, z, "air", UP);
                canvas(player, () -> new CargoPageTests(test, world, x, y, z).use(player, then));
            });
        });
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int health = DefaultEntityStatTypes.getHealth();
        boolean creative = Creatures.isCreative(store, ref);
        stats.maximizeStatValue(health);
        float before = stats.get(health).get();
        long tool = BlockPos.pack(x, y, z);
        long[] load = {tool};
        test.place(x, y, z, MobileWorkshop.DRILL, EAST);
        player.stand(x + 1.5, y, z + .5);
        var body = store.getComponent(ref, Player.getComponentType());
        test.when(() -> !body.hasSpawnProtection() && MobileTool.at(world, tool) != null,
            15 * world.getTps(), () -> {
            test.expect(!body.hasSpawnProtection(), "the contact test waits for the visitor's spawn protection to expire");
            WorkshopStep.run(world, load, EAST, LongSet.of(), false, false, 6);
            WorkshopStep.run(world, load, WEST, LongSet.of(), true, true, 6);
            test.expect(stats.get(health).get() == before, "a stopped or trailing drill cannot hit someone");
            player.forgetPushes();
            var result = WorkshopStep.run(world, load, EAST, LongSet.of(), false, true, 6);
            test.expect(result.blocked(), "the moving drill cannot replace a player");
            WorkshopStep.run(world, load, EAST, LongSet.of(), false, true, 6);
            // Damage systems finish processing the event after this world step.
            test.later(3, () -> {
                float after = stats.get(health).get();
                test.expect(Math.abs(before - after - (creative ? 0 : 6)) < .01,
                    "a leading drill hits once even on repeated attempts · " + before + " to " + after);
                test.expect(player.pushes().stream().anyMatch(v -> v.x > 1 && v.y > 1) != creative,
                    "a successful drill impact knocks its target forward and up");
            });
            test.later(world.getTps() / 2 + 2, () -> {
                var jobs = TrainJobs.begin(world, EAST, LongSet.of(tool), LongSet.of(), List.of(), 40);
                float fresh = stats.get(health).get();
                player.forgetPushes();
                jobs.contact(new TrainJobs.Head(tool, MobileWorkshop.SAW, EAST, new MobileTool()));
                test.later(3, () -> {
                    float after = stats.get(health).get();
                    test.expect(Math.abs(fresh - after - (creative ? 0 : 10)) < .01,
                        "a train saw caps a high speed impact at ten health · " + fresh + " to " + after);
                    test.expect(player.pushes().stream().anyMatch(v -> v.x > 1 && v.y > 1) != creative,
                        "the train saw knocks its target away");
                    stats.maximizeStatValue(health);
                });
                test.place(x, y, z, MobileWorkshop.PLOUGH, EAST);
                test.later(world.getTps() / 2 + 2, () -> {
                    player.forgetPushes();
                    WorkshopStep.run(world, load, EAST, LongSet.of(), false, true, 4);
                    test.later(5, () -> {
                        boolean kicked = player.pushes().stream().anyMatch(v -> v.x > 1 && v.y > 1);
                        test.expect(kicked != creative && stats.get(health).get() == before,
                            "a plough sends an upward and forward impulse without hurting the player · " + player.pushes());
                        test.later(world.getTps() / 2 + 2, () -> roller(player, tool, then));
                    });
                });
            });
        });
    }
}
