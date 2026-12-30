package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Restore a validated shell only at its paid native placement, never on reload or a later replacement. */
final class Unpack extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private record Pending(long tick, PlaceBlockEvent event, ItemStack original, Cabinet cargo, Cistern liquid,
                           ReturnTrip.Slot creative, BooleanSupplier paid) {}
    private final WorldCache<Map<Long, Pending>> worlds = new WorldCache<>();

    Unpack() { super(PlaceBlockEvent.class); }
    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override public void handle(int index, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                 CommandBuffer<EntityStore> buffer, PlaceBlockEvent event) {
        var pos = event.getTargetBlock();
        if (pos == null || event.isCancelled()) return;
        var world = store.getExternalData().getWorld();
        long key = BlockPos.pack(pos.x, pos.y, pos.z);
        boolean main = event.getChunkGrid().isMainChunkGrid();
        var pending = worlds.get(world);
        if (main && pending != null) pending.remove(key);
        var stack = event.getItemInHand();
        boolean pack = Pack.isPack(stack);
        // Placing a storage shell creates a new block inventory and consumes the item.
        // No callback here can migrate a different provider's attached inventory.
        if (!ItemStack.isEmpty(stack) && (pack || StoreKind.of(stack.getItemId()) != null
                || Cistern.TYPES.containsKey(stack.getItemId())) && Containers.hasAttachedInventory(stack)) {
            event.setCancelled(true);
            if (main) Blocks.resend(world, pos.x, pos.y, pos.z);
            return;
        }
        if (!pack && !Packed.sealed(stack) && !Cistern.sealed(stack)) return;
        var cargo = Packed.sealed(stack) ? Packed.read(stack) : null;
        var liquid = Cistern.read(stack);
        var player = chunk.getComponent(index, Player.getComponentType());
        var bar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
        var hand = bar == null ? null : new ReturnTrip.Slot(bar.getInventory(), bar.getActiveSlot());
        boolean valid = pack ? !Packed.sealed(stack) && !Cistern.sealed(stack)
            && (Channels.bound(stack) ? Channels.validBag(stack) : Pack.read(stack) != null)
            : (cargo != null || liquid != null) && !(Packed.sealed(stack) && Cistern.sealed(stack));
        if (!main || !valid
                || player == null || hand == null || !stack.equals(hand.get())
                || !event.isConsumeItem() || Blocks.sectionRef(world, pos.x, pos.y, pos.z) == null) {
            event.setCancelled(true);
            if (main) Blocks.resend(world, pos.x, pos.y, pos.z);
            return;
        }
        var paid = BlockDrops.payment(world, event, chunk.getComponent(index, PlayerRef.getComponentType()));
        worlds.computeIfAbsent(world, w -> new HashMap<>()).put(key, new Pending(world.getTick(), event, stack, cargo, liquid,
            player.getGameMode() == GameMode.Creative ? hand : null, paid));
    }

    void restore(World world, Vector3i pos, Cabinet store) {
        if (store.spec() == null) return;
        var p = take(world, pos, store.spec().id());
        if (p != null && p.cargo != null) store.adopt(p.cargo);
    }

    ItemStack placedPack(World world, Vector3i pos, String kind) {
        var p = take(world, pos, kind);
        return p == null ? null : p.original;
    }

    boolean restore(World world, Vector3i pos, Cistern store) {
        var p = take(world, pos, store.id());
        if (p == null || p.liquid == null) return false;
        store.restore(p.liquid);
        return true;
    }

    private Pending take(World world, Vector3i pos, String kind) {
        var pending = worlds.get(world);
        if (pending == null || pos == null) return null;
        var p = pending.remove(BlockPos.pack(pos.x, pos.y, pos.z));
        if (p == null || p.tick != world.getTick() || !p.original.getItemId().equals(kind) || !p.paid.getAsBoolean()
                || !pos.equals(p.event.getTargetBlock()) || !p.original.equals(p.event.getItemInHand())) return null;
        if (p.creative != null) {
            var held = p.creative.get();
            if (!p.original.equals(held) || !p.creative.replace(held, new ItemStack(held.getItemId(), 1))) return null;
        }
        if (!RecoveryShell.claim(p.original)) {
            // The archive is retained on I/O failure. Return the receipt rather
            // than paying out a second copy or restoring unverified contents.
            com.hytaleinfinite.api.item.ScatterOnBreak.release(world, pos, java.util.List.of(p.original));
            return null;
        }
        return p;
    }

    void expire(World world) {
        var pending = worlds.get(world);
        if (pending == null) return;
        pending.values().removeIf(p -> p.tick < world.getTick() || p.event.isCancelled());
        if (pending.isEmpty()) worlds.remove(world);
    }
}
