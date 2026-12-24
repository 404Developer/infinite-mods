package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.circuitry.arcane.Glyph.*;

final class GlyphEffects {
    private GlyphEffects() {}

    static void setup(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Strike());
        plugin.getEntityStoreRegistry().registerSystem(new Gather());
        WorldTicks.register(world -> {
            int period = Math.max(1, world.getTps());
            for (var player : world.getPlayerRefs()) {
                if ((world.getTick() + player.getUuid().hashCode()) % period != 0) continue;
                var ref = ChargeStations.live(world, player);
                if (ref == null) continue;
                var store = ref.getStore();
                boolean repair = world.getTick() / period % 10 == 0;
                var stats = store.getComponent(ref, EntityStatMap.getComponentType());
                var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
                if (armor != null) {
                    var gear = armor.getInventory();
                    for (short i = 0; i < gear.getCapacity(); i++) {
                        var stack = gear.getItemStack(i);
                        if (ItemStack.isEmpty(stack)) continue;
                        if (stats != null) {
                            restore(stats, DefaultEntityStatTypes.getOxygen(), BREATH.level(stack));
                            restore(stats, DefaultEntityStatTypes.getStamina(), ENDURANCE.level(stack));
                        }
                        renew(gear, i, repair);
                    }
                }
                var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                if (bar != null && bar.getActiveSlot() >= 0) renew(bar.getInventory(), bar.getActiveSlot(), repair);
            }
        });
    }

    private static void renew(ItemContainer items, short slot, boolean repair) {
        var item = items.getItemStack(slot);
        if (ItemStack.isEmpty(item)) return;
        var next = item;
        int strength = repair ? MEND.level(item) : 0;
        if (strength > 0 && item.getDurability() < item.getMaxDurability()) {
            next = item.withDurability(Math.min(item.getMaxDurability(), item.getDurability() + strength));
        }
        int charge = INDUCTION.level(item);
        var kind = charge > 0 ? Equipment.of(next) : null;
        if (kind != null && Equipment.energy(next) < kind.capacity()) {
            next = Equipment.charged(next, Equipment.energy(next) + 128L * charge);
        }
        if (next != item) Equipment.replace(items, slot, item, next);
    }

    private static void restore(EntityStatMap stats, int id, int amount) {
        if (amount <= 0 || id < 0 || stats.get(id) == null || stats.get(id).get() >= stats.get(id).getMax()) return;
        stats.addStatValue(id, amount);
    }

    @Nullable
    private static ItemStack held(@Nullable InventoryComponent.Hotbar bar) {
        return bar == null || bar.getActiveSlot() < 0 ? null : bar.getInventory().getItemStack(bar.getActiveSlot());
    }

    static void kill(Damage damage, CommandBuffer<EntityStore> commands) {
        if (!(damage.getSource() instanceof Damage.EntitySource source)) return;
        var killer = source.getRef();
        if (killer == null || !killer.isValid()) return;
        int level = DRAIN.level(held(commands.getComponent(killer, InventoryComponent.Hotbar.getComponentType())));
        if (level <= 0) return;
        var stats = commands.getComponent(killer, EntityStatMap.getComponentType());
        if (stats != null) restore(stats, DefaultEntityStatTypes.getHealth(), 2 * level);
    }

    private static final class Strike extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return Query.any(); }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage event) {
            if (event.isCancelled() || !(event.getAmount() > 0)) return;
            float amount = event.getAmount();
            boolean missile = event.getSource() instanceof Damage.ProjectileSource;
            if (event.getSource() instanceof Damage.EntitySource source) {
                var actor = source.getRef();
                if (actor != null && actor.isValid() && actor.getStore() == store) {
                    if (com.hytaleinfinite.circuitry.mining.ThunderCharge.active(actor, buffer)) amount *= 2;
                    var weapon = held(buffer.getComponent(actor, InventoryComponent.Hotbar.getComponentType()));
                    amount += missile ? 3 * VOLLEY.level(weapon) : 2 * EDGE.level(weapon);
                }
            }
            var armor = chunk.getComponent(index, InventoryComponent.Armor.getComponentType());
            if (armor != null) {
                var cause = DamageCause.getAssetMap().getAsset(event.getDamageCauseIndex());
                var fall = DamageCause.getAssetMap().getAsset("Fall");
                var fire = DamageCause.getAssetMap().getAsset("Fire");
                var items = armor.getInventory();
                float reduction = 0;
                for (short slot = 0; slot < items.getCapacity(); slot++) {
                    var piece = items.getItemStack(slot);
                    if (ItemStack.isEmpty(piece) || piece.getMaxDurability() > 0 && piece.isBroken()) continue;
                    reduction += GUARD.level(piece) * .04f;
                    if (missile) reduction += MIRROR.level(piece) * .08f;
                    if (cause != null && fall != null && cause.isOrInherits(fall)) reduction += FEATHER.level(piece) * .1f;
                    if (cause != null && fire != null && cause.isOrInherits(fire)) reduction += EMBER.level(piece) * .1f;
                }
                amount *= 1 - Math.min(.95f, reduction);
            }
            if (amount != event.getAmount()) event.setAmount(amount);
        }
    }

    private static final class Gather extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Gather() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (event.isCancelled() || !Float.isFinite(event.getDamage()) || event.getDamage() <= 0) return;
            int level = HARVEST.level(event.getItemInHand());
            if (level > 0) event.setDamage(event.getDamage() * (1 + level * .25f));
        }
    }
}
