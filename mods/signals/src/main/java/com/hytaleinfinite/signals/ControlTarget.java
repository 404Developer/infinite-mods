package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Read contact on the printed face. A loose item remains in the world for collection. */
final class ControlTarget {
    private static final double[] PULSES = {.25, 1, 3};
    private static final double STEPS_PER_SECOND = 20;
    static final double FACE = 15.5 / 32;
    private record Track(Vector3d point, double approach, boolean struck, boolean released) {}
    private Map<Ref<EntityStore>, Track> before = new HashMap<>();
    private Map<Ref<EntityStore>, Track> now = new HashMap<>();
    private Direction observedFace;

    /** Pads sample before dispensers release. A nearby item can reach the pad before
     * the next sample, so record its actual starting position without scoring it. */
    static void released(World world, long pos, Direction face, Ref<EntityStore> drop, Vector3d from, double speed) {
        if (!Controls.PAD.equals(Controls.id(world, pos)) || Controls.front(world, pos) != face) return;
        var pad = Controls.at(world, pos);
        if (pad != null && pad.target != null && pad.target.observedFace == face) {
            var center = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            // Collision resolution can cancel the very first horizontal step. Use the
            // known approach for that step only, with the same stop allowance as any drop.
            double approach = speed / Math.max(1, world.getTps());
            pad.target.before.put(drop, new Track(point(from, center, face), approach, false, true));
        }
    }

    private static Vector3d point(Vector3d p, Vector3d center, Direction front) {
        double dx = p.x - center.x, dz = p.z - center.z;
        return new Vector3d(dx * front.dz - dz * front.dx, p.y - center.y, dx * front.dx + dz * front.dz);
    }

    static double duration(ControlDevice pad) {
        return PULSES[pad.setting % PULSES.length];
    }

    /**
     * The network samples each pad once per signal step. Count the pulse down here, so that it
     * lasts the same number of steps at any server speed and pauses along with its circuit.
     */
    static int sample(World world, long pos, ControlDevice pad) {
        if (pad.strength == 0) {
            return 0;
        }
        int left = (int) Math.round(pad.remaining * STEPS_PER_SECOND);
        if (left <= 0) {
            pad.strength = 0;
        }
        pad.remaining = Math.max(0, left - 1) / STEPS_PER_SECOND;
        Controls.save(world, pos);
        return pad.strength;
    }

    static void adjust(ControlDevice pad) {
        pad.setting = (pad.setting + 1) % PULSES.length;
    }

    static int score(double lateral, double height) {
        if (!(Math.abs(lateral) <= .5 && Math.abs(height) <= .5)) {
            return 0;
        }
        return Math.clamp(16 - (int) Math.ceil(32 * Math.hypot(lateral, height)), 1, 15);
    }

    static int click(Direction front, BlockHit hit) {
        // BlockHit falls back to the block centre if a player turns away during the press.
        double depth = front.dx * hit.x() + front.dz * hit.z();
        if (hit.face() != front || !(depth >= FACE - .06 && depth <= .501)) {
            return 0;
        }
        return score(front.dz * hit.x() - front.dx * hit.z(), hit.y());
    }

    /** Recoil moves the printed face visually. Its collision surface stays fixed at 15.5 texels. */
    static int contactScore(Direction front, Vector3d point, Vector3d normal) {
        if (front == null || front.dy != 0 || point == null || !point.isFinite() || !faces(front, normal)) return 0;
        double depth = front.dx * point.x + front.dz * point.z;
        if (depth < FACE - .002 || depth > .501) return 0;
        return printed(front.dz * point.x - front.dx * point.z, point.y);
    }

    private static boolean faces(Direction front, Vector3d normal) {
        return normal != null && normal.isFinite() && Math.abs(normal.dot(front.dx, 0, front.dz) - 1) < .001
            && Math.abs(normal.y) < .001 && Math.abs(front.dz * normal.x - front.dx * normal.z) < .001;
    }

