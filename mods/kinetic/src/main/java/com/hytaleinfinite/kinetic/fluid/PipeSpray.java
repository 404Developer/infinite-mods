package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.List;
import org.joml.Vector3d;

/** A measured spray over the receiving cell and the one below it. Never run item interactions or consume a player's inventory. */
final class PipeSpray {
    private static final List<String> POISON = List.of("Poison_T1", "Poison_T2", "Poison_T3",
        "Ability_Poison_Stack_A", "Ability_Poison_Stack_B", "Ability_Poison_Stack_C");

    private PipeSpray() {}

    static int measure(String id) {
        return switch (id) {
            case "Milk", "MosshornMilk", "BuildersTea" -> LiquidMeasure.CUP;
            default -> LiquidMeasure.potion(id) && !effects(id).isEmpty() ? LiquidMeasure.CUP : FluidContainers.VOLUME;
        };
    }

    /** Limit effect lookup to the game's consumable potion families. Decorative bottles stay out. */
    private static List<String> effects(String id) {
        if (id.equals("BuildersTea")) return List.of("Kinetic_Builders_Tea");
        if (id.equals("Potion_Antidote")) return List.of("Antidote");
        if (id.startsWith("Potion_Morph_")) return List.of(id);
        if (id.startsWith("Potion_Health")) {
            String size = id.substring("Potion_Health".length());
            return List.of("Potion_Health_Instant" + size, "Potion_Health_Regen" + size);
        }
        if (id.startsWith("Potion_Signature")) {
            return List.of("Potion_Signature_Regen" + id.substring("Potion_Signature".length()));
        }
        if (id.startsWith("Potion_Stamina")) {
            String size = id.substring("Potion_Stamina".length());
            return List.of("Potion_Stamina_Instant" + (size.isEmpty() ? "_Small" : size));
        }
        return List.of();
    }

    static void drip(World world, PipeOutlet pipe, long at, long cell, String id) {
        if (world.getTick() < pipe.dripAt) return;
        pipe.dripAt = world.getTick() + Math.max(1, world.getTps() / 5);
        var tip = new Vector3d((BlockPos.x(at) + BlockPos.x(cell)) * .5 + .5,
            (BlockPos.y(at) + BlockPos.y(cell)) * .5 + .5, (BlockPos.z(at) + BlockPos.z(cell)) * .5 + .5);
        String particle = switch (id) {
            case "Water" -> "Water_Dripping";
            case "Lava" -> "Block_Lava_Bubbles";
            default -> "Kinetic_Fan_Wash";
        };
        ParticleUtil.spawnParticleEffect(particle, tip, world.getEntityStore().getStore());
    }

    static void splash(World world, long cell, String id) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
        var center = new Vector3d(x + .5, y + .45, z + .5);
        String particle = switch (id) {
            case "Water" -> "Water_Splash_Soft";
            case "Lava" -> "Block_Land_Lava_Soft";
            default -> "Kinetic_Fan_Wash";
        };
        ParticleUtil.spawnParticleEffect(particle, center, store);
    }

    static void wet(World world, long cell, String id, PipeOutlet outlet, MachineOwners.Machine machine) {
        if (!id.equals("Water") && !id.equals("Lava") && measure(id) != LiquidMeasure.CUP) return;
        if (!outlet.ready(world.getTick(), id)) return;
        outlet.sprayed(world.getTick(), world.getTps(), id);
        Store<EntityStore> store = world.getEntityStore().getStore();
        int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
        if (id.equals("Water")) OutletFire.below(world, machine, x, y - 1, z);
        for (var ref : Creatures.touching(world, new Vector3d(x, y - 1, z), new Vector3d(x + 1, y + 1, z + 1))) {
            if (!ref.isValid()) continue;
            var player = store.getComponent(ref, Player.getComponentType());
            if (player != null && player.getGameMode() == GameMode.Creative) continue;
            var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
            if (effects != null) apply(store, ref, effects, id);
        }
    }

    private static void apply(Store<EntityStore> store, Ref<EntityStore> ref, EffectControllerComponent effects, String id) {
        switch (id) {
            case "Water" -> clear(store, ref, effects, List.of("Burn", "Lava_Burn"));
            case "Lava" -> {
                var burn = EntityEffect.getAssetMap().getAsset("Lava_Burn");
                if (burn != null) effects.addEffect(ref, burn, 3f, OverlapBehavior.OVERWRITE, store);
            }
            case "Milk", "MosshornMilk" -> effects.clearEffects(ref, store);
            default -> {
                if (id.equals("Potion_Antidote")) clear(store, ref, effects, POISON);
                for (String key : effects(id)) {
                    var effect = EntityEffect.getAssetMap().getAsset(key);
                    if (effect != null) effects.addEffect(ref, effect, store);
                }
            }
        }
    }

    private static void clear(Store<EntityStore> store, Ref<EntityStore> ref, EffectControllerComponent effects,
                              List<String> keys) {
        for (String key : keys) {
            int index = EntityEffect.getAssetMap().getIndex(key);
            if (index != Integer.MIN_VALUE && effects.hasEffect(index)) effects.removeEffect(ref, index, store);
        }
    }
}
