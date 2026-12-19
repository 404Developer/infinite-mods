package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import java.util.Map;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise the same seat registration as a player, including collision and rollback. */
record MovingSeatTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SEAT = "Kinetic_Seat";

    private void gantry(PretendPlayer player, TransformComponent pose, Runnable then) {
        var ref = player.ref().getReference();
        test.place(x + 1, y, z, "air", UP);
        test.place(x + 2, y, z, "air", UP);
        test.place(x, y, z + 1, "air", UP);
        player.stand(x + .5, y + 2, z + 1.5);
        test.place(x - 1, y, z, "Kinetic_Creative_Motor", EAST);
        test.expect(KineticSource.set(world, x - 1, y, z, 0), "pause the passenger screw");
        for (int i = 0; i <= 4; i++) test.place(x + i, y, z, LinearMotion.GANTRY, EAST);
        test.place(x, y + 1, z, MobileWorkshop.CAR, UP);
        test.place(x, y + 2, z, "Kinetic_Seat_Cyan_Light", UP);
        test.later(7, () -> test.expect(RailRiders.board(world, ref, x, y + 2, z), "board a seat mounted on the gantry"));
        test.later(11, () -> test.expect(KineticSource.set(world, x - 1, y, z, 128), "power the occupied gantry"));
        boolean[] smooth = {false};
        for (int i = 13; i <= 53; i++) test.later(i, () -> {
            double along = pose.getPosition().x - x - .5;
            if (RailRiders.riding(world, ref) && along > .05 && along < 3.95 && Math.abs(along - Math.round(along)) > .05)
                smooth[0] = true;
        });
        test.later(65, () -> {
            test.expect(RailRiders.riding(world, ref) && pose.getPosition().distance(x + 4.5, y + 2, z + .5) < .01
                && "Occupied".equals(Blocks.state(world, x + 4, y + 2, z)),
                "the gantry arrives with the passenger still seated · " + pose.getPosition());
            test.expect(smooth[0], "the seated rider also follows the display between block steps");
            test.expect(RailRiders.leave(world, ref), "release the rider at the gantry stop");
        });
        test.later(78, () -> {
            test.expect(!RailRiders.riding(world, ref) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 4, y + 2, z)),
                "the passenger can leave a powered carriage");
            player.stand(x + 4.5, y + 2, z + 2.25);
            test.expect(KineticSource.set(world, x - 1, y, z, -128), "send the empty seat back");
            long next = BlockPos.pack(x + 3, y + 2, z);
            test.when(() -> MovingUse.chair(world, next) != null, 30, () -> {
                var chair = MovingUse.chair(world, next);
                test.expect(chair != null && CargoPageTests.aim(ref, chair.ref(), new Vector3d(chair.center()).add(0, -.125, 0)),
                        "sit by selecting the cyan chair on the moving carriage · " + chair);
            });
        });
        test.later(132, () -> {
            test.expect(RailRiders.riding(world, ref) && pose.getPosition().distance(x + .5, y + 2, z + .5) < .01
                    && "Occupied".equals(Blocks.state(world, x, y + 2, z)),
                    "a passenger who boarded the moving chair reaches its home · " + pose.getPosition());
            RailRiders.leave(world, ref);
        });
        test.later(145, () -> {
            test.expect(!RailRiders.riding(world, ref), "release a mid-trip passenger at the home stop");
            KineticSource.set(world, x - 1, y, z, 0);
            for (int i = -1; i <= 4; i++) for (int h = 2; h >= 0; h--)
                if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z))) test.place(x + i, y + h, z, "air", UP);
            player.stand(x - .5, y, z + 2.5);
            creature(then);
        });
    }

    private void creature(Runnable then) {
        var store = world.getEntityStore().getStore();
        var start = new Vector3d(x + 2.5, y, z + 1.5);
        var chicken = NPCPlugin.get().spawnNPC(store, "Chicken", null, start, new Rotation3f());
        if (!test.expect(chicken != null, "a small animal beside the frame")) {
            then.run();
            return;
        }
        var actor = chicken.first();
        test.place(x + 1, y, z + 1, "Rock_Stone", UP);
        test.later(4, () -> {
            var pose = store.getComponent(actor, TransformComponent.getComponentType());
            pose.teleportPosition(start);
            var load = new long[]{BlockPos.pack(x + 1, y, z + 1)};
            test.expect(MobileWorkshop.translate(world, load, EAST) && pose.getPosition().x > x + 3
                && pose.getPosition().x < x + 4 && !BlockMotion.occupied(world, BlockPos.offset(load[0], EAST)),
                "the frame clears a nearby creature without mounting it · " + pose.getPosition());
            if (actor.isValid()) store.removeEntity(actor, RemoveReason.REMOVE);
            then.run();
        });
    }

    void use(PretendPlayer player, Runnable then) {
        for (int i = -1; i <= 4; i++) for (int j = -1; j <= 2; j++) {
            for (int h = 0; h <= 3; h++) if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z + j)))
                test.place(x + i, y + h, z + j, "air", UP);
            test.place(x + i, y - 1, z + j, "Rock_Stone", UP);
        }
        test.place(x, y, z, SEAT, UP);
        test.place(x + 1, y, z, SEAT, UP);
        test.place(x, y, z + 1, "SelfTest_Blocked_Mount", UP);
        player.stand(x + .5, y, z + 2.5);
        var ref = player.ref().getReference();
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        long a = BlockPos.pack(x, y, z), b = BlockPos.offset(a, EAST), c = BlockPos.offset(b, EAST);
        test.later(4, () -> test.expect(RailRiders.board(world, ref, x, y, z), "board the first chair before the move"));
        test.later(9, () -> {
            var shift = new long[]{a, b};
            test.place(x + 1, y + 1, z, "Rock_Stone", UP);
            test.expect(!BlockMotion.carry(world, shift, EAST) && RailRiders.riding(world, ref)
                && pose.getPosition().distance(x + .5, y, z + .5) < .01, "a low roof stops the passenger and both chairs");
            test.place(x + 1, y + 1, z, "air", UP);
            test.expect(!BlockMotion.carry(world, new long[]{a, b, BlockPos.offset(a, SOUTH)}, EAST)
                && "Occupied".equals(Blocks.state(world, x, y, z)) && RailRiders.riding(world, ref)
                && pose.getPosition().distance(x + .5, y, z + .5) < .01, "a failed set-down leaves the rider in the same chair");
            RailRiders.carried(world, SEAT, a, new Vector3d(x + .875, y + .5, z + .5), 0);
            test.expect(pose.getPosition().distance(x + .875, y, z + .5) < .01, "the mount follows the displayed chair between cells");
            test.expect(BlockMotion.carry(world, shift, EAST) && RailRiders.riding(world, ref)
                && "Occupied".equals(Blocks.state(world, x + 1, y, z))
                && pose.getPosition().distance(x + 1.5, y, z + .5) < .01, "the rider takes over the next cell without a second mount");
        });
        test.later(14, () -> {
            test.expect(!BlockMotion.carry(world, Map.of(b, b), EAST, 1), "refuse to tip an occupied chair on its side");
            test.expect(BlockMotion.carry(world, Map.of(b, c, c, b), UP, 2) && RailRiders.riding(world, ref)
                && "Occupied".equals(Blocks.state(world, x + 2, y, z))
                && pose.getPosition().distance(x + 2.5, y, z + .5) < .01, "a half turn swaps chairs without swapping passengers");
        });
        test.later(19, () -> {
            test.expect(RailRiders.riding(world, ref) && RailRiders.leave(world, ref), "dismount at the rotated seat");
            test.later(4, () -> {
                test.expect(!RailRiders.riding(world, ref) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 2, y, z)),
                    "release the rotated seat latch after the passenger steps off");
                gantry(player, pose, then);
            });
        });
    }
}
