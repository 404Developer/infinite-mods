package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One directed run. Its geometry is fixed until an end moves. It occupies no terrain cells. */
final class WireRun {
    static final int RANGE = 32;
    /** From hook to hook, with forty blocks between them. */
    static final int LINE = 41;
    /** How far a hand reaches, and how close to a line it has to aim. */
    private static final double SIGHT = 5, SLACK = .15;

    enum Path { CLEAR, BLOCKED, UNLOADED }
    record Ends(long from, long to, boolean hook) {}

    private final Vector3d begin;
    private final Vector3d end;
    private final long[] crossed;
    private final String model;
    private record Piece(UUID id, WeakReference<Ref<EntityStore>> reference) {}
    private final Piece[] pieces;
    private final float yaw;
    private final float pitch;
    private final float scale;
    long seen;
    boolean clear;
    boolean lit;

    static boolean inRange(long a, long b, boolean hook) {
        double dx = x(a) - x(b), dy = y(a) - y(b), dz = z(a) - z(b);
        int reach = hook ? LINE : RANGE;
        return a != b && dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    /** Check the same crossed cells as path(), even if the span is currently obstructed. */
    static boolean crosses(long a, long b, long cell) {
        if (!inRange(a, b, true) || x(cell) < Math.min(x(a), x(b)) || x(cell) > Math.max(x(a), x(b))
                || y(cell) < Math.min(y(a), y(b)) || y(cell) > Math.max(y(a), y(b))
                || z(cell) < Math.min(z(a), z(b)) || z(cell) > Math.max(z(a), z(b))) return false;
        if (cell == a || cell == b) return true;
        for (long at : cells(a, b, x(b) - x(a), y(b) - y(a), z(b) - z(a))) {
            if (cell == at) return true;
        }
        return false;
    }

    static boolean straight(long a, long b) {
        return y(a) == y(b) && (x(a) == x(b) || z(a) == z(b));
    }

    WireRun(Ends ends) {
        long a = ends.from(), b = ends.to();
        double height = ends.hook() ? .125 : .5;
        begin = new Vector3d(x(a) + .5, y(a) + height, z(a) + .5);
        end = new Vector3d(x(b) + .5, y(b) + height, z(b) + .5);
        int dx = x(b) - x(a), dy = y(b) - y(a), dz = z(b) - z(a);
        crossed = cells(a, b, dx, dy, dz);
        model = ends.hook() ? "Signals_Tripwire_Line" : "Signals_Wire_Span";
        double length = begin.distance(end);
        pieces = new Piece[(int) Math.ceil(length / 4)];
        yaw = (float) Math.atan2(-dx, -dz);
        pitch = (float) Math.asin(dy / length);
        // Each centered model spans four blocks. The dropped-item renderer draws at half scale.
        scale = (float) (2 * length / (4 * pieces.length));
    }

    /** Walk actual cell crossings, including shallow diagonals. Equal fractions cross an edge together. */
    private static long[] cells(long a, long b, int dx, int dy, int dz) {
        LongArrayList cells = new LongArrayList();
        int nx = 1, ny = 1, nz = 1;
        while (a != b) {
            double tx = dx == 0 ? Double.POSITIVE_INFINITY : (double) nx / Math.abs(dx);
            double ty = dy == 0 ? Double.POSITIVE_INFINITY : (double) ny / Math.abs(dy);
            double tz = dz == 0 ? Double.POSITIVE_INFINITY : (double) nz / Math.abs(dz);
            double t = Math.min(tx, Math.min(ty, tz));
            a = offset(a, tx == t ? Integer.signum(dx) : 0, ty == t ? Integer.signum(dy) : 0,
                tz == t ? Integer.signum(dz) : 0);
            if (tx == t) nx += 2;
            if (ty == t) ny += 2;
            if (tz == t) nz += 2;
            if (a != b) {
                cells.add(a);
            }
        }
        return cells.toLongArray();
    }

    /** How far away someone looking this way sees this line, or infinity if they don't. */
    double aimed(World world, Vector3d eye, Vector3d look) {
        var reach = new Vector3d(look).normalize(SIGHT).add(eye);
        Vector3d seen = new Vector3d(), at = new Vector3d();
        if (Intersectiond.findClosestPointsLineSegments(eye.x, eye.y, eye.z, reach.x, reach.y, reach.z,
                begin.x, begin.y, begin.z, end.x, end.y, end.z, seen, at) > SLACK * SLACK) return Double.POSITIVE_INFINITY;
        int[] low = new int[3], high = new int[3];
        for (int i = 0; i < 3; i++) {
            low[i] = (int) Math.floor(Math.min(eye.get(i), seen.get(i)));
            high[i] = (int) Math.floor(Math.max(eye.get(i), seen.get(i)));
        }
        for (int x = low[0]; x <= high[0]; x++) {
            for (int y = low[1]; y <= high[1]; y++) {
                for (int z = low[2]; z <= high[2]; z++) {
                    if (!Blocks.isClear(Blocks.type(world, x, y, z)) && meets(world, x, y, z, eye, seen)) return Double.POSITIVE_INFINITY;
                }
            }
        }
        return eye.distance(seen);
    }

    /** Whether a straight line passes through this block. */
    private static boolean meets(World world, int x, int y, int z, Vector3d a, Vector3d b) {
        for (var box : Blocks.boxes(world, x, y, z)) {
            if (Intersectiond.intersectLineSegmentAab(a.x, a.y, a.z, b.x, b.y, b.z,
                    x + box.min.x, y + box.min.y, z + box.min.z, x + box.max.x, y + box.max.y, z + box.max.z,
                    new Vector2d()) != Intersectiond.OUTSIDE) return true;
        }
        return false;
    }

    Path path(World world) {
        boolean blocked = false;
        for (long cell : crossed) {
            int x = x(cell), y = y(cell), z = z(cell);
            var block = Blocks.type(world, x, y, z);
            if (block == null) {
                return Path.UNLOADED;
            }
            // An unloaded section suspends the whole span, even if the other end
            // can already see an obstruction. The answer must agree in both directions.
            if (!blocked && !Blocks.isClear(block)) blocked = meets(world, x, y, z, begin, end);
        }
        return blocked ? Path.BLOCKED : Path.CLEAR;
    }

    @Nullable
    private Ref<EntityStore> piece(World world, int i) {
        Piece piece = pieces[i];
        if (piece == null) {
            return null;
        }
        Ref<EntityStore> ref = piece.reference().get();
        if (ref == null || !ref.isValid()) {
            ref = world.getEntityStore().getRefFromUUID(piece.id());
        }
        return ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore() ? ref : null;
    }

    /** The pieces still in the world. */
    void drawn(List<Ref<EntityStore>> into) {
        for (var piece : pieces) {
            var ref = piece == null ? null : piece.reference().get();
            if (ref != null) into.add(ref);
        }
    }

    void remove(World world) {
        for (int i = 0; i < pieces.length; i++) {
            var ref = piece(world, i);
            if (ref != null) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
            pieces[i] = null;
        }
    }

    /** Shared by all viewers. Weak references let an unloaded world go even if its last step was live. */
    void show(World world) {
        var store = world.getEntityStore().getStore();
        String id = lit ? model + "_On" : model;
        for (int i = 0; i < pieces.length; i++) {
            var ref = piece(world, i);
            if (ref != null) {
                ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
                if (item != null && (ItemStack.isEmpty(item.getItemStack()) || !id.equals(item.getItemStack().getItemId()))) {
                    ItemStack stack = new ItemStack(id, 1);
                    stack.setOverrideDroppedItemAnimation(true);
                    item.setItemStack(stack);
                }
                continue;
            }
            Vector3d at = new Vector3d(begin).lerp(end, (i + .5) / pieces.length);
            ref = ItemDisplays.spawn(store, new ItemDisplays.Shown(new ItemStack(id, 1), at, yaw, pitch, scale));
            if (ref != null && ref.isValid()) {
                var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
                if (uuid == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                } else {
                    pieces[i] = new Piece(uuid.getUuid(), new WeakReference<>(ref));
                }
            }
        }
    }
}
