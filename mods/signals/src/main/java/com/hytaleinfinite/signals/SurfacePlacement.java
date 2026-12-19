package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Place supported runs and fit additional faces into the same cell without replacing existing lines. */
public final class SurfacePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    SurfacePlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, SignalPlacement.class),
            new SystemDependency<>(Order.BEFORE, SensorBuilding.Place.class));
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var item = event.getItemInHand();
        Vector3i at = event.getTargetBlock();
        String key = item == null ? null : item.getBlockKey();
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || at == null || key == null
                || SurfaceUse.checking(event)) {
            return;
        }
        var type = BlockType.getAssetMap().getAsset(key);
        boolean floor = Blocks.template(type, SignalSensor.type) != null;
        if (!floor && SignalPart.of(type) == null && !SignalMounts.mounted(Blocks.template(type, SignalLogic.type))) {
            return;
        }
        World world = store.getExternalData().getWorld();
        if (wire(key) && !com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                && fitPlacement(world, buffer, chunk.getReferenceTo(index), event, at)) {
            return;
        }
        var rotation = event.getRotation();
        Direction side = floor || rotation == null ? Direction.DOWN : SurfaceWires.turn(rotation, Direction.DOWN);
        if (!SurfaceWires.canFit(world, at, side)) {
            event.setCancelled(true);
            Blocks.resend(world, at.x, at.y, at.z);
            PlayerRef owner = chunk.getComponent(index, PlayerRef.getComponentType());
            if (owner != null) {
                owner.sendMessage(Message.translation("signals.mount.backing"));
            }
        } else if (!SurfaceWires.ITEM.equals(key)) {
            SignalNetwork.of(world).fittings.placed(BlockPos.pack(at.x, at.y, at.z), key);
        }
    }

    static boolean wire(@Nullable String id) {
        return SurfaceWires.ITEM.equals(id) || SurfaceWires.WIRE.equals(id);
    }

    /** A native placement creates a new block. A fold only buys one more face of a wire already there. */
    private static boolean fitPlacement(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> actor,
                                        PlaceBlockEvent event, Vector3i at) {
        if (!world.isInThread() || Blocks.sectionRef(world, at.x, at.y, at.z) == null) {
            event.setCancelled(true);
            return true;
        }
        Vector3i from = KineticPlacement.clicked(world, buffer, actor, at);
        BlockHit contact = from == null ? null : BlockHit.of(world, buffer, actor, from);
        var existing = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        boolean occupied = existing != null && wire(existing.getId());
        BlockHit onWire = occupied ? BlockHit.of(world, buffer, actor, at) : null;
        Addition extra = resolve(world, at, from, contact, onWire, event.getItemInHand().getItemId());
        if (extra == null && !occupied && Blocks.isClear(existing)) {
            return false;
        }
        // Never let a rejected or repeated click replace the block and discard its other faces.
        event.setCancelled(true);
        event.setConsumeItem(false);
        Blocks.resend(world, at.x, at.y, at.z);
        if (extra != null) {
            SurfaceUse.place(world, buffer, actor, extra.cell, extra.support, event.getItemInHand());
        } else {
            var owner = buffer.getComponent(actor, PlayerRef.getComponentType());
            if (owner != null) {
                owner.sendMessage(Message.translation("signals.surface.support"));
            }
        }
        return true;
    }

    public record Addition(Vector3i cell, Direction support) {}

    /** Same resolver for a native right click and the workshop's scripted interactions. */
    @Nullable
    public static Addition resolve(World world, Vector3i at, @Nullable Vector3i from, @Nullable BlockHit contact,
                                   @Nullable BlockHit onWire, String heldId) {
        if (!world.isInThread() || !wire(heldId) || Blocks.sectionRef(world, at.x, at.y, at.z) == null) return null;
        return new WireCorner(new Board(world), SurfaceWires.WIRE.equals(heldId)).resolve(at, from, contact, onWire);
    }

    private record Board(World world) implements WireCorner.Grid {
        @Override public int fitted(Vector3i p) {
            return SurfaceWires.fitted(world, p.x, p.y, p.z);
        }

        @Override public boolean backed(Vector3i p, Direction d) {
            return SurfaceWires.canFit(world, p, d);
        }

        @Override public boolean clear(Vector3i p) {
            return Blocks.isClear(Blocks.type(world, p.x, p.y, p.z));
        }
    }

    // BlockHit reports zero offsets when the ray misses. A wire never covers the cell centre.
    static boolean hasContact(@Nullable BlockHit hit) {
        return hit != null && Double.isFinite(hit.x()) && Double.isFinite(hit.y()) && Double.isFinite(hit.z())
            && (hit.x() != 0 || hit.y() != 0 || hit.z() != 0);
    }

    @Nullable
    static Direction turn(World world, Vector3i cell, int installed, BlockHit hit) {
        Direction touched = WrenchInteraction.nearestEnd(hit, d -> (installed & SurfaceWires.bit(d)) != 0);
        if (touched == null) {
            return null;
        }
        // Centre clicks may complete a single strip. A junction always needs an explicit edge,
        // so a replay cannot short two opposite faces. Reject stale edges instead of rerouting.
        return WireCorner.nearest(hit, d -> d.axis() != touched.axis()
            && (WireCorner.aimed(hit, d) || Integer.bitCount(installed) == 1 && SurfaceWires.canFit(world, cell, d)));
    }

    /** Fit the perpendicular face nearest a click on an existing strip. */
    public static String fit(World world, Vector3i cell, BlockHit hit, String heldId, ItemPort stock, boolean creative) {
        if (!world.isInThread() || !wire(heldId)) {
            return "missing";
        }
        int installed = SurfaceWires.fitted(world, cell.x, cell.y, cell.z);
        if (installed == 0) {
            return "missing";
        }
        Direction support = turn(world, cell, installed, hit);
        return support == null ? "support" : against(world, cell, support, heldId, stock, creative);
    }

    /** Add an exact face selected by a placement against a neighbouring solid block. */
    public static String against(World world, Vector3i cell, Direction support, String heldId,
                                 ItemPort stock, boolean creative) {
        return SurfaceWires.add(world, cell.x, cell.y, cell.z, support, heldId, stock, creative);
    }

    /** Select the closest continuous plane with a real backing at the next block. */
    @Nullable
    public static Direction extension(World world, Vector3i from, Vector3i at, BlockHit hit) {
        Direction along = Direction.of(at.x - from.x, at.y - from.y, at.z - from.z);
        int installed = SurfaceWires.fitted(world, from.x, from.y, from.z);
        return along == null ? null : WrenchInteraction.nearestEnd(hit, side -> side.axis() != along.axis()
            && (installed & SurfaceWires.bit(side)) != 0 && SurfaceWires.canFit(world, at, side));
    }
}
