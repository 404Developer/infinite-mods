package com.hytaleinfinite.kinetic.bearing;

import com.hytaleinfinite.kinetic.KineticSettings;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.Hands;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Attach only on request. The wrench never takes an item from a table. */
public final class BearingUse extends BlockInteraction {
    static final String ID = "Kinetic_UseBearing";
    public static final BuilderCodec<BearingUse> CODEC = BuilderCodec
        .builder(BearingUse.class, BearingUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Attach or release a bearing, or place and retrieve an exhibit.").build();

    @Nullable
    private static PlayerRef nearby(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144
            ? entities.getComponent(entity, PlayerRef.getComponentType()) : null;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var player = nearby(entities, entity, at);
        if (player == null) return false;
        var movement = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates().crouching) {
            var through = Bearings.clearance(world, at.x, at.y, at.z);
            if (through != null) {
                player.sendMessage(Message.translation(through ? "kinetic.bearing.through" : "kinetic.bearing.clear"));
                return true;
            }
        }
        String mode = Bearings.cycle(world, at.x, at.y, at.z);
        if (mode == null) {
            return false;
        }
        player.sendMessage(Message.raw(Bearing.SIGNAL_DOOR.equals(mode)
            ? "Signal door · on opens 90° · off closes · power from below" : mode));
        return true;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        var player = entity == null ? null : nearby(entities, entity, at);
        Bearing part = Bearing.at(world, at.x, at.y, at.z);
        if (player == null || part == null) {
            return false;
        }
        if (part.continuous() && !ItemStack.isEmpty(held) && "Kinetic_Paper".equals(held.getItemId())) {
            if (!Hands.holding(context, held)) return false;
            var choice = Bearings.placement(world, at.x, at.y, at.z);
            if (choice == null) return false;
            player.sendMessage(Message.raw(choice));
            return true;
        }
        if (part.kind() != Bearing.Kind.TABLE) {
            var movement = entities.getComponent(entity, MovementStatesComponent.getComponentType());
            if (movement != null && movement.getMovementStates().crouching
                && Bearings.clutch(world, at.x, at.y, at.z)) {
                player.sendMessage(Message.translation(part.held() ? "kinetic.bearing.held" : "kinetic.bearing.resumed"));
                return true;
            }
            boolean changed = Bearings.toggle(world, at.x, at.y, at.z);
            if (!changed && part.issue() != null) {
                var issue = part.issue();
                player.sendMessage(Message.raw(issue.summary(player.getLanguage()) + " · " + issue.location()));
            } else if (!changed) {
                var limits = KineticSettings.current();
                player.sendMessage(Message.raw(part.kind() == Bearing.Kind.CLOCKWORK
                    ? "Place a flat hand on the spindle within " + limits.bearingRadius() + " blocks of the hub."
                    : "Glue the build to the spindle. Allow " + limits.movingBlocks() + " blocks within "
                        + limits.gluedBearingReach() + " of the hub. Loose parts reach " + limits.bearingRadius()
                        + " out and " + limits.bearingHeight() + " along the axis."));
            } else if (!part.attached()) {
                player.sendMessage(Message.raw("Released"));
            } else if (part.door() && part.size() == 1) {
                player.sendMessage(Message.raw("Attached one block · F to release before gluing a larger door"));
            } else {
                player.sendMessage(Message.raw("Attached " + part.size()
                    + (part.size() == 1 ? " block · " : " blocks · ") + part.mode()));
            }
            return true;
        }
        if (ItemStack.isEmpty(held)) {
            var taken = part.extract(1, stack -> true, false);
            if (taken == null) {
                return false;
            }
            Hands.swap(entities, context, entity, held, 0, List.of(taken), at);
        } else {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            var current = hand == null || slot < 0 ? null : hand.getItemStack(slot);
            if (!held.equals(current) || part.insert(held, true) != 1) {
                return false;
            }
            Player owner = entities.getComponent(entity, Player.getComponentType());
            boolean creative = owner != null && owner.getGameMode() == GameMode.Creative;
            if (!creative) {
                if (!hand.removeItemStackFromSlot(slot, 1).succeeded()) {
                    return false;
                }
                context.setHeldItem(hand.getItemStack(slot));
            }
            if (part.insert(held, false) != 1 && !creative) {
                Hands.swap(entities, context, entity, held, 0, List.of(held.withQuantity(1)), at);
            }
        }
        BlockEntities.markChanged(world, at.x, at.y, at.z);
        return true;
    }
}
