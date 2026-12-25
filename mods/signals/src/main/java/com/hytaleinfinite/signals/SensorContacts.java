package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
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
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Use local spatial queries. Keep movement history only for entities within earshot in this world. */
final class SensorContacts {
    static final String[] GROUPS = {"All", "Players", "Creatures", "Dropped items", "Building"};
    /** A weighted plate's own last setting. All that lies on it counts, and each item of a stack does. */
    static final int EACH = 4;
    static final String[] READER = {"Viewers", "Quantity changes", "Deposits", "Withdrawals"};
    static final int RANGE = 8;
    static final int MARGIN = RANGE + 1;
    // Spatial queries also return temporary drops with no persistent UUID.
    private Map<Ref<EntityStore>, Vector3d> before = new WeakHashMap<>();
    private Map<Ref<EntityStore>, Vector3d> now = new WeakHashMap<>();
    private final Map<Long, String> edits = new HashMap<>();
    private final Set<Long> uses = new HashSet<>();
    private final Map<Ref<EntityStore>, Cry> cries = new HashMap<>();

    /**
     * It appeared here, or was teleported here. That makes no sound, however far it is from where it was. Any
     * other change of place is a movement, even a long one: after a slow tick, everything has come a long way.
     */
    void arrived(Ref<EntityStore> ref, Vector3d at) {
        before.put(ref, new Vector3d(at));
        // The game's own search may take a tick longer to find it.
        now.put(ref, new Vector3d(at));
    }

    /** What a vibration was, by the number a comparator gives for it. */
    static final int WALKED = 1, FELL = 2, HURT = 7, CLOSED = 9, OPENED = 10, BROKEN = 12, PLACED = 13, DIED = 15;

    static String name(int tone) {
        return switch (tone) {
            case WALKED -> "Movement";
            case FELL -> "Dropped item";
            case HURT -> "Damage";
            case CLOSED -> "Closed or switched off";
            case OPENED -> "Opened or switched on";
            case BROKEN -> "Block broken";
            case PLACED -> "Block placed";
            case DIED -> "Death";
            default -> "No such vibration";
        };
    }

    /** A creature or player was hurt here. It may be gone by the time a sensor listens. */
    private record Cry(Vector3d at, int tone, boolean player) {}

    /** The nearest vibration wins. Of two at the same spot, the higher number does. */
    private static final class Ear {
        final int tuned;
        double nearest = RANGE * RANGE;
        int tone;

        Ear(int tuned) { this.tuned = tuned; }

        void hear(double distance, int number) {
            if (tuned > 0 && tuned != number) return;
            if (distance < nearest || distance == nearest && number > tone) {
                nearest = distance;
                tone = number;
            }
        }
    }

    void finish() {
        before.clear();
        var reuse = before;
        before = now;
        now = reuse;
        edits.clear();
        uses.clear();
        cries.clear();
    }

    void used(World world, long pos) { uses.add(Blocks.origin(world, x(pos), y(pos), z(pos))); }

    void cry(Ref<EntityStore> ref, Vector3d at, int tone, boolean player) {
        cries.merge(ref, new Cry(new Vector3d(at), tone, player), (a, b) -> a.tone > b.tone ? a : b);
    }

    void building(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        if (block != null) {
            edits.putIfAbsent(pos, block.getId());
        }
    }

    /** Only committed changes count. An event cancelled later never makes a sound. */
    private void hearEdits(World world, Vector3d center, Ear ear) {
        for (var entry : edits.entrySet()) {
            long pos = entry.getKey();
            double d = center.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            if (d <= ear.nearest && d != 0) {
                var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
                if (block != null && !block.getId().equals(entry.getValue())) {
                    ear.hear(d, block == BlockType.EMPTY ? BROKEN : PLACED);
                }
            }
        }
    }

