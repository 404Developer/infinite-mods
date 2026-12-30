package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.livingentity.LivingEntityEffectSystem;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hytaleinfinite.api.entity.ServiceDose;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static com.hytaleinfinite.stowage.ServiceJob.*;
import static com.hytaleinfinite.stowage.ServiceMode.*;

/** Reviewed 0.8.3 consumables. Only the listed effects run, never arbitrary interactions from cargo. */
final class Rations {
    record Dose(List<String> effects, String vessel, int seconds, String description) {}
    private static final Map<String, Dose> FOOD = new HashMap<>(), POTIONS = new HashMap<>(), HARM = new HashMap<>();
    private static final List<String> POISONS = List.of("Poison", "Poison_T1", "Poison_T2", "Poison_T3",
        "Ability_Poison_Stack_A", "Ability_Poison_Stack_B", "Ability_Poison_Stack_C");
    private static final List<String> SIZES = List.of("_Lesser", "_Small", "", "_Greater", "_Large");
    private static final String HEAL = "Food_Instant_Heal_T1";

    static {
        food("", "", "Beef_Raw", "Bread", "Cheese", "Chicken_Raw", "Egg", "Fish_Raw", "Popcorn", "Pork_Raw", "Wildmeat_Raw");
        food("T1", "Meat", "Fish_Grilled", "Wildmeat_Cooked");
        food("T1", "FruitVeggie", "Vegetable_Cooked");
        food("T2", "FruitVeggie", "Kebab_Fruit", "Kebab_Mushroom", "Kebab_Vegetable", "Salad_Berry", "Salad_Mushroom");
        food("T2", "Meat", "Kebab_Meat");
        food("T3", "FruitVeggie", "Pie_Apple", "Pie_Pumpkin", "Salad_Caesar");
        food("T3", "Meat", "Pie_Meat");
        var raw = new Dose(List.of(HEAL, "HealthRegen_Buff_Raw"), null, 3, "Heal + raw regeneration");
        FOOD.put("Plant_Crop_Corn_Item", raw);
        for (var fruit : List.of("Apple", "Azure", "Berries_Red", "Coconut", "Mango", "Pinkberry", "Spiral", "Windwillow"))
            FOOD.put("Plant_Fruit_" + fruit, raw);
        for (var tone : List.of("Blue", "Green", "Orange", "Purple", "Red", "Violet"))
            HARM.put("Plant_Crop_Mushroom_Glowing_" + tone, new Dose(List.of("Poison"), null, 3, "Harmful · Poison for 2 seconds"));
        for (var size : SIZES) {
            var glass = "Potion_Empty" + (size.equals("_Lesser") || size.equals("_Small") ? "_Small" : "");
            POTIONS.put("Potion_Health" + size, new Dose(List.of("Potion_Health_Instant" + size, "Potion_Health_Regen" + size),
                glass, 15, "Heal + regeneration · 15s"));
            POTIONS.put("Potion_Stamina" + size, new Dose(List.of("Potion_Stamina_Instant" + (size.isEmpty() ? "_Small" : size)),
                glass, 30, "Restore stamina · 30s"));
        }
        POTIONS.put("Potion_Antidote", new Dose(List.of("Antidote"), "Potion_Empty", 3, "Cure poison + immunity"));
    }

    private static void food(String tier, String family, String... foods) {
        var dose = tier.isEmpty() ? new Dose(List.of(HEAL), null, 3, "Heal · 5%")
            : new Dose(List.of(HEAL, "HealthRegen_Buff_" + tier, family + "_Buff_" + tier),
                null, 3, "Heal + regeneration + " + family + " " + tier);
        for (var id : foods) FOOD.put("Food_" + id, dose);
    }

    static Dose dose(Fitting role, ServiceMode mode, String id) {
        if (role == Fitting.FEEDING) return mode == TOXIC ? HARM.get(id) : FOOD.get(id);
        if (role != Fitting.CONSUMABLE) return null;
        var dose = POTIONS.get(id);
        return dose != null && dose.seconds == (mode == ANTIDOTE ? 3 : mode == STAMINA || mode == TIRED ? 30 : 15) ? dose : null;
    }

    static boolean restorative(String id) {
        if (POTIONS.containsKey(id)) return true;
        var provider=ServiceDose.find(id);
        return provider!=null && provider.kind()!=ServiceDose.Kind.FOOD && !FOOD.containsKey(id) && !HARM.containsKey(id);
    }

