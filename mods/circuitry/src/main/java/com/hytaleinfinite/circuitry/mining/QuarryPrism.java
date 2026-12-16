package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** One suspended, non-persistent redirector per working shaft. Its pivot is the centre of the mirror. */
final class QuarryPrism {
    private static final String MODEL = "Circuitry_Quarry_Prism";
    private static final double PORT = 12.0 / 32;

    final Ref<EntityStore> ref;
    final QuarryFlight flight;
    final Vector3d home;
    final MiningMachine owner;
    MiningTargets.Site site;
    long started;
    long seen;

    private QuarryPrism(Ref<EntityStore> ref, World world, long controller, Vector3d aperture,
                        MiningMachine owner, MiningTargets.Site site, Direction front) {
        this.ref = ref;
        this.owner = owner;
        this.site = site;
        home = MiningRay.aperture(controller, front, 0, 1);
        flight = new QuarryFlight(aperture, world.getTps());
        started = seen = world.getTick();
    }

    record Pose(Rotation3f turn, Vector3d inlet, Vector3d outlet) {}

    private static Rotation3f facing(Vector3dc aperture, Vector3dc center) {
        // The entity renderer inverts both horizontal model axes. The local -Z lens faces world +Z at yaw zero.
        float yaw = (float) Math.atan2(aperture.x() - center.x(), aperture.z() - center.z());
        return new Rotation3f(0, yaw, 0);
    }

    static Pose pose(Vector3dc aperture, Vector3dc center) {
        var turn = facing(aperture, center);
        var inlet = turn.transform(new Vector3d(0, 0, PORT)).add(center);
        return new Pose(turn, inlet, new Vector3d(center).sub(0, PORT, 0));
    }

    /** The open gap beneath the lower lens, allowing for the slightly inset node face. */
    static double depth(Vector3dc center, MiningTargets.Site site) {
        return center.y() - PORT - BlockPos.y(site.pos()) - (site.node() ? 31.0 / 32 : 1);
    }

    @Nullable
    static QuarryPrism spawn(World world, long controller, Vector3d aperture, Vector3d destination, MiningTargets.Site site) {
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        var owner = MiningMachines.at(world, x, y, z);
        var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (owner == null || front == null || front.dy != 0) return null;
        var store = world.getEntityStore().getStore();
        var asset = ModelAsset.getAssetMap().getAsset(MODEL);
        if (asset == null || !MODEL.equals(asset.getId())) {
            return null;
        }
        var holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),
            new TransformComponent(new Vector3d(aperture), facing(aperture, destination)));
        holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createUnitScaleModel(asset)));
        holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(QuarryFlight.FOLDED));
        var animation = new ActiveAnimationComponent();
        animation.setPlayingAnimation(AnimationSlot.Action, "Working");
        holder.addComponent(ActiveAnimationComponent.getComponentType(), animation);
        holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        var ref = store.addEntity(holder, AddReason.SPAWN);
        return ref == null || !ref.isValid() ? null : new QuarryPrism(ref, world, controller, aperture, owner, site, front);
    }

    boolean loaded(World world, long controller) {
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        return owner.status() != MiningMachine.Status.UNLOADED && Assemblies.isReady(world, x, y, z)
            && MiningMachines.at(world, x, y, z) == owner;
    }

    /** Apply a single network pose. Never jump a lit reflector to the next target. */
    boolean show(World world, long controller, Vector3dc aperture) {
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        var model = store.getComponent(ref, ModelComponent.getComponentType());
        var scale = store.getComponent(ref, EntityScaleComponent.getComponentType());
        if (transform == null || model == null || scale == null || !MODEL.equals(model.getModel().getModelAssetId())) {
            return false;
        }
        var next = flight.center;
        var at = transform.getPosition();
        if (!at.equals(next)) {
            if (!clear(world, controller, at, next)) return false;
            transform.setPosition(new Vector3d(next));
        }
        if (scale.getScale() != flight.scale) scale.setScale(flight.scale);
        if (Math.hypot(aperture.x() - next.x, aperture.z() - next.z) > .01) {
            var rotation = facing(aperture, next);
            if (!transform.getRotation().equals(rotation)) transform.setRotation(rotation);
        }
        seen = world.getTick();
        return true;
    }

    /** Survey checks the powered route. Recheck the retiring path so new cover cannot be lit through. */
    boolean clearReturn(World world, long controller) {
        if (!clear(world, controller, home, flight.center)) return false;
        if (flight.down() > 0) {
            int x = BlockPos.x(site.pos()), z = BlockPos.z(site.pos());
            if (Blocks.type(world, x, BlockPos.y(site.pos()), z) == null) return false;
            for (int y = BlockPos.y(controller) - 1; y > BlockPos.y(site.pos()); y--) {
                if (Blocks.type(world, x, y, z) != BlockType.EMPTY || Fluids.fluid(world, x, y, z) != null) return false;
            }
        }
        return true;
    }

    /** Test every cell pierced by the horizontal path, including short diagonal crossings.
     * A low perimeter strip is below the lens. Only a corner touch can pass between two solids. */
    private static boolean clear(World world, long controller, Vector3dc a, Vector3dc b) {
        int y = BlockPos.y(controller);
        int maxX = (int) Math.floor(Math.max(a.x(), b.x()));
        int maxZ = (int) Math.floor(Math.max(a.z(), b.z()));
        double dx = b.x() - a.x(), dz = b.z() - a.z();
        double extent = .5 * (Math.abs(dx) + Math.abs(dz));
        for (int x = (int) Math.floor(Math.min(a.x(), b.x())); x <= maxX; x++) {
            for (int z = (int) Math.floor(Math.min(a.z(), b.z())); z <= maxZ; z++) {
                if (BlockPos.pack(x, y, z) == controller) continue;
                // The cell's projection on the normal must overlap the flight segment.
                double distance = Math.abs((x + .5 - a.x()) * dz - (z + .5 - a.z()) * dx);
                if (extent > 0 && distance >= extent) continue;
                var block = Blocks.type(world, x, y, z);
                if (block == null || block != BlockType.EMPTY && !WorkArea.MARKER.equals(block.getId())
                        || Fluids.fluid(world, x, y, z) != null) return false;
            }
        }
        return true;
    }

    void remove() {
        if (ref.isValid()) {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }
}
