package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3d;

/** Add trail finds only to a fresh, successfully rolled world stash or an unarmoured new scout. */
public final class WildsLoot {
    private static final short CHEST = (short) ItemArmorSlot.Chest.getValue();
    private static final Set<String> SCOUTS = Set.of("Trork_Unarmed", "Trork_Hunter", "Trork_Sentry",
        "Outlander_Hunter", "Outlander_Peon", "Outlander_Stalker");
    private WildsLoot() {}

    static void register(StowagePlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new Stashes());
        plugin.getEntityStoreRegistry().registerSystem(new Scouts());
        plugin.getEntityStoreRegistry().registerSystem(new Fallen());
    }

    public static boolean stash(long seed, int x, int y, int z, String list) {
        return list != null && (list.startsWith("Zone") || list.startsWith("Portals_"))
            && new Random(seed ^ (x * 341873128712L + y * 31L + z * 132897987541L)).nextInt(32) == 0;
    }

    public static boolean scout(UUID id, String role) {
        return role != null && SCOUTS.contains(role) && (id.hashCode() & 127) == 0;
    }

    private static ItemStack pack(boolean bed) {
        var shell = new ItemStack(Pack.FIELD);
        var bag = Pack.read(shell);
        if (bag == null || bed && !bag.fit(new ItemStack(Fitting.BEDROLL.id))) return null;
        bag.items().setItemStackForSlot((short)0, new ItemStack("Ingredient_Fibre", 3), false);
        return bag.write(shell);
    }

    private static final class Stashes extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() {
            return Query.and(ItemContainerBlock.getComponentType(), BlockModule.BlockStateInfo.getComponentType());
        }
        @Override public Set<Dependency<ChunkStore>> getDependencies() { return RootDependency.firstSet(); }
        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason why, Store<ChunkStore> store, CommandBuffer<ChunkStore> buffer) {
            var world = store.getExternalData().getWorld();
            var chest = buffer.getComponent(ref, ItemContainerBlock.getComponentType());
            if (chest == null || chest.getDroplist() == null || !world.getWorldConfig().isBlockSpawnersResolved()) return;
            var pos = BlockEntities.position(ref, buffer);
            if (pos == null || !stash(world.getWorldConfig().getSeed(),pos.x,pos.y,pos.z,chest.getDroplist())) return;
            buffer.run(after -> {
                // The native stash system owns the original roll. It clears its table on success.
                if (!ref.isValid() || store.getComponent(ref, ItemContainerBlock.getComponentType()) != chest
                        || chest.getDroplist() != null && !chest.getDroplist().isBlank()) return;
                var stock = chest.getItemContainer();
                if (stock == null || stock.isEmpty()) return;
                var find = pack(false);
                if (find == null) return;
                for (short i = 0; i < stock.getCapacity(); i++) {
                    if (!ItemStack.isEmpty(stock.getItemStack(i))) continue;
                    if (stock.addItemStackToSlot(i,find,true,true).succeeded())
                        BlockEntities.markChanged(world,pos.x,pos.y,pos.z);
                    return;
                }
            });
        }
        @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason why, Store<ChunkStore> store, CommandBuffer<ChunkStore> buffer) {}
    }

    private static final class Scouts extends RefSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() {
            return Query.and(NPCComponent.getComponentType(), UUIDComponent.getComponentType());
        }
        @Override public void onEntityAdded(Ref<EntityStore> ref, AddReason why, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {
            if (why != AddReason.SPAWN) return;
            var uuid = buffer.getComponent(ref, UUIDComponent.getComponentType()).getUuid();
            if ((uuid.hashCode() & 127) != 0) return;
            store.getExternalData().getWorld().execute(() -> {
                if (!ref.isValid() || store.getComponent(ref, DeathComponent.getComponentType()) != null
                        || store.getComponent(ref, Player.getComponentType()) != null) return;
                var npc = store.getComponent(ref, NPCComponent.getComponentType());
                if (npc == null || !scout(uuid, npc.getRoleName())) return;
                var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
                if (armor == null || armor.getInventory().getCapacity() <= CHEST
                        || !ItemStack.isEmpty(armor.getInventory().getItemStack(CHEST))) return;
                var kit = pack(true);
                if (kit != null) armor.getInventory().addItemStackToSlot(CHEST,kit,true,true);
            });
        }
        @Override public void onEntityRemove(Ref<EntityStore> ref, RemoveReason why, Store<EntityStore> store, CommandBuffer<EntityStore> buffer) {}
    }

    private static final class Fallen extends DeathSystems.OnDeathSystem {
        @Override public Query<EntityStore> getQuery() {
            return Query.and(NPCComponent.getComponentType(), InventoryComponent.Armor.getComponentType(),
                TransformComponent.getComponentType(), UUIDComponent.getComponentType());
        }
        @Override public void onComponentAdded(Ref<EntityStore> ref, DeathComponent death, Store<EntityStore> store,
                                                CommandBuffer<EntityStore> commands) {
            if (commands.getComponent(ref, Player.getComponentType()) != null) return;
            var uuid = commands.getComponent(ref, UUIDComponent.getComponentType()).getUuid();
            var npc = commands.getComponent(ref, NPCComponent.getComponentType());
            if (!scout(uuid,npc.getRoleName())) return;
            var armor = commands.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
            if (armor.getCapacity() <= CHEST) return;
            var shell = armor.getItemStack(CHEST);
            if (!Pack.isPack(shell) || !armor.removeItemStackFromSlot(CHEST,shell,1,true,false).succeeded()) return;
            var world = store.getExternalData().getWorld();
            var pos = new Vector3d(commands.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            world.execute(() -> DroppedItems.drop(world,pos.x,pos.y+.5,pos.z,shell));
        }
    }
}
