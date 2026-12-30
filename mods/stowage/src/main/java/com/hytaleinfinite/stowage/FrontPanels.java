package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.RemoveWorldEvent;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One shared scene per loaded world. Extra observers of the same front cost no extra entities. */
final class FrontPanels {
    private static final int RANGE = 12, PER_VIEWER = 24, MAX_PANELS = 64, MAX_PARTS = 512;
    // Spread first exposure of a large wall over several short batches. After it settles
    // the ordinary ten-tick sweep is the only work, even if players do not look away.
    private static final int BATCH = 72;
    private boolean catchingUp;

    static boolean due(World world) {
        if (world.getTick() % 2 != 0) return false;
        var scene = SCENES.get(world);
        return scene != null && scene.catchingUp;
    }

    private static final WorldCache<FrontPanels> SCENES = new WorldCache<>();
    private final Map<Long, Panel> panels = new HashMap<>();

    private record Observer(UUID id, Vector3d eye, Vector3d gaze) {}
    private record Site(long pos, boolean liquid, RotationTuple pose, double score) {}

    static void register(StowagePlugin plugin) {
        plugin.getEventRegistry().registerGlobal(RemoveWorldEvent.class, event -> SCENES.remove(event.getWorld()));
        Registrations.undo(() -> SCENES.forEach((world, scene) -> world.execute(() -> {
            SCENES.remove(world);
            scene.retire(world);
        })));
    }

    /** A host can leave between sweeps. Retire its scene outside the chunk component callback.
     * If the same position has already been reoccupied, its new owner keeps its own props. */
    static void removed(World world, long pos, Object host) {
        var scene = SCENES.get(world);
        if (scene == null || !world.isInThread() || !scene.panels.containsKey(pos)) return;
        world.execute(() -> {
            var panel = scene.panels.get(pos);
            if (panel != null && panel.host != null && panel.host.get() == host) {
                scene.panels.remove(pos);
                panel.retire(world);
            }
        });
    }

    private static final class Panel {
        final Map<Integer, FrontProp> props = new HashMap<>();
        WeakReference<Object> host, source;
        long revision, balance;
        int rotation;
        Map<Integer, Fronts.Piece> pending;

        void prepare(World world, Site site, Object shell, Object stock, long version, long units) {
            if (host != null && host.get() == shell && source.get() == stock && revision == version
                    && balance == units && rotation == site.pose.index() && intact(world)) return;
            host = new WeakReference<>(shell);
            source = new WeakReference<>(stock);
            revision = version;
            balance = units;
            rotation = site.pose.index();
            pending = shell instanceof Cistern tank ? Fronts.draw(site.pos, site.pose, tank)
                : Fronts.draw(site.pos, site.pose, (Cabinet) shell, (Cabinet) stock);
        }

        boolean intact(World world) {
            for (var prop : props.values()) if (prop.live(world) == null) return false;
            return true;
        }

        void retire(World world) {
            for (var prop : props.values()) prop.remove(world);
            props.clear();
        }

        void apply(World world) {
            if (pending == null) return;
            props.entrySet().removeIf(entry -> {
                if (pending.containsKey(entry.getKey())) return false;
                entry.getValue().remove(world);
                return true;
            });
            for (var entry : pending.entrySet()) {
                if (!props.computeIfAbsent(entry.getKey(), key -> new FrontProp()).paint(world, entry.getValue())) {
                    host = null; // A missing asset or failed spawn must be retried.
                }
            }
            pending = null;
        }
    }

    private void retire(World world) {
        for (var panel : panels.values()) panel.retire(world);
        panels.clear();
    }

