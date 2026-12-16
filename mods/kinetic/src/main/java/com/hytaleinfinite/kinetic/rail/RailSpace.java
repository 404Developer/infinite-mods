package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Clearance checks for the physical seat, the rider above it and the platform alongside it. */
final class RailSpace {
    private RailSpace() {}

    static boolean fits(Train train, long pos, Wagon wagon, WagonBody.Part part, boolean headroom,
                        @Nullable Ref<EntityStore> applicant) {
        var parts = new java.util.ArrayList<WagonBody.Part>();
        parts.add(part);
        if (headroom) parts.add(above(part));
        var body = new WagonBody(wagon.body == null ? wagon.out : wagon.body.forward(), parts, new int[0], 0);
        var cells = new LongOpenHashSet();
        if (!WagonClearance.span(cells, body, pos, wagon.in, wagon.out, wagon.phase, wagon.phase)) return false;
        var world = train.world();
        long lead = train.head().pos();
        if (Railways.intersects(world, lead, train.tail() == null ? lead : train.tail().pos(), cells)) return false;
        for (long cell : cells) {
            if (swept(world, cell) || !clear(world, cell, train, applicant)) return false;
        }
        return true;
    }

    static WagonBody.Part above(WagonBody.Part seat) {
        return new WagonBody.Part(seat.dx(), seat.dy() + 1, seat.dz(), seat.id(), seat.rotation(), seat.item());
    }

    private static boolean swept(World world, long cell) {
        return KineticNetworks.of(world).isSwept(x(cell), y(cell), z(cell));
    }

    static boolean allowed(@Nullable Train train, @Nullable Ref<EntityStore> applicant, Ref<EntityStore> ref) {
        return ref.equals(applicant) || train != null && (RailRiders.occupant(train.world(), train.head().wagon(), ref)
            || train.tail() != null && RailRiders.occupant(train.world(), train.tail().wagon(), ref));
    }

    /** Seating requests must never borrow a walker's permission to travel. */
    static boolean clear(World world, long cell, @Nullable Train train, @Nullable Ref<EntityStore> applicant) {
        return clear(world, cell, train, applicant, Set.of());
    }

    static boolean clear(World world, long cell, @Nullable Train train, @Nullable Ref<EntityStore> applicant,
                         Set<Ref<EntityStore>> walkers) {
        if (BlockMotion.clear(world, cell)) return true;
        if (walkers.isEmpty() && applicant == null && (train == null || !RailDispatch.aboard(train))) return false;
        int x = x(cell), y = y(cell), z = z(cell);
        if (Blocks.type(world, x, y, z) != BlockType.EMPTY || Fluids.fluid(world, x, y, z) != null) return false;
        var low = new Vector3d(x, y, z);
        var high = new Vector3d(x + 1, y + 1, z + 1);
        var inside = touching(world, low, high);
        for (var ref : inside) {
            if (!walkers.contains(ref) && !allowed(train, applicant, ref)) return false;
        }
        return !inside.isEmpty();
    }

    /** Include players teleported since the last update of the spatial index. */
    static Set<Ref<EntityStore>> touching(World world, Vector3d low, Vector3d high) {
        var inside = new LinkedHashSet<>(Creatures.touching(world, low, high));
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store && Creatures.isIn(store, ref, low, high)) {
                inside.add(ref);
            }
        }
        return inside;
    }

    /** Prefer the nearest platform across the track. Never send a player through a wall or into the void. */
    @Nullable
    static Vector3d exit(World world, RailRide ride) {
        var center = ride.pose.center();
        int x = (int) Math.floor(center.x), y = (int) Math.floor(center.y), z = (int) Math.floor(center.z);
        double best = Double.POSITIVE_INFINITY;
        Vector3d destination = null;
        for (var side : Direction.ALL) {
            if (side.dy != 0) continue;
            int px = x + side.dx, pz = z + side.dz;
            for (int py = y - 1; py <= y + 1; py++) {
                var floor = Blocks.type(world, px, py - 1, pz);
                if (floor == null || floor.isUnknown() || !floor.isCubeDrawType()
                    || floor.getMaterial() != BlockMaterial.Solid) continue;
                long feet = pack(px, py, pz), head = offset(feet, Direction.UP);
                if (swept(world, feet) || swept(world, head) || !BlockMotion.clear(world, feet)
                    || !BlockMotion.clear(world, head)) continue;
                if (py < y && !BlockMotion.clear(world, pack(px, y + 1, pz))) continue;
                if (py > y && !BlockMotion.clear(world, pack(x, y + 2, z))) continue;
                var at = new Vector3d(px + .5, py, pz + .5);
                double score = at.distanceSquared(ride.pose.feet());
                if (ride.wagon != null && side.axis() == ride.wagon.out.axis()) score += 3;
                if (score < best) {
                    best = score;
                    destination = at;
                }
            }
        }
        return destination;
    }
}
