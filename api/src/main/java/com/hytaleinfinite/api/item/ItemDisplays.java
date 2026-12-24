package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.BlockyModelBoundsParser;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Items that lie on blocks for players to see what's there, on a depot, say, or ride along on a
 * belt. They're only a show of what the block holds: nobody can pick them up, they don't fall or
 * disappear, and they aren't saved with the world.
 *
 * <p>Make one of these for each kind of block that shows items. Every tick, tell it which of those
 * blocks there are ({@link #keep}) and what each of them shows ({@link #show}), from a
 * {@link WorldTicks} handler.
 */
public final class ItemDisplays {
    /**
     * An item as it's shown.
     *
     * @param item what it is; just one is shown, however many it's a stack of
     * @param at where it lies: the middle of its underside
     * @param yaw how far round it's turned, in radians
     * @param pitch how far its front's tipped up, in radians
     * @param scale how big it is, against one that's been dropped
     */
    public record Shown(@Nonnull ItemStack item, @Nonnull Vector3d at, float yaw, float pitch, float scale) {
        /** An item that lies flat. */
        public Shown(@Nonnull ItemStack item, @Nonnull Vector3d at, float yaw, float scale) {
            this(item, at, yaw, 0, scale);
        }

        /** Whether this is the same thing as another, as big, wherever each lies. */
        boolean isLike(@Nonnull Shown other) {
            return item.getItemId().equals(other.item.getItemId()) && scale == other.scale;
        }

        /** Whether this lies just as another does. */
        boolean isAt(@Nonnull Shown other) {
            return at.equals(other.at) && yaw == other.yaw && pitch == other.pitch;
        }
    }

    /** The most of a stack that are shown, in a pile (see {@link #pile}). */
    public static final int PILE = 3;
    /** How each thing in a pile lies: how far round it's turned, in radians, and how far to one side, in blocks. */
    private static final float[] PILE_TURNS = {0, 0.3f, -0.25f};
    private static final double[] PILE_SHIFTS = {0, 0.035, -0.035};
    /** How big an item lying in the world is, against its model as a block would show it. */
    private static final double DRAWN = 0.53;
    /** Scale a native item display to a fraction of its full block model. */
    public static float blockScale(double blocks) { return (float) (blocks / DRAWN); }

    /** The least and the most that a thing in a pile is lifted over the one under it, in blocks. */
    private static final double LEAST_LIFT = 0.04;
    private static final double MOST_LIFT = 0.2;
    /** How tall items' models are, in blocks, by name. */
    private static final Map<String, Double> HEIGHTS = new ConcurrentHashMap<>();

    /** An item being shown, and the entity that shows it. */
    private record Display(Shown shown, Ref<EntityStore> entity) {}

    /** What each block is showing, in its places, by where the block is, packed (see {@link BlockPos}). */
    private final WorldCache<Long2ObjectOpenHashMap<List<Display>>> worlds = new WorldCache<>();

    /**
     * A stack as a pile of things to show: as many as there are, up to {@link #PILE}, each turned a
     * little from the one under it and put a little to one side, so that they can be told apart.
     *
     * @param quantity how many there are
     * @param at where the pile stands: the middle of its underside
     * @param yaw how far round it's turned, in radians
     * @param scale how big each thing is, against one that's been dropped
     */
    @Nonnull
    public static List<Shown> pile(@Nonnull ItemStack item, int quantity, @Nonnull Vector3d at, float yaw, float scale) {
        List<Shown> pile = new ArrayList<>();
        double lift = lift(item) * scale;
        for (int i = 0; i < Math.min(quantity, PILE); i++) {
            double shift = PILE_SHIFTS[i] * scale;
            Vector3d place = new Vector3d(at).add(Math.cos(yaw) * shift, i * lift, -Math.sin(yaw) * shift);
            pile.add(new Shown(item, place, yaw + PILE_TURNS[i], scale));
        }
        return pile;
    }

    /** Take these away on the world's thread, for a mod that is being unloaded and can't do so itself. */
    public static void dismiss(@Nonnull World world, @Nonnull List<Ref<EntityStore>> shown) {
        if (shown.isEmpty()) return;
        world.execute(() -> {
            for (var ref : shown) {
                if (ref.isValid()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        });
    }

    /** How far one of these is lifted over another, for it to lie on it. */
    private static double lift(ItemStack item) {
        String model = item.getItem().getModel();
        double height = model == null ? 1 : HEIGHTS.computeIfAbsent(model, ItemDisplays::height);
        return Math.clamp(height * DRAWN, LEAST_LIFT, MOST_LIFT);
    }

    private static double height(String model) {
        try {
            Box box = BlockyModelBoundsParser.computeBounds(model);
            return box == null ? 0 : box.max.y;
        } catch (RuntimeException e) {
            return 0; // The game can't read the model: it's a thin thing, for all we know.
        }
    }

    /**
     * Shows these items at a block, in place of those shown there before.
     *
     * @param pos the block, packed (see {@link BlockPos})
     * @param items what to show, in so many places: null for nothing in that one. An item that's
     *     shown in its place already is moved, if it lies elsewhere now, or left alone: so keep
     *     each to its own.
     */
    public void show(@Nonnull World world, long pos, @Nonnull Shown... items) {
        show(world, pos, false, items);
    }

    /** A fixed assembly can change a lamp or direction arrow without replacing the entity. */
    public void showVariants(@Nonnull World world, long pos, @Nonnull Shown... items) {
        show(world, pos, true, items);
    }

    /** The caller may observe tracking of a display while this collection owns its lifetime. */
    @Nullable
    public Ref<EntityStore> live(@Nonnull World world, long pos, int slot) {
        var blocks = worlds.get(world);
        var parts = blocks == null ? null : blocks.get(pos);
        var part = parts == null || slot < 0 || slot >= parts.size() ? null : parts.get(slot);
        return part == null || !part.entity().isValid() ? null : part.entity();
    }

    private void show(World world, long pos, boolean variants, Shown[] items) {
        Long2ObjectOpenHashMap<List<Display>> blocks = worlds.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>());
        List<Display> places = blocks.get(pos);
        if (places == null) {
            places = new ArrayList<>(items.length);
            blocks.put(pos, places);
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (int i = 0; i < Math.max(items.length, places.size()); i++) {
            Shown wanted = i < items.length ? items[i] : null;
            Display old = i < places.size() ? places.get(i) : null;
            boolean there = old != null && old.entity().isValid();
            if (there && wanted != null && wanted.scale() == old.shown().scale()) {
                boolean same = wanted.isLike(old.shown());
                if (!same && variants) {
                    var item = store.getComponent(old.entity(), ItemComponent.getComponentType());
                    if (item != null) {
                        item.setItemStack(stationary(wanted));
                        old = new Display(wanted, old.entity());
                        places.set(i, old);
                        move(store, old.entity(), wanted);
                        continue;
                    }
                }
                if (same) {
                    if (!wanted.isAt(old.shown())) {
                        move(store, old.entity(), wanted);
                        places.set(i, new Display(wanted, old.entity()));
                    }
                    continue;
                }
            }
            if (there) {
                store.removeEntity(old.entity(), RemoveReason.REMOVE);
            }
            Ref<EntityStore> entity = wanted == null ? null : spawn(store, wanted);
            Display display = entity == null ? null : new Display(wanted, entity);
            if (i < places.size()) {
                places.set(i, display);
            } else {
                places.add(display);
            }
        }
    }

    /**
     * Takes away what's shown at every block that isn't one of these.
     *
     * @param positions packed (see {@link BlockPos})
     */
    public void keep(@Nonnull World world, @Nonnull long[] positions) {
        Long2ObjectOpenHashMap<List<Display>> blocks = worlds.get(world);
        if (blocks == null || blocks.isEmpty()) {
            return;
        }
        LongOpenHashSet kept = new LongOpenHashSet(positions);
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (ObjectIterator<Long2ObjectMap.Entry<List<Display>>> it = blocks.long2ObjectEntrySet().iterator(); it.hasNext(); ) {
            Long2ObjectMap.Entry<List<Display>> entry = it.next();
            if (kept.contains(entry.getLongKey())) {
                continue;
            }
            for (Display display : entry.getValue()) {
                if (display != null && display.entity().isValid()) {
                    store.removeEntity(display.entity(), RemoveReason.REMOVE);
                }
            }
            it.remove();
        }
    }

    /** What's being shown at a block, in its places: null for nothing in one. */
    @Nonnull
    public List<ItemStack> shown(@Nonnull World world, int x, int y, int z) {
        Long2ObjectOpenHashMap<List<Display>> blocks = worlds.get(world);
        List<Display> places = blocks == null ? null : blocks.get(BlockPos.pack(x, y, z));
        List<ItemStack> items = new ArrayList<>();
        if (places != null) {
            for (Display display : places) {
                items.add(item(display));
            }
        }
        return items;
    }

    @Nullable
    private static ItemStack item(@Nullable Display display) {
        if (display == null || !display.entity().isValid()) {
            return null;
        }
        ItemComponent item = display.entity().getStore().getComponent(display.entity(), ItemComponent.getComponentType());
        return item == null ? null : item.getItemStack();
    }

    private static ItemStack stationary(Shown shown) {
        var item = new ItemStack(shown.item().getItemId(), 1);
        item.setOverrideDroppedItemAnimation(true);
        return item;
    }

    private static void move(Store<EntityStore> store, Ref<EntityStore> entity, Shown to) {
        TransformComponent transform = store.getComponent(entity, TransformComponent.getComponentType());
        if (transform != null) {
            transform.setPosition(to.at());
            transform.setRotation(new Rotation3f(to.pitch(), to.yaw(), 0));
        }
    }

    /**
     * Spawn a single stationary display whose lifetime the caller manages on the world thread.
     * As with displays on belts, the stack cannot be collected or merged. Remove the returned
     * entity when the display ends. Its position is the origin of the supplied item model.
     */
    @Nullable
    public static Ref<EntityStore> spawn(@Nonnull Store<EntityStore> store, @Nonnull Shown shown) {
        ItemStack item = stationary(shown);
        Rotation3f rotation = new Rotation3f(shown.pitch(), shown.yaw(), 0);
        Holder<EntityStore> entity = EntityStore.REGISTRY.newHolder();
        entity.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(shown.at()), rotation));
        entity.addComponent(HeadRotation.getComponentType(), new HeadRotation(new Rotation3f(0, shown.yaw(), 0)));
        entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        entity.addComponent(ItemComponent.getComponentType(), new ItemComponent(item));
        entity.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(shown.scale()));
        entity.addComponent(PropComponent.getComponentType(), PropComponent.get());
        entity.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        entity.addComponent(PreventPickup.getComponentType(), PreventPickup.INSTANCE);
        entity.addComponent(PreventItemMerging.getComponentType(), PreventItemMerging.INSTANCE);
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        return store.addEntity(entity, AddReason.SPAWN);
    }
}
