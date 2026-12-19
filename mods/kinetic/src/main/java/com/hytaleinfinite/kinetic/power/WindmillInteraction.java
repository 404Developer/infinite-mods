package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Kinetic_Windmill": starts the windmill's bearing it's used on, taking up the sails in front of
 * it, or stops it, putting them down.
 */
public final class WindmillInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Windmill";

    public static final BuilderCodec<WindmillInteraction> CODEC = BuilderCodec
        .builder(WindmillInteraction.class, WindmillInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Starts a windmill's bearing, taking up the sails in front of it, or stops it.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        var mill = Windmills.at(world, block.x, block.y, block.z);
        if (mill == null) {
            return false;
        }
        Ref<EntityStore> entity = context.getEntity();
        if (entity == null || !nearby(commandBuffer, entity, block)) return false;
        Message message = Windmills.use(world, block.x, block.y, block.z, entity);
        PlayerRef player = commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        if (message != null && player != null) {
            player.sendMessage(message);
            var issue = mill.issue();
            if (issue != null) player.sendMessage(Message.raw(issue.summary(player.getLanguage()) + " · " + issue.location()));
        }
        return true;
    }

    static boolean nearby(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var pose = entities.getComponent(entity, TransformComponent.getComponentType());
        return pose != null && pose.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144;
    }
}
