package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.kinetic.elevator.GlueLines.Stroke;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import org.joml.Vector3d;

/** A private particle layer. A held tool reveals loaded joints independently of any pending selection. */
final class GlueOutline {
    private static final String[] JOINTS = names("Bond");
    private static final String[] SELECTION = names("Select");
    private static final Map<World, Map<PlayerRef, GlueOutline>> VIEWS =
        Collections.synchronizedMap(new WeakHashMap<>());

    private final String[] effects;
    private List<Bonds.Face> faces = List.of();
    private final Map<Stroke, Long> visible = new HashMap<>();
    private final Vector3d focus = new Vector3d();
    private long refresh;

    private GlueOutline(String[] effects) {
        this.effects = effects;
    }

    static GlueOutline selection() {
        return new GlueOutline(SELECTION);
    }

    private static String[] names(String layer) {
        String[] ids = new String[9];
        for (int axis = 0; axis < 3; axis++) {
            ids[axis] = "Kinetic_Glue_" + layer + "_" + "XYZ".charAt(axis);
            ids[axis + 3] = ids[axis] + "_4";
            ids[axis + 6] = ids[axis] + "_16";
        }
        return ids;
    }

    private String effect(Stroke line) {
        return effects[line.axis() + (line.length() == 16 ? 6 : line.length() == 4 ? 3 : 0)];
    }

    static void tick(World world) {
        if (world.getTick() % Math.max(1, world.getTps() / 5) != 0) return;
        var store = world.getEntityStore().getStore();
        var views = VIEWS.get(world);
        if (views != null) {
            views.keySet().removeIf(player -> {
                var ref = player.getReference();
                return ref == null || !ref.isValid() || ref.getStore() != store;
            });
        }
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, PlayerRef.getComponentType()) != player) continue;
            boolean holding = CabinGlue.holding(InventoryComponent.getItemInHand(store, ref))
                && store.getComponent(ref, DeathComponent.getComponentType()) == null;
            var eye = holding ? BlockHit.eye(store, ref) : null;
            if (eye == null || !eye.isFinite()) {
                var old = views == null ? null : views.remove(player);
                if (old != null) old.hide(player);
                continue;
            }
            if (views == null) views = VIEWS.computeIfAbsent(world, ignored -> new WeakHashMap<>());
            var view = views.computeIfAbsent(player, ignored -> new GlueOutline(JOINTS));
            var nearby = CabinGlue.nearby(world, eye);
            // In a dense field the closest strokes can change even if the set of in-range faces hasn't.
            boolean refocus = view.visible.size() >= GlueLines.MAX_STROKES && view.focus.distanceSquared(eye) >= 1;
            if (!refocus && nearby.equals(view.faces)) {
                if (world.getTick() >= view.refresh) view.paint(world, player, view.visible.keySet());
            } else {
                view.faces = nearby;
                view.focus.set(eye);
                view.show(world, player, GlueLines.joints(nearby, eye));
            }
        }
    }

    void show(World world, PlayerRef player, List<Stroke> lines) {
        if (lines.isEmpty()) {
            hide(player);
            return;
        }
        var next = new HashSet<>(lines);
        int retired = 0;
        for (var old : visible.keySet()) {
            if (!next.contains(old)) retired++;
        }
        if (retired * 2 > visible.size()) {
            hide(player);
        } else if (retired > 0) {
            // Crossing the range boundary should only retire the strokes that actually disappeared.
            for (var it = visible.keySet().iterator(); it.hasNext();) {
                var old = it.next();
                if (next.contains(old)) continue;
                player.getPacketHandler().writeNoCache(new CancelParticleSystems(
                    new Position(old.x() - .01, old.y() - .01, old.z() - .01),
                    new Position(old.x() + .01, old.y() + .01, old.z() + .01),
                    new String[]{effect(old)}, true));
                it.remove();
            }
        }
        paint(world, player, next);
    }

    private void paint(World world, PlayerRef player, Set<Stroke> next) {
        if (next.isEmpty()) return;
        var ref = player.getReference();
        var audience = List.of(ref);
        // Each stroke lives for 1.25s. Age them independently so entering the radius just before
        // a renewal doesn't double the brightness of the newly revealed edges.
        long now = world.getTick();
        refresh = Long.MAX_VALUE;
        for (var line : next) {
            Long renew = visible.get(line);
            if (renew == null || now >= renew) {
                var at = new Vector3d(line.x(), line.y(), line.z());
                ParticleUtil.spawnParticleEffect(effect(line), at, audience, ref.getStore());
                renew = now + world.getTps();
                visible.put(line, renew);
            }
            refresh = Math.min(refresh, renew);
        }
    }

    void hide(PlayerRef player) {
        if (visible.isEmpty()) return;
        var min = new Vector3d(Double.POSITIVE_INFINITY);
        var max = new Vector3d(Double.NEGATIVE_INFINITY);
        for (var line : visible.keySet()) {
            var p = new Vector3d(line.x(), line.y(), line.z());
            min.min(p);
            max.max(p);
        }
        player.getPacketHandler().writeNoCache(new CancelParticleSystems(
            new Position(min.x - 1, min.y - 1, min.z - 1), new Position(max.x + 1, max.y + 1, max.z + 1),
            effects, true));
        visible.clear();
        refresh = 0;
    }
}
