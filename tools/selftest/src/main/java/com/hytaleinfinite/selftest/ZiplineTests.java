package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.Zipline;

/** Ride a live span, using the player's real wrench ray, head orientation and movement state. */
record ZiplineTests(SelfTest test, World world, PretendPlayer player, int x, int y, int z) {
    private boolean riding() { return Zipline.riding(world, player.ref().getReference()); }

    private void look(double dx, double dy, double dz) {
        var actor = player.ref().getReference();
        actor.getStore().getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(dx, dy, dz));
    }

    private double along() {
        var actor = player.ref().getReference();
        return actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition().x - x;
    }

    private void board() {
        player.stand(x + 10.5, y - 4, z + .5);
        look(.2, 1, .056);
        var click = RailWrenchTests.wrench(world, player.ref().getReference(), false, true);
        test.expect(click.consumed && click.replayed, "one wrench press selects the same span without a duplicate ride");
    }

    private MachinePermissions.Registration denyFarPole() {
        return MachinePermissions.register(contact -> contact.world() == world && contact.x() == x + 24
            && contact.y() == y && contact.z() == z && contact.kind() == MachinePermissions.Kind.USE
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    void ride(Runnable done) {
        var shield = denyFarPole();
        board();
        test.later(3, () -> {
            shield.close();
            test.expect(!riding(), "a claim on the far pole prevents boarding through the nearer wire");
            board();
            steer();
        });
        test.later(32, () -> {
            var actor = player.ref().getReference();
            var motion = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
            var states = new MovementStates(motion.getMovementStates());
            states.jumping = true;
            motion.setMovementStates(states);
        });
        test.later(36, () -> {
            test.expect(!riding(), "jumping releases the cable even while holding the wrench");
            board();
        });
        test.later(42, () -> {
            test.expect(riding(), "start a second ride before using the upward wrench release");
            look(0, 1, .01);
            RailWrenchTests.wrench(world, player.ref().getReference(), false, true);
        });
        test.later(46, () -> {
            test.expect(!riding(), "wrenching upward also releases a passenger");
            board();
        });
        test.later(52, () -> test.expect(riding(), "begin an uninterrupted descent to the far end"));
        int end = 46 + 2 * world.getTps();
        test.later(end, () -> {
            test.expect(!riding() && along() > 17 && along() < 24,
                "a fast ride releases before the far mast, got position " + along());
            board();
        });
        test.later(end + 6, () -> {
            test.expect(riding(), "ride the live line before a claim changes");
            var late = denyFarPole();
            test.later(3, () -> {
                late.close();
                test.expect(!riding(), "a late endpoint denial stops the rider and leaves no mount");
                board();
            });
        });
        test.later(end + 15, () -> {
            test.expect(riding() && Transmission.link(world, BlockPos.pack(x + 4, y, z), BlockPos.pack(x + 24, y, z)),
                "disconnect a line while it has a rider");
        });
        test.later(end + 19, () -> {
            test.expect(!riding(), "the removed link releases its rider without moving on a stale route");
            done.run();
        });
    }

    private void steer() {
        double[] at = new double[5];
        test.later(6, () -> {
            test.expect(riding() && along() > 10.5, "accelerate toward the selected end");
            look(0, 0, 1);
            at[0] = along();
        });
        test.later(7, () -> at[1] = along());
        test.later(10, () -> at[2] = along());
        test.later(11, () -> {
            double coast = along() - at[2];
            test.expect(riding() && coast > 0 && coast < at[1] - at[0],
                "looking across the line coasts under drag from " + (at[1] - at[0]) + " to " + coast);
            look(-1, 0, 0);
            at[3] = along();
        });
        test.later(19, () -> at[4] = along());
        test.later(27, () -> test.expect(riding() && at[4] > at[3] && along() < at[4],
            "facing back brakes and reverses along the same strand at " + at[3] + ", " + at[4] + ", " + along()));
    }
}
