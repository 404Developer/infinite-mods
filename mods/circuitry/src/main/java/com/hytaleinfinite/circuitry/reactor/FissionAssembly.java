package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import java.util.ArrayDeque;
import org.joml.Vector3d;

/** A mechanical wave over the outside of a closed plant. No changes to the simulated core or its timing. */
final class FissionAssembly {
    private static final WorldCache<Work> QUEUES = new WorldCache<>();
    private static final int BUDGET = 256;
    private static final double RISE_SECONDS = 1.5, SEAT_SECONDS = 1.5; // 84 frames plus a little slack
    private final long panel;
    private final int x, y, z, width, depth, height, plane, rim, total;
    private int cursor;
    private double elapsed;
    private boolean moving, busy, removed;

    FissionAssembly(World world, long panel, FissionGrid grid, boolean animate) {
        this.panel = panel;
        x = BlockPos.x(grid.origin());
        y = BlockPos.y(grid.origin());
        z = BlockPos.z(grid.origin());
        width = grid.width() + 2;
        depth = grid.depth() + 2;
        height = grid.height() + 2;
        plane = width * depth;
        rim = 2 * (width + depth - 2);
        total = 2 * plane + rim * (height - 2);
        moving = animate;
        enqueue(world);
    }

    private void enqueue(World world) {
        busy = true;
        QUEUES.computeIfAbsent(world, ignored -> new Work()).active.addLast(this);
    }

    boolean busy() { return busy; }

    void ignite(World world) {
        if (removed || busy) return;
        cursor = 0;
        elapsed = 0;
        moving = true;
        enqueue(world);
    }

    void detach(World world) {
        if (removed) return;
        removed = true;
        moving = false;
        cursor = 0;
        QUEUES.computeIfAbsent(world, ignored -> new Work()).retired.addLast(this);
    }

    private static final class Work {
        final ArrayDeque<FissionAssembly> retired = new ArrayDeque<>();
        final ArrayDeque<FissionAssembly> active = new ArrayDeque<>();
    }

    static void tick(World world) {
        var jobs = QUEUES.get(world);
        if (jobs == null) return;
        int budget = BUDGET;
        // Restore an old shell before mounting any replacement that might reuse the same blocks.
        while (budget > 0 && !jobs.retired.isEmpty()) {
            var job = jobs.retired.peekFirst();
            budget -= job.scan(world, job.total, budget);
            if (job.cursor == job.total) jobs.retired.removeFirst();
        }
        for (int i = jobs.active.size(); i > 0 && budget > 0; i--) {
            var job = jobs.active.removeFirst();
            if (job.removed) continue;
            budget -= job.advance(world, Math.min(budget, BUDGET / 2));
            if (job.busy) jobs.active.addLast(job);
        }
    }

    private int advance(World world, int budget) {
        if (moving) {
            double time = elapsed;
            elapsed += 1.0 / Math.max(1, world.getTps());
            if (cursor < total) {
                if (cursor == 0) vent(world, false);
                int layers = (int) (time * (height - 1) / RISE_SECONDS);
                int limit = layers >= height - 1 ? total : plane + layers * rim;
                int used = scan(world, limit, budget);
                if (cursor == total) {
                    vent(world, true);
                    elapsed = 0;
                }
                return used;
            }
            if (time < SEAT_SECONDS) return 0;
            moving = false;
            cursor = 0;
        }
        int used = scan(world, total, budget);
        if (cursor == total) busy = false;
        return used;
    }

    /** Walk only the two solid caps and the intervening perimeter rings, including each corner once. */
    private int scan(World world, int limit, int budget) {
        int first = cursor;
        while (cursor < limit && cursor - first < budget) {
            int i = cursor++;
            if (i < plane || i >= total - plane) {
                int cell = i < plane ? i : i - (total - plane);
                show(world, cell % width, i < plane ? 0 : height - 1, cell / width, moving);
            } else {
                int layer = (i - plane) / rim + 1;
                int side = (i - plane) % rim;
                if (side < 2 * width) show(world, side % width, layer, side < width ? 0 : depth - 1, moving);
                else show(world, (side & 1) == 0 ? 0 : width - 1, layer, 1 + (side - 2 * width) / 2, moving);
            }
        }
        return cursor - first;
    }

    void refit(World world, long pos) {
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        show(world, bx-x, by-y, bz-z, Blocks.state(world, bx, by, bz).startsWith("Unfold"));
    }

    private void show(World world, int dx, int dy, int dz, boolean unfold) {
        int bx = x + dx, by = y + dy, bz = z + dz;
        var base = Blocks.withoutState(Blocks.type(world, bx, by, bz));
        if (base == null) return;
        Part part = Part.identify(base.getId());
        if (part == null || !part.shell() || part == Part.PANEL) return;
        String state = unfold ? "Unfold" : Blocks.DEFAULT_STATE;
        if (!removed && part == Part.WINDOW) {
            // A corner can face two or three directions. Leave its all-sided frame in place.
            Direction face = Direction.of(dx == 0 ? -1 : dx == width - 1 ? 1 : 0,
                dy == 0 ? -1 : dy == height - 1 ? 1 : 0, dz == 0 ? -1 : dz == depth - 1 ? 1 : 0);
            if (face != null) {
                Direction local = face.toLocal(Blocks.rotation(world, bx, by, bz));
                state = (unfold ? "Unfold" : "Mounted") + suffix(local);
            }
        }
        Blocks.setState(world, bx, by, bz, state);
    }

    static String suffix(Direction face) {
        return switch (face) {
            case EAST -> "East";
            case WEST -> "West";
            case NORTH -> "North";
            case SOUTH -> "South";
            case UP -> "Up";
            case DOWN -> "Down";
        };
    }

    private void vent(World world, boolean top) {
        if (world.getPlayerRefs().isEmpty()) return;
        var store = world.getEntityStore().getStore();
        if (!top) {
            int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Unfold_Large", -1);
            if (sound >= 0) SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, BlockPos.x(panel) + .5,
                BlockPos.y(panel) + .5, BlockPos.z(panel) + .5, store);
        }
        for (int i = 0; i < 4; i++) {
            var at = new Vector3d(x + ((i & 1) == 0 ? -.05 : width + .05), y + (top ? height : .65),
                z + ((i & 2) == 0 ? -.05 : depth + .05));
            ParticleUtil.spawnParticleEffect("Circuitry_Unfold_Steam", at, store);
        }
    }
}
