package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Face positions from the actual carrier pose, including cells swept between two fast samples. */
public final class MovingContacts {
    private static final Map<World, MovingContacts> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());
    private final Long2ObjectOpenHashMap<long[]> hits = new Long2ObjectOpenHashMap<>();
    private final Long2LongOpenHashMap covered = new Long2LongOpenHashMap();

    record Path(double x, double y, double z, Direction face, long tick) {}

    static void prune(World world) {
        if (world.getTick() % 20 != 0) return;
        var grid = WORLDS.get(world);
        if (grid == null) return;
        long now = world.getTick();
        grid.covered.values().removeIf((long expires) -> expires <= now);
        grid.hits.values().removeIf(times -> {
            for (long until : times) if (until > now) return false;
            return true;
        });
    }

    public static void show(World world, long cell, Vector3dc center, @Nullable Quaterniondc rotation) {
        var contact = LinearDrive.at(world, cell);
        if (contact == null) return;
        var face = LinearMotion.facing(world, cell);
        var normal = new Vector3d(face.dx, face.dy, face.dz);
        if (rotation != null) normal.rotate(rotation);
        var grid = WORLDS.computeIfAbsent(world, ignored -> new MovingContacts());
        grid.covered.put(cell, world.getTick() + 2);
        contact.path = grid.trace(world, contact.path, center, normal);
    }

    public static void aboard(World world, MountedControl contact, Vector3dc center, Vector3dc normal) {
        var grid = WORLDS.computeIfAbsent(world, ignored -> new MovingContacts());
        contact.path = grid.trace(world, contact.path, center, normal);
    }

    @Nullable
    private Path trace(World world, @Nullable Path from, Vector3dc center, Vector3dc normal) {
        Direction face = null;
        for (var d : Direction.ALL) {
            if (normal.dot(d.dx, d.dy, d.dz) > .92) {
                face = d;
                break;
            }
        }
        if (face == null) return null;
        long now = world.getTick(), expiry = now + Math.max(2, (world.getTps() + 9) / 10);
        double x = center.x(), y = center.y(), z = center.z();
        if (from != null && from.face == face && from.tick == now - 1) {
            double distance = center.distance(from.x, from.y, from.z);
            if (distance > .45 && distance <= 5) {
                int intervals = (int) Math.ceil(distance / .45);
                for (int i = 1; i < intervals; i++) {
                    double t = (double) i / intervals;
                    touch(from.x + t * (x - from.x), from.y + t * (y - from.y), from.z + t * (z - from.z), face, expiry);
                }
            }
        }
        touch(x, y, z, face, expiry);
        return new Path(x, y, z, face, now);
    }

    private void touch(double x, double y, double z, Direction face, long expiry) {
        long cell = BlockPos.pack((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        hits.computeIfAbsent(cell, key -> new long[Direction.ALL.length])[face.ordinal()] = expiry;
    }

    static boolean touches(World world, long ahead, Direction normal, boolean solid, boolean placed) {
        var grid = WORLDS.get(world);
        if (grid == null) return placed;
        long now = world.getTick();
        if (placed && grid.covered.getOrDefault(ahead, Long.MIN_VALUE) <= now) return true;
        var times = grid.hits.get(ahead);
        if (times == null) return false;
        if (!solid) return times[normal.ordinal()] > now;
        for (long until : times) if (until > now) return true;
        return false;
    }
}
