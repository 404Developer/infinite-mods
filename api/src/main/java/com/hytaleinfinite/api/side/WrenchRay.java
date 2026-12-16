package com.hytaleinfinite.api.side;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;

/** Give moving targets a chance to consume a click before the normal block interaction. */
public final class WrenchRay extends SimpleInstantInteraction {
    static final String ID = "Infinite_WrenchRay";
    static final BuilderCodec<WrenchRay> CODEC = BuilderCodec
        .builder(WrenchRay.class, WrenchRay::new, SimpleInstantInteraction.CODEC)
        .documentation("Checks for moving machinery along the player's line of sight.").build();
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final List<Target> TARGETS = new CopyOnWriteArrayList<>();

    @FunctionalInterface
    public interface Target {
        boolean hit(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor);
    }

    public static void register(Target target) { TARGETS.add(target); }

    public static boolean hit(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> actor) {
        if (TARGETS.isEmpty() || !actor.isValid() || entities.getExternalData().getWorld() != world
                || entities.getComponent(actor, PlayerRef.getComponentType()) == null) return false;
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        int slot = bar == null ? -1 : bar.getActiveSlot();
        if (slot < 0 || slot >= bar.getInventory().getCapacity()) return false;
        var held = bar.getInventory().getItemStack((short) slot);
        if (ItemStack.isEmpty(held) || !WrenchInteraction.ID.equals(held.getItemId())) return false;
        for (var target : TARGETS) {
            if (target.hit(world, entities, actor)) return true;
        }
        return false;
    }

    @Override
    public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        // A miss alone follows Failed into the block handler. A refused operation on
        // a moving target must never toggle the block behind it on the same click.
        context.getState().state = InteractionState.Finished;
        var entities = context.getCommandBuffer();
        var actor = context.getEntity();
        if (entities == null || actor == null || type != InteractionType.Secondary) return;
        try {
            int grid = context.getTargetChunkGridNetworkId();
            if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
            if (!hit(entities.getExternalData().getWorld(), entities, actor)) {
                context.getState().state = InteractionState.Failed;
            }
        } catch (RuntimeException | LinkageError error) {
            LOGGER.atSevere().withCause(error).log("Wrench target lookup failed");
        }
    }
}
