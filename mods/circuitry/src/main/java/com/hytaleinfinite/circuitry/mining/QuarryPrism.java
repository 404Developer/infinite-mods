package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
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
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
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
    final Direction front;
    final MiningMachine owner;
    MiningTargets.Site site;
    long started;
    long seen;

    private QuarryPrism(Ref<EntityStore> ref, World world, long controller, Vector3d aperture,
                        MiningMachine owner, MiningTargets.Site site, Direction front) {
        this.ref = ref;
        this.owner = owner;
        this.site = site;
        this.front = front;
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

    /** A cover block can occupy the normal flight plane. Rise above it when the overhead lane
     * is clear. A roof at that height leaves only the surveyed direct path to the face. */
    @Nullable
    static Vector3d destination(World world, long controller, Vector3d aperture, MiningTargets.Site site) {
        var center = new Vector3d(BlockPos.x(site.pos()) + .5, aperture.y, BlockPos.z(site.pos()) + .5);
        if (BlockPos.y(site.pos()) == BlockPos.y(controller)) {
            center.y += 1;
            if (!clear(world, controller, aperture, center)
                    || !clear(world, controller, aperture, pose(aperture, center).inlet())) return null;
        }
        return center;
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

    /** The live survey checks the selected column, not the space between two selected columns. */
    boolean upperClear(World world, long controller, Vector3dc aperture) {
        return clear(world, controller, aperture, flight.center)
            && (aperture.y() == flight.center.y
                || clear(world, controller, aperture, pose(aperture, flight.center).inlet()));
    }

    /** Limit a moving shaft to the free space beneath its actual outlet. No work occurs in transit.
     * Resolve each loaded section once on a long drop. Never keep the section past this call. */
    double visibleDepth(World world, Vector3dc outlet, double requested) {
        int x = (int) Math.floor(outlet.x()), z = (int) Math.floor(outlet.z());
        int end = (int) Math.floor(outlet.y() - requested);
        var store = world.getChunkStore().getStore();
        int y = (int) Math.floor(outlet.y());
        while (y >= end) {
            var ref = Blocks.sectionRef(world, x, y, z);
            if (ref == null) return 0;
            var blocks = store.getComponent(ref, BlockSection.getComponentType());
            if (blocks == null) return 0;
            var fluids = store.getComponent(ref, FluidSection.getComponentType());
            int floor = Math.max(end, y & ~ChunkUtil.SIZE_MASK);
            for (; y >= floor; y--) {
                if (fluids != null && fluids.getFluidId(x, y, z) != Fluid.EMPTY_ID) return 0;
                int id = blocks.get(x, y, z);
                if (id == BlockType.EMPTY_ID) continue;
                double top = y + 1;
                if (site.node() && site.pos() == BlockPos.pack(x, y, z)
                        && id == BlockType.getAssetMap().getIndexOrDefault(site.metal(), -1)) {
                    top -= 1.0 / 32;
                }
                return Math.clamp(outlet.y() - top, 0, requested);
            }
        }
        return requested;
    }

    /** A low perimeter strip is below the lens. A solid, fluid or absent cell interrupts travel. */
    private static boolean clear(World world, long controller, Vector3dc a, Vector3dc b) {
        return MiningRay.clearPath(a, b, cell -> {
            if (cell == controller) return true;
            int x = BlockPos.x(cell), y = BlockPos.y(cell), z = BlockPos.z(cell);
            // The launch point sits inside the laser's own lens frame.
            if (Blocks.base(world, x, y, z) == controller) return true;
            var block = Blocks.type(world, x, y, z);
            return block != null && (block == BlockType.EMPTY || WorkArea.MARKER.equals(Blocks.withoutState(block).getId()))
                && Fluids.fluid(world, x, y, z) == null;
        });
    }

    void remove() {
        if (ref.isValid()) {
            ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }
}
