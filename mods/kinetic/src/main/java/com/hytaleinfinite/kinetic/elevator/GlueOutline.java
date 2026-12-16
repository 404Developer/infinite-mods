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
    private static final String[] JOINTS = names("Rim", "Bond");
    private static final String[] SELECTION = names("Select");
    private static final Map<World, Map<PlayerRef, Saved>> VIEWS =
        Collections.synchronizedMap(new WeakHashMap<>());

    private final String[] effects;
    private final Map<Stroke, Long> visible = new HashMap<>();
    private List<Stroke> strokes = List.of();
    private long refresh;

    private GlueOutline(String[] effects) {
        this.effects = effects;
    }

    static GlueOutline selection() {
        return new GlueOutline(SELECTION);
    }

    private static String[] names(String... layers) {
        String[] ids = new String[9 * layers.length];
        for (int i = 0; i < layers.length; i++) {
            for (int axis = 0; axis < 3; axis++) {
                int index = i * 9 + axis;
                ids[index] = "Kinetic_Glue_" + layers[i] + "_" + "XYZ".charAt(axis);
                ids[index + 3] = ids[index] + "_4";
                ids[index + 6] = ids[index] + "_16";
            }
        }
        return ids;
    }

    private String effect(Stroke line) {
        int layer = line.perimeter() ? 0 : 9;
        return effects[layer + line.axis() + (line.length() == 16 ? 6 : line.length() == 4 ? 3 : 0)];
    }

    List<Stroke> strokes() {
        return strokes;
    }

    /** Cache the unmasked edges separately. Moving the cursor can then reveal a saved line
     * without rebuilding a large assembly, and cannot change another player's view. */
    private static final class Saved {
        final GlueOutline outline = new GlueOutline(JOINTS);
        private final Vector3d focus = new Vector3d();
        private List<Bonds.Face> faces = List.of();
        private List<Stroke> saved = List.of();
        private List<Stroke> gold = List.of();

        void update(World world, PlayerRef player, Vector3d eye) {
            var nearby = CabinGlue.nearby(world, eye);
            boolean refocus = saved.size() >= GlueLines.MAX_STROKES && focus.distanceSquared(eye) >= 1;
            boolean changed = refocus || !nearby.equals(faces);
            if (changed) {
                faces = nearby;
                focus.set(eye);
                saved = GlueLines.joints(nearby, eye);
            }
            var pending = GlueSelection.preview(world, player);
            if (changed || !pending.equals(gold)) {
                gold = pending;
                outline.show(world, player, GlueLines.uncovered(saved, pending, eye));
            } else {
                outline.renew(world, player);
            }
        }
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
                if (old != null) old.outline.hide(player);
                continue;
            }
            if (views == null) views = VIEWS.computeIfAbsent(world, ignored -> new WeakHashMap<>());
            views.computeIfAbsent(player, ignored -> new Saved()).update(world, player, eye);
        }
    }

    private void renew(World world, PlayerRef player) {
        if (!visible.isEmpty() && world.getTick() >= refresh) paint(world, player, visible.keySet());
    }

    void show(World world, PlayerRef player, List<Stroke> lines) {
        if (lines.equals(strokes)) {
            renew(world, player);
            return;
        }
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
        strokes = lines;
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
        strokes = List.of();
        visible.clear();
        refresh = 0;
    }
}
