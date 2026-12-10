package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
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
        if (ItemStack.isEmpty(items)) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Holder<EntityStore> drop = ItemComponent.generateItemDrop(store, items, new Vector3d(x, y, z), Rotation3f.ZERO, 0, 0, 0);
        if (drop != null) {
            store.addEntity(drop, AddReason.SPAWN);
        }
    }

    /**
     * Puts the items lying in a box into a port, as much of them as it takes, and returns how many
     * went in.
     */
    public static int collect(@Nonnull World world, @Nonnull Vector3d min, @Nonnull Vector3d max, @Nonnull ItemPort port) {
        EntityModule entities = EntityModule.get();
        if (entities == null) {
            return 0;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Ref<EntityStore>> found = new ArrayList<>();
        store.getResource(entities.getItemSpatialResourceType()).getSpatialStructure().collectBox(min, max, found);
        int total = 0;
        for (Ref<EntityStore> ref : found) {
            if (!ref.isValid()) {
                continue;
            }
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            ItemStack stack = item == null ? null : item.getItemStack();
            if (ItemStack.isEmpty(stack)
                || store.getComponent(ref, PreventPickup.getComponentType()) != null
                || store.getComponent(ref, PickupItemComponent.getComponentType()) != null) {
                continue;
            }
            int taken = port.insert(stack, false);
            if (taken <= 0) {
                continue;
            }
            total += taken;
            if (taken >= stack.getQuantity()) {
                store.removeEntity(ref, RemoveReason.REMOVE);
            } else {
                item.setItemStack(stack.withQuantity(stack.getQuantity() - taken));
            }
        }
        return total;
    }
}
