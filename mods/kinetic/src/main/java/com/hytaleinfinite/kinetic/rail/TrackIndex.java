package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A loaded-track lookup shared by viewers on one world thread. Never requests a chunk. */
final class TrackIndex {
    private static final int RADIUS = 16;
    private static final int LIMIT = 128;
    private static final int[] PALETTE = {0x35dcff, 0xffae28, 0xc677ff, 0x78ed50, 0xf94b6f,
        0x3074ff, 0xffef53, 0x30efb1, 0xff70cd};
    private final Long2ObjectOpenHashMap<LongOpenHashSet> regions = new Long2ObjectOpenHashMap<>();

    private static long region(long pos) { return pack(x(pos) >> 4, y(pos) >> 4, z(pos) >> 4); }

    void add(long pos) {
        regions.computeIfAbsent(region(pos), ignored -> new LongOpenHashSet()).add(pos);
    }

    void remove(long pos) {
        var set = regions.get(region(pos));
        if (set != null && set.remove(pos) && set.isEmpty()) regions.remove(region(pos));
    }

    private record Point(long pos, double distance) {}

    private List<Point> nearby(Vector3d eye) {
        var points = new ArrayList<Point>();
        int cx = (int) Math.floor(eye.x) >> 4;
        int cy = (int) Math.floor(eye.y) >> 4;
        int cz = (int) Math.floor(eye.z) >> 4;
        for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) for (int k = -1; k <= 1; k++) {
            if (cy + j < 0) continue;
            var set = regions.get(pack(cx + i, cy + j, cz + k));
            if (set == null) continue;
            var it = set.iterator();
            while (it.hasNext()) {
                long pos = it.nextLong();
                double d = eye.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5);
                if (d <= RADIUS * RADIUS) points.add(new Point(pos, d));
            }
        }
        points.sort(Comparator.comparingDouble(Point::distance).thenComparingLong(Point::pos));
        var visible = points.subList(0, Math.min(LIMIT, points.size()));
        visible.sort(Comparator.comparingLong(Point::pos));
        return visible;
    }

    void showSections(World world, RailMap map) {
        if (world.getTick() % Math.max(1, world.getTps() / 4) != 0) return;
        map.beginView();
        if (regions.isEmpty()) return;
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid()) continue;
            var store = ref.getStore();
            var stack = InventoryComponent.getItemInHand(store, ref);
            if (ItemStack.isEmpty(stack)) continue;
            int gauge = -1;
            for (int i = 0; i < Railways.TRACKS.size(); i++) {
                if (Railways.TRACKS.get(i).get(Rail.SIGNAL).equals(stack.getItemId())) gauge = i;
            }
            if (gauge < 0) continue;
            map.view(store.getComponent(ref, Player.getComponentType()), gauge);
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) continue;
            var marks = sections(world, nearby(transform.getPosition()), gauge);
            var audience = List.of(ref);
            for (var mark : marks) {
                int rgb = mark.rgb();
                var color = new Color((byte) (rgb >> 16), (byte) (rgb >> 8), (byte) rgb);
                ParticleUtil.spawnParticleEffect("Kinetic_Rail_Section", mark.center(), 0, 0, 0,
                    mark.boundary() ? .48f : .86f, color, audience, store);
            }
        }
    }

    private record Mark(Vector3d center, int rgb, boolean boundary) {}

    /** Follow all physical legs at a junction. A stop or a signal ends the flood on either side. */
    private static List<Mark> sections(World world, List<Point> points, int gauge) {
        var pending = new Long2ObjectOpenHashMap<Rail>();
        var marks = new ArrayList<Mark>();
        for (var cell : points) {
            var rail = Railways.at(world, cell.pos());
            if (rail == null || rail.bedGauge() != gauge && rail.secondGauge() != gauge) continue;
            if (RailSections.boundary(rail)) marks.add(new Mark(center(cell.pos(), rail, gauge), 0xffffff, true));
            else pending.put(cell.pos(), rail);
        }
        var queue = new LongArrayFIFOQueue();
        int group = 0;
        for (var seed : points) {
            if (!pending.containsKey(seed.pos())) continue;
            int rgb = PALETTE[group++ % PALETTE.length];
            queue.enqueue(seed.pos());
            while (!queue.isEmpty()) {
                long pos = queue.dequeueLong();
                var rail = pending.remove(pos);
                if (rail == null) continue;
                marks.add(new Mark(center(pos, rail, gauge), rgb, false));
                var path = TrackPath.at(world, pos);
                for (var side : Direction.ALL) {
                    if (!path.touches(rail, side) || rail.gauge(side) != gauge) continue;
                    long next = RailGrade.step(world, pos, side);
                    if (pending.containsKey(next) && RailGrade.joins(world, pos, side, next)) queue.enqueue(next);
                }
            }
        }
        return marks;
    }

    private static Vector3d center(long pos, Rail rail, int gauge) {
        if (rail.flex() != null) {
            var pose = (rail.bedGauge() == gauge ? rail.flex() : rail.flex().other(pos)).sample(.5);
            return new Vector3d(pose.x(), pose.y() - .24, pose.z());
        }
        return new Vector3d(x(pos) + .5, y(pos) + (rail.shape() == Rail.RAMP ? .76 : .26), z(pos) + .5);
    }
}
