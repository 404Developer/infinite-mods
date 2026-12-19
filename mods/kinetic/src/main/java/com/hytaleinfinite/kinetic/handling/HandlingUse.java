package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.handling.Handling.*;
import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** Player controls share the same sided ports, locks and filter predicates as automation. */
public final class HandlingUse extends BlockInteraction {
    private static final BuilderCodec<HandlingUse> CODEC = BuilderCodec
        .builder(HandlingUse.class, HandlingUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Configure a handling station or give it items.").build();

    static void register(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register(HandlingUnit.ID, HandlingUse.class, CODEC);
        RoutingTools.register(plugin);
        BlockScreen.register(EJECTOR, EjectorPage::open);
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i block) {
        var at = station(world, block.x, block.y, block.z);
        if (at == null) {
            return false;
        }
        var player = RoutingTools.player(world, entities, entity, block);
        if (player == null) {
            return false;
        }
        player.sendMessage(Message.raw(adjust(world, at.x(), at.y(), at.z(),
            null, RoutingTools.crouching(entities, entity), true)));
        at.sound("SFX_Kinetic_Shift");
        return true;
    }

    /** All persistent adjustments, including applying a reusable card or marked position. */
    @Nullable
    public static String adjust(World world, int x, int y, int z, @Nullable ItemStack tool, boolean crouch, boolean wrench) {
        var at = station(world, x, y, z);
        if (at == null) {
            return null;
        }
        var h = at.unit();
        if (wrench) {
            if (crouch) {
                h.filter = null;
                at.save();
                return "Filter removed · Accepting any item";
            }
            if (HATCH.equals(at.id())) {
                h.single = !h.single;
            } else if (h.cargo != null) {
                return "Recover the load before changing batch size";
            } else {
                if (EJECTOR.equals(at.id())) {
                    int size = h.launchSize();
                    h.launchSize = 0;
                    for (int preset : HandlingUnit.BATCHES) {
                        if (preset > size && preset <= HandlingUnit.MAX_LOAD) {
                            h.launchSize = preset;
                            break;
                        }
                    }
                } else {
                    h.batch = (h.batch + 1) % HandlingUnit.BATCHES.length;
                }
            }
        } else if (!ItemStack.isEmpty(tool)) {
            if (RoutingTools.card(tool) || WAND.equals(tool.getItemId())) {
                return RoutingTools.apply(at, tool, crouch);
            }
            if (!ARM.equals(at.id())) {
                return null;
            }
            if (WorkshopKit.GOGGLES.equals(tool.getItemId())) {
                h.goggles = !h.goggles;
                at.save();
                return h.goggles ? "Fitted goggles to the arm" : "Removed arm goggles";
            }
            h.filter = new HandlingFilter().sample(tool);
            at.save();
            return h.filter.describe() + " · Crouch with the wrench to clear";
        } else if (ARM.equals(at.id())) {
            var orders = HandlingUnit.Order.values();
            h.order = orders[(h.order.ordinal() + 1) % orders.length];
        } else if (EJECTOR.equals(at.id())) {
            int distance = h.distance % HandlingUnit.RANGE + 1;
            return Ejector.aim(at, BlockPos.offset(at.pos(), at.front().dx * distance, h.rise, at.front().dz * distance));
        } else {
            return "F sends a held stack · Crouch + F sends storage · " + settings(at);
        }
        at.save();
        return settings(at);
    }

    @Override
    public boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        var player = RoutingTools.player(world, entities, entity, block);
        var at = station(world, block.x, block.y, block.z);
        boolean empty = ItemStack.isEmpty(held);
        if (player == null || at == null || !empty && !RoutingTools.current(context, held)) {
            return false;
        }
        boolean crouch = RoutingTools.crouching(entities, entity);
        boolean tool = !empty && (RoutingTools.card(held) || WAND.equals(held.getItemId()));
        boolean carrying = ARM.equals(at.id()) && at.unit().cargo != null;
        if (empty && (carrying || crouch && !HATCH.equals(at.id()))) {
            var h = at.unit();
            List<ItemStack> take = h.contents();
            if (EJECTOR.equals(at.id()) && take.isEmpty()) {
                return BlockScreen.open(EJECTOR, entity, entities.getStore(), world, block);
            }
            h.cargo = null;
            h.made.clear();
            EjectorTop.next(h);
            h.flights.clear();
            h.openTicks = 0;
            h.begin(IDLE);
            at.save();
            Hands.swap(entities, context, entity, null, 0, take, block);
            player.sendMessage(Message.raw(take.isEmpty() ? "No cargo" : "Load recovered"));
        } else if (!tool && (HATCH.equals(at.id()) && (crouch || !empty) || EJECTOR.equals(at.id()) && !empty)) {
            if (at.locked()) {
                player.sendMessage(Message.raw("Paused by signal"));
                return true;
            }
            boolean pack = HATCH.equals(at.id()) && crouch;
            List<ItemStack> restore = new ArrayList<>();
            int moved;
            if (pack) {
                var storage = entities.getComponent(entity, InventoryComponent.Storage.getComponentType());
                moved = storage == null ? 0 : depositStorage(world, block.x, block.y, block.z, storage.getInventory(), restore);
            } else {
                var owner = entities.getComponent(entity, Player.getComponentType());
                boolean creative = owner != null && owner.getGameMode() == GameMode.Creative;
                var hand = context.getHeldItemContainer();
                short slot = context.getHeldItemSlot();
                moved = creative ? new Inlet(at).insert(held, false) : transfer(hand, slot, new Inlet(at), restore);
                if (!creative) {
                    context.setHeldItem(hand.getItemStack(slot));
                }
            }
            if (!restore.isEmpty()) {
                Hands.swap(entities, context, entity, null, 0, restore, block);
            }
            if (moved == 0) {
                player.sendMessage(Message.raw("Nothing moved · Check space and the filter"));
            } else if (pack) {
                player.sendMessage(Message.raw("Deposited " + moved + " from storage"));
            } else if (EJECTOR.equals(at.id())) {
                at.sound("SFX_Kinetic_Shift");
            }
        } else {
            String result = adjust(world, block.x, block.y, block.z, held, crouch, false);
            if (result == null) {
                return false;
            }
            player.sendMessage(Message.raw(result));
            at.sound("SFX_Kinetic_Shift");
        }
        return true;
    }

