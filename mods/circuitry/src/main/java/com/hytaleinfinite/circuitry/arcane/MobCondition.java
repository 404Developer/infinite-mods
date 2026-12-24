package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Set;
import javax.annotation.Nullable;

/** Carry stable effect names and their clocks. Each new creature gets fresh, unowned effect instances. */
final class MobCondition {
    private static final Set<String> IMMUNITIES = Set.of(
        "Immunity_Environmental", "Immunity_Fall", "Immunity_Fire", "Immunity_Freeze",
        "Immunity_Poison", "Immunity_Projectile", "Immunity_Slow", "Immunity_Webs");
    private static final Set<String> TIMED = Set.of(
        "Antidote", "Freeze", "Immune", "Slow", "Stoneskin", "Stun", "Vulnerable",
        "Food_Health_Boost_Tiny", "Food_Health_Boost_Small", "Food_Health_Boost_Medium", "Food_Health_Boost_Large",
        "Food_Stamina_Boost_Tiny", "Food_Stamina_Boost_Small", "Food_Stamina_Boost_Medium", "Food_Stamina_Boost_Large",
        // The first produce tier adjusts maximum stamina. Higher tiers also change current stamina.
        "FruitVeggie_Buff_T1", "Meat_Buff_T1", "Meat_Buff_T2", "Meat_Buff_T3");

    private static final BuilderCodec<MobCondition> CODEC = BuilderCodec.builder(MobCondition.class, MobCondition::new)
        .append(new KeyedCodec<>("Effect", Codec.STRING), (c, v) -> c.id = v, c -> c.id).add()
        .append(new KeyedCodec<>("Seconds", Codec.FLOAT), (c, v) -> c.seconds = v, c -> c.seconds).add()
        .append(new KeyedCodec<>("Permanent", Codec.BOOLEAN), (c, v) -> c.permanent = v, c -> c.permanent).add()
        .build();
    static final ArrayCodec<MobCondition> ARRAY = new ArrayCodec<>(CODEC, count -> {
        if (count > IMMUNITIES.size() + TIMED.size()) throw new IllegalArgumentException("Too many creature conditions");
        return new MobCondition[count];
    });

    private String id;
    private float seconds;
    private boolean permanent;

    private boolean valid() {
        if (id == null) return false;
        if (permanent) return IMMUNITIES.contains(id) && seconds == 0;
        // Reject malformed durations and overly large floats whose clock can no longer tick down.
        return (IMMUNITIES.contains(id) || TIMED.contains(id)) && seconds > 0 && seconds <= 86_400;
    }

    @Nullable static MobCondition[] read(MobCondition[] entries) {
        var unique = new LinkedHashMap<String, MobCondition>();
        for (var entry : entries) {
            if (entry != null && entry.valid()) unique.putIfAbsent(entry.id, entry);
        }
        return unique.isEmpty() ? null : unique.values().toArray(MobCondition[]::new);
    }

    /** Recheck the installed asset after a reload. Never replay damage, transformations or instant stat changes. */
    @Nullable private EntityEffect resolve() {
        if (!valid()) return null;
        var effect = EntityEffect.getAssetMap().getAsset(id);
        if (effect == null || permanent && !effect.isInfinite() || effect.isInvulnerable()
                || effect.getDamageCalculator() != null || effect.getModelChange() != null || effect.getModelOverride() != null
                || effect.getEntityStats() != null && !effect.getEntityStats().isEmpty()) return null;
        return effect;
    }

    @Nullable static MobCondition[] capture(Ref<EntityStore> ref) {
        var effects = ref.getStore().getComponent(ref, EffectControllerComponent.getComponentType());
        if (effects == null || effects.getActiveEffects().isEmpty()) return null;
        var saved = new ArrayList<MobCondition>();
        for (var active : effects.getActiveEffects().values()) {
            var effect = EntityEffect.getAssetMap().getAssetOrDefault(active.getEntityEffectIndex(), null);
            if (effect == null || active.isInvulnerable()) continue;
            var condition = new MobCondition();
            condition.id = effect.getId();
            condition.permanent = active.isInfinite();
            if (!condition.permanent) condition.seconds = active.getRemainingDuration();
            if (condition.resolve() != null) saved.add(condition);
        }
        return saved.isEmpty() ? null : saved.toArray(MobCondition[]::new);
    }

    static void restore(@Nullable MobCondition[] saved, Ref<EntityStore> ref, Store<EntityStore> store) {
        if (saved == null) return;
        var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        if (effects == null) return;
        for (var condition : saved) {
            var effect = condition.resolve();
            if (effect == null || effects.hasEffect(effect)) continue;
            // Immunity assets default to permanent even when the captured instance was time-limited.
            if (condition.permanent) effects.addEffect(ref, effect, store);
            else effects.addEffect(ref, effect, condition.seconds, OverlapBehavior.IGNORE, store);
        }
    }
}
