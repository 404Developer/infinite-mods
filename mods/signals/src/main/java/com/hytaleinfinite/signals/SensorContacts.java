package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Use local spatial queries. Keep movement history only for entities within earshot in this world. */
final class SensorContacts {
    static final String[] GROUPS = {"All", "Players", "Creatures", "Dropped items", "Building"};
    static final String[] READER = {"Viewers", "Quantity changes", "Deposits", "Withdrawals"};
    static final int RANGE = 8;
    static final int MARGIN = RANGE + 1;
    // Spatial queries also return temporary drops with no persistent UUID.
    private Map<Ref<EntityStore>, Vector3d> before = new WeakHashMap<>();
    private Map<Ref<EntityStore>, Vector3d> now = new WeakHashMap<>();
    private final Map<Long, String> edits = new HashMap<>();

    void finish() {
        before.clear();
        var reuse = before;
        before = now;
        now = reuse;
        edits.clear();
    }

    void building(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        if (block != null) {
            edits.putIfAbsent(pos, block.getId());
        }
    }

    /** Only committed changes count. An event cancelled later never makes a sound. */
    private double nearestEdit(World world, Vector3d center) {
        double nearest = Double.POSITIVE_INFINITY;
        for (var entry : edits.entrySet()) {
            long pos = entry.getKey();
            double d = center.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            if (d <= RANGE * RANGE && d < nearest && d != 0) {
                var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
                if (block != null && !block.getId().equals(entry.getValue())) {
                    nearest = d;
                }
            }
        }
        return nearest;
    }

    /** Preserve unseen edits and prior motion until the native listener has sampled.
     * A sensor cannot hear changes to its own cell, including a projected break there. */
    static boolean quiet(World world, long pos, @Nullable SensorContacts contacts) {
        var center = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
        if (contacts != null) {
            for (long edit : contacts.edits.keySet()) {
                if (edit != pos && center.distanceSquared(x(edit) + .5, y(edit) + .5, z(edit) + .5) <= RANGE * RANGE)
                    return false;
            }
            for (var point : contacts.before.values()) if (near(center, point)) return false;
            for (var point : contacts.now.values()) if (near(center, point)) return false;
        }
        var min = new Vector3d(center).sub(MARGIN, MARGIN, MARGIN);
        var max = new Vector3d(center).add(MARGIN, MARGIN, MARGIN);
        return Creatures.touching(world, min, max).isEmpty() && DroppedItems.within(world, min, max).isEmpty();
    }

    private static boolean near(Vector3d center, Vector3d point) {
        return Math.abs(center.x - point.x) <= MARGIN && Math.abs(center.y - point.y) <= MARGIN
            && Math.abs(center.z - point.z) <= MARGIN;
    }

    /** The chosen item is a type example, never a live or collectible stack. */
    private static int weight(SignalSensor sensor, Ref<EntityStore> ref, boolean item) {
        var store = ref.getStore();
        if (!item) {
            boolean player = store.getComponent(ref, Player.getComponentType()) != null;
            return sensor.setting == 0 || sensor.setting == (player ? 1 : 2) ? 1 : 0;
        }
        if (store.getComponent(ref, PickupItemComponent.getComponentType()) != null
                || store.getComponent(ref, PropComponent.getComponentType()) != null) {
            return 0;
        }
        var drop = store.getComponent(ref, ItemComponent.getComponentType());
        ItemStack stack = drop == null ? null : drop.getItemStack();
        return !ItemStack.isEmpty(stack) && (sensor.filter.isEmpty() || sensor.filter.equals(stack.getItemId()))
            ? Math.min(150, stack.getQuantity()) : 0;
    }

    /** Same contacts for a pad or a low taut line. The two ends of a line sample just once. */
    static int load(World world, SignalSensor sensor, long a, long b) {
        boolean pad = a == b;
        double marginX = pad ? .43 : x(a) == x(b) ? .13 : 0;
        double marginZ = pad ? .43 : z(a) == z(b) ? .13 : 0;
        Vector3d min = new Vector3d(Math.min(x(a), x(b)) + .5 - marginX, y(a) - .04,
            Math.min(z(a), z(b)) + .5 - marginZ);
        Vector3d max = new Vector3d(Math.max(x(a), x(b)) + .5 + marginX, y(a) + .26,
            Math.max(z(a), z(b)) + .5 + marginZ);
        int sum = 0;
        if (sensor.setting <= 2) {
            for (var ref : Creatures.touching(world, min, max)) {
                var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (transform != null && transform.getPosition().y >= min.y) {
                    sum += weight(sensor, ref, false);
                }
            }
        }
        if (sensor.setting == 0 || sensor.setting == 3) {
            // Drops have a small radius and can rest just above the plate's hitbox.
            for (var ref : DroppedItems.within(world, min.sub(.06, .04, .06), max.add(.06, .10, .06))) {
                sum += weight(sensor, ref, true);
                if (sum >= 150) {
                    return 150;
                }
            }
        }
        return Math.min(150, sum);
    }

