package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.Format;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Validate the actual hand, ray and cadence on the server, even when an item changes its model. */
public final class EquipmentInteraction extends SimpleInstantInteraction {
    public static final BuilderCodec<EquipmentInteraction> CODEC = BuilderCodec
        .builder(EquipmentInteraction.class, EquipmentInteraction::new, SimpleInstantInteraction.CODEC)
        .documentation("Use the held industrial tool or switch its operating mode.").build();
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static ResourceType<EntityStore, Timers> timers;

    static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryEquipment", EquipmentInteraction.class, CODEC);
        timers = plugin.getEntityStoreRegistry().registerResource(Timers.class, Timers::new);
    }

    /** A short per-player lock in this world's entity store, independent of slot or charge band. */
    public static final class Timers implements Resource<EntityStore> {
        private final Map<UUID, Long> next = new HashMap<>();
        private long sweep;

        private boolean start(World world, UUID player, double seconds) {
            long tick = world.getTick();
            if (tick >= sweep) {
                next.values().removeIf(until -> until <= tick);
                sweep = tick + Math.max(1, world.getTps());
            }
            if (next.getOrDefault(player, 0L) > tick) {
                return false;
            }
            next.put(player, tick + Math.max(1L, Math.round(seconds * world.getTps())));
            return true;
        }

        @Override
        public Timers clone() {
            var copy = new Timers();
            copy.next.putAll(next);
            return copy;
        }
    }

    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var entities = context.getCommandBuffer();
        var ref = context.getEntity();
        if (entities == null || ref == null || !ref.isValid()) {
            return;
        }
        try {
            var player = entities.getComponent(ref, PlayerRef.getComponentType());
            var world = entities.getExternalData().getWorld();
            if (player != null && ref.equals(ChargeStations.live(world, player))
                    && activate(world, player, ref, entities, type, context)) {
                context.getState().state = InteractionState.Finished;
            }
        } catch (RuntimeException | LinkageError error) {
            LOGGER.atSevere().withCause(error).log("Powered equipment interaction failed");
        }
    }

    /** Same server-authoritative operation for a player using the active hotbar slot directly. */
    public static boolean activate(World world, PlayerRef player, InteractionType type) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        return ref != null && activate(world, player, ref, ref.getStore(), type, null);
    }

    private static boolean activate(World world, PlayerRef player, Ref<EntityStore> ref,
                                    ComponentAccessor<EntityStore> entities, InteractionType type,
                                    @Nullable InteractionContext context) {
        if (!world.isInThread() || type != InteractionType.Primary && type != InteractionType.Secondary) {
            return false;
        }
        var bar = entities.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var body = entities.getComponent(ref, TransformComponent.getComponentType());
        var user = entities.getComponent(ref, Player.getComponentType());
        if (bar == null || body == null || user == null || bar.getActiveSlot() < 0) {
            return false;
        }
        var hand = bar.getInventory();
        short slot = bar.getActiveSlot();
        if (slot >= hand.getCapacity()) {
            return false;
        }
        ItemStack held = hand.getItemStack(slot);
        Equipment kind = Equipment.of(held);
        boolean adjust = type == InteractionType.Secondary;
        if (kind == null || !kind.tool() && !(adjust && kind == Equipment.BANK)) {
            return false;
        }
        if (context != null) {
            if (context.getHeldItemContainer() != hand || context.getHeldItemSlot() != slot
                    || !held.equals(context.getHeldItem())) {
                return false;
            }
            int grid = context.getTargetChunkGridNetworkId();
            if (!adjust && grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) {
                return false;
            }
        }
        double seconds = adjust ? .2 : kind == Equipment.DRILL ? .25 : .6;
        if (!entities.getResource(timers).start(world, player.getUuid(), seconds)) {
            return false;
        }
        if (adjust) {
            var next = Equipment.toggle(held);
            if (!Equipment.replace(hand, slot, held, next)) {
                return false;
            }
            if (context != null) {
                context.setHeldItem(next);
            }
            player.sendMessage(Equipment.readout(next));
            var p = body.getPosition();
            ChargeStations.sound(world, "Transfer", p.x, p.y + 1, p.z, .7f, 1f);
            return true;
        }

        boolean creative = user.getGameMode() == GameMode.Creative;
        long available = Equipment.energy(held);
        if (!creative && available == 0) {
            player.sendMessage(Message.translation("circuitry.equipment.empty"));
            return false;
        }
        var look = TargetUtil.getLook(ref, entities);
        var target = EquipmentWork.target(world, look.getPosition(), look.getDirection());
        if (target == null) {
            return false;
        }
        var cuts = EquipmentWork.plan(world, held, target);
        if (cuts.isEmpty()) {
            player.sendMessage(Message.translation(kind == Equipment.DRILL
                ? "circuitry.equipment.drill" : "circuitry.equipment.forest"));
            return false;
        }
        long quote = EquipmentWork.cost(cuts);
        if (!creative && available < quote) {
            player.sendMessage(Message.translation("circuitry.equipment.short").param("energy", Format.number(quote)));
            return false;
        }

        // Reserve the whole job before the first drop. Stop on cancellation or hand changes and
        // return the unspent part only to the same held stack, never to a replacement in that slot.
        var reserved = creative ? held : Equipment.charged(held, available - quote);
        if (!creative && !Equipment.replace(hand, slot, held, reserved)) {
            return false;
        }
        long spent = 0;
        try {
            for (var cut : cuts) {
                if (!ref.equals(ChargeStations.live(world, player)) || bar.getActiveSlot() != slot
                        || !reserved.equals(hand.getItemStack(slot)) || !cut.harvest(world, ref, entities, reserved)) {
                    break;
                }
                spent += cut.cost();
            }
        } finally {
            if (!creative && spent < quote) {
                Equipment.replace(hand, slot, reserved, spent == 0 ? held : Equipment.charged(held, available - spent));
            }
            if (context != null && bar.getActiveSlot() == slot) {
                context.setHeldItem(hand.getItemStack(slot));
            }
        }
        if (spent == 0) {
            player.sendMessage(Message.translation("circuitry.equipment.protected"));
            return false;
        }
        if (!creative && available > kind.capacity() / 10 && available - spent <= kind.capacity() / 10) {
            player.sendMessage(Message.translation("circuitry.equipment.low").param("energy", Format.number(available - spent)));
        }
        ChargeStations.sound(world, kind == Equipment.DRILL ? "Drill" : "Forestry",
            target.x + .5, target.y + .5, target.z + .5, 1f, 1f);
        return true;
    }
}
