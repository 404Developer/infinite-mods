package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.CollisionType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.lang.ref.WeakReference;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/** Native hard contacts shared by everyone walking on a train. Only the wagon owns the blocks. */
public final class RailPlatforms {
    // Detailed tool shapes can require a contact per tread, well outside the deck.
    private static final String MODEL = "Kinetic_Rail_Contact";
    private static final Map<World, Long2ObjectOpenHashMap<Deck>> WORLDS =
        Collections.synchronizedMap(new WeakHashMap<>());

    private RailPlatforms() {}

    /** Compact rail geometry. */
    static List<Box> localBoxes(Wagon wagon) {
        return localBoxes(wagon, Rail.COMPACT);
    }

    static List<Box> localBoxes(Wagon wagon, boolean wide) {
        return localBoxes(wagon, wide ? Rail.WIDE : Rail.COMPACT);
    }

    /** First box follows the bogie, the others follow the rigid body. Both use +Z along travel. */
    static List<Box> localBoxes(Wagon wagon, int gauge) {
        return localBoxes(null, wagon, gauge);
    }

    static List<Box> localBoxes(@Nullable World world, Wagon wagon, int gauge) {
        if (wagon.spacer) return List.of();
        var chassis = RailPlatformShape.chassis(wagon, gauge);
        var shape = RailPlatformShape.of(wagon);
        if (shape == null) return List.of(chassis);
        var parts = world == null ? shape.travel : shape.standing(world, wagon);
        // A clearance query on a long train needn't copy thousands of box references.
        return new AbstractList<>() {
            @Override public Box get(int index) { return index == 0 ? chassis : parts.get(index - 1); }
            @Override public int size() { return 1 + parts.size(); }
        };
    }

    /** An explicit dismount needs a live floor, never a chair, a control stand or an
     * unloaded part. Keep the chassis slot so the same support test can be reused. */
    static List<Box> liveFloor(World world, Wagon wagon, int gauge) {
        var decks = WORLDS.get(world);
        var deck = decks == null ? null : decks.get(wagon.display);
        if (deck == null || deck.shape == null || deck.shape != RailPlatformShape.of(wagon)
            || deck.chassis.live(world) == null) return List.of();
        var floor = new ArrayList<Box>();
        floor.add(RailPlatformShape.chassis(wagon, gauge));
        for (int i = 0; i < deck.shape.deckCount; i++) {
            if (deck.parts.get(i).live(world) != null) floor.add(deck.shape.travel.get(i));
        }
        return floor;
    }

