package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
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
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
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
    private static final int CHECK_CELLS = 128;
    private static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String BLOCKED = "Infinite_Outline_In_The_Way";
    private static final Map<World, Map<PlayerRef, GlueSelection>> PENDING =
        Collections.synchronizedMap(new WeakHashMap<>());

    final long first;
    private final GlueOutline outline = GlueOutline.selection();
    private final Vector3d focus = new Vector3d();
    private LongSet previous;
    private List<GlueLines.Stroke> silhouette = List.of();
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

    static List<GlueLines.Stroke> preview(World world, PlayerRef viewer) {
        var pending = get(world, viewer);
        return pending == null ? List.of() : pending.outline.strokes();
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
            // After the initial aim, update on the same ticks as the saved layer.
            int interval = Math.max(1, world.getTps() / 5);
            choice.nextAim = now + interval - now % interval;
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
        long obstruction = blocked ? end : first;
        if (blocked || first == end) {
            outline.show(world, viewer, GlueLines.selection(first, first, eye));
        } else {
            obstruction = trace(world, viewer, eye, end, width * height * depth);
        }
        if (visible && (last != obstruction || obstruction == first)) clearMarker(viewer);
        if (obstruction != first && (!visible || world.getTick() >= refresh)) {
            last = obstruction;
            refresh = world.getTick() + world.getTps();
            visible = true;
            mark(ref, store, obstruction, BLOCKED);
        }
    }

    /** Preview actual occupied cells. A sparse selection can have open corners or holes. */
    private long trace(World world, PlayerRef viewer, Vector3d eye, long end, int volume) {
        var cells = occupied(world, eye, first, end);
        if (cells.size() > Bonds.MAX_BLOCKS) {
            outline.show(world, viewer, GlueLines.selection(first, first, eye));
            return end;
        }
        if (cells.size() == volume) {
            outline.show(world, viewer, GlueLines.selection(first, end, eye));
        } else {
            if (!eye.equals(focus) || !cells.equals(previous)) {
                silhouette = GlueLines.selection(cells, eye);
                previous = cells;
                focus.set(eye);
            }
            outline.show(world, viewer, silhouette);
        }
        // The expensive eligibility hint is only for small selections. Joining still performs
        // its own complete validation, including every block outside the preview radius.
        if (volume <= CHECK_CELLS) {
            for (var it = cells.iterator(); it.hasNext();) {
                long cell = it.nextLong();
                if (cell != first && cell != end && distanceSquared(eye, cell) <= Bonds.VIEW_RANGE * Bonds.VIEW_RANGE
                        && !Bonds.selectable(world, cell)) return cell;
            }
        }
        return first;
    }

    /** Read each loaded section once per aim. A two-cell margin keeps the clipping boundary
     * outside the visible edges, including the diagonal neighbours used to classify corners. */
    private static LongSet occupied(World world, Vector3d eye, long a, long b) {
        int range = Bonds.VIEW_RANGE + 2;
        int x0 = Math.max((int) Math.floor(eye.x) - range, Math.min(BlockPos.x(a), BlockPos.x(b)));
        int y0 = Math.max((int) Math.floor(eye.y) - range, Math.min(BlockPos.y(a), BlockPos.y(b)));
        int z0 = Math.max((int) Math.floor(eye.z) - range, Math.min(BlockPos.z(a), BlockPos.z(b)));
        int x1 = Math.min((int) Math.floor(eye.x) + range, Math.max(BlockPos.x(a), BlockPos.x(b)));
        int y1 = Math.min((int) Math.floor(eye.y) + range, Math.max(BlockPos.y(a), BlockPos.y(b)));
        int z1 = Math.min((int) Math.floor(eye.z) + range, Math.max(BlockPos.z(a), BlockPos.z(b)));
        var cells = new LongOpenHashSet();
        int mask = ChunkUtil.SIZE_MASK;
        for (int sx = x0; sx <= x1; sx = (sx | mask) + 1) {
            for (int sz = z0; sz <= z1; sz = (sz | mask) + 1) {
                for (int sy = y0; sy <= y1; sy = (sy | mask) + 1) {
                    var section = Blocks.section(world, sx, sy, sz);
                    if (section == null) continue;
                    collect(section, cells, sx, sy, sz,
                        Math.min(x1, sx | mask), Math.min(y1, sy | mask), Math.min(z1, sz | mask));
                    if (cells.size() > Bonds.MAX_BLOCKS) return cells;
                }
            }
        }
        return cells;
    }

    private static void collect(BlockSection section, LongSet cells, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    if (section.get(x, y, z) == BlockType.EMPTY_ID) continue;
                    cells.add(BlockPos.pack(x, y, z));
                    if (cells.size() > Bonds.MAX_BLOCKS) return;
                }
            }
        }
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

    /** One confirmation marker leaves the fine joints readable while the saved outline appears. */
    static void flash(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long[] blocks) {
        var eye = BlockHit.eye(entities, ref);
        if (eye == null || !eye.isFinite() || blocks.length == 0) return;
        var center = new Vector3d();
        for (long pos : blocks) center.add(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        center.div(blocks.length);
        long nearest = blocks[0];
        double best = Double.POSITIVE_INFINITY;
        for (long pos : blocks) {
            if (distanceSquared(eye, pos) > Bonds.VIEW_RANGE * Bonds.VIEW_RANGE) continue;
            double distance = distanceSquared(center, pos);
            if (distance < best) {
                nearest = pos;
                best = distance;
            }
        }
        if (Double.isFinite(best)) mark(ref, entities, nearest, OUTLINE);
    }

    private static void mark(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, long pos, String effect) {
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        ParticleUtil.spawnParticleEffect(effect, at, List.of(ref), entities);
    }
}