    /** Storage only. Callers return any rejected change to the player if the original slot was refilled. */
    public static int depositStorage(World world, int x, int y, int z, ItemContainer storage, List<ItemStack> restore) {
        var at = station(world, x, y, z);
        if (at == null || !HATCH.equals(at.id()) || at.locked()) {
            return 0;
        }
        ItemPort to = new Inlet(at);
        int moved = 0;
        for (short slot = 0; slot < storage.getCapacity(); slot++) {
            var stack = storage.getItemStack(slot);
            if (!ItemStack.isEmpty(stack) && !RoutingTools.card(stack) && !WAND.equals(stack.getItemId())) {
                moved += transfer(storage, slot, to, restore);
            }
        }
        return moved;
    }

    static int transfer(ItemContainer from, short slot, ItemPort to, List<ItemStack> restore) {
        var stack = from.getItemStack(slot);
        if (ItemStack.isEmpty(stack)) {
            return 0;
        }
        int amount = Math.min(stack.getQuantity(), to.insert(stack, true));
        if (amount <= 0 || !from.removeItemStackFromSlot(slot, stack, amount).succeeded()) {
            return 0;
        }
        int sent = to.insert(stack.withQuantity(amount), false);
        if (sent < amount) {
            ItemStack change = stack.withQuantity(amount - sent);
            var returned = from.addItemStackToSlot(slot, change);
            var left = returned.succeeded() ? returned.getRemainder() : change;
            if (!ItemStack.isEmpty(left)) {
                restore.add(left);
            }
        }
        return sent;
    }
}
