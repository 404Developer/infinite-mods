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
    private static final int SECONDS = 45;
    private static final int MARKERS = 32;
    private static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String BLOCKED = "Infinite_Outline_In_The_Way";
    private static final Map<World, Map<PlayerRef, GlueSelection>> PENDING =
        Collections.synchronizedMap(new WeakHashMap<>());

    final long first;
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
            if (!choice.valid(world)) {
                choice.replaced = true;
                choice.hide(viewer);
            } else if (ItemStack.isEmpty(held) || !CabinGlue.ITEM.equals(held.getItemId())) {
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
        var hit = head == null || eye == null ? null
            : WorkshopAim.trace(world, eye, new Vector3d(head.getDirection()), REACH);
        long end = hit == null ? first : BlockPos.pack(hit.x, hit.y, hit.z);
        Rail track = hit == null ? null : Rail.at(world, hit.x, hit.y, hit.z);
        if (track != null && track.parked() && track.phase() == 0 && track.body() == null) {
            end = BlockPos.offset(end, 0, 1, 0);
        }
        if (visible && end == last && world.getTick() < refresh) {
            return;
        }
        if (last != end) {
            hide(viewer);
        }
        last = end;
        visible = true;
        refresh = world.getTick() + world.getTps();
        mark(ref, store, first, OUTLINE);
        if (first == end) {
            return;
        }
        int dx = BlockPos.x(end) - BlockPos.x(first);
        int dy = BlockPos.y(end) - BlockPos.y(first);
        int dz = BlockPos.z(end) - BlockPos.z(first);
        if (Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) >= Bonds.MAX_SIDE
            || !near(transform.getPosition(), end) || !Bonds.selectable(world, end)) {
            mark(ref, store, end, BLOCKED);
            return;
        }
        mark(ref, store, end, OUTLINE);
        // Small builds show their actual blocks. Large boxes show the eight extreme corners.
        int volume = (Math.abs(dx) + 1) * (Math.abs(dy) + 1) * (Math.abs(dz) + 1);
        boolean corners = volume > Bonds.MAX_BLOCKS;
        long[] cells = new long[corners ? 8 : volume];
        int count = 0;
        for (int y = 0; y <= Math.abs(dy); y += stride(dy, corners)) {
            for (int z = 0; z <= Math.abs(dz); z += stride(dz, corners)) {
                for (int x = 0; x <= Math.abs(dx); x += stride(dx, corners)) {
                    long pos = BlockPos.offset(first, x * Integer.signum(dx), y * Integer.signum(dy), z * Integer.signum(dz));
                    if (pos != first && pos != end && (corners || Elevators.type(world, pos) != BlockType.EMPTY)) {
                        cells[count++] = pos;
                    }
                }
            }
        }
        // Keep both ends visible and distribute the remaining markers across the whole build.
        int shown = Math.min(count, MARKERS - 2);
        for (int i = 0; i < shown; i++) {
            long pos = cells[i * count / shown];
            mark(ref, store, pos, corners || Bonds.selectable(world, pos) ? OUTLINE : BLOCKED);
        }
    }

    private static int stride(int delta, boolean corners) {
        return corners ? Math.max(1, Math.abs(delta)) : 1;
    }

    private void hide(PlayerRef viewer) {
        if (!visible) {
            return;
        }
        visible = false;
        int x = BlockPos.x(first), y = BlockPos.y(first), z = BlockPos.z(first);
        int u = BlockPos.x(last), v = BlockPos.y(last), w = BlockPos.z(last);
        viewer.getPacketHandler().writeNoCache(new CancelParticleSystems(
            new Position(Math.min(x, u), Math.min(y, v), Math.min(z, w)),
            new Position(Math.max(x, u) + 1, Math.max(y, v) + 1, Math.max(z, w) + 1),
            new String[]{OUTLINE, BLOCKED}, true));
    }

    static void flash(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long[] blocks) {
        int count = Math.min(blocks.length, MARKERS);
        for (int i = 0; i < count; i++) {
            mark(ref, entities, blocks[i * blocks.length / count], OUTLINE);
        }
    }

    private static void mark(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long pos, String effect) {
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        ParticleUtil.spawnParticleEffect(effect, at, List.of(ref), entities);
    }
}
