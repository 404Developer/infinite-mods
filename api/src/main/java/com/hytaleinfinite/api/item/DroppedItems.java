package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Items lying about in the world. Call on the world's thread, from a world tick or {@link World#execute}. */
public final class DroppedItems {
    private DroppedItems() {}

    /** Scatters items from the middle of a block, as when one that held them is broken. */
    public static void scatter(@Nonnull World world, int x, int y, int z, @Nonnull List<ItemStack> items) {
        List<ItemStack> stacks = new ArrayList<>(items.size());
        for (ItemStack item : items) {
            if (!ItemStack.isEmpty(item)) {
                stacks.add(item);
            }
        }
        if (stacks.isEmpty()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Holder<EntityStore>[] drops = ItemComponent.generateItemDrops(store, stacks, new Vector3d(x + 0.5, y + 0.5, z + 0.5), Rotation3f.ZERO);
        store.addEntities(drops, AddReason.SPAWN);
    }

    /** Lets a stack fall from a point. */
    public static void drop(@Nonnull World world, double x, double y, double z, @Nonnull ItemStack items) {
        fling(world, new Vector3d(x, y, z), new Vector3d(), items);
    }

    /** Lets a stack fly from a point, at a speed in blocks a second. */
    public static void fling(@Nonnull World world, @Nonnull Vector3d from, @Nonnull Vector3d speed, @Nonnull ItemStack items) {
        spawn(world, from, speed, items);
    }

    /**
     * Lets a stack fly from a point, at a speed in blocks a second, and returns the item it is, or
     * null if there's none. New in 0.5.
     */
    @Nullable
    public static Ref<EntityStore> spawn(@Nonnull World world, @Nonnull Vector3d from, @Nonnull Vector3d speed, @Nonnull ItemStack items) {
        if (ItemStack.isEmpty(items)) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Holder<EntityStore> drop = ItemComponent.generateItemDrop(
            store, items, from, Rotation3f.ZERO, (float) speed.x, (float) speed.y, (float) speed.z);
        return drop == null ? null : store.addEntity(drop, AddReason.SPAWN);
    }

    /**
     * Puts the items lying in a box into a port, as much of them as it takes, and returns how many
     * went in.
     */
    public static int collect(@Nonnull World world, @Nonnull Vector3d min, @Nonnull Vector3d max, @Nonnull ItemPort port) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        int total = 0;
        for (Ref<EntityStore> ref : lying(store, min, max)) {
            total += collect(world, ref, port);
        }
        return total;
    }

    /** Collect one already identified loose stack, even before the spatial index catches up. */
    public static int collect(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull ItemPort port) {
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store || store.getComponent(ref, PreventPickup.getComponentType()) != null
                || store.getComponent(ref, PickupItemComponent.getComponentType()) != null) return 0;
        var item = store.getComponent(ref, ItemComponent.getComponentType());
        var stack = item == null ? null : item.getItemStack();
        if (ItemStack.isEmpty(stack)) return 0;
        int taken = port.insert(stack, false);
        if (taken <= 0) return 0;
        if (taken >= stack.getQuantity()) store.removeEntity(ref, RemoveReason.REMOVE);
        else item.setItemStack(stack.withQuantity(stack.getQuantity() - taken));
        return taken;
    }

    /**
     * Changes an item lying within {@code reach} of a point, the nearest there is that can be.
     *
     * @param change what becomes of a stack of items; null if it should stay as it is
     * @return whether there was one to change
     */
    public static boolean change(@Nonnull World world, @Nonnull Vector3d point, double reach, @Nonnull UnaryOperator<ItemStack> change) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        Vector3d corner = new Vector3d(reach, reach, reach);
        ItemComponent nearest = null;
        ItemStack changed = null;
        double least = reach * reach;
        for (Ref<EntityStore> ref : lying(store, new Vector3d(point).sub(corner), new Vector3d(point).add(corner))) {
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (item == null || transform == null || ItemStack.isEmpty(item.getItemStack())) {
                continue;
            }
            double distance = transform.getPosition().distanceSquared(point);
            ItemStack to = distance > least ? null : change.apply(item.getItemStack());
            if (to != null) {
                nearest = item;
                changed = to;
                least = distance;
            }
        }
        if (nearest == null) {
            return false;
        }
        nearest.setItemStack(changed);
        return true;
    }

    /**
     * The items lying in a box, as the entities they are: not those that are only there to be seen.
     * Call on the world's thread.
     */
    @Nonnull
    public static List<Ref<EntityStore>> within(@Nonnull World world, @Nonnull Vector3d min, @Nonnull Vector3d max) {
        return lying(world.getEntityStore().getStore(), min, max);
    }

    /** The items lying in a box: not those that are only there to be seen, as {@link ItemDisplays} shows them. */
    private static List<Ref<EntityStore>> lying(Store<EntityStore> store, Vector3d min, Vector3d max) {
        List<Ref<EntityStore>> found = new ArrayList<>();
        EntityModule entities = EntityModule.get();
        if (entities != null) {
            store.getResource(entities.getItemSpatialResourceType()).getSpatialStructure().collectBox(min, max, found);
            found.removeIf(ref -> !ref.isValid() || store.getComponent(ref, PreventPickup.getComponentType()) != null);
        }
        return found;
    }
}
