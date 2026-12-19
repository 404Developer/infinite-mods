package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticText;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Pull only loose, visible and collectible stacks. Never inspect other players' containers. */
final class Pickup {
    private static final int MAX_DROPS = 64;

    private Pickup() {}

    static void collect(GadgetHand hand, long pos, GadgetSettings settings) {
        var world = hand.world();
        var center = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + 1, BlockPos.z(pos) + .5);
        var span = new Vector3d(settings.radius());
        var bag = ContainerPort.of(hand.inventory());
        int total = 0, inspected = 0;
        boolean full = false;
        for (var drop : DroppedItems.within(world, new Vector3d(center).sub(span), new Vector3d(center).add(span))) {
            if (++inspected > MAX_DROPS || !hand.valid()) break;
            ItemComponent item = eligible(hand, drop, center, settings);
            if (item == null) continue;
            ItemStack stack = item.getItemStack();
            int room = bag.insert(stack, true);
            if (room <= 0) {
                full = true;
                continue;
            }
            ItemStack offer = stack.withQuantity(room);
            var event = new InteractivelyPickupItemEvent(offer);
            hand.ref().getStore().invoke(hand.ref(), event);
            if (event.isCancelled() || !offer.equals(event.getItemStack()) || !hand.valid()
                    || item != eligible(hand, drop, center, settings) || !stack.equals(item.getItemStack())) continue;
            int n = bag.insert(offer, false);
            if (n <= 0) continue;
            if (n == stack.getQuantity()) {
                item.setRemovedByPlayerPickup(true);
                drop.getStore().removeEntity(drop, RemoveReason.REMOVE);
            } else {
                item.setItemStack(stack.withQuantity(stack.getQuantity() - n));
                full = true;
            }
            total += n;
        }
        if (total > 0) Gadgets.sound(world, pos, "Grip");
        var labels = new KineticText(hand.player());
        hand.tell(settings.label(labels) + " · " + (total > 0 ? labels.ui("tools.collected", total) : labels.ui("tools.empty"))
            + (full ? " · " + labels.ui("tools.full") : ""));
    }

    @Nullable
    private static ItemComponent eligible(GadgetHand hand, Ref<EntityStore> drop, Vector3d center, GadgetSettings settings) {
        var store = hand.ref().getStore();
        if (!drop.isValid() || drop.getStore() != store || store.getComponent(drop, PreventPickup.getComponentType()) != null
                || store.getComponent(drop, PickupItemComponent.getComponentType()) != null) return null;
        var item = store.getComponent(drop, ItemComponent.getComponentType());
        var transform = store.getComponent(drop, TransformComponent.getComponentType());
        if (item == null || transform == null || !item.canPickUp() || item.isRemovedByPlayerPickup()
                || ItemStack.isEmpty(item.getItemStack()) || !item.getItemStack().isValid()
                || !settings.sample().isEmpty() && !settings.sample().equals(item.getItemStack().getItemId())) return null;
        var at = new Vector3d(transform.getPosition());
        var eye = BlockHit.eye(store, hand.ref());
        if (eye == null || at.distanceSquared(center) > settings.radius() * settings.radius()
                || at.distanceSquared(eye) > 100 || !clear(hand.world(), eye, at)) return null;
        return item;
    }

    /** Trace the finite segment to the drop. An unknown cell or a wall ends the pull. */
    private static boolean clear(World world, Vector3d eye, Vector3d at) {
        if (!eye.isFinite() || !at.isFinite()) return false;
        var d = new Vector3d(at).sub(eye);
        var cell = new Vector3i((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z));
        var times = new Vector3d();
        for (int i = 0; i < 3; i++) {
            double v = d.get(i);
            times.setComponent(i, v == 0 ? Double.POSITIVE_INFINITY
                : (cell.get(i) + (v > 0 ? 1 : 0) - eye.get(i)) / v);
        }
        for (int n = 0; n < 36; n++) {
            if (!ToolPlan.loaded(world, cell.x, cell.y, cell.z)
                    || Blocks.type(world, cell.x, cell.y, cell.z) != BlockType.EMPTY) return false;
            int axis = times.x <= times.y && times.x <= times.z ? 0 : times.y <= times.z ? 1 : 2;
            if (times.get(axis) >= 1) return true;
            double v = d.get(axis);
            cell.setComponent(axis, cell.get(axis) + (v > 0 ? 1 : -1));
            times.setComponent(axis, times.get(axis) + Math.abs(1 / v));
        }
        return false;
    }
}
