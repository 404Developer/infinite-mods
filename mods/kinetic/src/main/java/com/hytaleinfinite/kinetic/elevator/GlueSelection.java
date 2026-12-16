package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A private, temporary corner. Only the owning world's thread touches its player map. */
final class GlueSelection {
    private static final int REACH = 8;
    private static final int PREVIEW_RANGE = REACH + 2 * Bonds.MAX_SIDE;
    private static final int SECONDS = 120;
    private static final int MARKERS = 32;
    private static final int CHECK_CELLS = 128;
    private static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String BLOCKED = "Infinite_Outline_In_The_Way";
    private static final Map<World, Map<PlayerRef, GlueSelection>> PENDING =
        Collections.synchronizedMap(new WeakHashMap<>());

    final long first;
    private final GlueOutline outline = GlueOutline.selection();
    private final WeakReference<Ref<EntityStore>> session;
    private final String material;
    private final int rotation;
    private final long expires;
    private boolean replaced;
    private long nextAim;
    private long refresh;
    private long last;
    private boolean visible;

    private GlueSelection(World world, Ref<EntityStore> ref, long pos) {
        first = last = pos;
        session = new WeakReference<>(ref);
        material = Elevators.id(world, pos);
        rotation = rotation(world, pos);
        expires = world.getTick() + (long) SECONDS * world.getTps();
    }

    @Nullable
    static GlueSelection get(World world, PlayerRef viewer) {
        var choices = PENDING.get(world);
        GlueSelection choice = choices == null ? null : choices.get(viewer);
        // A world transfer or respawn can replace the actor before the next cleanup tick.
        if (choice != null && !choice.belongsTo(viewer.getReference())) {
            choices.remove(viewer);
            return null;
        }
        return choice;
    }

    private boolean belongsTo(@Nullable Ref<EntityStore> ref) {
        var owner = session.get();
        return owner != null && owner.isValid() && owner.equals(ref);
    }

    static void begin(World world, PlayerRef viewer, Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long pos) {
        var choice = new GlueSelection(world, viewer.getReference(), pos);
        PENDING.computeIfAbsent(world, ignored -> new WeakHashMap<>()).put(viewer, choice);
        mark(ref, entities, pos, OUTLINE);
        choice.visible = true;
        choice.refresh = world.getTick() + world.getTps();
    }

    static void clear(World world, PlayerRef viewer) {
        var choices = PENDING.get(world);
        var choice = choices == null ? null : choices.remove(viewer);
        if (choice != null) {
            choice.hide(viewer);
        }
    }

    /** A corner removed and replaced by identical material must be picked again. */
    static void replaced(World world, long pos) {
        var choices = PENDING.get(world);
        if (choices != null) {
            for (var choice : choices.values()) {
                if (choice.first == pos) {
                    choice.replaced = true;
                }
            }
        }
    }

    boolean valid(World world) {
        return !replaced && world.getTick() < expires && material.equals(Elevators.id(world, first))
            && rotation == rotation(world, first) && Bonds.selectable(world, first);
    }

    boolean loaded(World world) {
        return Blocks.sectionRef(world, BlockPos.x(first), BlockPos.y(first), BlockPos.z(first)) != null;
    }

