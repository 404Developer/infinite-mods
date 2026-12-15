package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.machine.FieldWork.Job;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Keep the server's actual harvest and break rules. Only the spawns inside this operation are ours. */
final class FieldDrops extends RefSystem<EntityStore> {
    private static final ScopedValue<List<Ref<EntityStore>>> SPAWNS = ScopedValue.newInstance();

    /** Reserve the maximum yield on a separate inventory, including rare seeds. Never reroll a full bin. */
    static boolean room(FieldMachine m, Job job) {
        if (MachineModule.lifting(job)) {
            return MachineModule.room(m, job);
        }
        if (job.drops().isEmpty()) {
            return true;
        }
        var copy = new SimpleItemContainer((short) m.outputSlots());
        Containers.copy(m.output(), copy);
        var bin = ContainerPort.of(copy);
        for (Cell cell : job.drops()) {
            var gathering = cell.block().getGathering();
            String item;
            String list;
            int quantity = 1;
            if (m.kind() == Kind.BREAKER && m.crops()) {
                var crop = gathering.getHarvest();
                item = crop.getItemId();
                list = crop.getDropListId();
            } else if (gathering.isSoft()) {
                item = gathering.getSoft().getItemId();
                list = gathering.getSoft().getDropListId();
            } else {
                var breaking = gathering.getBreaking();
                item = breaking.getItemId();
                list = breaking.getDropListId();
                quantity = Math.max(1, breaking.getQuantity());
            }
            if (list != null && !list.isEmpty()) {
                var table = ItemDropList.getAssetMap().getAsset(list);
                if (table == null || table.getContainer() == null) {
                    return false;
                }
                for (var drop : table.getContainer().getAllDrops(new ArrayList<>())) {
                    int max = drop.getQuantityMax();
                    if (max > 0 && bin.insert(new ItemStack(drop.getItemId(), max, drop.getMetadata()), false) != max) {
                        return false;
                    }
                }
            } else {
                String id = item == null || item.isEmpty() ? cell.block().getId() : item;
                if (bin.insert(new ItemStack(id, quantity), false) != quantity) {
                    return false;
                }
            }
        }
        return true;
    }

    static int harvest(World world, FieldMachine m, Job job) {
        var store = world.getEntityStore().getStore();
        var bin = ContainerPort.of(m.output());
        int spent = 0;
        for (Cell cell : job.drops()) {
            if (!cell.unchanged(world)) {
                continue;
            }
            var spawned = new ArrayList<Ref<EntityStore>>();
            boolean picked = ScopedValue.where(SPAWNS, spawned).call(() -> {
                if (m.kind() == Kind.BREAKER && m.crops()) {
                    return FarmingUtil.harvest(world.getChunkStore().getStore(), store, null,
                        new Vector3i(cell.x(), cell.y(), cell.z()));
                }
                BlockBreaking.shatter(world, cell.x(), cell.y(), cell.z());
                return FieldWork.block(world, cell.pos()) != cell.block();
            });
            if (!picked) {
                break;
            }
            spent += m.kind() == Kind.CUTTER ? FieldTree.leaves(cell) ? 10 : 100 : job.cost();
            for (Ref<EntityStore> ref : spawned) {
                if (!ref.isValid() || ref.getStore() != store) {
                    continue;
                }
                var item = store.getComponent(ref, ItemComponent.getComponentType());
                var stack = item == null ? null : item.getItemStack();
                if (ItemStack.isEmpty(stack)) {
                    continue;
                }
                int stored = bin.insert(stack, false);
                if (stored == stack.getQuantity()) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                } else if (stored > 0) {
                    item.setItemStack(stack.withQuantity(stack.getQuantity() - stored));
                }
            }
        }
        return spent;
    }

    @Override
    public Query<EntityStore> getQuery() {
        return ItemComponent.getComponentType();
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
                              @Nonnull CommandBuffer<EntityStore> buffer) {
        if (reason == AddReason.SPAWN && SPAWNS.isBound()) {
            SPAWNS.get().add(ref);
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
                               @Nonnull CommandBuffer<EntityStore> buffer) {}
}
