package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Measurements in 32nds of a block. The menu, quick transfers and physical labels share this layout. */
final class Fronts {
    record Target(int part, boolean pull) {}
    record Piece(String key, boolean item, Vector3d at, float yaw, float pitch, float roll, float scale) {}
    private final Map<Integer, Piece> pieces = new HashMap<>();
    private final long pos;
    private final Direction front, across, vertical;
    private final float yaw, pitch, roll;

    private Fronts(long pos, RotationTuple pose) {
        this.pos = pos;
        front = Direction.SOUTH.toWorld(pose);
        across = Direction.EAST.toWorld(pose);
        vertical = Direction.UP.toWorld(pose);
        yaw = (float) pose.yaw().getRadians();
        pitch = (float) pose.pitch().getRadians();
        roll = (float) pose.roll().getRadians();
    }

    static int aimed(PlayerRef player, Vector3i pos, Wall wall) {
        return aimed(player, pos, wall.world, wall.root.spec().compartments());
    }

    static int aimed(PlayerRef player, Vector3i pos, World world, int cells) {
        var target = cells < 2 ? null : hit(player, pos, world, cells);
        return target == null ? 0 : target.part;
    }

    static Target hit(PlayerRef player, Vector3i pos, World world, int cells) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return null;
        return target(BlockHit.of(world, ref.getStore(), ref, pos), Blocks.rotation(world, pos.x, pos.y, pos.z), cells);
    }

    private static boolean wide(int n, int i) { return n == 1 || n == 3 && i == 2; }
    private static int centre(int n, int i) { return wide(n, i) ? 0 : i % 2 == 0 ? 7 : -7; }
    private static int pull(int n, int i) { return n < 3 || i >= 2 ? 5 : 19; }

    private static double along(BlockHit hit, Direction axis) {
        return hit.x() * axis.dx + hit.y() * axis.dy + hit.z() * axis.dz;
    }

    static Target target(BlockHit hit, RotationTuple pose, int n) {
        if (hit == null || n < 1 || n > 4) return null;
        var face = Direction.SOUTH.toWorld(pose);
        var side = Direction.EAST.toWorld(pose);
        // BlockHit falls back to the centre on a miss. A fallback must never transfer an item.
        if (hit.face() != face || along(hit, face) < .49) return null;
        double along = 32 * along(hit, side);
        double up = 16 + 32 * along(hit, Direction.UP.toWorld(pose));
        int col = n > 1 && along < 0 ? 1 : 0;
        int i = n >= 3 && up < 16 ? Math.min(n - 1, 2 + col) : col;
        return new Target(i, Math.abs(up - pull(n, i)) <= 2 && Math.abs(along - centre(n, i)) <= (wide(n, i) ? 6 : 4));
    }

    static Map<Integer, Piece> draw(long pos, RotationTuple pose, Cabinet shell, Cabinet stock) {
        var panel = new Fronts(pos, pose);
        if (!shell.drawer()) {
            var plan = shell.plan();
            if (!shell.links().hidden(2) && plan != null && plan.display >= 0) {
                var item = shell.items().getItemStack((short) plan.display);
                if (ItemStack.isEmpty(item)) item = plan.sample(plan.display);
                panel.icon(0, item, 0, 13, .53f, plan.turn);
            }
            return panel.pieces;
        }
        int n = shell.spec().compartments();
        for (int i = 0; i < n; i++) {
            var sample = stock.sample(i);
            if (ItemStack.isEmpty(sample) && !stock.locked(i)) continue;
            panel.cell(n, i, shell.hidden(i) ? null : sample, stock.count(i), stock.capacity(i),
                shell.showAmount(i), shell.showFill(i), stock.locked(i) && !shell.links().hidden(4));
        }
        if (!shell.links().hidden(16)) panel.fittings(shell.supportsGear()
            ? Containers.stacks(shell.gear()).size() : fitted(shell.fittings()));
        return panel.pieces;
    }

    static Map<Integer, Piece> draw(long pos, RotationTuple pose, Cistern tank) {
        var panel = new Fronts(pos, pose);
        var mask = tank.links();
        int n = tank.spec().cells();
        for (int i = 0; i < n; i++) {
            String id = tank.sample(i);
            if (id.isEmpty()) continue;
            var body = tank.body(i);
            if (body == null) continue;
            var item = mask.hidden(2) ? null : FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), id);
            panel.cell(n, i, item, body.amount(), body.capacity(), !mask.hidden(1), !mask.hidden(32),
                tank.locked(i) && !mask.hidden(4));
        }
        if (!mask.hidden(16)) panel.fittings(fitted(tank.fittings()));
        return panel.pieces;
    }

    private static int fitted(DrawerFittings rack) {
        return rack.count() + rack.utilityCount();
    }

    private void fittings(int count) {
        if (count > 0) mark(40, "Fitted" + count, 0, 30.45, .57f);
    }

    // Reserve the last step for a genuinely full store, and keep any non-zero trace visible.
    static int level(int amount, int capacity) {
        if (amount <= 0 || capacity <= 0) return 0;
        return amount >= capacity ? 8 : 1 + (int) (7L * amount / capacity);
    }

    private void cell(int n, int i, ItemStack sample, int amount, int capacity, boolean count, boolean fill, boolean lock) {
        double x = centre(n, i), y = pull(n, i);
        int base = i * 10;
        boolean wide = wide(n, i);
        boolean tall = n <= 2;
        float scale = n == 1 ? .64f : tall ? .45f : .31f;
        icon(base, sample, x, y + (tall ? 6 : 2.5), scale, 0);
        if (lock) mark(base + 1, "Lock", x + (wide ? 10 : 4), y + (tall ? 20 : 8), tall ? .64f : .4f);
        if (fill) mark(base + 2, "Level" + level(amount, capacity), x, y - (tall ? 2.8 : 1.8), tall && wide ? .72f : .37f);
        if (count) {
            String digits = Integer.toString(amount);
            float size = Math.min(n == 1 ? .95f : tall ? .72f : .43f, (wide ? 24 : 11) / (5f * digits.length()));
            for (int from = 0; from < digits.length(); from += 2) {
                int end = Math.min(digits.length(), from + 2);
                String glyph = (end - from == 1 ? "Digit" : "Pair") + Integer.parseInt(digits, from, end, 10);
                double offset = (from + end - digits.length()) * 2.5 * size;
                mark(base + 3 + from / 2, glyph, x + offset, y + (tall ? 2 : .65), size);
            }
        }
    }

    private Vector3d point(double x, double y, double depth) {
        double right = x / 32, up = y / 32 - .5;
        return new Vector3d(x(pos) + .5 + front.dx * depth + across.dx * right + vertical.dx * up,
            y(pos) + .5 + front.dy * depth + across.dy * right + vertical.dy * up,
            z(pos) + .5 + front.dz * depth + across.dz * right + vertical.dz * up);
    }

    private void mark(int index, String key, double x, double y, float scale) {
        pieces.put(index, new Piece("Read" + key, false, point(x, y, .513), yaw, pitch, roll, scale));
    }

    private void icon(int index, ItemStack item, double x, double y, float scale, int turns) {
        if (!Cargo.resolved(item)) return;
        // Item previews face local -Z, while the lettering is drawn on +Z.
        float turn = (float) (yaw + Math.PI + turns * Math.PI * .5);
        pieces.put(index, new Piece(item.getItemId(), true, point(x, y, .55), turn, -pitch, -roll, scale));
    }
}
