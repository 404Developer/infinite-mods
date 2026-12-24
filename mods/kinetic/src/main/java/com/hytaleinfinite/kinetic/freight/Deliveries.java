package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.freight.Freight.*;
import static com.hytaleinfinite.kinetic.freight.FreightSystem.*;

/** The flight is a display. Only the final successful handoff through the receiving port moves cargo. */
final class Deliveries {
    // The port finishes lifting its hood on the fourteenth animation frame.
    private static final int RELEASE = 14;
    private final ItemDisplays parcels = new ItemDisplays();

    void advance(World world, long[] positions) {
        long[] visible = new long[positions.length];
        int count = 0;
        for (long pos : positions) {
            Freight port = FreightSystem.at(world, pos);
            if (port == null || port.kind() != PORT || port.cargo.isEmpty()) {
                continue;
            }
            if (!port.paused() && port.retry == 0) {
                if (port.flight == 0) {
                    depart(world, pos, port);
                } else {
                    move(world, pos, port);
                }
            }
            if (port.flight > RELEASE && port.elapsed >= RELEASE && show(world, pos, port)) {
                visible[count++] = pos;
            }
        }
        parcels.keep(world, Arrays.copyOf(visible, count));
    }

    private static void depart(World world, long pos, Freight port) {
        ItemStack box = port.cargo.getFirst();
        String address = Parcel.destination(box);
        boolean found = false;
        int best = Integer.MAX_VALUE;
        long target = 0;
        for (long candidate : nearby(world, pos, POSTBOX)) {
            Freight post = FreightSystem.at(world, candidate);
            if (post == null) continue;
            int rank = Parcel.rank(post.destination(), address);
            if (rank < 0 || rank >= best) continue;
            found = true;
            if (post.paused() || post.cargo.size() >= MAIL_SLOTS) continue;
            target = candidate;
            best = rank;
            if (rank == 0) break;
        }
        Long remote = best == 0 ? null : PostOffice.of(world).remote(world, pos, address, best);
        if (remote != null) target = remote;
        if (best != Integer.MAX_VALUE || remote != null) {
            port.start();
            port.target = target;
            port.flight = STROKE + (int) Math.ceil(2 * Math.sqrt(distanceSquared(pos, target)));
            port.elapsed = 0;
            PostOffice.of(world).route(pos, port);
            changed(world, pos);
            sound(world, pos, "Shift");
            return;
        }
        port.retry = 12;
        port.blocked = found ? "Postbox full or paused" : "No matching postbox";
    }

    private static void move(World world, long pos, Freight port) {
        long target = port.target;
        boolean offline = !FreightSystem.loaded(world, target);
        String address = offline ? PostOffice.offlineAddress(world, target) : null;
        if (offline && address == null) {
            port.blocked = "Postbox unloaded";
            port.retry = 8;
            return;
        }
        ItemStack box = port.cargo.getFirst();
        Freight post = offline ? null : FreightSystem.at(world, target);
        if (post != null && post.kind() == POSTBOX) address = post.destination();
        if (address == null || !Parcel.matches(address, Parcel.destination(box))
            || distanceSquared(pos, target) > deliveryRange() * deliveryRange()) {
            // A demolished or re-addressed stop is no longer the destination. Look again from home.
            port.flight = port.elapsed = 0;
            port.target = 0;
            PostOffice.of(world).route(pos, port);
            port.blocked = "Route changed";
            port.retry = 8;
            changed(world, pos);
            return;
        }
        if (!PostOffice.receive(world, target, box, true)) {
            port.blocked = "Postbox full or paused";
            port.retry = 8;
            return;
        }
        if (port.elapsed < port.flight) {
            var next = point(pos, target, port.elapsed + 1, port.flight);
            if (port.elapsed + 1 >= RELEASE && !loaded(world, next) && !(offline && inside(next, target))) {
                port.blocked = "Route unloaded";
                port.retry = 8;
                return;
            }
            port.elapsed++;
            port.blocked = "";
            changed(world, pos);
        }
        if (port.elapsed >= port.flight) {
            if (PostOffice.receive(world, target, box, false)) {
                port.give(0, 1);
                PostOffice.of(world).route(pos, port);
                changed(world, pos);
            } else {
                port.blocked = "Delivery blocked";
                port.retry = 8;
            }
        }
    }

    private static Vector3d point(long pos, long target, int elapsed, int flight) {
        double t = (double) (elapsed - RELEASE) / (flight - RELEASE);
        double height = Math.min(6, 1 + Math.sqrt(distanceSquared(pos, target)) * .12);
        double lift = 1.02;
        // Keep the curve within the sections spanned by the endpoints. Even in a cubic
        // world, the extra section overhead may never load. Required route cells still pause.
        int high = Math.max(y(pos), y(target));
        double room = (ChunkUtil.chunkCoordinate(high) + 1.0) * ChunkUtil.SIZE - .5 - high;
        lift = Math.min(lift, room);
        height = Math.min(height, room - lift);
        return new Vector3d(x(pos) + .5 + t * (x(target) - x(pos)),
            y(pos) + lift + t * (y(target) - y(pos)) + 4 * height * t * (1 - t),
            z(pos) + .5 + t * (z(target) - z(pos)));
    }

    private static boolean inside(Vector3d point, long target) {
        return ChunkUtil.chunkCoordinate((int) Math.floor(point.x)) == ChunkUtil.chunkCoordinate(x(target))
            && ChunkUtil.chunkCoordinate((int) Math.floor(point.y)) == ChunkUtil.chunkCoordinate(y(target))
            && ChunkUtil.chunkCoordinate((int) Math.floor(point.z)) == ChunkUtil.chunkCoordinate(z(target));
    }

    private static boolean loaded(World world, Vector3d at) {
        return Blocks.sectionRef(world, (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)) != null;
    }

    private boolean show(World world, long pos, Freight port) {
        var at = point(pos, port.target, port.elapsed, port.flight);
        if (!loaded(world, at)) {
            return false;
        }
        float yaw = (float) Math.atan2(x(port.target) - x(pos), z(port.target) - z(pos));
        float tilt = (float) (.28 * Math.sin(2 * Math.PI * (port.elapsed - RELEASE) / (port.flight - RELEASE)));
        parcels.show(world, pos, new ItemDisplays.Shown(port.cargo.getFirst(), at, yaw, tilt, 1.25f));
        return true;
    }
}
