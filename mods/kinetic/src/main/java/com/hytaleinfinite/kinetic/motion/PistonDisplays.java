package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** One continuous rack or cable shared by all viewers. Only the moving picture is transient. */
final class PistonDisplays {
    private static final String SLIDING = "Sliding";
    private static final Map<World, PistonDisplays> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final String[] SUFFIX = {"Down", "Up", "North", "South", "West", "East"};
    private final Map<Long, Line> lines = new HashMap<>();
    private LongOpenHashSet hidden = new LongOpenHashSet();
    private LongOpenHashSet visibleRack = new LongOpenHashSet();

    static PistonDisplays of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new PistonDisplays());
    }

    void begin() {
        lines.values().forEach(line -> line.used = false);
        visibleRack.clear();
    }

    void finish(World world, long[] parts) {
        lines.values().removeIf(line -> {
            if (line.used) {
                return false;
            }
            line.trim(world, 0);
            return true;
        });
        for (long pos : hidden) {
            if (!visibleRack.contains(pos)) {
                uncover(world, pos);
            }
        }
        // Saved Sliding states can return without their original drive after a section load.
        for (long pos : parts) {
            if (!visibleRack.contains(pos) && !hidden.contains(pos)) {
                uncover(world, pos);
            }
        }
        LongOpenHashSet previous = hidden;
        hidden = visibleRack;
        visibleRack = previous;
    }

    private static void uncover(World world, long pos) {
        if (!loaded(world, pos)) {
            return;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (SLIDING.equals(Blocks.state(world, x, y, z))) {
            switch (id(world, pos)) {
                case HEAD, STICKY_HEAD, ROD, POLE, ROPE, HOOK -> Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
                default -> {}
            }
        }
    }

    static void show(World world, long base, Direction face, LinearDrive drive, int rear, boolean sticky) {
        show(world, base, face, drive, rear, sticky ? STICKY : PISTON, false);
    }

    static void cable(World world, long base, LinearDrive drive) {
        show(world, base, Direction.DOWN, drive, 0, PULLEY, false);
    }

    static boolean moving(World world, long base) {
        Line line = of(world).lines.get(base);
        return line != null && line.used && !line.parked;
    }

    @Nullable
    static StrokeLoad previous(World world, long base) {
        Line line = of(world).lines.get(base);
        return line == null ? null : line.previous;
    }

    static void release(World world, long base) {
        Line line = of(world).lines.remove(base);
        if (line != null) line.trim(world, 0);
    }

    /** An ordinary bare rack needs no idle entities when no viewer tracks the drive. */
    static boolean viewed(World world, long base) {
        int x = ChunkUtil.chunkCoordinate(BlockPos.x(base));
        int y = ChunkUtil.chunkCoordinate(BlockPos.y(base));
        int z = ChunkUtil.chunkCoordinate(BlockPos.z(base));
        for (var player : world.getPlayerRefs()) {
            if (player.getChunkTracker().isLoaded(world.getChunkStore(), x, y, z)) return true;
        }
        return false;
    }

    static void hold(World world, long base, Direction face, LinearDrive drive, String name) {
        int rear = PULLEY.equals(name) ? 0 : PistonRack.count(world, base, face.opposite());
        if (!PULLEY.equals(name)) {
            if (drive.length + rear == 0 || drive.length + rear > LinearDrive.MAX) return;
            long end = offset(base, face.opposite(), rear + 1);
            if (inBounds(world, end) && !loaded(world, end)) return;
            String other = id(world, end);
            if (rear > 0 && (PISTON.equals(other) || STICKY.equals(other)) && facing(world, end) == face.opposite()) return;
        }
        show(world, base, face, drive, rear, name, true);
    }

    private static void show(World world, long base, Direction face, LinearDrive drive, int rear, String name, boolean parked) {
        PistonDisplays scene = of(world);
        Line line = scene.lines.computeIfAbsent(base, ignored -> new Line());
        double head = drive.position();
        boolean cable = PULLEY.equals(name);
        // Preserve the complete animation around the hook on short lines.
        // Only the straight run more than eight blocks away can stay as real rope.
        int first = cable ? Math.max(1, drive.length - 7) : -rear;
        int count = cable ? Math.max(1, (int) Math.ceil(head) - first + 1) : drive.length + rear + 1;
        // Do not send fresh transforms or rebuild all the model keys for an idle rack.
        boolean unchanged = parked && line.parked && line.face == face && name.equals(line.name)
            && line.length == drive.length && line.slots.size() == count;
        for (int i = 0; i < count; i++) {
            if (unchanged && line.slots.get(i).live(world) != null) continue;
            String part = i == 0 ? section(name, true) : cable ? ROPE : i <= head ? ROD : POLE;
            String item = "Kinetic_Sliding_" + part.substring("Kinetic_".length()) + "_" + SUFFIX[face.ordinal()];
            double along = head - i;
            Vector3d center = new Vector3d(BlockPos.x(base) + .5 + face.dx * along,
                BlockPos.y(base) + .5 + face.dy * along, BlockPos.z(base) + .5 + face.dz * along);
            // At zero the real drive already has a flush crown or throat. Stow just the
            // cap inside it, retaining the tracked entity for the first visible fraction.
            if (!line.move(world, i, item, center, i == 0 && head == 0)) {
                return;
            }
        }
        // Keep the real blocks, ownership and collision in the world. Mask only after all props exist.
        for (int i = first; i <= drive.length; i++) {
            if (i == 0) {
                continue;
            }
            long pos = offset(base, face, i);
            String expected = i < 0 ? POLE : section(name, i == drive.length);
            if (scene.visibleRack.contains(pos) || !expected.equals(id(world, pos))
                || !Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), SLIDING)) {
                return;
            }
        }
        for (int i = first; i <= drive.length; i++) {
            if (i != 0) {
                scene.visibleRack.add(offset(base, face, i));
            }
        }
        line.trim(world, count);
        line.name = name;
        line.face = face;
        line.length = drive.length;
        line.previous = drive.travel < 0 ? drive.cargo : null;
        line.parked = parked;
        line.used = true;
    }

    List<Ref<EntityStore>> entities(World world, long base, boolean parked) {
        Line line = lines.get(base);
        if (line == null || !line.used || line.parked != parked) {
            return List.of();
        }
        List<Ref<EntityStore>> refs = new ArrayList<>(line.slots.size());
        for (Prop part : line.slots) {
            var ref = part.live(world);
            if (ref != null) {
                refs.add(ref);
            }
        }
        return List.copyOf(refs);
    }

    /** Never hold a world through its entity store. A collected ref can still be resolved by UUID. */
    private record Prop(String item, UUID id, WeakReference<Ref<EntityStore>> ref) {
        @Nullable
        Ref<EntityStore> live(World world) {
            var current = ref.get();
            if (current == null || !current.isValid()) {
                current = world.getEntityStore().getRefFromUUID(id);
            }
            return current != null && current.isValid() && current.getStore() == world.getEntityStore().getStore() ? current : null;
        }

        void remove(World world) {
            var current = live(world);
            if (current != null) {
                current.getStore().removeEntity(current, RemoveReason.REMOVE);
            }
        }
    }

    private static final class Line {
        final List<Prop> slots = new ArrayList<>();
        boolean used;
        boolean parked;
        StrokeLoad previous;
        String name;
        Direction face;
        int length;

        void trim(World world, int size) {
            while (slots.size() > size) {
                slots.removeLast().remove(world);
            }
        }

        boolean move(World world, int i, String name, Vector3d center, boolean stowed) {
            Prop slot = i < slots.size() ? slots.get(i) : null;
            var ref = slot == null ? null : slot.live(world);
            var store = world.getEntityStore().getStore();
            if (ref == null || !slot.item.equals(name)) {
                Item item = Item.getAssetMap().getAsset(name);
                if (item == null || !name.equals(item.getId()) || !item.isVariant() || item.hasBlockType()
                    || item.getModel() == null || item.getTexture() == null) return false;
                var stack = new ItemStack(name, 1);
                if (ref == null) {
                    ref = ItemDisplays.spawn(store, new ItemDisplays.Shown(stack, center, 0, stowed ? 0f : 2f));
                    if (ref == null || !ref.isValid()) return false;
                } else {
                    // Pole and rod are the same piece with different cladding. A remove
                    // and spawn here used to split the rack on each integer crossing.
                    var model = store.getComponent(ref, ItemComponent.getComponentType());
                    if (model == null) return false;
                    stack.setOverrideDroppedItemAnimation(true);
                    model.setItemStack(stack);
                }
                var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
                if (uuid == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                    return false;
                }
                Prop next = new Prop(name, uuid.getUuid(), new WeakReference<>(ref));
                if (slot == null) slots.add(next);
                else slots.set(i, next);
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
            if (transform == null || scale == null) return false;
            if (!transform.getPosition().equals(center)) transform.setPosition(center);
            float size = stowed ? 0f : 2f;
            if (scale.getScale() != size) scale.setScale(size);
            return true;
        }
    }
}
