package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** Only the drops of this particular harvest can pay for its replacement plant. */
public final class HarvestSeed extends RefSystem<EntityStore> {
    static final ScopedValue<Batch> ACTIVE = ScopedValue.newInstance();

    static final class Batch {
        final String seed;
        Ref<EntityStore> found;

        Batch(String plant) {
            seed = plant.endsWith("_Block") && plant.length() > "Plant_Crop_".length() + "_Block".length()
                ? "Plant_Seeds_" + plant.substring("Plant_Crop_".length(), plant.length() - "_Block".length()) : null;
        }

        void useOne() {
            if (found == null || !found.isValid()) {
                return;
            }
            Store<EntityStore> store = found.getStore();
            ItemComponent item = store.getComponent(found, ItemComponent.getComponentType());
            ItemStack stack = item == null ? null : item.getItemStack();
            if (ItemStack.isEmpty(stack) || !stack.getItemId().equals(seed)) {
                return;
            }
            if (stack.getQuantity() == 1) {
                store.removeEntity(found, RemoveReason.REMOVE);
            } else {
                item.setItemStack(stack.withQuantity(stack.getQuantity() - 1));
            }
        }
    }

    @Override
    public Query<EntityStore> getQuery() {
        return ItemComponent.getComponentType();
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
                              @Nonnull CommandBuffer<EntityStore> buffer) {
        if (reason != AddReason.SPAWN || !ACTIVE.isBound()) {
            return;
        }
        Batch batch = ACTIVE.get();
        if (batch.found == null && batch.seed != null) {
            ItemComponent item = buffer.getComponent(ref, ItemComponent.getComponentType());
            ItemStack stack = item == null ? null : item.getItemStack();
            if (!ItemStack.isEmpty(stack) && batch.seed.equals(stack.getItemId())) {
                batch.found = ref;
            }
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
                               @Nonnull CommandBuffer<EntityStore> buffer) {}
}
