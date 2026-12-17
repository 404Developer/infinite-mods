package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Resolve one workpiece at the end of a charged stroke. A loose item may have moved or been picked up. */
final class HandPolish {
    private static final int REACH = 4;

    private HandPolish() {}

    private record Work(String product, Vector3i point, BooleanSupplier take) {}

    @Nullable
    private static String finish(@Nullable ItemStack item) {
        if (ItemStack.isEmpty(item)) return null;
        String product = DepotTools.FINISHES.get(item.getItemId());
        return product != null && item.isStackableWith(new ItemStack(item.getItemId())) ? product : null;
    }

    @Nullable
    private static Work slot(ItemContainer items, short slot, Vector3i point) {
        if (slot < 0 || slot >= items.getCapacity()) return null;
        var item = items.getItemStack(slot);
        String product = finish(item);
        return product == null ? null : new Work(product, point, () -> item.equals(items.getItemStack(slot))
            && items.removeItemStackFromSlot(slot, item, 1, true, true).succeeded());
    }

    private static Vector3i cell(Vector3d point) {
        return new Vector3i((int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z));
    }

    private static boolean visible(World world, Vector3d eye, Vector3d toward, Vector3i at) {
        return at.equals(WorkshopAim.trace(eye, toward, REACH, (x, y, z) -> {
            if (Blocks.type(world, x, y, z) != BlockType.EMPTY) return WorkshopAim.Cell.UNKNOWN;
            return at.equals(x, y, z) ? WorkshopAim.Cell.TARGET : WorkshopAim.Cell.CLEAR;
        }));
    }

    @Nullable
    private static Work loose(World world, Ref<EntityStore> ref, Vector3d eye) {
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        if (head == null) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        var radius = new Vector3d(REACH);
        double best = Double.POSITIVE_INFINITY;
        Work picked = null;
        for (var candidate : DroppedItems.within(world, new Vector3d(eye).sub(radius), new Vector3d(eye).add(radius))) {
            var transform = store.getComponent(candidate, TransformComponent.getComponentType());
            var entity = store.getComponent(candidate, ItemComponent.getComponentType());
            if (transform == null || entity == null) continue;
            var item = entity.getItemStack();
            String product = finish(item);
            if (product == null) continue;
            var point = new Vector3d(transform.getPosition());
            var toward = new Vector3d(point).sub(eye);
            double along = toward.dot(look);
            double distance = toward.lengthSquared();
            var at = cell(point);
            if (!Double.isFinite(along) || along < 0 || distance > REACH * REACH || distance >= best
                || distance - along * along > .45 * .45 || !visible(world, eye, toward, at)) continue;
            best = distance;
            picked = new Work(product, at, () -> candidate.isValid()
                && DroppedItems.collect(world, candidate, new TakeOne(item)) == 1);
        }
        return picked;
    }

    private record TakeOne(ItemStack expected) implements ItemPort {
        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) { return expected.equals(stack) ? 1 : 0; }
        @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) { return null; }
    }

    static boolean polish(WorkshopUse.Hand hand) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !hand.holding()) return false;
        var store = ref.getStore();
        var eye = BlockHit.eye(store, ref);
        if (eye == null) return false;
        Work work;
        if (hand.crouch()) {
            short next = (short) ((hand.slot() + 1) % hand.bar().getCapacity());
            work = slot(hand.bar(), next, cell(eye));
        } else {
            var utility = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
            work = utility == null ? null : slot(utility.getInventory(), utility.getActiveSlot(), cell(eye));
            if (work == null) work = loose(world, ref, eye);
        }
        if (work == null) return hand.fail("loose");
        int left = DepotTools.remaining(hand.item());
        if (left <= 0) return hand.fail("spent");
        var reserved = hand.item();
        if (!hand.creative()) {
            reserved = DepotTools.worn(hand.item());
            if (!hand.replace(reserved)) return false;
            left--;
        }
        if (!work.take().getAsBoolean()) {
            if (!hand.creative()) DepotTools.refund(hand, reserved, work.point());
            return hand.fail("occupied");
        }
        var product = new ItemStack(work.product());
        var bag = store.getComponent(ref, InventoryComponent.Storage.getComponentType());
        if (ContainerPort.of(hand.bar()).insert(product, false) == 0
            && (bag == null || ContainerPort.of(bag.getInventory()).insert(product, false) == 0)) {
            DepotTools.drop(world, work.point(), product);
        }
        hand.player().sendMessage(Message.join(product.getItem().getTranslationMessage(), Message.raw(" · "), DepotTools.wear(left)));
        hand.feedback(work.point(), "Polish", "Polish", .35);
        return true;
    }
}
