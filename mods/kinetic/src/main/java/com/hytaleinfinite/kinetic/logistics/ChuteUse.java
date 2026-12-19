package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.workshop.FilterWheel;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.ui.FeedPage;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Clear a stored or jammed load without changing the outlet, filter or exact-batch setting. */
public final class ChuteUse extends BlockInteraction {
    public static final String ID = "Kinetic_Chute_Use";
    public static final BuilderCodec<ChuteUse> CODEC = BuilderCodec
        .builder(ChuteUse.class, ChuteUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Take cargo with an empty hand or adjust a Smart Chute.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        return use(world, buffer, context, held, at);
    }

    public static boolean use(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                              @Nullable ItemStack held, Vector3i at) {
        var ref = context.getEntity();
        var chute = Chutes.at(world, at.x, at.y, at.z);
        if (chute == null || ref == null) return false;
        var motion = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean crouch = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        if (!crouch && !ItemStack.isEmpty(held) && held.getItemId().equals("Kinetic_Steel_Casing")) {
            return Chutes.cover(world, at.x, at.y, at.z, Chute.Cover.STEEL);
        }
        if (chute.smart() && !ItemStack.isEmpty(held) && (crouch || RoutingTools.card(held)
                || FilterWheel.window(BlockHit.of(world, buffer, ref, at), false))) {
            if (!Hands.holding(context, held)) return false;
            chute.sample(held);
            BlockEntities.markChanged(world, at.x, at.y, at.z);
            var player = buffer.getComponent(ref, PlayerRef.getComponentType());
            if (player != null) {
                FilterWheel.begin(world, ref, at, held, null, chute);
                player.sendMessage(Message.translation("kinetic.gate.scroll"));
            }
            return true;
        }
        if (chute.smart() && !crouch) {
            return BlockScreen.open(FeedPage.ID, ref, buffer.getStore(), world, at);
        }
        if (!ItemStack.isEmpty(held) || chute.isEmpty()) return false;
        var stack = chute.items();
        chute.give(stack.getQuantity());
        BlockEntities.markChanged(world, at.x, at.y, at.z);
        Hands.swap(buffer, context, ref, held, 0, List.of(stack), at);
        return true;
    }
}
