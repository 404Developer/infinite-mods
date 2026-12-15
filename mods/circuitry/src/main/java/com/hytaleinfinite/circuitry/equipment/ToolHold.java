package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.UUID;
import javax.annotation.Nullable;

/** One paid press. Only a live input can advance it. No command buffer or work plan survives a tick. */
public final class ToolHold {
    private static final String SERIAL = "CircuitryToolSerial";
    private final Ref<EntityStore> owner;
    private final GameMode mode;
    private final ItemContainer hand;
    private final short slot;
    private final Equipment kind;
    private ItemStack expected;
    private long next;
    private boolean released;

    private ToolHold(World world, Ref<EntityStore> owner, GameMode mode, InventoryComponent.Hotbar bar) {
        this.owner = owner;
        this.mode = mode;
        hand = bar.getInventory();
        slot = bar.getActiveSlot();
        expected = hand.getItemStack(slot);
        kind = Equipment.of(expected);
        next = world.getTick() * 20 + period(world.getTps(), kind);
        // Even a same-tick bank refill must not revive an Adventure press that used its last charge.
        released = mode != GameMode.Creative && Equipment.energy(expected) == 0;
    }

    /** A refill may change the item's charge, model and description. Keep its identity across those changes. */
    static ItemStack identify(ItemStack stack) {
        return stack.getFromMetadataOrNull(SERIAL, Codec.UUID_STRING) != null
            ? stack : stack.withMetadata(SERIAL, Codec.UUID_STRING, UUID.randomUUID());
    }

    /** The next quarter second or three fifths of a second, rounded up to a server tick. */
    public static int periodTicks(World world, Equipment kind) {
        return Math.ceilDiv(period(world.getTps(), kind), 20);
    }

    // Twentieths of a tick preserve the fractional part of a 7.5 tick drill cycle at 30 TPS.
    static int period(int tps, Equipment kind) {
        return switch (kind) {
            case DRILL -> Math.max(20, tps * 5);
            case FORESTRY -> Math.max(20, tps * 12);
            default -> 0;
        };
    }

    /** Never replay missed strokes. Keep only the fractional remainder of the current server tick. */
    static long following(long now, long due, int tps, Equipment kind) {
        return (now - due < 20 ? due : now) + period(tps, kind);
    }

    /** Pay the first stroke immediately. An unsuccessful press never owns a motor loop. */
    @Nullable
    public static ToolHold press(World world, PlayerRef player) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        return ref == null ? null : press(world, player, ref, ref.getStore(), null);
    }

    @Nullable
    static ToolHold press(World world, PlayerRef player, Ref<EntityStore> ref,
                          ComponentAccessor<EntityStore> entities, @Nullable InteractionContext context) {
        if (!EquipmentInteraction.activate(world, player, ref, entities, InteractionType.Primary, context)) {
            return null;
        }
        return new ToolHold(world, ref, entities.getComponent(ref, Player.getComponentType()).getGameMode(),
            entities.getComponent(ref, InventoryComponent.Hotbar.getComponentType()));
    }

    /** Return false on a terminal release, including one arriving on a stroke boundary. */
    public boolean update(World world, PlayerRef player, boolean held) {
        if (!held || released || !world.isInThread() || !owner.isValid()) {
            release();
            return false;
        }
        return update(world, player, owner.getStore(), null);
    }

    boolean update(World world, PlayerRef player, ComponentAccessor<EntityStore> entities,
                   @Nullable InteractionContext context) {
        if (!ready(world, player, entities, context)) {
            release();
            return false;
        }
        long now = world.getTick() * 20;
        if (now < next) {
            return true;
        }
        next = following(now, next, world.getTps(), kind);
        if (!EquipmentInteraction.activate(world, player, owner, entities, InteractionType.Primary, context)) {
            release();
            return false;
        }
        expected = hand.getItemStack(slot);
        if (mode != GameMode.Creative && Equipment.energy(expected) == 0) {
            release();
            return false;
        }
        return true;
    }

    boolean ready(World world, PlayerRef player, ComponentAccessor<EntityStore> entities,
                  @Nullable InteractionContext context) {
        if (released || !world.isInThread() || !owner.equals(ChargeStations.live(world, player))) {
            return false;
        }
        var user = entities.getComponent(owner, Player.getComponentType());
        var bar = entities.getComponent(owner, InventoryComponent.Hotbar.getComponentType());
        if (user == null || user.getGameMode() != mode || bar == null || bar.getInventory() != hand
                || bar.getActiveSlot() != slot || slot >= hand.getCapacity()
                || context != null && (context.getHeldItemSlot() != slot || context.getHeldItemContainer() != hand)) {
            return false;
        }
        var actual = hand.getItemStack(slot);
        if (Equipment.of(actual) != kind || actual.getMaxDurability() > 0 && actual.isBroken()) {
            return false;
        }
        long energy = Equipment.energy(actual);
        if (!expected.equals(actual)) {
            // A bank or worn pack may top up this exact tool between strokes.
            if (energy <= Equipment.energy(expected) || !Equipment.charged(expected, energy).equals(actual)) {
                return false;
            }
            expected = actual;
            if (context != null) {
                context.setHeldItem(actual);
            }
        }
        return mode == GameMode.Creative || energy > 0;
    }

    public void release() {
        released = true;
    }
}
