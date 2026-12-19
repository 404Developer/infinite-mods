package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.conveyor.ChainRiders;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.conveyor.ChainConveyors.*;

final class ChainRideTests {
    private static final String STONE = "Rock_Stone";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> actor, pivot;
    private double forward;

    ChainRideTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z + 15;
    }

    private void clear() {
        for (int i = 23; i <= 25; i++) for (int j = -10; j <= 10; j++) for (int h = 1; h <= 6; h++)
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
        for (int i = 2; i <= 26; i++) for (int j = -1; j <= 1; j++) for (int h = 0; h <= 6; h++)
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }

    private void build() {
        for (int i = 2; i <= 26; i++) for (int j = -1; j <= 1; j++) test.place(x + i, y, z + j, STONE, UP);
        test.place(x + 4, y + 5, z, "Kinetic_Creative_Motor", DOWN);
        test.place(x + 4, y + 4, z, WHEEL, UP);
        test.place(x + 24, y + 4, z, WHEEL, UP);
        var stack = new SimpleItemContainer((short) 1);
        stack.setItemStackForSlot((short) 0, new ItemStack(SPOOL, 8));
        link(world, BlockPos.pack(x + 4, y + 4, z), BlockPos.pack(x + 24, y + 4, z), stack, (short) 0);
        speed(90);
    }

    private void fork() {
        var spools = new SimpleItemContainer((short) 1);
        spools.setItemStackForSlot((short) 0, new ItemStack(SPOOL, 8));
        long bend = BlockPos.pack(x + 24, y + 4, z);
        for (int dz : new int[]{-9, 9}) {
            test.place(x + 24, y + 5, z + dz, WHEEL, UP);
            long end = BlockPos.pack(x + 24, y + 5, z + dz);
            test.expect(link(world, end, bend, spools, (short) 0).startsWith("Linked"),
                "link a sloped return strand from " + dz);
        }
    }

    private void speed(int rpm) { KineticSource.set(world, x + 4, y + 5, z, -rpm); }

    private Vector3d feet() {
        return actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition();
    }

    private void crouch(boolean crouch) {
        var movement = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
        var state = new MovementStates(movement.getMovementStates());
        state.crouching = crouch;
        movement.setMovementStates(state);
    }

    private void click(PretendPlayer visitor, int i, int strand, boolean denied, boolean visible) {
        crouch(false);
        visitor.stand(x + i + .5, y + 1, z + .5 + strand * .3125);
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        head.setRotation(Rotation3f.lookAt(.001, 1, 0));
        var click = RailWrenchTests.wrench(world, actor, denied, visible);
        test.expect(click.dispatched && click.consumed == visible && click.replayed == visible
            && click.checks == (!visible ? 0 : denied ? 1 : 2) && (!visible || click.use),
            "a physical wrench ray checks both live endpoints once · strand " + strand + " at " + i
                + " · visible " + visible + " · denied " + denied + " · checks " + click.checks);
    }

    private void aboard() {
        var mount = actor.getStore().getComponent(actor, MountedComponent.getComponentType());
        pivot = mount == null ? null : mount.getMountedToEntity();
        test.expect(ChainRiders.riding(world, actor) && pivot != null && pivot.isValid()
                && pivot.getStore().getComponent(pivot, TransformComponent.getComponentType()).getPosition().equals(feet(), 1e-4),
            "the server carries the rider on one matching live pivot");
    }

    private void off(String reason) {
        test.expect(!ChainRiders.riding(world, actor) && (pivot == null || !pivot.isValid())
                && actor.getStore().getComponent(actor, MountedComponent.getComponentType()) == null,
            reason + " · no rider or orphaned mount remains");
    }

    void use(PretendPlayer visitor, Runnable then) {
        actor = visitor.ref().getReference();
        var store = actor.getStore();
        var player = store.getComponent(actor, Player.getComponentType());
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var home = new Vector3d(feet());
        var look = new Rotation3f(head.getRotation());
        var state = new MovementStates(motion.getMovementStates());
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var items = bar.getInventory();
        var before = items.getItemStack(slot);
        var wrench = new ItemStack(WrenchInteraction.ID);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        items.setItemStackForSlot(slot, wrench, false);
        clear();
        test.later(4, this::build);
        test.later(10, () -> {
            test.place(x + 10, y + 3, z, STONE, UP);
            click(visitor, 10, 1, false, false);
            test.place(x + 10, y + 3, z, "air", UP);
        });
        test.later(14, () -> click(visitor, 10, 1, true, true));
        test.later(18, () -> {
            off("an area rule cancels boarding");
            click(visitor, 10, 1, false, true);
        });
        test.later(28, () -> {
            aboard();
            forward = feet().x;
            test.expect(forward > x + 11.2 && feet().y > y + 2 && Math.abs(feet().z - z - .8125) < .01,
                "the south strand carries the passenger east above the floor");
            speed(-90);
        });
        test.later(38, () -> {
            test.expect(feet().x < forward - .4 && pivot != null && pivot.isValid(),
                "reversing the motor moves the same passenger back");
            crouch(true);
        });
        test.later(41, () -> {
            off("crouch releases the line");
            speed(90);
        });
        test.later(45, () -> click(visitor, 18, -1, false, true));
        test.later(54, () -> {
            aboard();
            test.expect(feet().x < x + 18 && Math.abs(feet().z - z - .1875) < .01,
                "the north strand returns west with the same motor setting");
            items.removeItemStackFromSlot(slot, false);
        });
        test.later(58, () -> {
            off("putting the wrench away lets go");
            items.setItemStackForSlot(slot, wrench, false);
            test.place(x + 13, y + 3, z, STONE, UP);
            click(visitor, 10, 1, false, true);
        });
        test.later(65, this::aboard);
        test.later(84, () -> {
            off("the passenger stops before the wall");
            test.expect(feet().x < x + 13 && feet().x > x + 11, "body clearance stops short of a block under the strand");
            test.place(x + 13, y + 3, z, "air", UP);
            click(visitor, 21, 1, false, true);
        });
        test.later(89, this::aboard);
        test.later(120, () -> {
            aboard();
            test.expect(feet().x < x + 24.5 && Math.abs(feet().z - z - .1875) < .02,
                "a terminal sprocket turns the passenger onto the other strand · " + feet());
            player.setCurrentFallDistance(24);
            crouch(true);
            speed(0);
        });
        test.later(124, () -> {
            off("let go after riding around the end");
            test.expect(player.getCurrentFallDistance() == 0 && !motion.getMovementStates().fallingFar,
                "letting go at a terminal clears accumulated fall distance and the long fall state");
            fork();
        });
        test.later(130, () -> click(visitor, 21, 1, false, true));
        test.later(136, () -> {
            aboard();
            test.expect(Math.abs(feet().x - x - 21.5) < .05, "board a stopped line and hang in place");
            head.setRotation(Rotation3f.lookAt(0, .1, 1));
            speed(126);
        });
        test.later(169, () -> {
            aboard();
            test.expect(feet().z > z + 2 && Math.abs(feet().x - x - 24.1875) < .02,
                "looking south chooses the rising south branch, including a link built from the far end · " + feet());
            head.setRotation(Rotation3f.lookAt(-1, 0, 0));
            speed(-126);
        });
        test.later(208, () -> {
            aboard();
            test.expect(feet().x < x + 23 && Math.abs(feet().z - z - .8125) < .02,
                "a reversal and a westward look bring the passenger back onto the first line · " + feet());
            unlink(world, BlockPos.pack(x + 4, y + 4, z), EAST);
        });
        test.later(213, () -> {
            off("an unlinked strand cannot carry a stale rider");
            if (ItemStack.isEmpty(before)) items.removeItemStackFromSlot(slot, false);
            else items.setItemStackForSlot(slot, before, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            motion.setMovementStates(state);
            head.setRotation(look);
            visitor.stand(home.x, home.y, home.z);
            clear();
            test.later(5, () -> {
                DroppedItems.collect(world, new Vector3d(x, y - 1, z - 11), new Vector3d(x + 27, y + 8, z + 12),
                    ContainerPort.of(new SimpleItemContainer((short) 32)));
                then.run();
            });
        });
    }
}
