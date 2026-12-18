package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import java.util.Map;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise the same seat registration as a player, including collision and rollback. */
record MovingSeatTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SEAT = "Kinetic_Seat";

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
                then.run();
            });
        });
    }
}
