package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintGhosts;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Resolve a snap before the client starts a placement gesture at the clicked face. */
public final class DrivePlacement extends SimpleInstantInteraction {
    public static final BuilderCodec<DrivePlacement> CODEC = BuilderCodec
        .builder(DrivePlacement.class, DrivePlacement::new, SimpleInstantInteraction.CODEC)
        .documentation("Mesh a gear or extend a shaft at the assisted position.").build();
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        var entities = context.getCommandBuffer();
        context.getState().state = InteractionState.Finished;
        if (entities == null || type != InteractionType.Secondary) return;
        try {
            // Only a non-assisted click can go on to the native drag interaction. A refused
            // snap must never turn into a second placement against the original face.
            if (!place(entities, context)) context.getState().state = InteractionState.Failed;
        } catch (RuntimeException | LinkageError error) {
            LOGGER.atSevere().withCause(error).log("Assisted drive placement failed");
        }
    }

    /** Returns whether the snap consumed the click, including cancellation by protection listeners. */
    public static boolean place(CommandBuffer<EntityStore> entities, InteractionContext context) {
        int grid = context.getTargetChunkGridNetworkId();
        if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return false;
        var ref = context.getEntity();
        if (ref == null || !ref.isValid()) return false;
        var player = entities.getComponent(ref, PlayerRef.getComponentType());
        var world = entities.getExternalData().getWorld();
        var hand = player == null ? null : GadgetHand.read(world, player, true);
        if (hand == null || !hand.ref().equals(ref) || hand.crouch() || hand.slot() != context.getHeldItemSlot()
                || hand.bar() != context.getHeldItemContainer() || !hand.tool().equals(context.getHeldItem())) return false;
        var fit = DriveFittings.fit(hand, true);
        if (fit == null) return false;
        var face = fit.face();
        var cursor = new Vector3i(fit.anchor()).add(face.dx, face.dy, face.dz);
        BlueprintGhosts.placingDrive(ref.getStore(), player, cursor);
        var at = fit.at();
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        if (section == null || !section.isValid()) return true;
        var turn = fit.rotation();
        var rotation = new BlockRotation(turn.yaw().toPacket(), turn.pitch().toPacket(), turn.roll().toPacket());
        KineticPlacement.planned(at, () -> BlockPlaceUtils.placeBlock(ref, hand.tool(), hand.tool().getBlockKey(),
            hand.bar(), new Vector3i(face.dx, face.dy, face.dz), at, rotation, (byte) hand.slot(), true,
            section, world.getChunkStore().getStore(), entities, false, false, false));
        context.setHeldItem(hand.bar().getItemStack(hand.slot()));
        return true;
    }
}