    private double motion(SignalSensor sensor, Ref<EntityStore> ref, Vector3d center, boolean item) {
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null || weight(sensor, ref, item) == 0) {
            return Double.POSITIVE_INFINITY;
        }
        Vector3d at = transform.getPosition();
        now.computeIfAbsent(ref, ignored -> new Vector3d(at));
        var previous = before.get(ref);
        if (previous == null) {
            return Double.POSITIVE_INFINITY;
        }
        if (!item) {
            var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
            if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) {
                return Double.POSITIVE_INFINITY;
            }
        }
        double moved = previous.distanceSquared(at);
        return moved >= .0025 && moved <= 16 ? center.distanceSquared(at) : Double.POSITIVE_INFINITY;
    }

    void listen(World world, SignalSensor sensor, long pos) {
        if (sensor.travel > 0) {
            if (--sensor.travel == 0) {
                sensor.pulse(sensor.echo, 30);
                sensor.echo = 0;
            }
            return;
        }
        if (sensor.hold > 0) {
            sensor.release();
            if (sensor.hold == 0) {
                sensor.cooldown = 10;
            }
            return;
        }
        // Take a fresh baseline on the last quiet step, even if no other sensor is listening.
        if (sensor.cooldown > 1) {
            --sensor.cooldown;
            return;
        }
        Vector3d center = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
        double nearest = sensor.setting == 0 || sensor.setting == 4 ? nearestEdit(world, center) : Double.POSITIVE_INFINITY;
        // Learn positions one block beyond the edge, so entering the radius is an audible step.
        var min = new Vector3d(center).sub(MARGIN, MARGIN, MARGIN);
        var max = new Vector3d(center).add(MARGIN, MARGIN, MARGIN);
        if (sensor.setting <= 2) {
            for (var ref : Creatures.touching(world, min, max)) {
                nearest = Math.min(nearest, motion(sensor, ref, center, false));
            }
        }
        if (sensor.setting == 0 || sensor.setting == 3) {
            for (var ref : DroppedItems.within(world, min, max)) {
                nearest = Math.min(nearest, motion(sensor, ref, center, true));
            }
        }
        if (sensor.cooldown > 0) {
            sensor.cooldown--;
        } else if (nearest <= RANGE * RANGE) {
            double distance = Math.sqrt(nearest);
            sensor.travel = Math.max(1, (int) Math.ceil(distance));
            sensor.echo = Math.max(1, 15 - (int) Math.floor(distance * 15 / RANGE));
        }
    }

    @Nullable
    private static ItemContainerBlock storage(World world, long behind) {
        long base = Blocks.origin(world, x(behind), y(behind), z(behind));
        if (Blocks.sectionRef(world, x(base), y(base), z(base)) == null) {
            return null;
        }
        return BlockEntities.get(ItemContainerBlock.getComponentType(), world, x(base), y(base), z(base));
    }

    /** A storage reader never opens the container or rolls untouched loot. */
    static void read(World world, SignalSensor sensor, long pos, Direction front) {
        ItemContainerBlock chest = storage(world, offset(pos, front.opposite()));
        if (chest == null || chest.getDroplist() != null && !chest.getDroplist().isBlank()) {
            sensor.reset();
            return;
        }
        if (sensor.setting == 0) {
            var windows = chest.getWindows();
            sensor.level = windows == null ? 0 : Math.min(15, windows.size());
        } else {
            var inventory = chest.getItemContainer();
            long count = 0;
            if (inventory != null) {
                for (short i = 0; i < inventory.getCapacity(); i++) {
                    ItemStack stack = inventory.getItemStack(i);
                    if (!ItemStack.isEmpty(stack) && (sensor.filter.isEmpty() || sensor.filter.equals(stack.getItemId()))) {
                        count += stack.getQuantity();
                    }
                }
            }
            long delta = sensor.chest == chest ? count - sensor.count : 0;
            sensor.count = count;
            if (delta > 0 && sensor.setting != 3 || delta < 0 && sensor.setting != 2) {
                sensor.pulse((int) Math.min(15, Math.abs(delta)), 10);
            } else {
                sensor.release();
            }
        }
        sensor.chest = chest;
    }
}
