package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** The two end drives roll on the marker rails while the head traverses the beam.
 * Only the controller owns the plot. None of these props occupy cells or enter a save. */
public final class FieldGantry implements Resource<EntityStore> {
    private static ResourceType<EntityStore, FieldGantry> type;
    private final Long2ObjectOpenHashMap<Bridge> bridges = new Long2ObjectOpenHashMap<>();

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(FieldGantry.class, FieldGantry::new);
    }

    @Override public FieldGantry clone() { return new FieldGantry(); }

    static FieldGantry of(World world) { return world.getEntityStore().getStore().getResource(type); }

    @Nullable
    public static Vector3d position(World world, long controller) {
        var bridge = of(world).bridges.get(controller);
        return bridge == null || !bridge.head.visible() ? null : bridge.point(bridge.across, bridge.along);
    }

    /** A brief dwell bridges the idle tick between jobs. Losing a frame removes the props immediately. */
    void update(World world, long controller, FieldMachine machine) {
        if (!machine.framed() || machine.area == null || !machine.area.valid()) return;
        var bridge = bridges.get(controller);
        if (bridge != null && (!bridge.area.equals(machine.area) || bridge.kind != machine.kind())) {
            bridges.remove(controller);
            bridge.remove();
            bridge = null;
        }
        if (machine.working() && machine.job != null) {
            if (bridge == null) {
                bridge = new Bridge(machine.area, machine.kind());
                bridges.put(controller, bridge);
            }
            bridge.show(world, machine.job.at().pos(), machine.progress);
            bridge.lastWork = world.getTick();
        }
        if (bridge != null && world.getTick() - bridge.lastWork < Math.max(2, world.getTps() / 2))
            bridge.keep = true;
    }

    void sweep() {
        for (var it = bridges.values().iterator(); it.hasNext();) {
            Bridge bridge = it.next();
            if (bridge.keep) bridge.keep = false;
            else {
                bridge.remove();
                it.remove();
            }
        }
    }

    private static final class Bridge {
        final WorkArea area;
        final FieldMachine.Kind kind;
        final List<Part> beam = new ArrayList<>();
        final Part head;
        long lastWork;
        boolean keep;
        long target = Long.MIN_VALUE;
        double across, along = -1, startX, startZ;

        Bridge(WorkArea area, FieldMachine.Kind kind) {
            this.area = area;
            this.kind = kind;
            head = new Part(kind.name(), 0);
            across = (area.width() - 1) / 2d;
            beam.add(new Part("Drive", -.75));
            beam.add(new Part("Drive", area.width() - .25));
            for (int at = 0; at < area.width();) {
                int length = Math.min(8, Integer.highestOneBit(area.width() - at));
                beam.add(new Part("Span" + length, at + (length - 1) * .5));
                at += length;
            }
        }

        Vector3d point(double column, double row) {
            var face = area.front();
            return new Vector3d(BlockPos.x(area.first()) + .5 + column * face.dz + row * face.dx,
                BlockPos.y(area.first()) + 1.72, BlockPos.z(area.first()) + .5 + row * face.dz - column * face.dx);
        }

        void show(World world, long next, double progress) {
            if (target != next) {
                target = next;
                startX = across;
                startZ = along;
            }
            int x = BlockPos.x(target) - BlockPos.x(area.first());
            int z = BlockPos.z(target) - BlockPos.z(area.first());
            var front = area.front();
            double t = Math.min(1, progress / .65);
            double eased = t * t * (3 - 2 * t);
            across = startX + (x * front.dz - z * front.dx - startX) * eased;
            along = startZ + (x * front.dx + z * front.dz - startZ) * eased;
            float yaw = (float) Math.atan2(front.dx, front.dz);
            for (var part : beam) part.place(world, point(part.offset, along), yaw);
            head.place(world, point(across, along), yaw);
        }

        void remove() {
            head.remove();
            for (var part : beam) part.remove();
        }
    }

    private static final class Part {
        final String model;
        final double offset;
        Ref<EntityStore> ref;

        Part(String model, double offset) {
            this.model = "Circuitry_Gantry_" + model;
            this.offset = offset;
        }

        boolean visible() { return ref != null && ref.isValid(); }

        void place(World world, Vector3d at, float yaw) {
            if (visible()) {
                var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (pose != null && !pose.getPosition().equals(at)) pose.setPosition(at);
                return;
            }
            var asset = ModelAsset.getAssetMap().getAsset(model);
            if (asset == null || !model.equals(asset.getId())) return;
            var entities = world.getEntityStore();
            var holder = EntityStore.REGISTRY.newHolder();
            holder.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
            holder.addComponent(NetworkId.getComponentType(), new NetworkId(entities.takeNextNetworkId()));
            holder.addComponent(TransformComponent.getComponentType(), new TransformComponent(at, new Rotation3f(0, yaw, 0)));
            holder.addComponent(ModelComponent.getComponentType(), new ModelComponent(Model.createUnitScaleModel(asset)));
            holder.addComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(2f));
            holder.addComponent(PropComponent.getComponentType(), PropComponent.get());
            holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
            holder.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            ref = entities.getStore().addEntity(holder, AddReason.SPAWN);
        }

        void remove() {
            if (visible()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        }
    }
}