    static void show(World world, long[] cabinets, long[] tanks) {
        var viewers = new ArrayList<Observer>();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var eye = BlockHit.eye(ref.getStore(), ref);
            var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
            if (eye != null) viewers.add(new Observer(player.getUuid(), eye,
                head == null ? new Vector3d() : new Vector3d(head.getDirection())));
        }
        if (viewers.isEmpty() || cabinets.length + tanks.length == 0) {
            var old = SCENES.remove(world);
            if (old != null) old.retire(world);
            return;
        }
        var visible = new ArrayList<Site>();
        for (long pos : cabinets) consider(world, viewers, visible, pos, false);
        for (long pos : tanks) consider(world, viewers, visible, pos, true);
        visible.sort(Comparator.comparingDouble(Site::score).thenComparingLong(Site::pos));
        var scene = SCENES.computeIfAbsent(world, ignored -> new FrontPanels());
        int budget = MAX_PARTS, mount = BATCH;
        scene.catchingUp = false;
        var chosen = new HashMap<Long, Panel>();
        for (var site : visible) {
            if (chosen.size() >= Math.min(MAX_PANELS, PER_VIEWER * viewers.size()) || budget == 0) break;
            var panel = scene.panels.get(site.pos);
            if (panel == null && mount == 0) {
                scene.catchingUp = true;
                continue;
            }
            if (!permitted(world, site.pos, viewers)) continue;
            if (panel == null) panel = new Panel();
            if (site.liquid) {
                var tank = Cistern.at(world, site.pos);
                if (tank == null || !tank.intact() || !tank.spec().drawer()) continue;
                panel.prepare(world, site, tank, tank, tank.revision(), 0);
            } else {
                var shell = Cabinet.at(world, site.pos);
                if (shell == null || !shell.available() || !shell.drawer() && shell.displaySlot() < 0) continue;
                var stock = Channels.stock(shell);
                if (stock == null) continue;
                panel.prepare(world, site, shell, stock, shell.revision(), stock.revision());
            }
            int count = panel.pending == null ? panel.props.size() : panel.pending.size();
            if (count > budget) break;
            if (panel.props.isEmpty() && count > 0) {
                if (count > mount) {
                    scene.catchingUp = true;
                    continue;
                }
                mount -= count;
            }
            budget -= count;
            chosen.put(site.pos, panel);
        }
        // Release absent, closed, covered and out-of-range sites before drawing replacements.
        scene.panels.forEach((pos, panel) -> {
            if (!chosen.containsKey(pos)) panel.retire(world);
        });
        scene.panels.clear();
        scene.panels.putAll(chosen);
        for (var panel : chosen.values()) panel.apply(world);
    }

    private static boolean permitted(World world, long pos, ArrayList<Observer> viewers) {
        if (!MachinePermissions.registered()) return true;
        // The server broadcasts physical props. Never rely on the most permissive observer.
        if (!Wall.permitted(world, pos, null, null)) return false;
        for (var viewer : viewers) if (!Wall.permitted(world, pos, null, viewer.id)) return false;
        return true;
    }

    private static void consider(World world, ArrayList<Observer> viewers, ArrayList<Site> sites, long pos, boolean liquid) {
        int x = x(pos), y = y(pos), z = z(pos);
        RotationTuple pose = null;
        Direction face = null;
        double score = Double.POSITIVE_INFINITY;
        for (var viewer : viewers) {
            double dx = x + .5 - viewer.eye.x, dy = y + .5 - viewer.eye.y, dz = z + .5 - viewer.eye.z;
            double distance = dx * dx + dy * dy + dz * dz;
            if (distance > RANGE * RANGE) continue;
            if (pose == null) {
                // An ordinary tray without a display has no public props. Skip it before
                // rotation, scene budgeting and the per-viewer, six-face claim checks.
                if (liquid) {
                    var tank = Cistern.at(world, pos);
                    if (tank == null || tank.spec() == null || !tank.spec().drawer()) return;
                } else {
                    var shell = Cabinet.at(world, pos);
                    if (shell == null || !shell.drawer() && shell.displaySlot() < 0) return;
                }
                pose = Blocks.rotation(world, x, y, z);
                face = Direction.SOUTH.toWorld(pose);
                if (!Blocks.isClear(Blocks.type(world, x + face.dx, y + face.dy, z + face.dz))) return;
            }
            if (dx * face.dx + dy * face.dy + dz * face.dz >= -.5) continue;
            // A crosshair on a far corner of a dense wall takes priority over nearer rows.
            double depth = viewer.gaze.dot(dx, dy, dz);
            double weight = depth > 0 && distance - depth * depth < .76 ? distance - RANGE * RANGE : distance;
            score = Math.min(score, weight);
        }
        if (Double.isFinite(score)) sites.add(new Site(pos, liquid, pose, score));
    }
}
