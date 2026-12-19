package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Join the placement proposal to its actual, uncancelled block creation on the same world tick. */
final class MarketClothPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    static final String TABLE = "Kinetic_Sale_Table";
    private record Placement(long tick, PlaceBlockEvent event, ItemStack item, UUID builder, @Nullable StockMarket listing) {}

    static boolean counter(String id) { return MarketCloth.ID.equals(id) || TABLE.equals(id); }

    static void claim(StockMarket counter, UUID builder) {
        if (counter.kind() == StockMarket.TABLE && counter.builder == null && counter.owner == null) {
            counter.builder = builder;
        }
    }
    private final Map<World, Map<Long, Placement>> pending = Collections.synchronizedMap(new WeakHashMap<>());

    MarketClothPlacement() { super(PlaceBlockEvent.class); }
    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    void finish(World world) { pending.remove(world); }

    @Override
    public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var at = event.getTargetBlock();
        var held = event.getItemInHand();
        if (at == null || !event.getChunkGrid().isMainChunkGrid()) return;
        var world = store.getExternalData().getWorld();
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var changes = pending.get(world);
        if (changes != null) changes.remove(pos);
        if (event.isCancelled() || ItemStack.isEmpty(held) || !counter(held.getItemId())) return;
        var player = chunk.getComponent(i, PlayerRef.getComponentType());
        if (player == null) return;
        try {
            var listing = MarketCloth.ID.equals(held.getItemId())
                ? held.getFromMetadataOrNull(MarketCloth.LISTING, StockMarket.CODEC) : null;
            if ((listing == null || MarketCloth.valid(listing)) && StockMarket.at(world, at.x, at.y, at.z) == null) {
                pending.computeIfAbsent(world, w -> new HashMap<>())
                    .put(pos, new Placement(world.getTick(), event, held, player.getUuid(), listing));
                return;
            }
        } catch (RuntimeException malformed) {
            // Leave an unreadable offer in the hand.
        }
        event.setCancelled(true);
    }

    void added(World world, Vector3i at, StockMarket cloth) {
        if (at == null || cloth.kind() != StockMarket.TABLE) return;
        if (cloth.shipping() && cloth.registerWorld == null) cloth.registerWorld = world.getWorldConfig().getUuid();
        var changes = pending.get(world);
        if (changes == null) return;
        var change = changes.remove(BlockPos.pack(at.x, at.y, at.z));
        if (change == null || change.tick != world.getTick() || change.event.isCancelled()
                || !at.equals(change.event.getTargetBlock()) || !change.item.equals(change.event.getItemInHand())
                || !change.item.getItemId().equals(cloth.cloth.isEmpty() ? TABLE : MarketCloth.ID)
                || cloth.builder != null || !cloth.canDismantle() || cloth.sample != null || !cloth.lines.isEmpty()) return;
        if (change.listing != null) change.listing.writeListing(cloth);
        claim(cloth, change.builder);
        BlockEntities.markChanged(world, at.x, at.y, at.z);
    }
}
