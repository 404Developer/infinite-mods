package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.ui.UpgradeLabPage;
import org.joml.Vector3i;

/** Exercise the actual fitted pad, live Use vetoes, and the player's real server page. */
record FittingPadTests(SelfTest test, World world, Vector3i seat, Vector3i desk) {
    void use(PretendPlayer visitor, Runnable next) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var prior = new MovementStates(motion.getMovementStates());
        var pages = store.getComponent(ref, Player.getComponentType()).getPageManager();
        var visit = new StorageScreenTests.Visit(visitor, () -> {
            motion.setMovementStates(prior);
            next.run();
        });
        var lab = Augmentations.at(world, seat.x, seat.y, seat.z);
        long charge = lab.getAmount();
        var walking = new MovementStates();
        walking.onGround = true;
        motion.setMovementStates(walking);
        int off = world.getTps() + 3;
        int wait = Math.max(5, world.getTps() / 3);
        Runnable leave = () -> visitor.stand(seat.x + .5, seat.y + .3125, seat.z + 1.21);
        Runnable enter = () -> visitor.stand(seat.x + .5, seat.y + .3125, seat.z + .5);
        Runnable close = () -> { if (visitor.hasPage()) visitor.click(BlockScreen.CLOSE); };
        int[] uses = {0};
        boolean[] forbid = {false};
        var protection = MachinePermissions.register(c -> {
            if (c.world() != world || c.kind() != MachinePermissions.Kind.USE
                    || seat.x != c.x() || seat.y != c.y() || seat.z != c.z()) return MachinePermissions.Decision.PASS;
            if (visitor.ref().getUuid().equals(c.builder())) uses[0]++;
            return forbid[0] ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS;
        });
        leave.run();
        test.later(off, enter);
        int first = off + wait;
        test.later(first, () -> {
            var at = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            test.expect(pages.getCustomPage() instanceof UpgradeLabPage && uses[0] > 0,
                "walking onto the fitted pad opens the lab through a live Use check");
            test.expect(at.distanceSquared(seat.x + .5, seat.y + .3125, seat.z + .5) < .00001
                    && lab.getAmount() == charge && !lab.busy(), "walk-in neither grabs the visitor nor starts a paid operation");
            close.run();
        });
        int linger = first + off;
        test.later(linger, () -> {
            test.expect(!visitor.hasPage(), "a dismissed fitting lab stays closed while standing on the pad");
            leave.run();
        });
        test.later(linger + 2, enter);
        int denied = linger + 2 + wait;
        test.later(denied, () -> {
            test.expect(!visitor.hasPage(), "a brief step over the edge does not reopen the lab");
            leave.run();
            uses[0] = 0;
            forbid[0] = true;
        });
        test.later(denied + off, enter);
        int blocked = denied + off + wait;
        test.later(blocked, () -> {
            test.expect(uses[0] > 0 && !visitor.hasPage(), "the contact policy can veto walking onto a fitting pad");
            forbid[0] = false;
        });
        test.later(blocked + wait, () -> {
            test.expect(!visitor.hasPage(), "lifting a denial requires a fresh step before the lab opens");
            leave.run();
        });
        test.later(blocked + wait + off, () -> {
            CanisterTests.FORBID.set(seat);
            enter.run();
        });
        int veto = blocked + wait + off + wait;
        test.later(veto, () -> {
            CanisterTests.FORBID.remove();
            test.expect(!visitor.hasPage(), "native UseBlockEvent.Pre can veto a pad visit");
            close.run();
            leave.run();
        });
        test.later(veto + off, () -> {
            var sneaking = new MovementStates(walking);
            sneaking.crouching = true;
            motion.setMovementStates(sneaking);
            enter.run();
        });
        int sneak = veto + off + wait;
        test.later(sneak, () -> motion.setMovementStates(walking));
        test.later(sneak + wait, () -> {
            test.expect(!visitor.hasPage(), "crouch to cross the pad without opening, even when standing up on it");
            leave.run();
        });
        int other = sneak + wait + off;
        test.later(other, () -> {
            test.expect(BlockScreen.open(Augmentations.RESEARCH, ref, store, world, desk),
                "the visitor has a different page when entering the pad");
            var current = pages.getCustomPage();
            enter.run();
            test.later(wait, () -> {
                test.expect(current != null && current == pages.getCustomPage(), "stepping onto the pad preserves an open page");
                close.run();
            });
        });
        test.later(other + 2 * wait, () -> {
            test.expect(!visitor.hasPage(), "closing the other page on the pad leaves it closed");
            leave.run();
        });
        int reenter = other + 2 * wait + off;
        test.later(reenter, enter);
        test.later(reenter + wait, () -> {
            test.expect(pages.getCustomPage() instanceof UpgradeLabPage && !lab.busy() && lab.getAmount() == charge,
                "the fitting lab opens again after stepping away for a full second");
            protection.close();
            close.run();
        });
        test.later(reenter + 2 * wait, visit::finish);
    }
}
