package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ActiveSlotInventoryComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.ActionType;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackSlotTransaction;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Native harvest spawns a block's own item at its bottom centre. Attach a snapshot
 * to that item before physics or pickup. Scattered contents have a different origin.
 * All callbacks run on the owning world thread.
 */
public final class BlockDrops extends RefSystem<EntityStore> {
    private record Drop(long tick, Predicate<ItemStack> matches, UnaryOperator<ItemStack> pack) {}
    private static final WorldCache<Long2ObjectOpenHashMap<Drop>> DROPS = new WorldCache<>();

    // Native placement may attach its block entity several ticks after the event.
    private static final int WAIT = 10;
    private static final WorldCache<ArrayList<Placement>> PLACEMENTS = new WorldCache<>();
    private static final ScopedValue<PlaceBlockEvent> PREVIEW = ScopedValue.newInstance();

    // The placement event runs before the server tries to take the item. Moving the
    // stack during that event can fail payment without cancelling the event.
    private static final class Placement implements BooleanSupplier {
        final long tick;
        final PlaceBlockEvent event;
        final PlayerRef actor;
        final ArrayList<Runnable> listeners = new ArrayList<>(1);
        boolean paid, carries;

        Placement(World world, PlaceBlockEvent event, @Nullable PlayerRef actor) {
            tick = world.getTick();
            this.event = event;
            this.actor = actor;
            if (actor == null) {
                paid = true; // Direct restore by a caller which has already handled the item.
                return;
            }
            var ref = actor.getReference();
            if (ref == null || !ref.isValid()) return;
            var store = ref.getStore();
            var player = store.getComponent(ref, Player.getComponentType());
            if (player != null && player.getGameMode() == GameMode.Creative) {
                paid = true; // Native Creative placement does not consume a stack.
                return;
            }
            watch(store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()));
            watch(store.getComponent(ref, InventoryComponent.Utility.getComponentType()));
            watch(store.getComponent(ref, InventoryComponent.Tool.getComponentType()));
        }

        private void watch(@Nullable ActiveSlotInventoryComponent hand) {
            var item = event.getItemInHand();
            if (hand == null || hand.getActiveSlot() < 0 || !item.equals(hand.getActiveItem())) return;
            short slot = hand.getActiveSlot();
            var registration = hand.getInventory().registerChangeEvent(change -> {
                // BlockPlaceUtils passes the very same stack to removeItemStackFromSlot.
                // Another removal of an equal item is not payment for this particular event.
                if (change.transaction() instanceof ItemStackSlotTransaction t && t.getSlot() == slot
                        && t.getAction() == ActionType.REMOVE && t.succeeded() && t.getQuery() == item
                        && item.equals(t.getSlotBefore()) && item.withQuantity(1).equals(t.getOutput())) paid = true;
            });
            listeners.add(registration::unregister);
        }

        @Override public boolean getAsBoolean() {
            return paid && !event.isCancelled() && event.isConsumeItem();
        }

