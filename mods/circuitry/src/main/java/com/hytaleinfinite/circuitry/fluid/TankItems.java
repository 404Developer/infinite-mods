package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Match a broken tank to its drop, then restore that item's contents on placement. One per world. */
public final class TankItems {
    private static final String ITEM = "Circuitry_Fluid_Tank";
    private static final KeyedCodec<FluidStore> KEY = new KeyedCodec<>("InfiniteFluid", FluidStore.CODEC);
    private static final int WAIT = 10;

    private final List<Drop> drops = new ArrayList<>();
    private final List<Placement> placements = new ArrayList<>();
    private long tick;

    @Nullable
    public static FluidStore contents(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) || !ITEM.equals(stack.getItemId()) ? null : stack.getFromMetadataOrNull(KEY);
    }

    void broken(Vector3i pos, FluidTank tank) {
        if (tank.fluidPort(null).amount() > 0) {
            drops.add(new Drop(new Vector3d(pos.x + .5, pos.y + .5, pos.z + .5), tank.contents(), tick + WAIT));
        }
    }

    public static void place(World world, PlaceBlockEvent event) {
        FluidStore contents = contents(event.getItemInHand());
        Vector3i pos = event.getTargetBlock();
        if (event.isCancelled() || pos == null || contents == null || contents.amount() == 0
                || FluidTank.at(world, pos.x, pos.y, pos.z) != null) {
            return;
        }
        TankItems items = FluidTransport.of(world).items;
        items.placements.add(new Placement(event, contents, items.tick + WAIT));
    }

    void tick(World world) {
        tick++;
        if (!drops.isEmpty()) {
            drops.removeIf(drop -> tick > drop.until || DroppedItems.change(world, drop.center, 2, drop::fill));
        }
        if (!placements.isEmpty()) {
            placements.removeIf(placement -> tick > placement.until || placement.restore(world));
        }
    }

    private record Drop(Vector3d center, FluidStore stored, long until) {
        @Nullable
        ItemStack fill(ItemStack stack) {
            if (!ITEM.equals(stack.getItemId()) || stack.getQuantity() != 1 || contents(stack) != null) {
                return null;
            }
            var display = new ItemDisplayMetadata(stack.getItem().getTranslationMessage(), Message.raw(FluidTank.describe(stored)));
            return stack.withMetadata(KEY, stored).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
        }
    }

    private record Placement(PlaceBlockEvent event, FluidStore stored, long until) {
        boolean restore(World world) {
            Vector3i pos = event.getTargetBlock();
            if (event.isCancelled() || pos == null) {
                return true;
            }
            FluidTank tank = FluidTank.at(world, pos.x, pos.y, pos.z);
            if (tank == null) {
                return false;
            }
            if (tank.fluidPort(null).amount() == 0) {
                tank.restore(stored);
                BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
            }
            return true;
        }
    }

    static final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placing() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid()) {
                place(store.getExternalData().getWorld(), event);
            }
        }
    }
}
