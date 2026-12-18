package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ChargingInteraction;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionItemChangeBehavior;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

record PolishingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CYAN = "Ingredient_Crystal_Cyan";
    private static final String BRICK = "Rock_Stone_Brick";

    private int count(ItemContainer items, String id) {
        return Containers.stacks(items).stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void restore(ItemContainer items, short slot, ItemStack old) {
        if (ItemStack.isEmpty(old)) items.removeItemStackFromSlot(slot);
        else items.setItemStackForSlot(slot, old, false);
    }

    void use(PretendPlayer visitor, Runnable then) {
        var cloth = new ItemStack(WorkshopKit.CLOTH);
        var root = HeldToolAssetTests.binding(cloth, InteractionType.Primary);
        var action = root == null ? null : Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        test.expect(action != null && action.toPacket() instanceof ChargingInteraction hold && hold.chargedNext != null
            && hold.chargedNext.size() == 1 && hold.chargedNext.containsKey(1.6f) && hold.displayProgress
            && !hold.allowIndefiniteHold && hold.cancelOnOtherClick
            && hold.onItemChangeBehavior == InteractionItemChangeBehavior.Cancel
            && Interaction.getAssetMap().getAsset(hold.chargedNext.get(1.6f)) instanceof WorkshopUse,
            "cloth has only one charged action at 1.6 seconds and cancels on item change");
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var off = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
        if (!test.expect(off != null && off.getInventory().getCapacity() > 0, "a utility hand is available")) {
            then.run();
            return;
        }
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var rotation = new Rotation3f(head.getRotation());
        var stance = motion.getMovementStates();
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var bar = hotbar.getInventory();
        var saved = new ItemStack[bar.getCapacity()];
        for (short i = 0; i < saved.length; i++) {
            saved[i] = bar.getItemStack(i);
            bar.removeItemStackFromSlot(i);
        }
        short slot = hotbar.getActiveSlot();
        short next = (short) ((slot + 1) % bar.getCapacity());
        byte original = off.getActiveSlot();
        if (original < 0) off.setActiveSlot((byte) 0, ref, store);
        short other = off.getActiveSlot();
        var old = off.getInventory().getItemStack(other);
        off.getInventory().setItemStackForSlot(other, new ItemStack(CYAN, 2), false);
        bar.setItemStackForSlot(slot, cloth, false);
        motion.setMovementStates(new MovementStates());
        visitor.stand(x + 9.5, y + 1, z + .5);
        head.setRotation(new Rotation3f());
        int wait = world.getTps() + 4;
        test.later(wait, () -> {
            test.expect(WorkshopUse.primary(world, visitor.ref()) && !WorkshopUse.primary(world, visitor.ref())
                && count(bar, WorkshopKit.LENS) == 1 && new ItemStack(CYAN).equals(off.getInventory().getItemStack(other))
                && DepotTools.remaining(bar.getItemStack(slot)) == 7, "utility polishing spends one crystal and rejects a rapid duplicate");
            off.getInventory().removeItemStackFromSlot(other);
            var sneak = new MovementStates();
            sneak.crouching = true;
            motion.setMovementStates(sneak);
            bar.setItemStackForSlot(next, new ItemStack(BRICK, 2), false);
        });
        test.later(wait * 2, () -> {
            test.expect(WorkshopUse.primary(world, visitor.ref()) && count(bar, BRICK + "_Smooth") == 1
                && new ItemStack(BRICK).equals(bar.getItemStack(next)) && DepotTools.remaining(bar.getItemStack(slot)) == 6,
                "crouching polishes one rough brick from the next slot");
            motion.setMovementStates(new MovementStates());
        });
        test.later(wait * 3, () -> ground(visitor, ref, bar, slot, true));
        test.later(wait * 4, () -> ground(visitor, ref, bar, slot, false));
        var spirits = new SpiritTests(test, world, visitor);
        test.later(wait * 5, () -> spirits.aim("Chicken", false));
        test.later(wait * 6, () -> spirits.aim("Spirit_Ember", true));
        test.later(wait * 7, () -> spirits.aim("Spirit_Ember", false));
        test.later(wait * 8, () -> new CopperTests(test, world, x, y, z).hand(visitor, wait));
        test.later(wait * 10 + 8, () -> {
            restore(off.getInventory(), other, old);
            if (original < 0) off.setActiveSlot(original, ref, store);
            for (short i = 0; i < saved.length; i++) restore(bar, i, saved[i]);
            motion.setMovementStates(stance);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            visitor.stand(before.x, before.y, before.z);
            head.setRotation(rotation);
            then.run();
        });
    }

    private void ground(PretendPlayer visitor, Ref<EntityStore> ref, ItemContainer bar, short slot, boolean wall) {
        var store = ref.getStore();
        var eye = BlockHit.eye(store, ref);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var original = new Rotation3f(head.getRotation());
        var aim = new Vector3d(head.getDirection()).normalize();
        var barrier = new Vector3d(eye).fma(1.5, aim).floor();
        var position = new Vector3d(eye).fma(3, aim);
        var floor = new Vector3d(position).floor().sub(0, 1, 0);
        test.place((int) floor.x, (int) floor.y, (int) floor.z, "Rock_Stone", UP);
        if (wall) test.place((int) barrier.x, (int) barrier.y, (int) barrier.z, "Rock_Stone", UP);
        var loose = DroppedItems.spawn(world, position, new Vector3d(), new ItemStack(CYAN, 2));
        int before = count(bar, WorkshopKit.LENS);
        test.later(3, () -> {
            // Aim at the actual loose stack after physics runs, including in the obstructed case.
            var pose = loose != null && loose.isValid() ? store.getComponent(loose, TransformComponent.getComponentType()) : null;
            if (pose != null) head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), pose.getPosition()));
            boolean success = WorkshopUse.primary(world, visitor.ref());
            head.setRotation(original);
            var item = loose != null && loose.isValid() ? store.getComponent(loose, ItemComponent.getComponentType()) : null;
            test.expect(success != wall && item != null && new ItemStack(CYAN, wall ? 2 : 1).equals(item.getItemStack())
                && count(bar, WorkshopKit.LENS) == before + (wall ? 0 : 1)
                && DepotTools.remaining(bar.getItemStack(slot)) == (wall ? 6 : 5),
                wall ? "polishing never reaches through a wall or spends wear on failure" : "polish one visible dropped crystal");
            if (loose != null && loose.isValid()) store.removeEntity(loose, RemoveReason.REMOVE);
            Blocks.place(world, (int) floor.x, (int) floor.y, (int) floor.z, "air", UP);
            if (wall) Blocks.place(world, (int) barrier.x, (int) barrier.y, (int) barrier.z, "air", UP);
        });
    }
}
