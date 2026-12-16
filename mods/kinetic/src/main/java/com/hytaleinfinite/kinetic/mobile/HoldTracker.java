package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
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
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A break, a chunk unload and a carriage step have distinct ownership rules. */
final class HoldTracker extends BlockTracker {
    private record Placement(PlaceBlockEvent event, FluidStore fluid, long tick, BooleanSupplier spend) {}
    private final Map<World, Long2ObjectOpenHashMap<Placement>> placing = Collections.synchronizedMap(new WeakHashMap<>());

    HoldTracker() {
        super(MobileHold.type);
    }

    final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placing() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            ItemStack held = event.getItemInHand();
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null || ItemStack.isEmpty(held) || !TANK.equals(held.getItemId())) {
                return;
            }
            if (!event.getChunkGrid().isMainChunkGrid()) {
                event.setCancelled(true);
                return;
            }
            World world = store.getExternalData().getWorld();
            long pos = BlockPos.pack(at.x, at.y, at.z);
            var entries = placing.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
            entries.remove(pos);
            var fluid = MobileHold.stored(held);
            if (fluid == null || fluid.amount() == 0) {
                return;
            }
            var bar = chunk.getComponent(i, InventoryComponent.Hotbar.getComponentType());
            var user = chunk.getComponent(i, Player.getComponentType());
            short slot = bar == null ? -1 : bar.getActiveSlot();
            if (user == null || slot < 0 || slot >= bar.getInventory().getCapacity() || held.getQuantity() != 1
                || !held.equals(bar.getInventory().getItemStack(slot)) || MobileHold.at(world, pos) != null
                || fluid.amount() > MobileHold.CAPACITY || Blocks.sectionRef(world, at.x, at.y, at.z) == null) {
                event.setCancelled(true);
                Blocks.resend(world, at.x, at.y, at.z);
                return;
            }
            // Survival spends the shell on placement. Creative retains the shell, never its liquid.
            boolean retained = user.getGameMode() == GameMode.Creative;
            entries.put(pos, new Placement(event, fluid, world.getTick(), () -> held.equals(event.getItemInHand())
                && (!retained || bar.getInventory().replaceItemStackInSlot(slot, held, new ItemStack(TANK)).succeeded())));
        }
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        var hold = buffer.getComponent(ref, MobileHold.type);
        if (hold == null) {
            return;
        }
        hold.retired = false;
        World world = buffer.getExternalData().getWorld();
        var pending = placing.get(world);
        if (!hold.tank || pending == null || pending.isEmpty() || hold.filled()) {
            return;
        }
        var p = BlockEntities.position(ref, buffer);
        if (p == null) {
            return;
        }
        var placement = pending.remove(BlockPos.pack(p.x, p.y, p.z));
        if (placement != null && !placement.event.isCancelled() && placement.tick == world.getTick()
            && p.equals(placement.event.getTargetBlock()) && placement.spend.getAsBoolean()) {
            hold.fill(placement.fluid);
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        var hold = buffer.getComponent(ref, MobileHold.type);
        if (hold == null) {
            return;
        }
        hold.retired = true;
        if (reason != RemoveReason.REMOVE || hold.inTransit) {
            return;
        }
        var p = BlockEntities.position(ref, buffer);
        if (p != null) {
            World world = buffer.getExternalData().getWorld();
            List<ItemStack> drops = hold.tank ? List.of(hold.sealed()) : hold.contents();
            if (!drops.isEmpty()) {
                world.execute(() -> DroppedItems.scatter(world, p.x, p.y, p.z, drops));
            }
        }
    }

    void tick(World world) {
        // A failed placement must never seed a later, unrelated block at the same site.
        placing.remove(world);
        for (long pos : positions(world)) {
            var hold = MobileHold.at(world, pos);
            if (hold != null && !hold.inTransit && !hold.retired && !GantryDisplays.hidden(world, pos)) {
                WorkshopStep.collect(world, pos, hold);
                if (!GantryDisplays.mounted(world, pos)) {
                    Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                        hold.filled() ? "Full" : Blocks.DEFAULT_STATE);
                }
            }
        }
    }
}
