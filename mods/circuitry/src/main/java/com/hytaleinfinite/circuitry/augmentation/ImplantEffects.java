package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.circuitry.augmentation.Implant.*;

/** Only the wearer can invoke an implant. Effects and events use the same server-side active set. */
final class ImplantEffects {
    static ComponentType<EntityStore, AugmentProfile> type;

    private ImplantEffects() {}

    static void setup(JavaPlugin plugin, ComponentType<EntityStore, AugmentProfile> profiles) {
        type = profiles;
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new Strikes());
        registry.registerSystem(new CombatAssist.Luck());
        registry.registerSystem(new Mining());
        registry.registerSystem(new Mined());
        registry.registerSystem(new ImplantMotion.Departure());
        ReachActions.setup(plugin);
        ImplantPanel.setup(plugin);
        plugin.getCommandRegistry().registerCommand(new Switch());
        WorldTicks.register(world -> {
            int rate = Math.max(1, world.getTps());
            for (var player : world.getPlayerRefs()) {
                var ref = ChargeStations.live(world, player);
                var profile = ref == null ? null : ref.getStore().getComponent(ref, type);
                if (ref != null && profile == null && legMode(ref.getStore().getComponent(ref,
                        InventoryComponent.Armor.getComponentType())) == SuitMode.STRIDE) {
                    profile = ref.getStore().ensureAndGetComponent(ref, type);
                }
                if (profile == null) continue;
                var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (body == null || body.isSectionLoadPending() || !body.getPosition().isFinite()) continue;
                profile.motion.tick(world, player, ref, body, profile);
                profile.combat.tick(world, ref, profile);
                profile.reach.checkWindow(world, ref, profile);
                if ((world.getTick() + player.getUuid().hashCode()) % Math.max(1, rate / 2) == 0) {
                    if (profile.active(SIGHT)) OreDisplay.scan(world, player, TargetUtil.getLook(ref, ref.getStore()).getPosition());
                    if (profile.active(FEED) || profile.active(GILLS)) sustain(world, ref, profile);
                }
            }
        });
    }

    static SuitMode legMode(InventoryComponent.Armor armor) {
        if (armor == null) return SuitMode.OFF;
        var legs = armor.getInventory().getItemStack(SuitMode.slot(Equipment.GREAVES));
        return ItemStack.isEmpty(legs) || legs.getMaxDurability() > 0 && legs.isBroken() ? SuitMode.OFF : SuitMode.of(legs);
    }

    private static final class Switch extends AbstractWorldCommand {
        private final RequiredArg<String> name = withRequiredArg("design", "menu, list or a fitted design", ArgTypes.STRING);

        Switch() {
            super("augment", "List or switch implants, use a distant target or place a block.");
            requireNoPermission();
        }

        @Override protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            if (!context.isPlayer()) return;
            var ref = context.senderAsPlayerRef();
            var arg = context.get(name);
            world.execute(() -> {
                if (ref == null || !ref.isValid() || ref.getStore() != store) return;
                var player = store.getComponent(ref, PlayerRef.getComponentType());
                if (player == null || ChargeStations.live(world, player) == null) return;
                if ("menu".equalsIgnoreCase(arg)) {
                    if (!ImplantPanel.open(world, player)) {
                        player.sendMessage(Message.raw("Fit an implant or chip and close other controls first."));
                    }
                    return;
                }
                if ("use".equalsIgnoreCase(arg) || "place".equalsIgnoreCase(arg)) {
                    if (!ReachActions.activate(world, player, "place".equalsIgnoreCase(arg))) {
                        player.sendMessage(Message.raw("Aim at a visible target in reach of your implant or Starsteel tool."));
                    }
                    return;
                }
                boolean combine = arg.regionMatches(true, 0, "combine-", 0, 8);
                var design = named(combine ? arg.substring(8) : arg);
                if (design != null) {
                    player.sendMessage(Message.raw(toggle(world, player, design, combine)));
                    return;
                }
                var known = Augmentations.profile(player);
                if ("meals".equalsIgnoreCase(arg) || "raw".equalsIgnoreCase(arg)) {
                    if (known == null || !known.has(FEED)) {
                        player.sendMessage(Message.raw("Fit Feeder first."));
                        return;
                    }
                    if ("meals".equalsIgnoreCase(arg)) known.meals = !known.meals;
                    else known.raw = !known.raw;
                    player.sendMessage(Message.raw("Feeder · " + Feeder.Diet.of(known).label));
                    return;
                }
                var labels = new ArrayList<String>();
                if (known != null) {
                    if (known.count() > 0) labels.add("menu");
                    if (known.active(REACH) || known.active(DISTANT) || known.active(LUNGE)) labels.add("use");
                    if (known.active(REACH) || known.active(DISTANT)) labels.add("place");
                    if (known.has(FEED)) labels.add("meals" + (known.meals ? " (on)" : " (off)"));
                    if (known.has(FEED)) labels.add("raw" + (known.raw ? " (on)" : " (off)"));
                    for (var implant : values()) {
                        if (!known.has(implant)) continue;
                        if (implant.switchable || implant == LUNGE || implant == REACH) {
                            labels.add(implant.key() + (implant == GATE || implant == LUNGE || implant == REACH ? ""
                                : known.active(implant) ? " (on)" : " (off)"));
                            if (AugmentProfile.size(implant)) labels.add("combine-" + implant.key());
                        } else labels.add(implant.title + " (passive)");
                    }
                    for (var chip : Augment.values()) if (known.fitted(chip)) labels.add(chip.title() + " (chip)");
                }
                player.sendMessage(Message.raw(labels.isEmpty() ? "No fitted switches."
                    : "Use /augment followed by a name. " + String.join(", ", labels)));
            });
        }
    }

    static String toggle(World world, PlayerRef player, Implant design, boolean combine) {
        var ref = ChargeStations.live(world, player);
        var profile = ref == null ? null : Augmentations.profile(player);
        if (profile == null || !profile.has(design)) return "Fit this design first.";
        if (combine && !AugmentProfile.size(design)) return "Only body-size switches can be combined.";
        if (design == GATE) return ReturnGate.open(world, player, ref, profile);
        if (design == LUNGE) return profile.combat.attack(world, ref, profile);
        if (design == REACH) return profile.combat.tool(world, ref, profile);
        if (!design.switchable) return "This design stays active while fitted.";
        if (AugmentProfile.size(design)) {
            String problem = ImplantMotion.sizeError(world, ref, profile, design, combine);
            if (problem != null) return problem;
        }
        profile.switchState(design, combine);
        return design.title + (profile.active(design) ? " on." : " off.");
    }

    static void anchor(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        var position = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
        profile.homeWorld = world.getWorldConfig().getUuid().toString();
        profile.home = BlockPos.pack((int) Math.floor(position.x), (int) Math.floor(position.y), (int) Math.floor(position.z));
    }

    private static void sustain(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        if (stats == null) return;
        int oxygen = DefaultEntityStatTypes.getOxygen();
        if (profile.active(GILLS) && oxygen >= 0 && stats.get(oxygen) != null && stats.get(oxygen).get() < stats.get(oxygen).getMax()) {
            stats.setStatValue(oxygen, stats.get(oxygen).getMax());
        }
        var hp = stats.get(DefaultEntityStatTypes.getHealth());
        if (!profile.active(FEED) || hp == null || hp.get() <= 0 || hp.get() > hp.getMax() - 10 || world.getTick() < profile.nextFeed) return;
        if (Feeder.eat(ref, stats, hp.getMax() - hp.get(), profile)) {
            profile.nextFeed = world.getTick() + 5L * world.getTps();
        }
    }

    private static final class Strikes extends DamageEventSystem {
        @Override public SystemGroup<EntityStore> getGroup() { return DamageModule.get().getFilterDamageGroup(); }
        @Override public Query<EntityStore> getQuery() { return Query.any(); }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage event) {
            if (event.isCancelled() || !(event.getAmount() > 0)) return;
            var cause = DamageCause.getAssetMap().getAsset(event.getDamageCauseIndex());
            var fall = DamageCause.getAssetMap().getAsset("Fall");
            if (cause != null && fall != null && cause.isOrInherits(fall)) {
                var mode = legMode(chunk.getComponent(index, InventoryComponent.Armor.getComponentType()));
                if (mode == SuitMode.LANDING || mode == SuitMode.STRIDE) {
                    event.setCancelled(true);
                    return;
                }
                var bar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
                var user = chunk.getComponent(index, Player.getComponentType());
                if (user == null || bar == null || bar.getActiveSlot() < 0) return;
                var held = bar.getInventory().getItemStack(bar.getActiveSlot());
                if (Equipment.of(held) != Equipment.MACE || held.getMaxDurability() > 0 && held.isBroken()) return;
                double distance = user.getCurrentFallDistance();
                if (!Double.isFinite(distance) || distance <= 0) return;
                // Native impact uses speed. Deduct ten damaging blocks beyond the three-block grace
                // distance at landing, keeping the full descent available to a midair smash.
                if (distance <= 13) event.setCancelled(true);
                else event.setAmount((float) (event.getAmount() * (distance - 13) / (distance - 3)));
                return;
            }
            if (!(event.getSource() instanceof Damage.EntitySource source)) return;
            var actor = source.getRef();
            if (actor == null || !actor.isValid() || actor.getStore() != store) return;
            var attacker = buffer.getComponent(actor, type);
            var defender = chunk.getComponent(index, type);
            if (attacker == null && defender == null) return;
            float damage = event.getAmount();
            if (attacker != null && !(source instanceof Damage.ProjectileSource)) {
                attacker.combat.lastHit = store.getExternalData().getWorld().getTick();
                if (attacker.active(FORCE)) damage += 4;
                if (attacker.active(IMPACT)) damage += 6;
                if (attacker.active(FORTUNE) && lucky()) damage *= 1.5f;
            }
            if (defender != null) {
                int armour = (defender.active(SHELL) ? 4 : 0) + (defender.active(PLATE) ? 6 : 0) + (defender.active(AEGIS) ? 8 : 0);
                damage *= 1 - .04f * armour;
            }
            event.setAmount(damage);
        }
    }

    private static boolean lucky() { return ThreadLocalRandom.current().nextInt(100) < 5; }

    private static final class Mining extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Mining() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return type; }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent hit) {
            var p = chunk.getComponent(index, type);
            p.combat.lastHit = store.getExternalData().getWorld().getTick();
            if (hit.isCancelled() || !Float.isFinite(hit.getDamage()) || hit.getDamage() <= 0) return;
            if (p.active(PRECISE) && store.getExternalData().getWorld().getTick() < p.miningReady) {
                hit.setCancelled(true);
                return;
            }
            float damage = hit.getDamage();
            if (p.active(HASTE)) damage *= 2;
            if (p.active(BOOST)) damage *= 2;
            if (p.active(FORTUNE) && lucky()) damage *= 2;
            hit.setDamage(damage);
        }
    }

    private static final class Mined extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Mined() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return type; }

        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent hit) {
            var p = chunk.getComponent(index, type);
            if (hit.isCancelled() || !p.active(PRECISE)) return;
            var world = store.getExternalData().getWorld();
            p.miningReady = world.getTick() + Math.max(1, world.getTps() / 5);
        }
    }
}
