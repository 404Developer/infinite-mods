package com.hytaleinfinite.api.inspect;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** "Infinite_Inspect": tells the player what the {@link Inspector} knows about the block they used it on. */
public final class InspectInteraction extends BlockInteraction {
    public static final String ID = "Infinite_Inspect";

    public static final BuilderCodec<InspectInteraction> CODEC = BuilderCodec
        .builder(InspectInteraction.class, InspectInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Shows the player what Infinite mods know about a block: speed, stress, stored energy.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        Ref<EntityStore> entity = context.getEntity();
        PlayerRef player = entity == null ? null : commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        if (player == null) {
            return false;
        }
        List<String> lines = Inspector.inspect(world, block.x, block.y, block.z);
        if (lines.isEmpty()) {
            player.sendMessage(Message.raw("Nothing to report about this block."));
        } else {
            for (String line : lines) {
                player.sendMessage(Inspector.message("", line));
            }
        }
        return true;
    }
}
