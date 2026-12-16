package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** A walkable, continuously moving collision plane shared by everyone on a car. */
final class ElevatorSurface {
    private static final String MODEL = "Kinetic_Elevator_Surface";
    private static final double THICKNESS = .125;
    private final int panels;
    private final List<Ref<EntityStore>> plates = new ArrayList<>();
    private long ready;
    private boolean visited;
    private int docked;

    ElevatorSurface(int panels) {
        this.panels = panels;
    }

    List<Ref<EntityStore>> entities() {
        return List.copyOf(plates);
    }

    boolean covers(int mask) {
        return panels == mask && !plates.isEmpty() && plates.stream().allMatch(Ref::isValid);
    }

    boolean ready(long tick) {
        return tick >= ready;
    }

    /** Use one anchor across every seam of a rectangular floor. Never bridge missing tiles. */
    boolean install(ElevatorDeck deck, double feet) {
        var asset = ModelAsset.getAssetMap().getAsset(MODEL);
        var contact = HitboxCollisionConfig.getAssetMap().getAsset("HardCollision");
        if (asset == null || contact == null || contact.getCollisionType() != CollisionType.Hard
                || !contact.getAllowEntityAnchoring() || contact.toPacket().rotateAnchoredEntities) return false;
        var store = deck.world().getEntityStore().getStore();
        for (int left = panels; left != 0;) {
            int first = Integer.numberOfTrailingZeros(left);
            int column = first % 3, row = first / 3;
            int width = 1, depth = 1;
            while (column + width < 3 && (left & 1 << (first + width)) != 0) width++;
            int stripe = ((1 << width) - 1) << first;
            left &= ~stripe;
            while (row + depth < 3 && (left & (stripe << 3)) == stripe << 3) {
                stripe <<= 3;
                left &= ~stripe;
                depth++;
            }
            var at = new Vector3d(BlockPos.x(deck.center()) + column - 1 + width * .5, feet - THICKNESS,
                BlockPos.z(deck.center()) + row - 1 + depth * .5);
            var box = new Box(-width * .5, 0, -depth * .5, width * .5, THICKNESS, depth * .5);
            var holder = EntityStore.REGISTRY.newHolder();
            holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
            holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
            holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(at, new Rotation3f()));
            holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
            holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            // The client uses the model hit box. BoundingBox by itself only changes server queries.
            holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createUnitScaleModel(asset, box)));
            holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(1f));
            holder.addComponent(BoundingBox.getComponentType(), new BoundingBox(box));
            holder.addComponent(HitboxCollision.getComponentType(), new HitboxCollision(contact));
            var plate = store.addEntity(holder, AddReason.SPAWN);
            if (plate == null || !plate.isValid()) {
                remove();
                return false;
            }
            plates.add(plate);
        }
        // Ungated lifts also need a short handover. Keep the fixed deck while the
        // tracker publishes both the surface model and its collision configuration.
        ready = deck.world().getTick() + Math.max(2, Math.ceilDiv(deck.world().getTps(), 10));
        return true;
    }

    void begin() {
        visited = false;
    }

    /** Keep the same network identities through reversals, block boundaries and braking. */
    void move(double feet, boolean arrived) {
        visited = true;
        docked = arrived ? 4 : 0;
        for (var plate : plates) {
            if (!plate.isValid()) continue;
            var transform = plate.getStore().getComponent(plate, TransformComponent.getComponentType());
            if (transform == null) continue;
            var at = transform.getPosition();
            if (at.y != feet - THICKNESS) {
                transform.setPosition(new Vector3d(at.x, feet - THICKNESS, at.z));
            }
        }
    }

    /** At a landing allow the mesh update for the real floor to reach the rider first. */
    boolean retire() {
        if (visited || docked > 0 && --docked > 0) return false;
        remove();
        return true;
    }

    void remove() {
        for (var plate : plates) {
            if (plate.isValid()) plate.getStore().removeEntity(plate, RemoveReason.REMOVE);
        }
        plates.clear();
    }
}