    /** Union of the three front collision boxes, leaving the bevels in the corners unscored. */
    static int printed(double lateral, double height) {
        double x = Math.abs(lateral), y = Math.abs(height);
        if (x <= .5 && y <= .40625 || x <= .46875 && y <= .46875 || x <= .4375 && y <= .5) {
            return score(lateral, height);
        }
        return 0;
    }

    /** Interpolate where the leading edge reached the printed grid, including fast diagonals. */
    static int crossing(Vector3d start, Vector3d end, double touch) {
        if (start.z <= touch || end.z > touch || end.z < FACE - .05 || start.z - end.z < .001) {
            return 0;
        }
        double t = (start.z - touch) / (start.z - end.z);
        return score(start.x + (end.x - start.x) * t, start.y + (end.y - start.y) * t);
    }

    private static int impact(Track last, Vector3d point, double touch) {
        if (last.released && last.point.z <= touch && point.z <= last.point.z) {
            return score(last.point.x, last.point.y);
        }
        if (last.point.z > point.z + .001) {
            return crossing(last.point, point, touch);
        }
        // A drop colliding with a wall can keep its previous depth for a tick, then slide down
        // the face. Accept that stop only when the incoming step would have reached the grid.
        // Limit the allowance to a small fraction of a block even for a very fast item.
        double gap = last.point.z - touch;
        if (last.approach <= .001 || gap <= 0 || gap > Math.min(last.approach, .15)) {
            return 0;
        }
        return score(last.point.x, last.point.y);
    }

    private static double contact(Ref<EntityStore> ref, Direction front) {
        var bounds = ref.getStore().getComponent(ref, BoundingBox.getComponentType());
        var box = bounds == null ? null : bounds.getBoundingBox();
        double reach = box == null ? .15 : switch (front) {
            case NORTH -> box.max.z;
            case SOUTH -> -box.min.z;
            case WEST -> box.max.x;
            case EAST -> -box.min.x;
            default -> 0;
        };
        // Leave two texels for collision resolution before the item bounces away.
        return FACE + Math.clamp(reach, .12, .3) + 2.0 / 32;
    }

    private int drops(World world, long pos) {
        Direction front = Controls.front(world, pos);
        if (observedFace != front) {
            before.clear();
            observedFace = front;
        }
        var center = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
        var middle = new Vector3d(center).add(front.dx * 1.55, 0, front.dz * 1.55);
        var reach = new Vector3d(front.dx == 0 ? .8 : 1.2, .85, front.dz == 0 ? .8 : 1.2);
        int strongest = 0;
        for (var ref : DroppedItems.within(world, new Vector3d(middle).sub(reach), middle.add(reach))) {
            var store = ref.getStore();
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            if (item == null || ItemStack.isEmpty(item.getItemStack())
                    || TargetContacts.tracked(store, ref)
                    || store.getComponent(ref, PropComponent.getComponentType()) != null
                    || store.getComponent(ref, PickupItemComponent.getComponentType()) != null) {
                continue;
            }
            var last = before.get(ref);
            if (last != null && last.struck) {
                // A bounce is the same throw. Rearm once the item leaves the approach.
                now.put(ref, last);
                continue;
            }
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null) {
                continue;
            }
            var point = point(body.getPosition(), center, front);
            if (last != null && last.released && point.equals(last.point)) {
                // The first physics sample has not run yet. A spawn alone is never a hit.
                now.put(ref, last);
                continue;
            }
            int hit = last == null ? 0 : impact(last, point, contact(ref, front));
            strongest = Math.max(strongest, hit);
            now.put(ref, new Track(point, last == null ? 0 : last.point.z - point.z, hit != 0, false));
        }
        before.clear();
        var reuse = before;
        before = now;
        now = reuse;
        return strongest;
    }

    void tick(World world, long pos, ControlDevice pad) {
        // Players, loose items and native contacts share the strongest pulse this tick.
        int next = Math.max(pad.pending, drops(world, pos));
        if (next > 0) {
            pad.pending = 0;
            pad.strength = next;
            pad.remaining = duration(pad);
            Controls.sound(world, pos, "Target");
            Controls.save(world, pos);
        }
        Controls.show(world, pos, pad.strength == 0 ? Blocks.DEFAULT_STATE : "Power" + pad.strength);
    }
}
