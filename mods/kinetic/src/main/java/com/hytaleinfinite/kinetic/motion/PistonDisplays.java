package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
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
        show(world, base, face, drive, rear, sticky ? STICKY : PISTON);
    }

    static void cable(World world, long base, LinearDrive drive) {
        show(world, base, Direction.DOWN, drive, 0, PULLEY);
    }

    private static void show(World world, long base, Direction face, LinearDrive drive, int rear, String name) {
        PistonDisplays scene = of(world);
        Line line = scene.lines.computeIfAbsent(base, ignored -> new Line());
        double head = drive.position();
        boolean cable = PULLEY.equals(name);
        // The cable winds through the housing. One extra section emerges as the hook crosses a cell.
        int count = cable ? (int) Math.ceil(head) : drive.length + rear + 1;
        for (int i = 0; i < count; i++) {
            String part = i == 0 ? section(name, true) : cable ? ROPE : i <= head ? ROD : POLE;
            String item = "Kinetic_Sliding_" + part.substring("Kinetic_".length()) + "_" + SUFFIX[face.ordinal()];
            double along = head - i;
            Vector3d center = new Vector3d(BlockPos.x(base) + .5 + face.dx * along,
                BlockPos.y(base) + .5 + face.dy * along, BlockPos.z(base) + .5 + face.dz * along);
            if (!line.move(world, i, item, center)) {
                return;
            }
        }
        // Keep the real blocks, ownership and collision in the world. Mask only after all props exist.
        for (int i = -rear; i <= drive.length; i++) {
            if (i == 0) {
                continue;
            }
            long pos = offset(base, face, i);
            String expected = i < 0 ? POLE : section(name, i == drive.length);
            if (!expected.equals(id(world, pos))
                || !Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), SLIDING)) {
                return;
            }
        }
        for (int i = -rear; i <= drive.length; i++) {
            if (i != 0) {
                scene.visibleRack.add(offset(base, face, i));
            }
        }
        line.trim(world, count);
        line.used = true;
    }

    List<Ref<EntityStore>> entities(World world, long base) {
        Line line = lines.get(base);
        if (line == null || !line.used) {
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

        void trim(World world, int size) {
            while (slots.size() > size) {
                slots.removeLast().remove(world);
            }
        }

        boolean move(World world, int i, String name, Vector3d center) {
            Prop slot = i < slots.size() ? slots.get(i) : null;
            var ref = slot == null ? null : slot.live(world);
            if (ref != null && slot.item.equals(name)) {
                var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (transform != null) {
                    if (!transform.getPosition().equals(center)) {
                        transform.setPosition(center);
                    }
                    return true;
                }
            }
            Item item = Item.getAssetMap().getAsset(name);
            if (item == null || !name.equals(item.getId()) || !item.isVariant() || item.hasBlockType()
                || item.getModel() == null || item.getTexture() == null) {
                return false;
            }
            var store = world.getEntityStore().getStore();
            ref = ItemDisplays.spawn(store, new ItemDisplays.Shown(new ItemStack(name, 1), center, 0, 2f));
            if (ref == null || !ref.isValid()) {
                return false;
            }
            var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
            if (uuid == null) {
                store.removeEntity(ref, RemoveReason.REMOVE);
                return false;
            }
            Prop next = new Prop(name, uuid.getUuid(), new WeakReference<>(ref));
            if (slot == null) {
                slots.add(next);
            } else {
                slots.set(i, next);
                slot.remove(world);
            }
            return true;
        }
    }
}
