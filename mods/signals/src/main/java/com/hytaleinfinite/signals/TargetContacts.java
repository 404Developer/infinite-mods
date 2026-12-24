package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.modules.projectile.config.StandardPhysicsProvider;
import com.hypixel.hytale.server.core.modules.projectile.system.StandardPhysicsTickSystem;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Per-world observations only. The game's physics, impact handlers and entity lifetime remain untouched. */
public final class TargetContacts implements Resource<EntityStore> {
    private static ResourceType<EntityStore, TargetContacts> type;
    // A component can also be stripped from a live entity before its eventual removal.
    private final Map<Ref<EntityStore>, Track> live = new WeakHashMap<>();
    private final List<Sample> pending = new ArrayList<>();

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(TargetContacts.class, TargetContacts::new);
    }

    static void start(JavaPlugin plugin) {
        Query<EntityStore> query = Query.and(TransformComponent.getComponentType(),
            Query.or(Projectile.getComponentType(), ProjectileComponent.getComponentType()));
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new Lifetime(query));
        registry.registerSystem(new AfterPhysics(query));
    }

    @Override public TargetContacts clone() { return new TargetContacts(); }

    static boolean tracked(Store<EntityStore> store, Ref<EntityStore> ref) {
        return store.getComponent(ref, Projectile.getComponentType()) != null
            || store.getComponent(ref, ProjectileComponent.getComponentType()) != null;
    }

    private static final class Track {
        Vector3d previous;
        TargetSurface.Contact lastContact;
        long struck;
        boolean held;

        Track(Vector3d start) { previous = new Vector3d(start); }
    }

    private record Sample(Track track, TargetSurface motion) {}

    /** Physics can recycle its vectors, and an entity can disappear in the step it touched a board. */
    private void sample(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities, Track track) {
        var transform = entities.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null || !transform.getPosition().isFinite()) return;
        var current = transform.getPosition();
        var physics = entities.getComponent(ref, StandardPhysicsProvider.getComponentType());
        var contact = TargetSurface.Contact.read(physics);
        var previous = track.previous;
        boolean fresh = contact != null && !contact.equals(track.lastContact);
        track.lastContact = contact;
        if (!fresh && current.equals(previous)) return;
        track.previous = new Vector3d(current);
        var bounds = entities.getComponent(ref, BoundingBox.getComponentType());
        var box = bounds == null ? null : bounds.getBoundingBox();
        pending.add(new Sample(track, new TargetSurface(previous, track.previous, box, fresh ? contact : null)));
    }

    /** Consume snapshots on the world thread before the existing click and drop pulse is resolved. */
    static void resolve(World world, long[] positions) {
        var contacts = world.getEntityStore().getStore().getResource(type);
        var events = contacts.pending;
        // One lying still sends no more events, and may have been there before the button was.
        contacts.bodies(world, (at, reach) -> press(world, at, at, reach));
        if (events.isEmpty()) return;
        try {
            for (var event : events) {
                var motion = event.motion;
                if (motion.from().isFinite() && motion.to().isFinite() && motion.from().distanceSquared(motion.to()) <= 32 * 32) {
                    press(world, motion.from(), motion.to(), motion.reach());
                }
            }
            if (positions.length == 0) return;
            for (var event : events) {
                var track = event.track;
                if (track.held) {
                    long old = track.struck;
                    if (event.motion.from().distanceSquared(x(old) + .5, y(old) + .5, z(old) + .5) > 2.25) {
                        track.held = false;
                    }
                }
                var hit = event.motion.hit(world, positions);
                // Reject lingering contacts, the return part of a bounce and a final removal sample.
                if (hit == null || track.held && hit.pos() == track.struck) continue;
                var pad = Controls.at(world, hit.pos());
                if (pad == null) continue;
                track.held = true;
                track.struck = hit.pos();
                pad.pending = Math.max(pad.pending, hit.score());
            }
        } finally {
            events.clear();
        }
    }

    private void bodies(World world, BiConsumer<Vector3d, Vector3d> each) {
        var store = world.getEntityStore().getStore();
        for (var ref : live.keySet()) {
            if (ref == null || !ref.isValid() || ref.getStore() != store) continue;
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null || !transform.getPosition().isFinite()) continue;
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            var box = bounds == null ? null : bounds.getBoundingBox();
            each.accept(new Vector3d(transform.getPosition()), TargetSurface.reach(box));
        }
    }

    /** Press every wooden button a projectile has touched on its way. Which comes first makes no difference. */
    private static void press(World world, Vector3d from, Vector3d to, Vector3d reach) {
        var seen = new LongOpenHashSet();
        int parts = Math.max(1, (int) Math.ceil(from.distance(to) * 4));
        for (int i = 0; i <= parts; i++) {
            var at = new Vector3d(from).lerp(to, (double) i / parts);
            for (int a = (int) Math.floor(at.x - reach.x); a <= Math.floor(at.x + reach.x); a++)
                for (int b = (int) Math.floor(at.y - reach.y); b <= Math.floor(at.y + reach.y); b++)
                    for (int c = (int) Math.floor(at.z - reach.z); c <= Math.floor(at.z + reach.z); c++) {
                        if (!seen.add(pack(a, b, c))) continue;
                        var part = SignalPart.of(Blocks.type(world, a, b, c));
                        if (part != null && part.wooden && crosses(world, a, b, c, from, to, reach)) SignalTimer.press(world, a, b, c);
                    }
        }
    }

    /** Does a body of this size touch the block's own shape on the way? */
    private static boolean crosses(World world, int a, int b, int c, Vector3d from, Vector3d to, Vector3d reach) {
        for (var box : Blocks.boxes(world, a, b, c)) {
            var low = new Vector3d(a, b, c).add(box.min.x, box.min.y, box.min.z).sub(reach);
            var high = new Vector3d(a, b, c).add(box.max.x, box.max.y, box.max.z).add(reach);
            boolean met = from.equals(to) ? from.x >= low.x && from.x <= high.x && from.y >= low.y && from.y <= high.y
                && from.z >= low.z && from.z <= high.z
                : Intersectiond.intersectLineSegmentAab(from, to, low, high, new Vector2d()) != Intersectiond.OUTSIDE;
            if (met) return true;
        }
        return false;
    }

    /** Whether a projectile is still in contact with this block. */
    static boolean resting(World world, long pos) {
        boolean[] found = {false};
        world.getEntityStore().getStore().getResource(type).bodies(world, (at, reach) ->
            found[0] |= crosses(world, x(pos), y(pos), z(pos), at, at, reach));
        return found[0];
    }

    /** Whether any part of a projectile is in a box. */
    static boolean within(World world, Vector3d min, Vector3d max) {
        boolean[] found = {false};
        world.getEntityStore().getStore().getResource(type).bodies(world, (at, reach) ->
            found[0] |= at.x + reach.x > min.x && at.x - reach.x < max.x && at.y + reach.y > min.y && at.y - reach.y < max.y
                && at.z + reach.z > min.z && at.z - reach.z < max.z);
        return found[0];
    }

    /** Capture both ends even for a projectile created and removed between two world ticks. */
    private static final class Lifetime extends RefSystem<EntityStore> {
        private final Query<EntityStore> query;

        Lifetime(Query<EntityStore> query) { this.query = query; }
        @Override public Query<EntityStore> getQuery() { return query; }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                  @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            var transform = buffer.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) return;
            var track = new Track(transform.getPosition());
            if (reason == AddReason.LOAD) {
                // A resting contact from a previous visit cannot start a new pulse on load.
                track.lastContact = TargetSurface.Contact.read(buffer.getComponent(ref, StandardPhysicsProvider.getComponentType()));
            }
            store.getResource(type).live.put(ref, track);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                   @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            var contacts = store.getResource(type);
            var track = contacts.live.remove(ref);
            if (track != null && reason == RemoveReason.REMOVE) contacts.sample(ref, buffer, track);
        }
    }

    private static final class AfterPhysics extends EntityTickingSystem<EntityStore> {
        private final Query<EntityStore> query;

        AfterPhysics(Query<EntityStore> query) { this.query = query; }
        @Override public Query<EntityStore> getQuery() { return query; }
        @Override public boolean isParallel(int chunkSize, int taskCount) { return false; }

        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, StandardPhysicsTickSystem.class));
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                         @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            var ref = chunk.getReferenceTo(index);
            var contacts = store.getResource(type);
            var track = contacts.live.get(ref);
            if (track == null) {
                // An existing entity may gain its marker after it joins the world.
                var transform = chunk.getComponent(index, TransformComponent.getComponentType());
                if (transform == null) return;
                track = new Track(transform.getPosition());
                contacts.live.put(ref, track);
            }
            contacts.sample(ref, buffer, track);
        }
    }
}
