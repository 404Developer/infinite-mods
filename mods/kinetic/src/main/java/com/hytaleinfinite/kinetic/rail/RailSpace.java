package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Clearance checks for controls, chairs, passengers and the platform alongside them. */
final class RailSpace {
    private static final double FLUSH = 1e-7;

    private RailSpace() {}

    static boolean fits(Train train, long pos, Wagon wagon, WagonBody.Part part, boolean headroom,
                        @Nullable Ref<EntityStore> applicant) {
        if (headroom && !RailRiders.isChair(part.id())) return false;
        var parts = new java.util.ArrayList<WagonBody.Part>();
        parts.add(part);
        if (headroom) parts.add(above(part));
        var body = new WagonBody(wagon.body == null ? wagon.out : wagon.body.forward(), parts, new int[0], 0);
        var cells = new LongOpenHashSet();
        var world = train.world();
        var pose = wagon.body == null ? WagonPose.at(world, pos, wagon) : WagonPose.loadedBody(world, pos, wagon);
        if (pose == null || !WagonClearance.sweep(cells, body, 1, pose, pose)) return false;
        RailContacts.Person passenger = null;
        if (headroom) {
            // The chair tilts, but the occupant stays upright. A crouched boarding
            // request still needs room to sit up. Other passengers keep their space.
            var center = wagon.body == null ? pose.center(part.dx(), part.dy(), part.dz(), body.forward())
                : new RailSeat(part.id(), part).on(wagon, pose).center();
            double y = center.y - .5 * Math.cos(pose.pitch());
            var actor = applicant == null ? null : RailContacts.Person.at(applicant);
            double rx = actor == null ? .3 : Math.max(.3, actor.halfX());
            double rz = actor == null ? .3 : Math.max(.3, actor.halfZ());
            double height = actor == null ? 2 : Math.max(2, actor.top() - actor.bottom());
            passenger = new RailContacts.Person(center.x, center.z, rx, rz, y, y + height);
            if (wagon.body != null && (passenger.blockedByFixture(world, wagon, pose, part)
                    || passenger.blockedByDeck(wagon.body, pose))) return false;
        }
        var own = WagonClearance.own(train);
        if (!open(world, own, cells) || Railways.intersects(world, own, cells)) return false;
        // A person standing behind the switches can fit the panel without stepping off
        // the train. A body intersecting the desk, base or any key still prevents fitting.
        var controls = wagon.body == null && RailSeat.CAB.equals(part.id())
            ? RailPlatformShape.fitting(part.id(), wagon.reversed) : null;
        for (long cell : cells) {
            var low = new Vector3d(x(cell), y(cell), z(cell));
            for (var ref : touching(world, low, new Vector3d(low).add(1, 1, 1))) {
                if (passenger != null) {
                    // A rotating seat and a walker in the next aisle can share a grid cell.
                    if (!ref.equals(applicant) && passenger.overlaps(RailContacts.Person.at(ref))) return false;
                    continue;
                }
                if (allowed(train, applicant, ref)) continue;
                if (controls == null || !controls.hasControls
                    || RailContacts.Person.at(ref).touchesControls(controls, pose, pose)) return false;
            }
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
        if (ref.equals(applicant)) return true;
        if (train != null) {
            for (var car : train.cars()) {
                if (!car.wagon().spacer && RailRiders.occupant(train.world(), car.wagon(), ref)) return true;
            }
        }
        return false;
    }

    private record Section(BlockSection blocks, @Nullable FluidSection fluids) {}

    /** One loaded-section lookup per section, one test per distinct cell for the whole consist.
     * Entity clearance is handled separately so a large coach never scans the players per block. */
    static boolean open(World world, LongSet own, LongSet cells) {
        return open(world, own, cells, null);
    }

    /** A non-null protected set lets the rest of a travelling load cross scenery. Section
     * availability, moving assemblies and the independent train intersection test still apply. */
    static boolean open(World world, LongSet own, LongSet cells, @Nullable LongSet protectedCells) {
        if (!world.isInThread()) return false;
        var sections = new Long2ObjectOpenHashMap<Section>();
        var store = world.getChunkStore().getStore();
        var networks = KineticNetworks.of(world);
        for (long cell : cells) {
            int x = x(cell), y = y(cell), z = z(cell);
            if (y < 0 || networks.isSwept(x, y, z)) return false;
            long key = pack(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
            Section section = sections.get(key);
            if (section == null) {
                var ref = Blocks.sectionRef(world, x, y, z);
                if (ref == null) return false;
                var blocks = store.getComponent(ref, BlockSection.getComponentType());
                if (blocks == null) return false;
                section = new Section(blocks, store.getComponent(ref, FluidSection.getComponentType()));
                sections.put(key, section);
            }
            if (protectedCells != null && !protectedCells.contains(cell)) continue;
            if (section.fluids != null && section.fluids.getFluidId(x, y, z) != Fluid.EMPTY_ID
                    && !Fluids.isWater(section.fluids.getFluid(x, y, z)) && Fluids.fluid(world, x, y, z) != null
                || section.blocks.getFiller(x, y, z) != FillerBlockUtil.NO_FILLER
                || Assemblies.base(world, cell) != cell || Assemblies.parts(world, cell).length != 0) return false;
            if (section.blocks.get(x, y, z) == BlockType.EMPTY_ID) continue;
            // A pitched floor can touch the rail cell on a grade. The rail is
            // never a free pass through another car or a bridge above the load.
            var rail = Railways.at(world, cell);
            if (rail == null || !own.contains(cell) && (rail.occupied() || cells.contains(offset(cell, Direction.DOWN)))) {
                return false;
            }
        }
        return true;
    }

    /** Stationary interactions still require strict clearance for everyone except the applicant or a passenger. */
    static boolean clear(World world, long cell, @Nullable Train train, @Nullable Ref<EntityStore> applicant) {
        if (BlockMotion.openWater(world, cell)) return true;
        if (applicant == null && (train == null || !RailDispatch.aboard(train))) return false;
        int x = x(cell), y = y(cell), z = z(cell);
        var liquid = Fluids.fluid(world, x, y, z);
        if (Blocks.type(world, x, y, z) != BlockType.EMPTY || liquid != null && !Fluids.isWater(liquid)) return false;
        var low = new Vector3d(x, y, z);
        var high = new Vector3d(x + 1, y + 1, z + 1);
        var inside = touching(world, low, high);
        for (var ref : inside) {
            if (!allowed(train, applicant, ref)) return false;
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
        var rail = ride.wagon == null ? null : Railways.at(world, ride.pos);
        boolean wide = rail != null && rail.broad();
        boolean moving = ride.wagon != null && (ride.wagon.phase != 0 || !ride.wagon.parked);
        if (moving) {
            if (rail == null || rail.car != ride.wagon) return null;
            var deck = aisle(world, ride, rail);
            if (deck != null) return deck;
        }
        var chassis = moving ? WagonPose.at(world, ride.pos, ride.wagon) : null;
        var body = ride.wagon == null || ride.wagon.body == null ? null
            : WagonPose.loadedBody(world, ride.pos, ride.wagon);
        if (ride.wagon != null && ride.wagon.body != null && body == null) return null;
        for (var side : Direction.ALL) {
            if (side.dy != 0) continue;
            // On a freeform bend the next raster cell can point across the moving coach.
            // Step across its actual tangent so the next car cannot run into the rider.
            if (moving && Math.abs(side.dx * chassis.dx() + side.dz * chassis.dz()) > Math.sqrt(.5) + FLUSH) continue;
            int px = x + side.dx, pz = z + side.dz;
            if (wide) {
                // A one-cell step off the centre line is still inside the wide
                // running gear. Check the passage before moving to the platform.
                if (!moving && side.axis() == ride.wagon.out.axis() || !BlockMotion.clear(world, pack(px, y, pz))
                        || !BlockMotion.clear(world, pack(px, y + 1, pz))) continue;
                px += side.dx;
                pz += side.dz;
            }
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
                // An empty world block can contain a control, tool, or another car.
                if (body != null && blockedPassage(world, ride, body, at)) continue;
                if (moving && Railways.intersects(world, LongSet.of(ride.pos), LongSet.of(feet, head))) continue;
                double score = at.distanceSquared(ride.pose.feet());
                if (ride.wagon != null && side.axis() == ride.wagon.out.axis()) score += 3;
                if (score < best) {
                    best = score;
                    destination = at;
                }
            }
        }
        return destination != null || rail == null || moving ? destination : aisle(world, ride, rail);
    }

    private static boolean blockedPassage(World world, RailRide ride, WagonPose body, Vector3d at) {
        var from = ride.pose.feet();
        var actor = RailContacts.Person.at(ride.rider);
        double rx = Math.max(.3, actor.halfX()), rz = Math.max(.3, actor.halfZ());
        double height = Math.max(2, actor.top() - actor.bottom());
        var passage = new RailContacts.Person((from.x + at.x) * .5, (from.z + at.z) * .5,
            Math.abs(from.x - at.x) * .5 + rx, Math.abs(from.z - at.z) * .5 + rz,
            Math.min(from.y, at.y), Math.max(from.y, at.y) + height);
        if (passage.blockedByFixture(world, ride.wagon, body, ride.seat.part())) return true;
        // The rail traffic query excludes this wagon. A glued wall or roof still
        // blocks the way. Allow a step down past the edge of the chair's floor.
        var upper = new RailContacts.Person(passage.x(), passage.z(), passage.halfX(), passage.halfZ(),
            Math.max(from.y, at.y), passage.top());
        var landing = new RailContacts.Person(at.x, at.z, rx, rz, at.y, at.y + height);
        return upper.blockedByDeck(ride.wagon.body, body) || landing.blockedByDeck(ride.wagon.body, body);
    }

    /** A released passenger needs room beside the chair before it becomes solid again.
     * Use the current pose and a live contact, including a bare broad underframe. */
    @Nullable
    private static Vector3d aisle(World world, RailRide ride, Rail rail) {
        var wagon = ride.wagon;
        var chair = ride.seat.part();
        if (wagon == null || rail.car != wagon || wagon.spacer || !ride.seat.installed(wagon)) return null;
        boolean fitted = chair == null;
        if (fitted) {
            if (!rail.broad()) return null;
            chair = RailSeat.ridingPosition(wagon);
        } else if (wagon.body == null || wagon.body.standing != 0) return null;
        var forward = fitted ? Direction.SOUTH : wagon.body.forward();
        var body = WagonPose.loadedBody(world, ride.pos, wagon);
        if (body == null || ride.pose.center().distanceSquared(
                body.center(chair.dx(), chair.dy(), chair.dz(), forward)) > 1) return null;
        var floor = RailPlatforms.liveFloor(world, wagon, rail.gauge());
        if (floor.isEmpty() || !fitted && floor.size() == 1) return null;
        var frame = new WagonClearance.Frame(WagonPose.at(world, ride.pos, wagon), body);
        var boxes = RailPlatforms.localBoxes(wagon, rail.gauge());
        var actor = RailContacts.Person.at(ride.rider);
        double rx = Math.max(.3, actor.halfX()), rz = Math.max(.3, actor.halfZ());
        double height = Math.max(2, actor.top() - actor.bottom());
        double across = rx * Math.abs(body.dz()) + rz * Math.abs(body.dx());
        double along = rx * Math.abs(body.dx()) + rz * Math.abs(body.dz());
        double rise = Math.abs(Math.tan(body.pitch())) * along;
        var start = ride.pose.feet();
        var own = LongSet.of(ride.pos);
        var track = own;
        if (fitted && wagon.length > 1) {
            var train = Train.find(world, ride.pos, rail);
            if (train == null) return null;
            track = WagonClearance.own(train);
        }
        var cells = new LongOpenHashSet();
        var support = fitted ? RailContacts.Support.CHASSIS : RailContacts.Support.BODY;
        for (var side : Direction.ALL) {
            if (side.dy != 0) continue;
            double x = chair.dx() + side.dx, z = chair.dz() + side.dz, y = chair.dy();
            if (fitted) {
                var deck = floor.getFirst();
                // Keep the entire footprint on the metal. The short narrow frames
                // cannot fit someone alongside the seat and need a station instead.
                x = side.dx * Math.min(1, deck.max.x - across);
                z = side.dz * Math.min(1, deck.max.z - along / Math.cos(body.pitch()));
                if (x * side.dx + z * side.dz <= FLUSH) continue;
                y = deck.max.y;
            }
            var under = body.center(x, y - 1, z, forward);
            if (!WagonDisplays.loaded(world, under, null)) continue;
            var at = body.center(x, y - .5, z, forward).add(0, rise, 0);
            var standing = new RailContacts.Person(at.x, at.z, rx, rz, at.y, at.y + height);
            // Require real deck support and reject a neighbouring panel, chair or ceiling.
            if (standing.support(frame, floor) != support || standing.support(frame, boxes) != support) continue;
            var low = new Vector3d(start).min(at).sub(rx, 0, rz);
            var high = new Vector3d(start).max(at).add(rx, height, rz);
            cells.clear();
            if (!WagonClearance.volume(cells, low.x + FLUSH, low.y + FLUSH, low.z + FLUSH,
                    high.x - FLUSH, high.y - FLUSH, high.z - FLUSH)
                || !open(world, track, cells) || Railways.intersects(world, own, cells)) continue;
            if (touching(world, low, high).stream().allMatch(ref -> ref.equals(ride.rider))) return at;
        }
        return null;
    }
}
