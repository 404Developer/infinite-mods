package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Observe a normal placement on an end cap. Only fill the rest after the original placement succeeds. */
public final class StorageLayers implements Resource<EntityStore> {
    static ResourceType<EntityStore, StorageLayers> type;
    private record Pending(PlayerRef player, short slot, String id, Vector3i anchor, PlaceBlockEvent event,
                           Direction side, long[] face) {}
    private final List<Pending> pending = new ArrayList<>();

    @Override public StorageLayers clone() { return new StorageLayers(); }

    static final class Observe extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Observe() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var stack = event.getItemInHand();
            var target = event.getTargetBlock();
            if (event.isCancelled() || target == null || KineticPlacement.planned(event)
                    || !event.getChunkGrid().isMainChunkGrid() || ItemStack.isEmpty(stack)) return;
            String id = stack.getItemId();
            if (!ItemVault.BLOCK.equals(id) && !"Kinetic_Fluid_Tank".equals(id)
                    && !"Kinetic_Creative_Fluid_Tank".equals(id)) return;
            var hotbar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
            var move = chunk.getComponent(index, MovementStatesComponent.getComponentType());
            if (hotbar == null || hotbar.getActiveSlot() < 0 || !BlueprintStation.supply(stack)
                    || move != null && move.getMovementStates() != null && move.getMovementStates().crouching) return;
            var world = store.getExternalData().getWorld();
            if (Blocks.type(world, target.x, target.y, target.z) != BlockType.EMPTY) return;
            var at = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
            if (at == null || !same(world, at, id)) return;
            var side = Direction.of(new Vector3i(target).sub(at));
            if (side == null) return;
            long[] face;
            if (ItemVault.BLOCK.equals(id)) {
                var vault = ItemVault.at(world, at.x, at.y, at.z);
                if (vault == null) return;
                face = vault.layer(side);
            } else {
                var tank = KineticTank.at(world, at.x, at.y, at.z);
                if (tank == null) return;
                face = tank.layer(side);
            }
            if (face.length != 4 && face.length != 9) return;
            var state = store.getResource(type);
            if (state.pending.size() < 64) state.pending.add(new Pending(chunk.getComponent(index, PlayerRef.getComponentType()),
                hotbar.getActiveSlot(), id, new Vector3i(target), event, side, face));
        }
    }

    void tick(World world) {
        if (pending.isEmpty()) return;
        var batch = List.copyOf(pending);
        pending.clear();
        for (var edit : batch) fill(world, edit);
    }

    private static boolean same(World world, Vector3i at, String id) {
        var type = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        return type != null && id.equals(type.getId());
    }

    private static boolean clear(World world, Vector3i at) {
        long pos = BlockPos.pack(at.x, at.y, at.z);
        return world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            && BlueprintPlan.loaded(world, at.x, at.y, at.z) && Blocks.type(world, at.x, at.y, at.z) == BlockType.EMPTY
            && Fluids.level(world, at.x, at.y, at.z) == 0 && BlockMotion.clear(world, pos);
    }

    private static void fill(World world, Pending p) {
        var a = p.anchor;
        if (p.event.isCancelled() || !a.equals(p.event.getTargetBlock()) || !same(world, a, p.id)) return;
        var ref = BlueprintPreview.nearby(world, p.player, a.x, a.y, a.z, 12);
        if (ref == null) return;
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var body = store.getComponent(ref, Player.getComponentType());
        if (bar == null || body == null || p.slot != bar.getActiveSlot() || p.slot >= bar.getInventory().getCapacity()) return;
        var bag = bar.getInventory();
        var stack = bag.getItemStack(p.slot);
        boolean creative = body.getGameMode() == GameMode.Creative;
        if (!BlueprintStation.supply(stack) || !p.id.equals(stack.getItemId())
                || !creative && stack.getQuantity() < p.face.length - 1) return;
        var rotation = Blocks.rotation(world, a.x, a.y, a.z);
        if (ItemVault.BLOCK.equals(p.id)) {
            var axis = Direction.of(Blocks.rotate(rotation, 0, 0, 1));
            if (axis == null || axis.axis() != p.side.axis()) return;
        }
        var cells = new ArrayList<Vector3i>();
        for (long base : p.face) {
            var at = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
            if (!same(world, at, p.id)) return;
            at.add(p.side.dx, p.side.dy, p.side.dz);
            if (at.equals(a)) continue;
            if (!clear(world, at) || !BlueprintMaterials.supported(world, BlockPos.pack(at.x, at.y, at.z), p.id, rotation)) return;
            cells.add(at);
        }
        if (cells.size() != p.face.length - 1) return;
        var unit = stack.withQuantity(1);
        for (var at : cells) {
            var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(at), rotation);
            LiveMirror.generated(ref, event);
            if (event.isCancelled() || !at.equals(event.getTargetBlock()) || !rotation.equals(event.getRotation())
                    || !unit.equals(event.getItemInHand()) || !ref.isValid()) return;
        }
        if (!ref.equals(BlueprintPreview.nearby(world, p.player, a.x, a.y, a.z, 12)) || !same(world, a, p.id)
                || bar != store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) || bar.getActiveSlot() != p.slot
                || creative != (body.getGameMode() == GameMode.Creative) || !stack.equals(bag.getItemStack(p.slot))
                || cells.stream().anyMatch(at -> !clear(world, at))) return;
        int left = cells.size();
        if (!creative && !bag.removeItemStackFromSlot(p.slot, stack, left, true, true).succeeded()) return;
        try {
            for (var at : cells) {
                if (!clear(world, at) || !Blocks.place(world, at.x, at.y, at.z, p.id, rotation)) break;
                left--;
            }
        } finally {
            if (!creative && left > 0) {
                left -= ContainerPort.of(bag).insert(unit.withQuantity(left), false);
                if (left > 0) DroppedItems.scatter(world, a.x, a.y, a.z, List.of(unit.withQuantity(left)));
            }
        }
    }
}