    /** Doors, switches and chests that a player has used. Read their state once it has settled. */
    private void hearUses(World world, Vector3d center, Ear ear) {
        for (long pos : uses) {
            double d = center.distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5);
            if (d > ear.nearest) continue;
            var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
            if (block == null) continue;
            var part = SignalPart.of(block);
            String state = Blocks.state(world, x(pos), y(pos), z(pos));
            if (part != null && part.source()) ear.hear(d, SwitchAppearance.powered(state) ? OPENED : CLOSED);
            else if (block.isDoor()) ear.hear(d, state.startsWith("Open") ? OPENED : CLOSED);
            else if (storage(world, pos) != null) ear.hear(d, OPENED);
        }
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
            for (long use : contacts.uses) if (near(center, new Vector3d(x(use) + .5, y(use) + .5, z(use) + .5))) return false;
            for (var cry : contacts.cries.values()) if (near(center, cry.at)) return false;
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
            return sensor.setting == 0 || sensor.setting == EACH || sensor.setting == (player ? 1 : 2) ? 1 : 0;
        }
        if (store.getComponent(ref, PickupItemComponent.getComponentType()) != null
                || store.getComponent(ref, PropComponent.getComponentType()) != null) {
            return 0;
        }
        var drop = store.getComponent(ref, ItemComponent.getComponentType());
        ItemStack stack = drop == null ? null : drop.getItemStack();
        return !ItemStack.isEmpty(stack) && (sensor.filter.isEmpty() || sensor.filter.equals(stack.getItemId()))
            ? sensor.setting == EACH ? Math.min(150, stack.getQuantity()) : 1 : 0;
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
        if (sensor.setting <= 2 || sensor.setting == EACH && sensor.filter.isEmpty()) {
            for (var ref : Creatures.touching(world, min, max)) {
                var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (transform != null && transform.getPosition().y >= min.y) {
                    sum += weight(sensor, ref, false);
                }
            }
        }
        if (sensor.setting == 0 || sensor.setting >= 3) {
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

    private double motion(SignalSensor sensor, Ref<EntityStore> ref, Vector3d center, boolean item, boolean aware) {
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return Double.POSITIVE_INFINITY;
        }
        Vector3d at = transform.getPosition();
        now.put(ref, new Vector3d(at));
        var previous = before.get(ref);
        // Being hurt says more than the step it caused. If this sensor knew all that was near a step ago,
        // something new to it has come from further away.
        if (weight(sensor, ref, item) == 0 || previous == null && !aware || cries.containsKey(ref)) {
            return Double.POSITIVE_INFINITY;
        }
        if (!item) {
            var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
            if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) {
                return Double.POSITIVE_INFINITY;
            }
        }
        return previous == null || previous.distanceSquared(at) >= .0025 ? center.distanceSquared(at) : Double.POSITIVE_INFINITY;
    }

    void listen(World world, SignalSensor sensor, long pos, long step) {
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
                sensor.tone = 0;
            }
            return;
        }
        // Take a fresh baseline on the last quiet step, even if no other sensor is listening.
        if (sensor.cooldown > 1) {
            --sensor.cooldown;
            return;
        }
        Vector3d center = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5);
        var ear = new Ear(sensor.tuned);
        if (sensor.setting == 0 || sensor.setting == 4) hearEdits(world, center, ear);
        if (sensor.setting <= 1) hearUses(world, center, ear);
        for (var cry : cries.values()) {
            if (sensor.setting == 0 || sensor.setting == (cry.player ? 1 : 2)) ear.hear(center.distanceSquared(cry.at), cry.tone);
        }
        // Learn positions one block beyond the edge, so entering the radius is an audible step.
        var min = new Vector3d(center).sub(MARGIN, MARGIN, MARGIN);
        var max = new Vector3d(center).add(MARGIN, MARGIN, MARGIN);
        boolean aware = sensor.surveyed == step - 1 && sensor.surveyedFor == sensor.setting;
        sensor.surveyed = step;
        sensor.surveyedFor = sensor.setting;
        if (sensor.setting <= 2) {
            for (var ref : Creatures.touching(world, min, max)) {
                ear.hear(motion(sensor, ref, center, false, aware), WALKED);
            }
        }
        if (sensor.setting == 0 || sensor.setting == 3) {
            for (var ref : DroppedItems.within(world, min, max)) {
                ear.hear(motion(sensor, ref, center, true, aware), FELL);
            }
        }
        if (sensor.cooldown > 0) {
            sensor.cooldown--;
        } else if (ear.tone > 0) {
            double distance = Math.sqrt(ear.nearest);
            sensor.tone = ear.tone;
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
