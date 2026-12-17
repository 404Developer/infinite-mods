package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Only collect entities spawned by this exact tool stroke. Nearby drops belong to their owners. */
final class WorkshopDrops extends RefSystem<EntityStore> {
    private static final ScopedValue<List<Ref<EntityStore>>> SPAWNED = ScopedValue.newInstance();

    @Override public Query<EntityStore> getQuery() { return ItemComponent.getComponentType(); }

    @Override
    public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
                              @Nonnull CommandBuffer<EntityStore> buffer) {
        if (reason == AddReason.SPAWN && SPAWNED.isBound()) {
            SPAWNED.get().add(ref);
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
                               @Nonnull CommandBuffer<EntityStore> buffer) {}

    private static ContainerPort preview(ContainerPort freight) {
        List<ItemContainer> trial = new ArrayList<>();
        for (var store : freight.into()) {
            var copy = new SimpleItemContainer(store.getCapacity());
            Containers.copy(store, copy);
            trial.add(copy);
        }
        return new ContainerPort(trial, List.of());
    }

    /** Branches and trunks compete for the same free cargo slots. */
    static boolean fitsTree(ContainerPort freight, BlockType[] timber) {
        var capacity = preview(freight);
        for (var cell : timber) {
            if (!reserve(capacity, cell, false, 1)) return false;
        }
        return true;
    }

    /** Check the largest possible yield without rolling the actual harvest or reserving real slots. */
    static boolean fits(ContainerPort freight, BlockType type, boolean crop, int cells) {
        return reserve(preview(freight), type, crop, cells);
    }

    private static boolean reserve(ContainerPort test, BlockType type, boolean crop, int cells) {
        var gathering = type.getGathering();
        if (gathering == null) {
            return false;
        }
        String item;
        String list;
        int count = 1;
        if (crop && gathering.getHarvest() != null) {
            item = gathering.getHarvest().getItemId();
            list = gathering.getHarvest().getDropListId();
        } else if (!crop && gathering.isSoft() && gathering.getSoft() != null) {
            item = gathering.getSoft().getItemId();
            list = gathering.getSoft().getDropListId();
        } else if (!crop && gathering.getBreaking() != null) {
            item = gathering.getBreaking().getItemId();
            list = gathering.getBreaking().getDropListId();
            count = Math.max(1, gathering.getBreaking().getQuantity());
        } else {
            return false;
        }
        var possible = new ArrayList<ItemStack>();
        if (list != null && !list.isBlank()) {
            var table = ItemDropList.getAssetMap().getAsset(list);
            if (table == null || table.getContainer() == null) {
                return false;
            }
            for (var drop : table.getContainer().getAllDrops(new ArrayList<>())) {
                if (drop.getQuantityMax() > 0) {
                    possible.add(new ItemStack(drop.getItemId(), drop.getQuantityMax(), drop.getMetadata()));
                }
            }
        } else {
            possible.add(new ItemStack(item == null || item.isBlank() ? type.getId() : item, count));
        }
        // A bare tool leaves its actual drops in the world. A fitted store must fit the entire stroke.
        if (test.into().isEmpty()) return true;
        for (int i = 0; i < cells; i++) {
            for (var stack : possible) {
                if (test.insert(stack, false) != stack.getQuantity()) {
                    return false;
                }
            }
        }
        return true;
    }

    static boolean gather(World world, long pos, BlockType expected, ItemPort freight, boolean crop) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (Blocks.type(world, x, y, z) != expected) {
            return false;
        }
        var rotation = Blocks.rotation(world, x, y, z);
        var store = world.getEntityStore().getStore();
        List<Ref<EntityStore>> drops = new ArrayList<>();
        boolean changed = ScopedValue.where(SPAWNED, drops).call(() -> {
            if (crop) {
                return FarmingUtil.harvest(world.getChunkStore().getStore(), store, null, new Vector3i(x, y, z));
            }
            BlockBreaking.shatter(world, x, y, z);
            return Blocks.type(world, x, y, z) != expected;
        });
        if (!changed) {
            return false;
        }
        String root = Blocks.withoutState(expected).getId();
        String seed = crop && root.endsWith("_Block")
            ? "Plant_Seeds_" + root.substring("Plant_Crop_".length(), root.length() - "_Block".length()) : "";
        boolean planting = !seed.isEmpty() && world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            && BlockMotion.clear(world, pos) && Blocks.type(world, x, y - 1, z) != BlockType.EMPTY;
        for (var ref : drops) {
            if (!ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, PreventPickup.getComponentType()) != null) {
                continue;
            }
            var entity = store.getComponent(ref, ItemComponent.getComponentType());
            var stack = entity == null ? null : entity.getItemStack();
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            int left = stack.getQuantity();
            if (planting && seed.equals(stack.getItemId()) && Blocks.place(world, x, y, z, root, rotation)) {
                planting = false;
                left--;
            }
            if (left > 0) {
                left -= freight.insert(stack.withQuantity(left), false);
            }
            if (left == 0) {
                store.removeEntity(ref, RemoveReason.REMOVE);
            } else if (left < stack.getQuantity()) {
                entity.setItemStack(stack.withQuantity(left));
            }
        }
        if (planting && BlockMotion.clear(world, pos)) {
            var packet = freight.extract(1, s -> seed.equals(s.getItemId()), false);
            if (!ItemStack.isEmpty(packet) && !Blocks.place(world, x, y, z, root, rotation)) {
                freight.insert(packet, false);
            }
        }
        return true;
    }
}