    static boolean present(EffectControllerComponent effects, String id) {
        int index = EntityEffect.getAssetMap().getIndexOrDefault(id, -1);
        return index >= 0 && effects.hasEffect(index);
    }

    static boolean poisoned(EffectControllerComponent effects) {
        return POISONS.stream().anyMatch(id -> present(effects, id));
    }

    static boolean eligible(float value, float max, int threshold) {
        return Float.isFinite(value) && Float.isFinite(max) && max > 0 && value >= 0 && value * 100 < max * threshold;
    }

    private static boolean needed(Carry carry, ServiceMode mode, EffectControllerComponent effects) {
        var ref = carry.player().getReference();
        var stats = ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        if (stats == null || !ServiceState.adventure(carry) || motion != null && motion.getMovementStates() != null
                && motion.getMovementStates().crouching) return false;
        var health = stats.get(DefaultEntityStatTypes.getHealth());
        if (health == null || !(health.get() > 0)) return false;
        if (mode == CONDITIONS) return true;
        if (mode == TOXIC) return !poisoned(effects) && !present(effects, "Antidote")
            && carry.player().hasPermission("stowage.services.harmful", false);
        if (mode == ANTIDOTE) return poisoned(effects) && !present(effects, "Antidote");
        var stat = mode == STAMINA || mode == TIRED ? stats.get(DefaultEntityStatTypes.getStamina()) : health;
        return stat != null && eligible(stat.get(), stat.getMax(), mode.threshold);
    }

    /** Do not replace a stronger food buff or stack independent tiers of a potion. */
    private static List<EntityEffect> effects(Carry carry, Dose dose, EffectControllerComponent current) {
        var ref = carry.player().getReference();
        var list = new ArrayList<EntityEffect>();
        if (dose.seconds == 15 && SIZES.stream().anyMatch(s -> present(current, "Potion_Health_Regen" + s))) return null;
        for (var id : dose.effects) {
            if (id.contains("_Buff_")) {
                String family = id.substring(0, id.lastIndexOf('_') + 1);
                if (List.of("Raw", "T1", "T2", "T3").stream().anyMatch(t -> present(current, family + t))) continue;
            }
            var effect = EntityEffect.getAssetMap().getAsset(id);
            if (effect == null || current.hasEffect(effect) || !LivingEntityEffectSystem.canApplyEffect(ref, effect, ref.getStore())) return null;
            list.add(effect);
        }
        return list;
    }

    private record Offer(Object host, ServiceDose declaration) {}

    /** An add-on can opt a plain dose into a single, immediate restorative stat. No scripted chains. */
    private static Dose extra(ServiceDose extra, Fitting role, ServiceMode mode, boolean automatic, FittingRule rule) {
        if (extra == null || mode == TOXIC || mode == ANTIDOTE || HARM.containsKey(extra.item())
                || FOOD.containsKey(extra.item()) || POTIONS.containsKey(extra.item())) return null;
        if (automatic && (rule.deny || rule.mode != FittingRule.Mode.EXACT && rule.mode != FittingRule.Mode.TYPE)) return null;
        boolean stamina = mode == STAMINA || mode == TIRED || mode == CONDITIONS && extra.kind()==ServiceDose.Kind.STAMINA;
        if (extra.kind() != (role == Fitting.FEEDING ? ServiceDose.Kind.FOOD
                : stamina ? ServiceDose.Kind.STAMINA : ServiceDose.Kind.HEALTH)) return null;
        var effect = EntityEffect.getAssetMap().getAsset(extra.effect());
        if (effect == null || effect.isDebuff() || effect.getDamageCalculator() != null
                || effect.getStatModifiers() != null && !effect.getStatModifiers().isEmpty()
                || !(effect.getDuration() > 0 && effect.getDuration() <= 0.2f)) return null;
        var stats = effect.getEntityStats();
        if (stats == null || stats.size() != 1) return null;
        float gain = stats.get(stamina ? DefaultEntityStatTypes.getStamina() : DefaultEntityStatTypes.getHealth());
        if (!(gain > 0) || !Float.isFinite(gain)) return null;
        if (extra.empty() != null && !Cargo.automatic(new ItemStack(extra.empty()))) return null;
        int seconds = role == Fitting.FEEDING ? 3 : stamina ? 30 : 15;
        return new Dose(List.of(extra.effect()), extra.empty(), seconds, (stamina ? "Restore stamina" : "Heal") + " · " + seconds + "s");
    }

