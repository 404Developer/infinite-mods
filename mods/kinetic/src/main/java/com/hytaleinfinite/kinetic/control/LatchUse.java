package com.hytaleinfinite.kinetic.control;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class LatchUse extends BlockInteraction {
    public static final BuilderCodec<LatchUse> CODEC = BuilderCodec
        .builder(LatchUse.class, LatchUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Change the stored output of a nearby latch.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        if (entity == null || entities.getComponent(entity, PlayerRef.getComponentType()) == null) return false;
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144
            && Controls.flip(world, at.x, at.y, at.z);
    }
}