    private static int rotation(World world, long pos) {
        return Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).index();
    }

    static boolean near(Vector3d at, long pos) {
        return distanceSquared(at, pos) <= REACH * REACH;
    }

    private static double distanceSquared(Vector3d at, long pos) {
        return at.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
    }

    static void tick(World world) {
        var choices = PENDING.get(world);
        if (choices == null || choices.isEmpty()) {
            return;
        }
        var store = world.getEntityStore().getStore();
        long now = world.getTick();
        for (var it = choices.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            PlayerRef viewer = entry.getKey();
            GlueSelection choice = entry.getValue();
            Ref<EntityStore> ref = viewer.getReference();
            if (ref == null || !choice.belongsTo(ref) || ref.getStore() != store
                || store.getComponent(ref, PlayerRef.getComponentType()) != viewer) {
                it.remove();
                continue;
            }
            boolean dead = store.getComponent(ref, DeathComponent.getComponentType()) != null;
            if (dead || now >= choice.expires) {
                it.remove();
                choice.hide(viewer);
                if (!dead) {
                    viewer.sendMessage(Message.translation("kinetic.glue.expired"));
                }
                continue;
            }
            if (now < choice.nextAim) {
                continue;
            }
            choice.nextAim = now + Math.max(1, world.getTps() / 5);
            ItemStack held = InventoryComponent.getItemInHand(store, ref);
            if (!CabinGlue.holding(held) || !choice.loaded(world)) {
                choice.hide(viewer);
            } else if (!choice.valid(world)) {
                choice.replaced = true;
                choice.hide(viewer);
            } else {
                choice.show(world, viewer, ref);
            }
        }
    }

    /** Follow the current aim without treating it as a click or loading distant terrain. */
    private void show(World world, PlayerRef viewer, Ref<EntityStore> ref) {
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null || !(distanceSquared(transform.getPosition(), first) <= PREVIEW_RANGE * PREVIEW_RANGE)) {
            hide(viewer);
            return;
        }
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(store, ref);
        if (eye == null || !eye.isFinite()) {
            hide(viewer);
            return;
        }
        var hit = head == null ? null
            : WorkshopAim.trace(world, eye, new Vector3d(head.getDirection()), REACH);
        long end = hit == null ? first : BlockPos.pack(hit.x, hit.y, hit.z);
        Rail track = hit == null ? null : Rail.at(world, hit.x, hit.y, hit.z);
        if (track != null && track.parked() && track.phase() == 0 && track.body() == null) {
            end = BlockPos.offset(end, 0, 1, 0);
        }
        int width = Math.abs(BlockPos.x(end) - BlockPos.x(first)) + 1;
        int height = Math.abs(BlockPos.y(end) - BlockPos.y(first)) + 1;
        int depth = Math.abs(BlockPos.z(end) - BlockPos.z(first)) + 1;
        boolean blocked = end != first && (Math.max(width, Math.max(height, depth)) > Bonds.MAX_SIDE
            || width * height * depth > Bonds.MAX_VOLUME || !near(transform.getPosition(), end)
            || !Bonds.selectable(world, end));
        outline.show(world, viewer, GlueLines.selection(first, blocked ? first : end, eye));
        long obstruction = blocked ? end : first;
        if (!blocked && end != first && width * height * depth <= CHECK_CELLS) {
            obstruction = obstruction(world, eye, end);
        }
        if (visible && (last != obstruction || obstruction == first)) clearMarker(viewer);
        if (obstruction != first && (!visible || world.getTick() >= refresh)) {
            last = obstruction;
            refresh = world.getTick() + world.getTps();
            visible = true;
            mark(ref, store, obstruction, BLOCKED);
        }
    }

    /** Retain the small-build obstruction hint without scanning a train-sized region every aim update. */
    private long obstruction(World world, Vector3d eye, long end) {
        int x0 = BlockPos.x(first), y0 = BlockPos.y(first), z0 = BlockPos.z(first);
        int x1 = BlockPos.x(end), y1 = BlockPos.y(end), z1 = BlockPos.z(end);
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    long cell = BlockPos.pack(x, y, z);
                    if (cell == first || cell == end || distanceSquared(eye, cell) > Bonds.VIEW_RANGE * Bonds.VIEW_RANGE) continue;
                    var type = Elevators.type(world, cell);
                    if (type != null && type != BlockType.EMPTY && !Bonds.selectable(world, cell)) return cell;
                }
            }
        }
        return first;
    }

    private void hide(PlayerRef viewer) {
        outline.hide(viewer);
        clearMarker(viewer);
    }

    private void clearMarker(PlayerRef viewer) {
        if (!visible) {
            return;
        }
        visible = false;
        int x = BlockPos.x(last), y = BlockPos.y(last), z = BlockPos.z(last);
        viewer.getPacketHandler().writeNoCache(new CancelParticleSystems(
            new Position(x, y, z), new Position(x + 1, y + 1, z + 1),
            new String[]{last == first ? OUTLINE : BLOCKED}, true));
    }

    static void flash(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long[] blocks) {
        var eye = BlockHit.eye(entities, ref);
        if (eye == null) return;
        int count = Math.min(blocks.length, MARKERS);
        for (int i = 0; i < count; i++) {
            long pos = blocks[i * blocks.length / count];
            if (distanceSquared(eye, pos) <= Bonds.VIEW_RANGE * Bonds.VIEW_RANGE) mark(ref, entities, pos, OUTLINE);
        }
    }

    private static void mark(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long pos, String effect) {
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        ParticleUtil.spawnParticleEffect(effect, at, List.of(ref), entities);
    }
}
