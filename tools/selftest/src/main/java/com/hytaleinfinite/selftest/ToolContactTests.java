package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.entity.entities.Player;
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
            var result = WorkshopStep.run(world, load, EAST, LongSet.of(), false, true, 6);
            test.expect(result.blocked(), "the moving drill cannot replace a player");
            WorkshopStep.run(world, load, EAST, LongSet.of(), false, true, 6);
            // Damage systems finish processing the event after this world step.
            test.later(3, () -> {
                float after = stats.get(health).get();
                test.expect(Math.abs(before - after - (creative ? 0 : 6)) < .01,
                    "a leading drill hits once even on repeated attempts · " + before + " to " + after);
            });
            test.later(world.getTps() / 2 + 2, () -> {
                var jobs = TrainJobs.begin(world, EAST, LongSet.of(tool), LongSet.of(), List.of(), 40);
                float fresh = stats.get(health).get();
                jobs.contact(new TrainJobs.Head(tool, MobileWorkshop.SAW, EAST, new MobileTool()));
                test.later(3, () -> {
                    float after = stats.get(health).get();
                    test.expect(Math.abs(fresh - after - (creative ? 0 : 10)) < .01,
                        "a train saw caps a high speed impact at ten health · " + fresh + " to " + after);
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
                        player.stand(x + 3.5, y, z + .5);
                        test.place(x, y, z, "air", UP);
                        new CargoPageTests(test, world, x, y, z).use(player, then);
                    });
                });
            });
        });
    }
}
