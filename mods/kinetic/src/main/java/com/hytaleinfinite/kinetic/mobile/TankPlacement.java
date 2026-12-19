package com.hytaleinfinite.kinetic.mobile;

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
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.TANK;

/** Bind a sealed tank to a single authorized placement in its own world and tick. */
public final class TankPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private record Placement(PlaceBlockEvent event, ItemStack held, long tick, BooleanSupplier spend) {}
    private static final Map<World, Long2ObjectOpenHashMap<Placement>> placing =
        Collections.synchronizedMap(new WeakHashMap<>());

    TankPlacement() { super(PlaceBlockEvent.class); }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        ItemStack held = event.getItemInHand();
        var at = event.getTargetBlock();
        if (event.isCancelled() || at == null || ItemStack.isEmpty(held)) return;
        String id = held.getItemId();
        if (!TANK.equals(id) && !KineticTank.BLOCK.equals(id)) {
            return;
        }
        var fluid = MobileHold.stored(held);
        var section = KineticTank.stored(held);
        if (!event.getChunkGrid().isMainChunkGrid()) {
            if (TANK.equals(id) || section != null) event.setCancelled(true);
            return;
        }
        World world = store.getExternalData().getWorld();
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var entries = placing.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
        entries.remove(pos);
        if (section == null && (fluid == null || fluid.amount() == 0)) {
            return;
        }
        var bar = chunk.getComponent(i, InventoryComponent.Hotbar.getComponentType());
        var user = chunk.getComponent(i, Player.getComponentType());
        short slot = bar == null ? -1 : bar.getActiveSlot();
        if (user == null || slot < 0 || slot >= bar.getInventory().getCapacity() || held.getQuantity() > held.getItem().getMaxStack()
            || !held.equals(bar.getInventory().getItemStack(slot)) || MobileHold.at(world, pos) != null
            || KineticTank.at(world, at.x, at.y, at.z) != null
            || fluid != null && fluid.amount() > MobileHold.CAPACITY || Blocks.sectionRef(world, at.x, at.y, at.z) == null) {
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            return;
        }
        // Survival spends one shell on placement. In creative keep only the unused
        // sealed items or return the last shell empty. Never duplicate its liquid.
        boolean retained = user.getGameMode() == GameMode.Creative;
        var rest = held.getQuantity() == 1 ? new ItemStack(id) : held.withQuantity(held.getQuantity() - 1);
        entries.put(pos, new Placement(event, held, world.getTick(), () -> held.equals(event.getItemInHand())
            && (!retained || bar.getInventory().replaceItemStackInSlot(slot, held, rest).succeeded())));
    }

    static void expire(World world) { placing.remove(world); }

    @Nullable public static ItemStack claim(World world, long pos, String block) {
        var pending = placing.get(world);
        if (pending == null || pending.isEmpty() || StorageTransfer.moving(world, pos)) return null;
        var placement = pending.remove(pos);
        if (placement == null || placement.event.isCancelled() || placement.tick != world.getTick()
                || !block.equals(placement.held.getItemId())) return null;
        var target = placement.event.getTargetBlock();
        return target != null && target.equals(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
            && placement.spend.getAsBoolean() ? placement.held : null;
    }
}
