package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Keep the intact drop until its holder deliberately gives up the upgrade. */
public final class RefineryReclaim extends SimpleInstantInteraction {
    public static final BuilderCodec<RefineryReclaim> CODEC = BuilderCodec
        .builder(RefineryReclaim.class, RefineryReclaim::new, SimpleInstantInteraction.CODEC)
        .documentation("Recover an ordinary Refinery in the same hand.").build();

    private static boolean crouching(@Nullable MovementStatesComponent motion) {
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                      @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var actor = context.getEntity();
        var commands = context.getCommandBuffer();
        var held = context.getHeldItem();
        if (type != InteractionType.Ability1 || actor == null || commands == null || ItemStack.isEmpty(held)
                || !FluidProcessors.TAINTED.equals(held.getItemId())) return;
        var player = commands.getComponent(actor, PlayerRef.getComponentType());
        var bar = commands.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short slot = context.getHeldItemSlot();
        if (player == null || bar == null || slot < 0 || bar.getActiveSlot() != slot
                || bar.getInventory() != context.getHeldItemContainer() || held != bar.getInventory().getItemStack(slot)) return;
        if (!crouching(commands.getComponent(actor, MovementStatesComponent.getComponentType()))
                || !held.equals(new ItemStack(FluidProcessors.TAINTED))) {
            player.sendMessage(Message.translation("circuitry.refinery.reclaim"));
            return;
        }
        var world = commands.getExternalData().getWorld();
        world.execute(() -> {
            if (!actor.equals(ChargeStations.live(world, player))) return;
            var store = actor.getStore();
            if (store.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) != bar
                    || !crouching(store.getComponent(actor, MovementStatesComponent.getComponentType()))
                    || bar.getActiveSlot() != slot || bar.getInventory().getItemStack(slot) != held
                    || !held.equals(new ItemStack(FluidProcessors.TAINTED))) return;
            Equipment.replace(bar.getInventory(), slot, held, new ItemStack(FluidProcessors.REFINERY));
        });
        context.getState().state = InteractionState.Finished;
    }
}
