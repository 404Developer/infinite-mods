package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Pushing;
import java.util.List;
import org.joml.Vector3d;

/** Additional effects apply only after an accepted hit, never to the shooter or through a protection veto. */
final class ProduceEffects {
    private static final List<String> AILMENTS = List.of("Poison_T1", "Poison_T2", "Poison_T3", "Ability_Poison_Stack_A",
        "Ability_Poison_Stack_B", "Ability_Poison_Stack_C", "Burn", "Lava_Burn", "Kinetic_Cotton_Snare", "Kinetic_Produce_Slow");

    private ProduceEffects() {}

    static void hit(CommandBuffer<EntityStore> buffer, Ref<EntityStore> target, Ref<EntityStore> owner, Produce produce, int punch) {
        if (!target.isValid() || buffer.getComponent(target, DeathComponent.getComponentType()) != null) return;
        if (produce == Produce.SPIRAL) {
            var world = buffer.getExternalData().getWorld();
            world.execute(() -> ProduceLanding.shift(world, target));
        }
        double push = 2 * punch + 6 * produce.knockback();
        if (push > 0) {
            var from = buffer.getComponent(owner, TransformComponent.getComponentType());
            var to = buffer.getComponent(target, TransformComponent.getComponentType());
            if (from != null && to != null) {
                var line = new Vector3d(to.getPosition()).sub(from.getPosition());
                if (line.lengthSquared() > .001) {
                    var impulse = line.normalize(push);
                    impulse.y = Math.max(impulse.y, push * .2);
                    Pushing.push(buffer.getExternalData().getWorld(), target, impulse, false);
                }
            }
        }
        var effects = buffer.getComponent(target, EffectControllerComponent.getComponentType());
        if (effects == null) return;
        switch (produce) {
            case CHILLI -> apply(buffer, target, owner, effects, "Burn", 3f);
            case POISON -> apply(buffer, target, owner, effects, "Poison_T1", 5f);
            case ONION -> apply(buffer, target, owner, effects, "Stun", .6f);
            case COTTON -> apply(buffer, target, owner, effects, "Kinetic_Cotton_Snare", 2f);
            case AUBERGINE -> apply(buffer, target, owner, effects, "Kinetic_Produce_Slow", 3f);
            case PINKBERRY -> apply(buffer, target, owner, effects, "Kinetic_Berry_Glow", 6f);
            case APPLE -> apply(buffer, target, owner, effects, "Food_Health_Boost_Tiny", 10f);
            case CARROT -> apply(buffer, target, owner, effects, "Food_Stamina_Boost_Tiny", 10f);
            case AZURE -> {
                var map = EntityEffect.getAssetMap();
                for (var ailment : AILMENTS) {
                    int index = map.getIndex(ailment);
                    if (index != Integer.MIN_VALUE && effects.hasEffect(index)) effects.removeEffect(target, index, buffer);
                }
            }
            default -> {}
        }
    }

    private static void apply(CommandBuffer<EntityStore> buffer, Ref<EntityStore> target, Ref<EntityStore> owner,
                              EffectControllerComponent effects, String name, float seconds) {
        var effect = EntityEffect.getAssetMap().getAsset(name);
        if (effect != null) effects.addEffect(target, effect, seconds, OverlapBehavior.OVERWRITE, buffer, owner);
    }
}
