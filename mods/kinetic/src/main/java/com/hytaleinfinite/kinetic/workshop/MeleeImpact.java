package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.damageData.WeaponDamageDataCollector;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelParticle;
import com.hypixel.hytale.server.core.asset.type.particle.config.WorldParticle;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.DamageEntityInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.combat.DamageCalculator;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/** One uncharged contact. Do not run a player action chain, grant combo rewards or spend the owner's stamina. */
public record MeleeImpact(String cause, float amount, @Nullable Damage.Particles particles, int sound) {
    private static final List<String> FAMILIES = List.of("Sword", "Longsword", "Daggers", "Mace", "Battleaxe", "Axe", "Club", "Spear");
    private static final List<String> OPENERS = List.of("Swing_Left_Damage", "Longsword_Swing_Left_Damage",
            "Axe_Swing_Down_Left_Damage", "Club_Swing_Left_Damage", "Club_Flail_Swing_Left_Damage",
            "Swing_Down_Damage", "Swing_Down_Left_Damage", "Spear_Stab_Damage", "Spear_Spin_Swing_Left_Damage");
    private static final Map<Item, MeleeImpact> PROFILES = Collections.synchronizedMap(new WeakHashMap<>());

    public static boolean weapon(@Nullable ItemStack held) {
        if (ItemStack.isEmpty(held) || held.isBroken() || held.getItem() == null || held.getItem().getWeapon() == null)
            return false;
        String id = held.getItemId();
        for (String family : FAMILIES) if (id.startsWith("Weapon_" + family + "_")) return true;
        return false;
    }

    public static MeleeImpact of(@Nullable ItemStack held, float unarmed) {
        return weapon(held) ? PROFILES.computeIfAbsent(held.getItem(), MeleeImpact::first)
                : new MeleeImpact("Physical", unarmed, null, -1);
    }

    private static MeleeImpact first(Item item) {
        var variables = item.getInteractionVars();
        if (variables != null) for (String key : OPENERS) {
            String rootId = variables.get(key);
            if (rootId == null) continue;
            var root = RootInteraction.getAssetMap().getAsset(rootId);
            if (root == null || root.getInteractionIds() == null) continue;
            for (String id : root.getInteractionIds()) {
                if (!(Interaction.getAssetMap().getAsset(id) instanceof DamageEntityInteraction hit)) continue;
                var calculator = hit.getDamageCalculator();
                if (calculator == null || calculator.getType() != DamageCalculator.Type.ABSOLUTE) continue;
                var damage = calculator.getBaseDamage();
                if (damage == null || damage.size() != 1) continue;
                var entry = damage.object2FloatEntrySet().iterator().next();
                float power = entry.getFloatValue();
                if (!(power > 0) || !Float.isFinite(power) || DamageCause.getAssetMap().getAsset(entry.getKey()) == null)
                    continue;
                var effect = hit.toPacket() instanceof com.hypixel.hytale.protocol.DamageEntityInteraction packet
                        ? packet.damageEffects : null;
                return new MeleeImpact(entry.getKey(), power, particles(effect), effect == null ? -1 : effect.soundEventIndex);
            }
        }

        // Unrecognised attack layouts can still declare a basic range spanning an entire combo.
        var profile = item.getWeapon().getBasicDamageBreakdown();
        if (profile == null || profile.entries().isEmpty())
            profile = WeaponDamageDataCollector.calculate(item, InteractionType.Primary);
        float min = profile == null || profile.entries().isEmpty() ? 1 : profile.entries().getFirst().min();
        return new MeleeImpact("Physical", Float.isFinite(min) && min > 0 ? min : 1, null, -1);
    }

    /** Only the public world impact belongs to the arm. Camera effects and local cues stay with a player. */
    @Nullable private static Damage.Particles particles(@Nullable com.hypixel.hytale.protocol.DamageEffects effect) {
        if (effect == null || effect.modelParticles == null && effect.worldParticles == null) return null;
        var models = new ModelParticle[effect.modelParticles == null ? 0 : effect.modelParticles.length];
        var world = new WorldParticle[effect.worldParticles == null ? 0 : effect.worldParticles.length];
        for (int i = 0; i < models.length; i++) {
            var p = effect.modelParticles[i];
            models[i] = new ModelParticle(p.systemId, p.targetEntityPart, p.targetNodeName, p.color, p.scale,
                    p.positionOffset, p.rotationOffset, p.detachedFromModel, p.clearParticlesOnRemove);
        }
        for (int i = 0; i < world.length; i++) {
            var p = effect.worldParticles[i];
            world[i] = new WorldParticle(p.systemId, p.color, p.scale, p.positionOffset, p.rotationOffset);
        }
        return new Damage.Particles(models, world, ParticleUtil.DEFAULT_PARTICLE_DISTANCE);
    }

    public boolean hit(World world, Ref<EntityStore> target, @Nullable Ref<EntityStore> owner) {
        return Creatures.hurt(world, target, cause, amount, owner, damage -> {
            damage.putMetaObject(Damage.INTERACTION_TYPE, InteractionType.Primary);
            if (particles != null) damage.putMetaObject(Damage.IMPACT_PARTICLES, new Damage.Particles(
                    particles.getModelParticles(), particles.getWorldParticles(), particles.getViewDistance()));
            if (sound >= 0) damage.putMetaObject(Damage.IMPACT_SOUND_EFFECT, new Damage.SoundEffect(sound));
        });
    }
}