        void detach() {
            listeners.forEach(Runnable::run);
            listeners.clear();
        }
    }

    private BlockDrops() {}

    /** Register once from the API plugin. */
    public static void start(@Nonnull JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new BlockDrops());
        WorldTicks.register(world -> {
            var pending = PLACEMENTS.get(world);
            if (pending != null && !pending.isEmpty()) {
                pending.removeIf(p -> {
                    p.detach();
                    return !p.carries || !p.getAsBoolean() || world.getTick() - p.tick > WAIT;
                });
            }
            var drops = DROPS.get(world);
            if (drops != null && !drops.isEmpty()) drops.values().removeIf(drop -> drop.tick != world.getTick());
        });
    }

    /** A machine may request a placement decision without handing over an item. */
    public static void preview(PlaceBlockEvent event, Runnable consult) {
        ScopedValue.where(PREVIEW, event).run(consult);
    }

    /** Remember a placement request until the server attaches its component. A newer attempt
     * at the same cell supersedes the old one, even if the new item is empty. */
    public static void placing(World world, PlaceBlockEvent event, @Nullable PlayerRef actor, boolean carries) {
        if ((PREVIEW.isBound() && PREVIEW.get() == event)
                || event.isCancelled() || event.getTargetBlock() == null) return;
        var pending = PLACEMENTS.get(world);
        if (pending != null && !pending.isEmpty()) {
            pending.removeIf(p -> {
                if (p.event == event) return false;
                boolean retry = actor != null && p.actor == actor && !p.paid;
                if (!retry && !event.getTargetBlock().equals(p.event.getTargetBlock())) return false;
                p.detach();
                return true;
            });
        }
        if (carries) watch(world, event, actor).carries = true;
    }

    /** Observe the same native debit as a carried drop without claiming its contents.
     * Check the result when the matching block spawns. Creative keeps its item. */
    public static BooleanSupplier payment(World world, PlaceBlockEvent event, @Nonnull PlayerRef actor) {
        if (actor == null || event.isCancelled() || event.getTargetBlock() == null || ItemStack.isEmpty(event.getItemInHand())
                || PREVIEW.isBound() && PREVIEW.get() == event) return () -> false;
        return watch(world, event, actor);
    }

    private static Placement watch(World world, PlaceBlockEvent event, @Nullable PlayerRef actor) {
        var pending = PLACEMENTS.computeIfAbsent(world, w -> new ArrayList<>());
        for (var p : pending) if (p.event == event && p.actor == actor) return p;
        var placement = new Placement(world, event, actor);
        pending.add(placement);
        return placement;
    }

    /** Consume the pending placement when the first component appears. Applying it
     * at the next tick could charge a replacement or miss another immediate harvest. */
    @Nullable
    public static ItemStack placed(World world, Vector3i pos, AddReason reason) {
        long key = BlockPos.pack(pos.x, pos.y, pos.z);
        clear(world, key);
        var pending = PLACEMENTS.get(world);
        if (pending == null || pending.isEmpty()) return null;
        Placement found = null;
        for (int i = pending.size() - 1; i >= 0; i--) {
            var p = pending.get(i);
            if (!pos.equals(p.event.getTargetBlock())) continue;
            pending.remove(i).detach();
            if (found == null) found = p;
        }
        if (found == null || !found.carries || !found.getAsBoolean() || reason != AddReason.SPAWN
                || world.getTick() - found.tick > WAIT || StorageTransfer.moving(world, key)) return null;
        var item = found.event.getItemInHand();
        var block = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
        return !ItemStack.isEmpty(item) && block != null && block.getId().equals(item.getBlockKey()) ? item : null;
    }

    /** Prepare the single native item of a removed block. Capture its contents now,
     * before the original component is released. Skip moves and chunk unloads. */
    public static void prepare(@Nonnull World world, long pos, @Nonnull Predicate<ItemStack> matches,
                               @Nonnull UnaryOperator<ItemStack> pack) {
        var drops = DROPS.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
        drops.put(pos, new Drop(world.getTick(), matches, pack));
    }

    /** A silent removal must not pass its contents on to the next block in the same cell. */
    public static void clear(@Nonnull World world, long pos) {
        var drops = DROPS.get(world);
        if (drops != null && !drops.isEmpty()) drops.remove(pos);
    }

    @Override public Query<EntityStore> getQuery() {
        return ItemComponent.getComponentType();
    }

    @Override public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        if (reason != AddReason.SPAWN) return;
        World world = buffer.getExternalData().getWorld();
        var drops = DROPS.get(world);
        if (drops == null || drops.isEmpty()) return;
        var item = buffer.getComponent(ref, ItemComponent.getComponentType());
        var stack = item == null ? null : item.getItemStack();
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1
                || buffer.getComponent(ref, PreventPickup.getComponentType()) != null
                || buffer.getComponent(ref, PickupItemComponent.getComponentType()) != null) return;
        var pose = buffer.getComponent(ref, TransformComponent.getComponentType());
        if (pose == null) return;
        Vector3d at = pose.getPosition();
        long key = BlockPos.pack((int) (at.x - .5), (int) at.y, (int) (at.z - .5));
        if (!at.equals(BlockPos.x(key) + .5, BlockPos.y(key), BlockPos.z(key) + .5)) return;
        var drop = drops.get(key);
        if (drop == null || drop.tick != world.getTick() || !drop.matches.test(stack)) return;
        drops.remove(key);
        item.setItemStack(drop.pack.apply(stack));
    }

    @Override public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {}
}
