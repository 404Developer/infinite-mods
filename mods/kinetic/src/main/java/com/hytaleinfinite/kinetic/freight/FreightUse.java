package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.freight.Freight.*;

/** Only sealed mail moves from a player's inventory. Address tags and order samples stay in the hand. */
public final class FreightUse extends BlockInteraction {
    public static final BuilderCodec<FreightUse> CODEC = BuilderCodec
        .builder(FreightUse.class, FreightUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Set an address, place an order or handle mail.").build();

    static boolean crouching(CommandBuffer<EntityStore> entities, Ref<EntityStore> player) {
        var motion = entities.getComponent(player, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    @Nullable
    static PlayerRef nearby(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        return transform == null || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144
            ? null : entities.getComponent(entity, PlayerRef.getComponentType());
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        Freight station = Freight.at(world, at.x, at.y, at.z);
        PlayerRef player = station == null ? null : nearby(entities, entity, at);
        if (player == null) {
            return false;
        }
        if (!station.configurable(player.getUuid())) {
            player.sendMessage(text("private"));
            return true;
        }
        int delta = crouching(entities, entity) ? -1 : 1;
        if (station.kind() == LINK || station.kind() == REQUESTER) {
            station.cycleNetwork(delta);
            player.sendMessage(text("network").param("network", station.network()));
        } else {
            station.address(Freight.cycle(station.address(), delta));
            player.sendMessage(setting(station));
        }
        confirm(world, BlockPos.pack(at.x, at.y, at.z));
        return true;
    }

    private static Message text(String key) {
        return Message.translation("kinetic.freight." + key);
    }

    private static Message setting(Freight station) {
        return text(switch (station.kind()) {
            case REPACKAGER -> station.relay() ? "relayAddress" : "redirect";
            case PORT -> "filter";
            case POSTBOX -> "postbox";
            default -> "destination";
        }).param("address", station.destination());
    }

    private static void confirm(World world, long pos) {
        FreightSystem.changed(world, pos);
        FreightSystem.sound(world, pos, "Shift");
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        PlayerRef player = entity == null ? null : nearby(entities, entity, at);
        Freight station = Freight.at(world, at.x, at.y, at.z);
        if (player == null || station == null || station.kind() == LINK) {
            return false;
        }
        if (!station.accessible(player.getUuid())) {
            player.sendMessage(text("private"));
            return true;
        }
        if (station.kind() == REQUESTER && !station.configurable(player.getUuid())
                && (!ItemStack.isEmpty(held) || crouching(entities, entity))) {
            player.sendMessage(text("private"));
            return true;
        }
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (!ItemStack.isEmpty(held)) {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) {
                return false;
            }
            if (station.kind() == POSTBOX && FreightSystem.paint(world, at.x, at.y, at.z, held)) {
                player.sendMessage(text("enamel").param("colour", station.enamel().replace('_', ' ')));
            } else if (station.kind() == POSTBOX && "Kinetic_Paper".equals(held.getItemId()) && crouching(entities, entity)) {
                station.cyclePickup();
                player.sendMessage(text(station.acceptsPickup(false) ? "pickupAll"
                    : station.acceptsPickup(true) ? "pickupFetch" : "pickupHold"));
            } else if (station.kind() == REPACKAGER && "Kinetic_Paper".equals(held.getItemId()) && crouching(entities, entity)) {
                if (!station.toggleRelay()) {
                    player.sendMessage(text("relayBusy"));
                    return false;
                }
                player.sendMessage(text(station.relay() ? "relay" : "automatic"));
            } else if (Parcel.TAG.equals(held.getItemId()) && !Parcel.destination(held).isEmpty()) {
                if ((station.kind() == REQUESTER || station.kind() == PACKAGER) && crouching(entities, entity)) {
                    if (!station.togglePrivate(player.getUuid())) {
                        player.sendMessage(text("private"));
                        return true;
                    }
                    player.sendMessage(text(station.locked() ? "locked" : "shared"));
                } else {
                    if (!station.setDestination(player.getUuid(), Parcel.destination(held))) {
                        player.sendMessage(text("private"));
                        return true;
                    }
                    player.sendMessage(setting(station));
                }
            } else if (station.kind() == REQUESTER && station.order(held)) {
                player.sendMessage(text("order").param("items", ShoppingListUse.paper(held)
                    ? station.orderLines().size() + " shopping lines" : Format.items(station.sample()))
                    .param("address", station.destination()));
            } else {
                var receiver = new FreightPort(world, pos, station, station.kind() == POSTBOX ? Direction.UP : null);
                // Even a creative player must give up the particular sealed package being opened.
                if (held.getQuantity() != 1 || Containers.move(hand, slot, receiver, 1) != 1) {
                    player.sendMessage(text("refused"));
                    return false;
                }
                if (station.kind() == POSTBOX && !Parcel.matches(station.destination(), Parcel.destination(held))) {
                    player.sendMessage(text("outgoing").param("address", Parcel.destination(held)));
                }
                context.setHeldItem(hand.getItemStack(slot));
                return true;
            }
        } else if (crouching(entities, entity) && (station.kind() == PORT || station.kind() == REPACKAGER)) {
            station.clearFilter();
            player.sendMessage(text(station.kind() == PORT ? "all" : station.relay() ? "relay" : "unpack"));
        } else if (crouching(entities, entity) && station.kind() == REQUESTER) {
            station.order(null);
            player.sendMessage(text("clear"));
        } else if (station.kind() == POSTBOX && !station.outgoing.isEmpty()
                && (station.cargo.isEmpty() || crouching(entities, entity))) {
            var bar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
            if (bar == null || bar.getActiveSlot() < 0 || !ItemStack.isEmpty(bar.getInventory().getItemStack(bar.getActiveSlot()))) return false;
            var given = bar.getInventory().addItemStackToSlot(bar.getActiveSlot(), station.outgoing.getFirst(), true, true);
            if (!given.succeeded() || !ItemStack.isEmpty(given.getRemainder())) return false;
            station.outgoing.removeFirst();
            context.setHeldItem(bar.getInventory().getItemStack(bar.getActiveSlot()));
        } else if (!station.cargo.isEmpty() || !station.fragments.isEmpty()) {
            if (station.flight > 0 && !station.paused() && station.blocked.isEmpty()) {
                player.sendMessage(text("moving"));
                return false;
            }
            var hotbar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
            if (hotbar == null || !collect(station, hotbar.getInventory(), hotbar.getActiveSlot())) {
                player.sendMessage(text("full"));
                return false;
            }
            context.setHeldItem(hotbar.getInventory().getItemStack(hotbar.getActiveSlot()));
        } else if (station.kind() == PACKAGER && FreightSystem.linked(world, pos)) {
            player.sendMessage(text("reserved"));
            return false;
        } else if (FreightSystem.trigger(world, at.x, at.y, at.z)) {
            player.sendMessage(text("queued").param("address", station.kind() == PACKAGER
                ? AddressBook.press(world, pos, station) : station.destination()));
        } else {
            player.sendMessage(text(station.kind() == REQUESTER && station.sample() == null ? "sample" : "empty"));
            return false;
        }
        confirm(world, pos);
        return true;
    }

    /** A failed or partial hand transaction leaves all unaccepted items at the station. */
    private static boolean collect(Freight station, ItemContainer hand, short slot) {
        if (slot < 0 || slot >= hand.getCapacity() || !ItemStack.isEmpty(hand.getItemStack(slot))) {
            return false;
        }
        boolean part = station.cargo.isEmpty();
        ItemStack stack = part ? station.fragments.getFirst() : station.cargo.getFirst();
        var result = hand.addItemStackToSlot(slot, stack);
        if (!result.succeeded()) {
            return false;
        }
        ItemStack left = result.getRemainder();
        int taken = stack.getQuantity() - (ItemStack.isEmpty(left) ? 0 : left.getQuantity());
        if (taken <= 0) {
            return false;
        }
        if (part) station.fragments.removeFirst();
        else station.give(0, taken);
        return true;
    }
}
