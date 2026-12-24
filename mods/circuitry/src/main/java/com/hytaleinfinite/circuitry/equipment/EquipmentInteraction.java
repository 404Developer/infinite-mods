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
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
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
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Authorize the first stroke before the client starts its continuous motor effects.
 * Each subsequent stroke uses the same inventory transaction and a fresh server eye ray.
 */
public final class EquipmentInteraction extends SimpleInstantInteraction {
    public static final BuilderCodec<EquipmentInteraction> CODEC = BuilderCodec
        .builder(EquipmentInteraction.class, EquipmentInteraction::new, SimpleInstantInteraction.CODEC)
        .documentation("Use the held industrial tool or switch its operating mode.").build();
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static ResourceType<EntityStore, Timers> timers;

    static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryEquipment", EquipmentInteraction.class, CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryToolHold", ToolHoldInteraction.class, ToolHoldInteraction.CODEC);
        timers = plugin.getEntityStoreRegistry().registerResource(Timers.class, Timers::new);
        WrenchPickup.setup();
        plugin.getEntityStoreRegistry().registerSystem(new ToolHoldInteraction.Driver());
    }

    /** The minimum whole ticks between native 0.25 s and 0.60 s clips, allowing for tick rounding. */
    public static int strokeTicks(World world, Equipment kind) {
        return ToolHold.period(world.getTps(), kind) / 20;
    }

    /** Charge per unloaded stroke. Contact with a harvestable block uses its own price instead. */
    public static long idleCost(Equipment kind) {
        return switch (kind) {
            case DRILL -> 2;
            case FORESTRY -> 5;
            default -> 0;
        };
    }

    /** A short per-player lock in this world's entity store, independent of slot or charge band. */
    public static final class Timers implements Resource<EntityStore> {
        private final Map<UUID, Long> next = new HashMap<>();
        private final Map<UUID, Long> reminder = new HashMap<>();
        private long sweep;

        private boolean start(World world, UUID player, int interval) {
            long tick = world.getTick();
            if (tick >= sweep) {
                next.values().removeIf(until -> until <= tick);
                reminder.values().removeIf(until -> until <= tick);
                sweep = tick + Math.max(1, world.getTps());
            }
            if (next.getOrDefault(player, 0L) > tick) {
                return false;
            }
            next.put(player, tick + interval);
            return true;
        }

        private void hint(World world, PlayerRef player, Message message) {
            long tick = world.getTick();
            if (reminder.getOrDefault(player.getUuid(), 0L) <= tick) {
                reminder.put(player.getUuid(), tick + 3L * Math.max(1, world.getTps()));
                player.sendMessage(message);
            }
        }

        @Override
        public Timers clone() {
            var copy = new Timers();
            copy.next.putAll(next);
            copy.reminder.putAll(reminder);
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
            if (player == null || !ref.equals(ChargeStations.live(world, player))) {
                return;
            }
            if (type == InteractionType.Primary) {
                var hold = ToolHold.press(world, player, ref, entities, context);
                if (hold == null) {
                    return;
                }
                ToolHoldInteraction.attach(context, hold);
                context.getState().state = InteractionState.Finished;
            } else if (activate(world, player, ref, entities, type, context)) {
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

    static boolean activate(World world, PlayerRef player, Ref<EntityStore> ref,
                            ComponentAccessor<EntityStore> entities, InteractionType type,
                            @Nullable InteractionContext context) {
        return activate(world, player, ref, entities, type, context, null);
    }

    static boolean activate(World world, PlayerRef player, Ref<EntityStore> ref,
                            ComponentAccessor<EntityStore> entities, InteractionType type,
                            @Nullable InteractionContext context, @Nullable ToolHold.Manual manual) {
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
        if (kind == null || !kind.tool() && !(adjust && (kind == Equipment.BANK || kind.suit()))) {
            return false;
        }
        if (!adjust && held.getMaxDurability() > 0 && held.isBroken()) {
            return false;
        }
        if (context != null) {
            if (context.getHeldItemContainer() != hand || context.getHeldItemSlot() != slot
                    || !held.equals(context.getHeldItem())) {
                return false;
            }
            if (!adjust) {
                int grid = context.getTargetChunkGridNetworkId();
                if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) {
                    return false;
                }
            }
        }
        var clock = entities.getResource(timers);
        int interval = adjust ? Math.max(1, world.getTps() / 5) : strokeTicks(world, kind);
        if (!clock.start(world, player.getUuid(), interval)) {
            return false;
        }
        // Inventory and harvesting callbacks may move the player or replace a stack synchronously.
        Predicate<ItemStack> stillHeld = expected -> ref.equals(ChargeStations.live(world, player))
            && entities.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
            && bar.getActiveSlot() == slot && bar.getInventory() == hand && expected.equals(hand.getItemStack(slot));
        if (adjust) {
            var movement = kind.sharingPack() ? entities.getComponent(ref, MovementStatesComponent.getComponentType()) : null;
            var state = movement == null ? null : movement.getMovementStates();
            var next = state != null && state.crouching ? Equipment.toggleSharing(held) : Equipment.toggle(held);
            if (!Equipment.replace(hand, slot, held, next) || !stillHeld.test(next)) {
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
        if (!creative && available == 0 && manual == null) {
            clock.hint(world, player, Message.translation("circuitry.equipment.empty"));
            return false;
        }
        var look = TargetUtil.getLook(ref, entities);
        var aim = look.getDirection();
        if (!EquipmentWork.validRay(look.getPosition(), aim)) {
            return false;
        }
        double reach = EquipmentWork.reach(Augmentations.profile(player));
        var target = EquipmentWork.target(world, look.getPosition(), aim, reach);
        var cuts = EquipmentWork.plan(world, held, target, player.getUuid());
        if (manual != null && manual.started()) {
            if (creative || cuts.isEmpty() || !manual.matches(cuts.getFirst())) return false;
            // Only this one cell was worked by hand. Recheck its full permissions and native tool.
            cuts = java.util.List.of(cuts.getFirst());
        }
        if (!creative && available == 0 && cuts.isEmpty()) {
            clock.hint(world, player, Message.translation("circuitry.equipment.empty"));
            return false;
        }
        // A free-spinning motor draws what remains even in Creative. In Creative a real cut is
        // free and an empty tool can still operate. An underfunded harvest never starts halfway.
        long idle = cuts.isEmpty() ? Math.min(available, Equipment.operatingCost(held, idleCost(kind))) : 0;
        long debit = creative ? idle : idle + Equipment.operatingCost(held, EquipmentWork.cost(cuts));
        if (manual != null && manual.started()) {
            debit = Math.min(available, debit);
        } else if (manual != null && available < debit) {
            var marked = ToolHold.identify(held);
            if (held != marked && !Equipment.replace(hand, slot, held, marked) || !stillHeld.test(marked)) return false;
            if (context != null) context.setHeldItem(marked);
            manual.begin(cuts.getFirst());
            clock.hint(world, player, Message.translation("circuitry.equipment.manual"));
            return true;
        } else if (available < debit) {
            clock.hint(world, player, Message.translation("circuitry.equipment.short").param("energy", Format.number(debit)));
            return false;
        }

        // Reserve the whole job before the first drop. Stop on cancellation or hand changes and
        // return the unspent part only to the same held stack, never to a replacement in that slot.
        var tool = ToolHold.identify(held);
        var reserved = debit == 0 && tool == held ? held : Equipment.charged(tool, available - debit);
        if (reserved != held && !Equipment.replace(hand, slot, held, reserved)) {
            return false;
        }
        // Native fixture drops and removal observers need a writable entity store. A tool interaction
        // can run inside its command buffer. Recheck this same installation and hand after that pass.
        if (cuts.size() == 1 && cuts.getFirst().fixture() != null) {
            var fixture = cuts.getFirst().fixture();
            var mode = user.getGameMode();
            if (entities instanceof com.hypixel.hytale.component.CommandBuffer<EntityStore> commands) {
                if (context != null && reserved != held) context.setHeldItem(reserved);
                commands.run(after -> fixture.recover(world, player, ref, bar, slot, mode, held, reserved));
                return true;
            }
            boolean removed = fixture.recover(world, player, ref, bar, slot, mode, held, reserved);
            if (!removed) clock.hint(world, player, Message.translation("circuitry.equipment.protected"));
            return removed;
        }
        var result = reserved;
        long completed = idle;
        try {
            for (var cut : cuts) {
                if (!stillHeld.test(reserved) || !cut.harvest(world, ref, entities, reserved)) {
                    break;
                }
                completed += cut.cost();
            }
        } finally {
            // Price only successful cuts, using the same rounding as the original reservation.
            if (!cuts.isEmpty()) completed = Equipment.operatingCost(held, completed);
            if (completed < debit || !cuts.isEmpty() && completed == 0 && reserved != held) {
                result = completed == 0 ? held : Equipment.charged(tool, available - completed);
                Equipment.replace(hand, slot, reserved, result);
            }
        }
        if (!stillHeld.test(result)) {
            return false;
        }
        if (context != null && reserved != held) {
            context.setHeldItem(result);
        }
        if (!cuts.isEmpty() && completed == 0) {
            clock.hint(world, player, Message.translation("circuitry.equipment.protected"));
            return false;
        }
        long remaining = Equipment.energy(result);
        if (!creative && available > kind.capacity() / 10 && remaining <= kind.capacity() / 10) {
            clock.hint(world, player, Message.translation("circuitry.equipment.low").param("energy", Format.number(remaining)));
        } else if (target != null && cuts.isEmpty()) {
            clock.hint(world, player, Message.translation(kind == Equipment.DRILL
                ? "circuitry.equipment.drill" : "circuitry.equipment.forest"));
        }
        return true;
    }
}