    /** The live chassis and carried surfaces, in that order, on the world thread. */
    public static List<Ref<EntityStore>> entities(World world, int x, int y, int z) {
        var decks = WORLDS.get(world);
        if (decks == null) return List.of();
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null || rail.car == null || rail.car.spacer) return List.of();
        var deck = decks.get(rail.car.display);
        if (deck == null) return List.of();
        var result = new ArrayList<Ref<EntityStore>>();
        deck.chassis.collect(world, result);
        for (var part : deck.parts) part.collect(world, result);
        return List.copyOf(result);
    }

    static void begin(World world) {
        var decks = WORLDS.get(world);
        if (decks != null) for (var deck : decks.values()) deck.seen = false;
    }

    static void show(World world, Wagon wagon, WagonPose bogie, WagonPose body, boolean mounted, boolean wide) {
        show(world, wagon, bogie, body, mounted, wide ? Rail.WIDE : Rail.COMPACT);
    }

    static void show(World world, Wagon wagon, WagonPose bogie, WagonPose body, boolean mounted, int gauge) {
        if (wagon.spacer || wagon.display == 0) return;
        var decks = WORLDS.computeIfAbsent(world, ignored -> new Long2ObjectOpenHashMap<>());
        var deck = decks.get(wagon.display);
        if (deck == null) {
            deck = new Deck();
            decks.put(wagon.display, deck);
        }
        deck.update(world, wagon, bogie, body, mounted, gauge);
    }

    /** Remove the chair immediately on a successful mount, before the next movement update. */
    static void boarded(World world, Wagon wagon, @Nullable WagonBody.Part part) {
        var decks = WORLDS.get(world);
        var deck = decks == null ? null : decks.get(wagon.display);
        if (deck == null || deck.shape == null) return;
        for (var fixture : deck.shape.fixtures) {
            if (!fixture.chair()) continue;
            if (part == null ? wagon.fitting != null : fixture.part() == part) {
                deck.removeFixture(world, fixture);
                return;
            }
        }
    }

    /** Let the replacement blocks reach clients while the previous floor still supports their feet. */
    static void clear(World world, Wagon wagon) {
        var decks = WORLDS.get(world);
        if (decks == null) return;
        var deck = decks.get(wagon.display);
        if (deck != null) deck.restoredUntil = world.getTick() + Math.max(3, Math.ceilDiv(world.getTps(), 10));
    }

    /** RailTraffic also runs this after the last wagon leaves a chunk or is picked up. */
    static void finish(World world) {
        var decks = WORLDS.get(world);
        if (decks == null) return;
        var iterator = decks.values().iterator();
        while (iterator.hasNext()) {
            var deck = iterator.next();
            if (deck.seen) continue;
            deck.chassis.remove(world);
            deck.removeParts(world);
            iterator.remove();
        }
        if (decks.isEmpty()) WORLDS.remove(world);
    }

    private static final class Deck {
        final Contact chassis = new Contact();
        final List<Contact> parts = new ArrayList<>();
        @Nullable RailPlatformShape shape;
        boolean seen;
        long restoredUntil;

        void update(World world, Wagon wagon, WagonPose bogie, WagonPose body, boolean mounted, int gauge) {
            seen = true;
            chassis.move(world, bogie, Direction.NORTH, RailPlatformShape.chassis(wagon, gauge));
            var current = mounted && body != null ? RailPlatformShape.of(wagon) : null;
            if (current == null) {
                if (wagon.fitting != null || wagon.body != null || world.getTick() >= restoredUntil) removeParts(world);
                else if (shape != null) for (var fixture : shape.fixtures) removeFixture(world, fixture);
                return;
            }
            restoredUntil = 0;
            shape = current;
            resize(world, shape.built.size());
            boolean fitted = wagon.fitting != null;
            var pose = fitted ? bogie : body;
            // Physical +Z points toward the console in the block's collision asset.
            var forward = fitted ? Direction.SOUTH : wagon.body.forward();
            for (int i = 0; i < shape.deckCount; i++) {
                parts.get(i).move(world, pose, forward, shape.built.get(i));
            }
            for (var fixture : shape.fixtures) {
                var part = fixture.part();
                // An occupied chair has a native mount. A moving hard contact there would
                // fight it. Pressing a switch never removes the console or its footing.
                if (fixture.occupied(world, wagon)
                    || !WagonDisplays.loaded(world, pose.center(part.dx(), part.dy(), part.dz(), forward), null)) {
                    removeFixture(world, fixture);
                    continue;
                }
                var sleeve = fixture.linked(world, wagon) ? fixture.socket().built() : null;
                for (int i = fixture.first(); i < fixture.end(); i++) {
                    int index = i - fixture.first();
                    if (sleeve != null && index >= sleeve.size()) parts.get(i).remove(world);
                    else parts.get(i).move(world, pose, forward, sleeve == null ? shape.built.get(i) : sleeve.get(index));
                }
            }
        }

        void removeFixture(World world, RailPlatformShape.Fixture fixture) {
            for (int i = fixture.first(); i < fixture.end(); i++) parts.get(i).remove(world);
        }

        private void resize(World world, int count) {
            while (parts.size() > count) parts.removeLast().remove(world);
            while (parts.size() < count) parts.add(new Contact());
        }

        void removeParts(World world) {
            for (var part : parts) part.remove(world);
            parts.clear();
            shape = null;
        }
    }

    /** Weak handles avoid retaining a closed world's entity store through the world map. */
    static final class Contact {
        private UUID uuid;
        private WeakReference<Ref<EntityStore>> reference;
        private WeakReference<Ref<ChunkStore>> section;
        private boolean rotates;
        private double width, height, depth;
        private WagonPose lastPose;
        private Direction lastForward;
        private Box lastBox;

        private Ref<EntityStore> live(World world) {
            if (uuid == null) return null;
            var ref = reference.get();
            if (ref == null || !ref.isValid()) {
                ref = world.getEntityStore().getRefFromUUID(uuid);
                if (ref == null || !ref.isValid()) return null;
                reference = new WeakReference<>(ref);
            }
            return ref.getStore() == world.getEntityStore().getStore() ? ref : null;
        }

        void collect(World world, List<Ref<EntityStore>> result) {
            var ref = live(world);
            if (ref != null) result.add(ref);
        }

        void remove(World world) {
            var ref = live(world);
            if (ref != null) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            uuid = null;
            reference = null;
            section = null;
            lastPose = null;
            lastBox = null;
        }

        void move(World world, WagonPose pose, Direction forward, Box local) {
            var ref = live(world);
            // The carriage origin may stay loaded while a projecting tool or link unloads.
            var previous = section == null ? null : section.get();
            if (ref != null && lastBox == local && lastForward == forward && pose.equals(lastPose)
                && previous != null && previous.isValid()) return;
            double x = (local.min.x + local.max.x) * .5, z = (local.min.z + local.max.z) * .5;
            var at = pose.center(x, local.min.y - .5, z, forward);
            var current = at.isFinite() ? Blocks.sectionRef(world, (int) Math.floor(at.x),
                (int) Math.floor(at.y), (int) Math.floor(at.z)) : null;
            if (current == null) {
                remove(world);
                return;
            }
            var transform = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            HitboxCollisionConfig profile = null;
            if (transform == null) {
                remove(world);
                // Both are native Hard profiles. The ordinary elevator profile does not rotate its box.
                profile = HitboxCollisionConfig.getAssetMap().getAsset("RotatedCollision");
                if (!anchorable(profile) || !profile.getRotateHitbox()) {
                    profile = HitboxCollisionConfig.getAssetMap().getAsset("HardCollision");
                }
                if (!anchorable(profile)) return;
                rotates = profile.getRotateHitbox();
            }
            double w = (local.max.x - local.min.x) * .5;
            double h = local.max.y - local.min.y;
            double d = (local.max.z - local.min.z) * .5;
            if (!rotates) {
                // Legacy hard profiles need the projections of all three tilted axes.
                var center = pose.center(x, local.min.y + h * .5 - .5, z, forward);
                double across = forward.dx == 0 ? w : d;
                double along = forward.dx == 0 ? d : w;
                double cos = Math.abs(Math.cos(pose.pitch())), sin = Math.abs(Math.sin(pose.pitch()));
                double span = along * cos + h * .5 * sin;
                h = h * cos + 2 * along * sin;
                w = Math.abs(pose.dz()) * across + Math.abs(pose.dx()) * span;
                d = Math.abs(pose.dx()) * across + Math.abs(pose.dz()) * span;
                at = center.sub(0, h * .5, 0);
            }
            var rotation = pose.rotation(forward);
            if (transform == null || Math.abs(w - width) > 1e-7 || Math.abs(h - height) > 1e-7
                    || Math.abs(d - depth) > 1e-7) {
                var asset = ModelAsset.getAssetMap().getAsset(MODEL);
                if (asset == null) return;
                var box = new Box(-w, 0, -d, w, h, d);
                var model = new ModelComponent(Model.createUnitScaleModel(asset, box));
                width = w;
                height = h;
                depth = d;
                if (transform == null) {
                    spawn(world, new TransformComponent(at, rotation), model, box, profile);
                } else {
                    // A load or deck change updates the native model and broad phase on the same identity.
                    ref.getStore().replaceComponent(ref, ModelComponent.getComponentType(), model);
                    ref.getStore().replaceComponent(ref, BoundingBox.getComponentType(), new BoundingBox(box));
                }
            }
            if (transform != null) {
                if (!transform.getPosition().equals(at)) transform.setPosition(at);
                if (!transform.getRotation().equals(rotation)) transform.setRotation(rotation);
            }
            lastPose = pose;
            lastBox = local;
            lastForward = forward;
            if (section == null || previous != current) section = new WeakReference<>(current);
        }

        private static boolean anchorable(HitboxCollisionConfig profile) {
            if (profile == null || profile.getCollisionType() != CollisionType.Hard || !profile.getAllowEntityAnchoring()) {
                return false;
            }
            var packet = profile.toPacket();
            return packet.collisionType == CollisionType.Hard && packet.allowEntityAnchoring
                && packet.rotateHitbox == profile.getRotateHitbox();
        }

        private void spawn(World world, TransformComponent transform, ModelComponent model, Box box,
                           HitboxCollisionConfig profile) {
            var store = world.getEntityStore().getStore();
            var holder = EntityStore.REGISTRY.newHolder();
            var identity = UUIDComponent.randomUUID();
            holder.addComponent(UUIDComponent.getComponentType(), identity);
            holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
            holder.addComponent(TransformComponent.getComponentType(), transform);
            holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
            holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            // Both ends need the same dimensions. Clients take their collision shape from the model.
            holder.addComponent(ModelComponent.getComponentType(), model);
            holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(1f));
            holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(box));
            holder.addComponent(HitboxCollision.getComponentType(), new HitboxCollision(profile));
            var ref = store.addEntity(holder, AddReason.SPAWN);
            if (ref != null && ref.isValid()) {
                uuid = identity.getUuid();
                reference = new WeakReference<>(ref);
            }
        }
    }
}
