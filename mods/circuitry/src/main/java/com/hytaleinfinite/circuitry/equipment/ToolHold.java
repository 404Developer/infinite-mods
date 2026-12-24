package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import java.util.UUID;
import javax.annotation.Nullable;

/** One press. Only a live input can advance it. No command buffer or work plan survives a tick. */
public final class ToolHold {
    private static final String SERIAL = "CircuitryToolSerial";
    private final Ref<EntityStore> owner;
    private final GameMode mode;
    private final ItemContainer hand;
    private final short slot;
    private final Equipment kind;
    @Nullable private final Manual manual;
    private ItemStack expected;
    private long next;
    private boolean released;
    private boolean queued, entitiesOnly;

    /** Remember what the player is working on, never a pre-authorized cut. */
    static final class Manual {
        private long at;
        private BlockType material;
        private DrillFixture fixture;

        boolean started() { return material != null; }
        void begin(EquipmentWork.Cut cut) { at = cut.pos(); material = cut.type(); fixture = cut.fixture(); }
        boolean matches(EquipmentWork.Cut cut) {
            return cut.pos() == at && cut.type() == material && java.util.Objects.equals(fixture, cut.fixture());
        }

        boolean aimed(World world, PlayerRef player, Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities) {
            var look = TargetUtil.getLook(ref, entities);
            var target = EquipmentWork.target(world, look.getPosition(), look.getDirection(),
                EquipmentWork.reach(Augmentations.profile(player)));
            return target != null && BlockPos.pack(target.x, target.y, target.z) == at
                && Blocks.type(world, target.x, target.y, target.z) == material;
        }
    }

    private ToolHold(World world, Ref<EntityStore> owner, GameMode mode, InventoryComponent.Hotbar bar, Manual stroke) {
        this.owner = owner;
        this.mode = mode;
        hand = bar.getInventory();
        slot = bar.getActiveSlot();
        expected = hand.getItemStack(slot);
        kind = Equipment.of(expected);
        manual = stroke.started() ? stroke : null;
        next = world.getTick() * 20 + period(world.getTps(), kind) * (manual == null ? 1L : 10L);
        // Even a same-tick bank refill must not revive an Adventure press that used its last charge.
        released = manual == null && mode != GameMode.Creative && Equipment.energy(expected) == 0;
    }

    /** A refill may change the item's charge, model and description. Keep its identity across those changes. */
    static ItemStack identify(ItemStack stack) {
        return stack.getFromMetadataOrNull(SERIAL, Codec.UUID_STRING) != null
            ? stack : stack.withMetadata(SERIAL, Codec.UUID_STRING, UUID.randomUUID());
    }

    /** Lock the railgun, starting mode and slot before deferring world edits out of the ECS pass. */
    @Nullable
    static ToolHold rail(World world, PlayerRef player, Ref<EntityStore> owner, GameMode mode,
                         InventoryComponent.Hotbar bar, ItemStack held, InteractionContext context, boolean entitiesOnly) {
        var marked = identify(held);
        if (marked != held && !Equipment.replace(bar.getInventory(), bar.getActiveSlot(), held, marked)) return null;
        if (!marked.equals(bar.getInventory().getItemStack(bar.getActiveSlot()))) return null;
        context.setHeldItem(marked);
        var press = new ToolHold(world, owner, mode, bar, new Manual());
        press.entitiesOnly = entitiesOnly;
        press.queuePulse(world, player);
        return press;
    }

    /** The field tool session owns the exact fire rate. Never retain the interaction's command buffer. */
    private void queuePulse(World world, PlayerRef player) {
        if (queued) return;
        queued = true;
        world.execute(() -> {
            queued = false;
            if (!owner.isValid() || !ready(world, player, owner.getStore(), null)
                    || !FieldTools.rail(world, player, entitiesOnly)) {
                release();
                return;
            }
            var actual = hand.getItemStack(slot);
            if (Equipment.of(actual) != kind || !actual.equals(expected)
                    && !Equipment.charged(expected, Equipment.energy(actual)).equals(actual)) {
                release();
                return;
            }
            expected = actual;
            long cost = PulseRailgun.operatingCost(actual, entitiesOnly || Equipment.alternate(actual));
            if (mode != GameMode.Creative && Equipment.energy(actual) < cost) release();
        });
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

    /** Pay an ordinary stroke immediately. An underpowered press must stay on target ten times longer. */
    @Nullable
    public static ToolHold press(World world, PlayerRef player) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        return ref == null ? null : press(world, player, ref, ref.getStore(), null);
    }

    @Nullable
    static ToolHold press(World world, PlayerRef player, Ref<EntityStore> ref,
                          ComponentAccessor<EntityStore> entities, @Nullable InteractionContext context) {
        var stroke = new Manual();
        if (!EquipmentInteraction.activate(world, player, ref, entities, InteractionType.Primary, context, stroke)) {
            return null;
        }
        return new ToolHold(world, ref, entities.getComponent(ref, Player.getComponentType()).getGameMode(),
            entities.getComponent(ref, InventoryComponent.Hotbar.getComponentType()), stroke);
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
        if (kind == Equipment.RAILGUN) {
            if (context != null) context.setHeldItem(expected);
            queuePulse(world, player);
            return true;
        }
        long now = world.getTick() * 20;
        if (now < next) {
            return true;
        }
        if (manual != null) {
            release();
            EquipmentInteraction.activate(world, player, owner, entities, InteractionType.Primary, context, manual);
            return false;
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
        return manual != null ? manual.aimed(world, player, owner, entities) : mode == GameMode.Creative || energy > 0;
    }

    public void release() {
        released = true;
    }
}
