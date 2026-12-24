package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import org.joml.Vector3i;

/** Crouch and use the primary wrench action to remove one empty connector, including from a line. */
final class WrenchPickup {
    private WrenchPickup() {}

    static void setup() {
        WrenchInteraction.registerTurn((world, buffer, actor, at) -> {
            var player = buffer.getComponent(actor, PlayerRef.getComponentType());
            var user = buffer.getComponent(actor, Player.getComponentType());
            var bar = buffer.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
            if (player == null || user == null || bar == null || bar.getActiveSlot() < 0
                    || !actor.equals(ChargeStations.live(world, player))) return false;
            short slot = bar.getActiveSlot();
            var held = bar.getInventory().getItemStack(slot);
            if (ItemStack.isEmpty(held) || held.getQuantity() != 1 || !WrenchInteraction.ID.equals(held.getItemId())
                    || held.getMaxDurability() > 0 && held.isBroken() || !aimed(world, actor, player, at)) return false;
            var fixture = DrillFixture.inspect(world, BlockPos.pack(at.x, at.y, at.z), player.getUuid(), true);
            if (fixture == null) return false;
            var mode = user.getGameMode();
            world.execute(() -> fixture.recover(world, player, actor, bar, slot, mode, held, held));
            return true;
        });
    }

    static boolean aimed(World world, Ref<EntityStore> actor, PlayerRef player, Vector3i at) {
        var store = actor.getStore();
        var movement = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        if (state == null || !state.crouching || BlockHit.of(world, store, actor, at) == null) return false;
        var eye = TargetUtil.getLook(actor, store);
        return EquipmentWork.validRay(eye.getPosition(), eye.getDirection())
            && at.equals(FieldRay.aim(world, actor, eye.getPosition(), eye.getDirection(),
                EquipmentWork.reach(Augmentations.profile(player))).block());
    }
}
