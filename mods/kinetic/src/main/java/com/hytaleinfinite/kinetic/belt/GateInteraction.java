package com.hytaleinfinite.kinetic.belt;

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
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class GateInteraction extends BlockInteraction {
    static final String ID = "Kinetic_Funnel_Flow";
    static final BuilderCodec<GateInteraction> CODEC = BuilderCodec.builder(GateInteraction.class,
        GateInteraction::new, SimpleBlockInteraction.CODEC).documentation("Reverse a funnel.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return context.getEntity() != null && reverse(world, buffer, context.getEntity(), block);
    }

    static boolean reverse(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        BeltGate gate = BeltGate.at(world, block.x, block.y, block.z);
        if (gate == null || !gate.funnel()) {
            return false;
        }
        gate.cycleFlow();
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (ref != null) {
            ref.sendMessage(Message.translation(gate.flow() == BeltGate.Flow.FEED ? "kinetic.gate.feed" : "kinetic.gate.collect"));
        }
        return true;
    }
}
