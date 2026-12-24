package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * Loose stacks caught by one stroke. Never remove, respawn or change an item's stack. Like creatures,
 * they never hold a stroke up.
 */
final class PistonDrops {
    private static final Box DEFAULT = new Box(-.125, 0, -.125, .125, .25, .125);
    private static final double GAP = 1e-4;

    private PistonDrops() {}

    /** Call once the blocks have landed. The tip is the new head's cell, or no cell on a return. */
    static void slide(World world, LongOpenHashSet filled, @Nullable Long tip, Direction travel) {
        var low = new Vector3d(Double.POSITIVE_INFINITY);
        var high = new Vector3d(Double.NEGATIVE_INFINITY);
        for (long cell : filled) {
            var corner = new Vector3d(x(cell), y(cell), z(cell));
            low.min(corner);
            high.max(corner);
        }
        // The spatial index can be one update behind. Confirm each current transform separately.
        for (var ref : DroppedItems.within(world, low.sub(2, 2, 2), high.add(3, 3, 3))) {
            var store = ref.getStore();
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null || item == null || ItemStack.isEmpty(item.getItemStack())
                    || store.getComponent(ref, PropComponent.getComponentType()) != null
                    || store.getComponent(ref, PickupItemComponent.getComponentType()) != null) {
                continue;
            }
            var at = body.getPosition();
            long cell = pack(floor(at.x), floor(at.y), floor(at.z));
            if (!filled.contains(cell)) {
                continue;
            }
            var size = store.getComponent(ref, BoundingBox.getComponentType());
            var box = size == null ? null : size.getBoundingBox();
            if (box == null || !box.hasVolume()) {
                box = DEFAULT;
            }
            boolean plate = tip != null && cell == tip;
            if (!plate && !swept(Blocks.boxes(world, x(cell), y(cell), z(cell)), cell, travel, at, box)) {
                continue;
            }
            var to = exit(world, cell, at, box, travel);
            if (to == null) {
                continue; // Shut in on every side. It is still there when the piston goes back.
            }
            body.setPosition(to);
            var speed = store.getComponent(ref, Velocity.getComponentType());
            if (speed != null) {
                speed.setZero();
            }
        }
    }

    /** Drop what a stroke has broken, clear of anything that has landed in its place. */
    static void release(World world, long cell, Direction travel, List<ItemStack> items) {
        var at = new Vector3d(x(cell) + .5, y(cell) + .5, z(cell) + .5);
        if (!Blocks.isClear(Pistons.block(world, cell))) {
            var to = exit(world, cell, at, DEFAULT, travel);
            if (to != null) {
                at = to;
            }
        }
        for (var item : items) {
            DroppedItems.drop(world, at.x, at.y, at.z, item);
        }
    }

    /** The sides across a stroke, seen from the piston. Only an exact tie depends on this order. */
    static Direction[] sides(Direction travel) {
        if (travel.dy != 0) {
            return new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        }
        return new Direction[] {Direction.UP, Direction.of(travel.dz, 0, -travel.dx),
            Direction.of(-travel.dz, 0, travel.dx), Direction.DOWN};
    }

    /** Straight ahead if there is room, or else the nearest open side. */
    @Nullable
    private static Vector3d exit(World world, long cell, Vector3d at, Box box, Direction travel) {
        var ahead = room(world, cell, at, box, travel);
        if (ahead != null) {
            return ahead;
        }
        Vector3d best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Direction side : sides(travel)) {
            double along = at.get(side.axis()) - Math.floor(at.get(side.axis()));
            double far = side.sign() > 0 ? 1 - along : along;
            if (far < nearest - GAP) {
                var to = room(world, cell, at, box, side);
                if (to != null) {
                    best = to;
                    nearest = far;
                }
            }
        }
        return best;
    }

    @Nullable
    private static Vector3d room(World world, long cell, Vector3d at, Box box, Direction way) {
        var to = target(at, box, way);
        return to != null && fits(world, to, box) ? to : null;
    }

    /** A partial block such as a lower slab can pass underneath a drop. */
    static boolean swept(Box[] boxes, long cell, Direction d, Vector3d at, Box item) {
        double x = at.x - x(cell), y = at.y - y(cell), z = at.z - z(cell);
        for (var solid : boxes) {
            if (x + item.max.x > solid.min.x - Math.max(0, d.dx) && x + item.min.x < solid.max.x - Math.min(0, d.dx)
                    && y + item.max.y > solid.min.y - Math.max(0, d.dy) && y + item.min.y < solid.max.y - Math.min(0, d.dy)
                    && z + item.max.z > solid.min.z - Math.max(0, d.dz) && z + item.min.z < solid.max.z - Math.min(0, d.dz)) {
                return true;
            }
        }
        return false;
    }

    /** Slide straight one space, keeping the stack's leading and trailing edges clear of both walls. */
    @Nullable
    static Vector3d target(Vector3d at, Box box, Direction d) {
        // Keep the clearance check bounded even for an unusually scaled item entity.
        if (!at.isFinite() || !box.min.isFinite() || !box.max.isFinite()) {
            return null;
        }
        for (int i = 0; i < 3; i++) {
            if (box.min.get(i) < -1 || box.max.get(i) > 1) {
                return null;
            }
        }
        int axis = d.axis();
        double start = floor(at.get(axis)) + d.sign();
        double min = start - box.min.get(axis) + GAP;
        double max = start + 1 - box.max.get(axis) - GAP;
        if (min > max) {
            return null;
        }
        return new Vector3d(at).setComponent(axis, Math.clamp(at.get(axis) + d.sign(), min, max));
    }

    /** An off-centre item may overhang its landing. Never clip a neighbour or another moving face. */
    private static boolean fits(World world, Vector3d at, Box box) {
        int x0 = floor(at.x + box.min.x + GAP), x1 = floor(at.x + box.max.x - GAP);
        int y0 = floor(at.y + box.min.y + GAP), y1 = floor(at.y + box.max.y - GAP);
        int z0 = floor(at.z + box.min.z + GAP), z1 = floor(at.z + box.max.z - GAP);
        for (int i = x0; i <= x1; i++) {
            for (int j = y0; j <= y1; j++) {
                for (int k = z0; k <= z1; k++) {
                    if (!Blocks.isClear(Pistons.block(world, pack(i, j, k)))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static int floor(double n) { return (int) Math.floor(n); }
}