    static ServiceJob plan(ServiceHost host, Fitting role, FittingRule rule, ServiceMode mode, short selected,
                           boolean automatic, PotionPlan.Entry[] conditions) {
        var carry = host.carry;
        var ref = carry.player().getReference();
        var current = ref.getStore().getComponent(ref, EffectControllerComponent.getComponentType());
        if (mode == TOXIC && (selected < 0 || !carry.player().hasPermission("stowage.services.harmful", false)))
            return stop("Harmful food requires permission and an explicit slot.");
        if (current == null || !needed(carry, mode, current)) return stop("Condition not met. Stand up in Adventure mode.");
        var state = ServiceState.of(carry, false);
        if (mode==CONDITIONS && (role!=Fitting.CONSUMABLE
                || !PotionPlan.valid(conditions,FittingRule.limit(host.tray.getItemStack(role.index(host.tray))))))
            return stop("Choose conditions for your potions first.");
        long wait=Long.MAX_VALUE;
        for (short i = 0; i < host.stock.getCapacity(); i++) {
            if (selected >= 0 && selected != i) continue;
            var input = host.usable(i);
            if (input == null || !input.getItem().isConsumable() || !rule.matches(input, host.stock)) continue;
            var condition = mode==CONDITIONS ? PotionPlan.find(conditions,input.getItemId()) : null;
            if (mode==CONDITIONS && (condition==null || !condition.matches(carry,current))) continue;
            var nativeDose = mode==CONDITIONS ? POTIONS.get(input.getItemId()) : dose(role, mode, input.getItemId());
            var declaration = nativeDose == null ? ServiceDose.find(input.getItemId()) : null;
            var dose = nativeDose == null ? extra(declaration, role, mode, automatic, rule) : nativeDose;
            if (dose == null || !Cargo.same(new ItemStack(input.getItemId()), input)) continue;
            long delay = state == null ? 0 : state.remaining(dose.seconds);
            if (delay > 0) { wait=Math.min(wait,delay); continue; }
            boolean antidote=input.getItemId().equals("Potion_Antidote");
            if (antidote && (present(current,"Antidote") || condition!=null
                    && condition.trigger()==PotionPlan.When.DEBUFF && !poisoned(current))) continue;
            var effects = effects(carry, dose, current);
            if (effects == null || effects.isEmpty()) continue;
            var bottle = dose.vessel == null ? null : new ItemStack(dose.vessel);
            host.debit(i, 1);
            if (bottle != null && !host.give(bottle)) return stop("Make space for the empty bottle.");
            var quote = new Quote(new Offer(host.version(), declaration), i, input, bottle, List.of(input.withQuantity(1)), "Use " + name(input),
                effects.size() == 1 && dose.effects.size() > 1 ? "Heal · active buffs retained" : dose.description, mode == TOXIC);
            return new ServiceJob(quote, () -> {
                if (declaration != null && ServiceDose.find(input.getItemId()) != declaration) return false;
                var paid = ServiceState.of(carry, true);
                if (paid.remaining(dose.seconds) > 0 || !needed(carry, mode, current)) return false;
                return host.dose(() -> {
                    if (declaration != null && ServiceDose.find(input.getItemId()) != declaration) return false;
                    if (!ref.isValid() || ref.getStore().getComponent(ref,EffectControllerComponent.getComponentType())!=current
                            || !needed(carry,mode,current) || condition!=null && !condition.matches(carry,current)
                            || paid.remaining(dose.seconds)>0) return false;
                    boolean applied = false;
                    for (var effect : effects) {
                        boolean success = mode == TOXIC ? current.addEffect(ref, effect, 2, OverlapBehavior.EXTEND, ref.getStore())
                            : current.addEffect(ref, effect, ref.getStore());
                        if (!success && !applied) return false;
                        applied |= success;
                    }
                    if (antidote) for (var id : POISONS) {
                        if (present(current, id)) current.removeEffect(ref, EntityEffect.getAssetMap().getIndex(id), ref.getStore());
                    }
                    paid.paid(dose.seconds);
                    return true;
                });
            });
        }
        if (wait!=Long.MAX_VALUE) return stop("Cooldown · wait " + Math.ceilDiv(wait,1000) + "s.");
        return stop("No eligible dose. Check filters and active effects.");
    }
}
