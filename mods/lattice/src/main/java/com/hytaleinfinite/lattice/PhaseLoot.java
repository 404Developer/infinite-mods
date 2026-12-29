package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.gameplay.DeathConfig;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeferredCorpseRemoval;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.NPCDamageSystems;
import com.hytaleinfinite.api.item.Containers;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import org.joml.Vector3d;

/** Keep the sword on the hit. A corpse can release its drops long after the hand has changed. */
public final class PhaseLoot extends DamageEventSystem {
    private static final MetaKey<Boolean> SWORD=Damage.META_REGISTRY.registerMetaObject();

    @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getInspectDamageGroup(); }
    @Override public Query<EntityStore> getQuery() { return NPCComponent.getComponentType(); }

    @Override public void handle(int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                 CommandBuffer<EntityStore> commands,Damage hit) {
        if (hit.isCancelled() || !(hit.getAmount()>0) || !(hit.getSource() instanceof Damage.EntitySource source)
            || source.getClass()!=Damage.EntitySource.class) return;
        InteractionType action=hit.getIfPresentMetaObject(Damage.INTERACTION_TYPE);
        if (action!=InteractionType.Primary && action!=InteractionType.Secondary && action!=InteractionType.Ability1
            && action!=InteractionType.Ability2 && action!=InteractionType.Ability3 && action!=InteractionType.Ability4) return;
        var actor=source.getRef();
        if (actor==null || !actor.isValid() || actor.getStore()!=store) return;
        var player=commands.getComponent(actor,Player.getComponentType());
        if (player==null || player.getGameMode()==GameMode.Creative) return;
        var bar=commands.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (bar==null || bar.getActiveSlot()<0) return;
        var weapon=bar.getInventory().getItemStack(bar.getActiveSlot());
        if (!ItemStack.isEmpty(weapon) && "Lattice_Phase_Sword".equals(weapon.getItemId()) && !weapon.isBroken())
            hit.putMetaObject(SWORD,true);
    }

    public static boolean marked(Damage hit) {
        return hit!=null && !hit.isCancelled() && hit.getAmount()>0 && Boolean.TRUE.equals(hit.getIfPresentMetaObject(SWORD));
    }

    // Rank one adds zero or one ordinary material per type. Never reroll a rare table entry.
    public static List<ItemStack> withBonus(List<ItemStack> rolled,RandomGenerator random) {
        var result=new ArrayList<ItemStack>();
        var seen=new HashSet<String>();
        for (var drop:rolled) {
            if (ItemStack.isEmpty(drop)) continue;
            result.add(drop);
            if (!drop.isValid() || drop.getMaxDurability()>0 || drop.getItem().getMaxStack()<=1
                || Containers.holdsItems(drop) || "Rootstock_Inferium_Essence".equals(drop.getItemId())
                || !seen.add(drop.getItemId()) || !random.nextBoolean()) continue;
            result.add(drop.withQuantity(1));
        }
        return result;
    }

    /** Follow the native drop tick, including deferred corpse removal and disabled drops.
     * Claim only the marked roll, leaving the native system to handle every other death. */
    static final class Release extends EntityTickingSystem<EntityStore> {
        private final Query<EntityStore> corpses=new NPCDamageSystems.DropDeathItems().getQuery();
        @Override public Query<EntityStore> getQuery() { return corpses; }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER,DeathSystems.TickCorpseRemoval.class),
                new SystemDependency<>(Order.BEFORE,NPCDamageSystems.DropDeathItems.class));
        }

        @Override public void tick(float dt,int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                   CommandBuffer<EntityStore> commands) {
            var death=chunk.getComponent(i,DeathComponent.getComponentType());
            if (!marked(death.getDeathInfo()) || death.getItemsLossMode()!=DeathConfig.ItemsLossMode.ALL) return;
            var role=chunk.getComponent(i,NPCComponent.getComponentType()).getRole();
            if (role==null || role.hasDroppedDeathItems()) return;
            var delay=chunk.getComponent(i,DeferredCorpseRemoval.getComponentType());
            if (!role.isDropDeathItemsInstantly() && delay!=null && !delay.shouldRemove()) return;
            var table=role.getDropListId();
            var items=ItemModule.get();
            if (table==null || table.isBlank() || !items.isEnabled() || ItemDropList.getAssetMap().getAsset(table)==null) return;
            var drops=withBonus(items.getRandomItemDrops(table),ThreadLocalRandom.current());
            role.setDeathItemsDropped();
            if (role.isPickupDropOnDeath()) {
                var bag=chunk.getComponent(i,InventoryComponent.Storage.getComponentType());
                if (bag!=null) drops.addAll(bag.getInventory().dropAllItemStacks());
            }
            if (drops.isEmpty()) return;
            var point=new Vector3d(chunk.getComponent(i,TransformComponent.getComponentType()).getPosition()).add(0,1,0);
            var rotation=chunk.getComponent(i,HeadRotation.getComponentType()).getRotation();
            commands.addEntities(ItemComponent.generateItemDrops(store,drops,point,rotation),AddReason.SPAWN);
        }
    }
}
