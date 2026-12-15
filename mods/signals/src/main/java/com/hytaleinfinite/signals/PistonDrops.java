package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.PistonLoad.Stop;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Loose stacks displaced by one stroke. Never remove, respawn or change an item's stack. */
final class PistonDrops {
    private static final Box DEFAULT = new Box(-.125, 0, -.125, .125, .25, .125);
    private static final double GAP = 1e-4;
    private record Slide(Ref<EntityStore> ref, long landing, Vector3d to) {}
    private final List<Slide> slides = new ArrayList<>();

    /** Reserve room before the terrain changes. An empty returning head cannot draw items in. */
    Stop prepare(World world, long tip, boolean extending, PistonLoad load, Direction travel, LongOpenHashSet used) {
        var low = new Vector3d(x(tip), y(tip), z(tip));
        var high = new Vector3d(low);
        for (long from : load.blocks()) {
            var cell = new Vector3d(x(from) + travel.dx, y(from) + travel.dy, z(from) + travel.dz);
            low.min(cell);
            high.max(cell);
        }
        // The spatial index can be one update behind. Confirm each current transform separately.
        for (var ref : DroppedItems.within(world, low.sub(1, 1, 1), high.add(2, 2, 2))) {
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
            long source = offset(cell, travel.opposite());
            boolean plate = extending && cell == tip;
            if (!plate && !load.contains(source)) {
                continue;
            }
            var size = store.getComponent(ref, BoundingBox.getComponentType());
            var box = size == null ? null : size.getBoundingBox();
            if (box == null || !box.hasVolume()) {
                box = DEFAULT;
            }
            if (!plate && !swept(Blocks.boxes(world, x(source), y(source), z(source)), cell, travel, at, box)) {
                continue;
            }
            long landing = offset(cell, travel);
            if (Pistons.block(world, landing) == null || !Controls.awake(world, landing)) {
                return Stop.UNLOADED;
            }
            var to = target(at, box, travel);
            if (to == null || used.contains(landing) || !BlockMotion.clear(world, landing)
                    || !fits(world, landing, to, box, load, travel)) {
                return Stop.ITEM;
            }
            slides.add(new Slide(ref, landing, to));
        }
        return Stop.NONE;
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
    private static boolean fits(World world, long landing, Vector3d at, Box box, PistonLoad load, Direction travel) {
        int x0 = floor(at.x + box.min.x + GAP), x1 = floor(at.x + box.max.x - GAP);
        int y0 = floor(at.y + box.min.y + GAP), y1 = floor(at.y + box.max.y - GAP);
        int z0 = floor(at.z + box.min.z + GAP), z1 = floor(at.z + box.max.z - GAP);
        for (int i = x0; i <= x1; i++) {
            for (int j = y0; j <= y1; j++) {
                for (int k = z0; k <= z1; k++) {
                    long p = pack(i, j, k);
                    if (p != landing && (!Blocks.isClear(Pistons.block(world, p))
                            || load.contains(offset(p, travel.opposite())))) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static int floor(double n) { return (int) Math.floor(n); }

    /** Commit after the last block write succeeds. A failed move leaves every entity untouched. */
    void apply(LongOpenHashSet used) {
        for (var slide : slides) {
            var ref = slide.ref;
            if (!ref.isValid()) {
                continue;
            }
            var store = ref.getStore();
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body != null && store.getComponent(ref, PickupItemComponent.getComponentType()) == null) {
                body.setPosition(slide.to);
                var speed = store.getComponent(ref, Velocity.getComponentType());
                if (speed != null) {
                    speed.setZero();
                }
                used.add(slide.landing);
            }
        }
    }
}
