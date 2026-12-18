package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A crouch requests one plain serving. The machine never touches a player's held stack. */
final class MealService {
    private MealService() {}

    static boolean food(ItemStack stack) {
        return switch (stack.getItemId()) {
            case "Food_Bread", "Food_Cheese", "Food_Popcorn", "Food_Egg" ->
                stack.isStackableWith(new ItemStack(stack.getItemId()));
            default -> false;
        };
    }

    static boolean crouching(@Nullable Ref<EntityStore> diner) {
        if (diner == null || !diner.isValid()) return false;
        var motion = diner.getStore().getComponent(diner, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates().crouching;
    }

    private static boolean hungry(Ref<EntityStore> player) {
        var stats = player.getStore().getComponent(player, EntityStatMap.getComponentType());
        var health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        return health != null && health.get() > 0 && health.get() < health.getMax();
    }

    @Nullable
    static UUID request(World world, int x, int y, int z) {
        var near = Creatures.touching(world, new Vector3d(x + .04, y + .04, z + .04), new Vector3d(x + .96, y + .96, z + .96));
        if (near.size() != 1) return null;
        var ref = near.getFirst();
        var player = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
        return player != null && crouching(ref) && hungry(ref) ? player.getUuid() : null;
    }

    static boolean serve(World world, UUID diner, Deployer arm) {
        var ref = MachineOwners.player(world, diner);
        if (!crouching(ref) || !hungry(ref) || diner.equals(arm.served)) return false;
        var effect = EntityEffect.getAssetMap().getAsset("Food_Instant_Heal_T1");
        var store = ref.getStore();
        var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
        if (effect == null || effects == null || effects.hasEffect(effect) || !effects.addEffect(ref, effect, store)) return false;
        arm.served = diner;
        return true;
    }
}
