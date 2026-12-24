package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.machine.RefineryTaint;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/** Spread large terrain edits over world ticks. Never force a chunk load or erase an inventory. */
public final class BlastWave {
    private static final WorldCache<ArrayDeque<BlastWave>> ACTIVE = new WorldCache<>();
    public static final int MAX_RADIUS = 20;
    private static final int SEARCH_RADIUS = MAX_RADIUS + FissionFront.CORE + FissionFront.RIM;
    private static final int SCAN_BUDGET = 1_536;
    private static final int BREAK_BUDGET = 192;
    private record Cell(int x, int y, int z, int distance2) {}
    private static final Cell[] SPHERE = cells(SEARCH_RADIUS, false);
    private static final Cell[] EDGE = cells(8, true);
    private final Cell[] cells;
    private final int x, y, z, limit;
    private final Guard guard;
    @Nullable private final FissionFront front;
    @Nullable private final RefineryTaint refineries;
    private int cursor;

    @FunctionalInterface
    public interface Guard {
        boolean allowed(World world, int x, int y, int z, BlockType block);
    }

    private BlastWave(long pos, int radius, Guard guard, @Nullable FissionFront front, @Nullable RefineryTaint refineries) {
        x = BlockPos.x(pos);
        y = BlockPos.y(pos);
        z = BlockPos.z(pos);
        cells = front != null && front.scatter() ? EDGE : SPHERE;
        limit = cells == EDGE ? Integer.MAX_VALUE : radius * radius;
        this.guard = guard;
        this.front = front;
        this.refineries = refineries;
        // Only a travelling front edits its own centre. Other sources already consumed their block.
        cursor = front != null && front.travelling() ? 0 : 1;
    }

    private static Cell[] cells(int extent, boolean cube) {
        var cells = new ArrayList<Cell>();
        for (int x = -extent; x <= extent; x++)
            for (int y = -extent; y <= extent; y++)
                for (int z = -extent; z <= extent; z++) {
                    int d = x*x + y*y + z*z;
                    if (cube || d <= extent * extent) cells.add(new Cell(x, y, z, d));
                }
        cells.sort(Comparator.comparingInt(Cell::distance2));
        return cells.toArray(Cell[]::new);
    }

    /** The last front can travel the sum of radii 2 through size - 1, plus its radius and rim. */
    public static int extendedReach(int size) {
        int r = Math.clamp(size, 2, MAX_RADIUS);
        return r * (r - 1) / 2 + 1 + FissionFront.RIM;
    }

    static boolean permits(World world, int x, int y, int z, BlockType block, @Nullable UUID actor, Kind kind, String product) {
        return !MachinePermissions.registered() || MachinePermissions.check(new MachinePermissions.Contact(world,
            actor, x, y, z, Direction.DOWN, kind, "Circuitry_Fission", block, ItemStack.EMPTY, product))
            != MachinePermissions.Decision.DENY;
    }

    public static boolean mayOperate(World world, int x, int y, int z, UUID actor, boolean destructive) {
        var block = Blocks.type(world, x, y, z);
        return block != null && permits(world, x, y, z, block, actor, Kind.USE, "")
            && (!destructive || permits(world, x, y, z, block, actor, Kind.BREAK, "") && allowed(world, x, y, z, block));
    }

    static boolean allowed(World world, int x, int y, int z, BlockType block) {
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(block) || BlockBreaking.hardness(block) < 0)
            return false;
        // A single hit can remove an entire machine. Check every occupied space, including other chunks.
        for (long space : Blocks.spaces(world, x, y, z)) {
            int cx = BlockPos.x(space), cy = BlockPos.y(space), cz = BlockPos.z(space);
            var cell = Blocks.type(world, cx, cy, cz);
            if (cell == null || cell.isUnknown() || !rules.isBlockBreakingAllowed(cell)
                    || !permits(world, cx, cy, cz, cell, null, Kind.BREAK, "")) return false;
        }
        return Blocks.type(world, x, y, z) == block;
    }

    static void enqueue(World world, FissionFront front) {
        ACTIVE.computeIfAbsent(world, w -> new ArrayDeque<>()).addLast(
            new BlastWave(front.center(), front.radius() + FissionFront.RIM, BlastWave::allowed, front, front.refineries()));
    }

    /** Check protection at the actual time of each edit, including waves that span multiple ticks. */
    public static void start(World world, long pos, int radius, Guard guard) {
        start(world, pos, radius, guard, null);
    }

    static void start(World world, long pos, int radius, Guard guard, @Nullable RefineryTaint refineries) {
        ACTIVE.computeIfAbsent(world, w -> new ArrayDeque<>()).addLast(
            new BlastWave(pos, Math.clamp(radius, 0, MAX_RADIUS), java.util.Objects.requireNonNull(guard), null, refineries));
    }

    static void tick(World world) {
        var queue = ACTIVE.get(world);
        if (queue == null || queue.isEmpty()) return;
        int remaining = BREAK_BUDGET;
        for (int count = 0; count < SCAN_BUDGET && remaining > 0 && !queue.isEmpty(); count++) {
            var wave = queue.getFirst();
            if (wave.cursor == wave.cells.length || wave.cells[wave.cursor].distance2 > wave.limit) {
                queue.removeFirst();
                if (wave.front != null) wave.front.advance(world);
                continue;
            }
            if (wave.cursor == 0 && !wave.front.scatter()) wave.front.shock(world);
            var step = wave.cells[wave.cursor++];
            int x = wave.x + step.x, y = wave.y + step.y, z = wave.z + step.z;
            if (y < 1 || y >= ChunkUtil.HEIGHT || wave.front != null && !wave.front.inRange(x, y, z)) continue;
            var block = Blocks.type(world, x, y, z);
            if (block == null || block.isUnknown() || Blocks.isClear(block)
                    && (wave.front == null || !FissionFront.foliage(block.getId()))
                    || Blocks.origin(world, x, y, z) != BlockPos.pack(x, y, z)) continue;
            var contact = wave.refineries == null || block.getBlockEntity() == null ? null
                : wave.refineries.contact(world, x, y, z, block);
            if (!wave.guard.allowed(world, x, y, z, block)) continue;
            remaining--;
            if (wave.front != null && wave.front.intercept(world, x, y, z, block, step.distance2)) continue;
            if (contact != null && contact.getAsBoolean()) continue;
            if (block.getBlockEntity() != null || block.getBench() != null || BlockModule.getBlockEntity(world, x, y, z) != null
                    || ThreadLocalRandom.current().nextInt(20) == 0) {
                BlockBreaking.shatter(world, x, y, z);
            } else {
                Blocks.place(world, x, y, z, "air", Direction.UP);
            }
        }
        // Let other detonations make progress even if a large front spans many ticks.
        if (queue.size() > 1) queue.addLast(queue.removeFirst());
    }
}
