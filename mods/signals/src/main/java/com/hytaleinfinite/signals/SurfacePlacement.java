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
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Place supported runs and fit a second wire into an inside corner without replacing the first. */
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
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || at == null || key == null) {
            return;
        }
        var type = BlockType.getAssetMap().getAsset(key);
        boolean floor = Blocks.template(type, SignalSensor.type) != null;
        if (!floor && SignalPart.of(type) == null && !SignalMounts.mounted(Blocks.template(type, SignalLogic.type))) {
            return;
        }
        World world = store.getExternalData().getWorld();
        if (wire(key) && fitPlacement(world, buffer, chunk.getReferenceTo(index), event, at)) {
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
        Addition extra = addition(world, at, from, contact, onWire);
        if (extra == null && !occupied) {
            return false;
        }
        // Never let a rejected or repeated click replace the block and discard its other faces.
        event.setCancelled(true);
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

    record Addition(Vector3i cell, Direction support) {}

    /** Resolve before touching stock. A support is always a world direction from the wire to its backing. */
    @Nullable
    static Addition addition(World world, Vector3i at, @Nullable Vector3i from, @Nullable BlockHit contact,
                             @Nullable BlockHit onWire) {
        int installed = SurfaceWires.fitted(world, at.x, at.y, at.z);
        Direction side = from == null ? null : Direction.of(from.x - at.x, from.y - at.y, from.z - at.z);
        if (installed != 0 && hasContact(onWire)) {
            // The ray stopped on a strip in the target cell before reaching the block behind it.
            Direction bend = turn(world, at, installed, onWire);
            return bend == null ? null : new Addition(at, bend);
        }
        if (side == null || !hasContact(contact)) {
            return null;
        }
        int source = SurfaceWires.fitted(world, from.x, from.y, from.z);
        if (source != 0) {
            Direction toward = side.opposite();
            if (SurfaceWires.canFit(world, from, toward)) {
                // Clicking an end that runs into a solid wall must never replace that wall.
                return new Addition(from, toward);
            }
            Direction straight = extension(world, from, at, contact);
            if (straight != null) {
                return installed == 0 ? null : new Addition(at, straight);
            }
            if ((source & SurfaceWires.bit(side)) == 0) {
                return null;
            }
            // Even when the next cell already contains the floor run, its missing corner
            // belongs to the wall strip that the player clicked.
            Direction bend = turn(world, from, source, contact);
            if (bend == null || installed != 0 && (installed & SurfaceWires.bit(bend)) == 0) {
                return null;
            }
            return new Addition(from, bend);
        }
        if (installed != 0) {
            return new Addition(at, side);
        }
        if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) || !SurfaceWires.canFit(world, at, side)) {
            return null;
        }
        // Aiming at the outer quarter of the next tread beside a perpendicular wire fits the
        // missing corner first. A second click places the next block normally. Never buy both.
        Direction edge = nearest(contact, d -> {
            if (d.axis() == side.axis() || along(contact, d) <= .25) {
                return false;
            }
            var cell = new Vector3i(at).add(d.dx, d.dy, d.dz);
            int faces = SurfaceWires.fitted(world, cell.x, cell.y, cell.z);
            return (faces & SurfaceWires.bit(d)) != 0 && (faces & SurfaceWires.bit(side)) == 0
                && SurfaceWires.canFit(world, cell, side);
        });
        return edge == null ? null : new Addition(new Vector3i(at).add(edge.dx, edge.dy, edge.dz), side);
    }

    // BlockHit reports zero offsets when the ray misses. A wire never covers the cell centre.
    static boolean hasContact(@Nullable BlockHit hit) {
        return hit != null && (hit.x() != 0 || hit.y() != 0 || hit.z() != 0);
    }

    private static double along(BlockHit hit, Direction d) {
        return hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
    }

    /** Do not pick a random wall when the player aims exactly between two choices. */
    @Nullable
    private static Direction nearest(BlockHit hit, Predicate<Direction> eligible) {
        Direction best = null;
        double closest = Double.NEGATIVE_INFINITY;
        for (Direction d : Direction.ALL) {
            double score = along(hit, d);
            if (score < closest - 1e-6 || !eligible.test(d)) {
                continue;
            }
            if (score > closest + 1e-6) {
                closest = score;
                best = d;
            } else {
                best = null;
            }
        }
        return best;
    }

    @Nullable
    private static Direction turn(World world, Vector3i cell, int installed, BlockHit hit) {
        Direction touched = WrenchInteraction.nearestEnd(hit, d -> (installed & SurfaceWires.bit(d)) != 0);
        if (touched == null) {
            return null;
        }
        // A centred click can use the only backing. Beyond one texel, keep the aimed edge
        // even if it is occupied or its backing went away. Never charge for a different face.
        return nearest(hit, d -> d.axis() != touched.axis()
            && (along(hit, d) > 1.0 / 32 || SurfaceWires.canFit(world, cell, d)));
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
