package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.builtin.beam.AttachedBeam;
import com.hypixel.hytale.builtin.beam.BeamComponent;
import com.hypixel.hytale.builtin.beam.asset.Beam;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Transient native mining optics shared by all viewers of this world's entity store. */
public final class MiningBeam implements Resource<EntityStore> {
    private static final String BEAM = "Circuitry_Mining_Beam";
    private static final String IMPACT = "Circuitry_Mining_Impact";
    private static final String GLINT = "Circuitry_Mining_Glint";
    private static final float WIDTH = .22f;
    private static ResourceType<EntityStore, MiningBeam> type;

    private static final class Light {
        final Ref<EntityStore> ref;
        final long started;
        long seen = Long.MIN_VALUE;
        long deposit;
        boolean quarry;
        long sparkAt;
        Vector3dc source;
        Vector3dc hit;
        boolean continuous;
        boolean guided;

        Light(Ref<EntityStore> ref, long started) {
            this.ref = ref;
            this.started = started;
        }

        void remove() {
            if (ref.isValid()) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        }
    }

    private final Long2ObjectOpenHashMap<Light> active = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Light> drops = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<QuarryPrism> prisms = new Long2ObjectOpenHashMap<>();
    private final MiningContacts contacts = new MiningContacts();

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(MiningBeam.class, MiningBeam::new);
    }

    static MiningBeam of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    @Override
    public MiningBeam clone() {
        return new MiningBeam(); // A copy of a world must never inherit references to live effects.
    }

    Vector3d aperture(long controller, Direction front, long tick, int rate) {
        var light = active.get(controller);
        long age = light == null ? 0 : Math.max(0, tick - light.started);
        return MiningRay.aperture(controller, front, age, rate);
    }

    /** A locked plot redirects the light at the top of the open shaft. Never draw through its walls. */
    void aim(World world, long controller, Vector3d aperture, MiningTargets.Site site, boolean delivered, boolean guided) {
        if (guided && BlockPos.y(site.pos()) < BlockPos.y(controller)) {
            var center = new Vector3d(BlockPos.x(site.pos()) + .5, aperture.y, BlockPos.z(site.pos()) + .5);
            var pose = QuarryPrism.pose(aperture, center);
            var head = prisms.get(controller);
            if (head == null || !head.ref.isValid()) {
                head = QuarryPrism.spawn(world.getEntityStore().getStore(), center, pose);
                if (head == null) {
                    return;
                }
                prisms.put(controller, head);
            }
            if (!head.track(world, aperture, center, pose, delivered)) {
                return;
            }
            if (head.moving()) {
                // Keep the same entities and lens clock, but never sweep light across the intervening columns.
                shutter(active.get(controller), world.getTick());
                shutter(drops.get(controller), world.getTick());
                return;
            }
            if (!render(world, active, controller, aperture, pose.inlet(), site, false, true, false)) {
                return;
            }
            var hit = MiningRay.contact(pose.outlet(), site.pos(), true, site.node());
            if (!render(world, drops, controller, pose.outlet(), hit, site, delivered, true, true)) {
                shutter(active.get(controller), world.getTick());
            }
        } else {
            render(world, active, controller, aperture, MiningRay.contact(aperture, site.pos(), site.quarry(), site.node()),
                site, delivered, guided, true);
        }
    }

    private static void shutter(@Nullable Light light, long tick) {
        if (light != null && light.ref.isValid()) {
            var beam = light.ref.getStore().getComponent(light.ref, BeamComponent.getComponentType());
            if (beam != null) {
                if (!beam.isEmpty()) {
                    beam.clear();
                }
                light.guided = true;
                light.continuous = false;
                light.seen = tick;
            }
        }
    }

    private static boolean render(World world, Long2ObjectOpenHashMap<Light> lights, long controller, Vector3d aperture,
                                  Vector3d hit, MiningTargets.Site site, boolean delivered, boolean guided, boolean impact) {
        var store = world.getEntityStore().getStore();
        long tick = world.getTick();
        int index = Beam.getAssetStore() == null ? -1 : Beam.getAssetMap().getIndexOrDefault(BEAM, -1);
        if (index < 0) {
            return false;
        }

        var light = lights.get(controller);
        if (light == null || !light.ref.isValid()) {
            var ref = BeamComponent.spawn(store, new Vector3d(aperture), BeamComponent.NO_LIFETIME, ray(index, hit));
            if (ref == null || !ref.isValid()) {
                return false;
            }
            light = new Light(ref, tick);
            lights.put(controller, light);
            var transientType = EntityStore.REGISTRY.getNonSerializedComponentType();
            if (store.getComponent(ref, transientType) == null) {
                store.addComponent(ref, transientType, NonSerialized.get());
            }
            if (store.getComponent(ref, NetworkId.getComponentType()) == null) {
                store.addComponent(ref, NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
            }
        } else {
            var transform = store.getComponent(light.ref, TransformComponent.getComponentType());
            var beam = store.getComponent(light.ref, BeamComponent.getComponentType());
            if (transform == null || beam == null) {
                return false; // finish() retires the incomplete entity this tick.
            }
            var rays = beam.getBeams();
            if (!transform.getPosition().equals(aperture)) {
                if (guided && rays.isEmpty()) {
                    // Reopening the shutter must not interpolate a live beam from the previous shaft.
                    transform.teleportPosition(aperture);
                } else {
                    transform.setPosition(aperture);
                }
            }
            if (rays.size() != 1 || rays.getFirst().beamIndex() != index || !hit.equals(rays.getFirst().targetPosition())) {
                beam.set(List.of(ray(index, hit)));
            }
        }
        if (site.pos() != light.deposit) {
            light.sparkAt = tick;
        }
        light.continuous = light.started < tick && light.seen == tick - 1
            && light.deposit == site.pos() && light.quarry == site.quarry();
        light.source = aperture;
        light.hit = hit;
        light.deposit = site.pos();
        light.quarry = site.quarry();
        light.guided = guided;
        light.seen = tick;
        if (impact && !world.getPlayerRefs().isEmpty() && (delivered || tick >= light.sparkAt)) {
            var at = MiningRay.sparks(aperture, hit, site.quarry() && site.node());
            if (tick >= light.sparkAt) {
                ParticleUtil.spawnParticleEffect(IMPACT, at, store);
                light.sparkAt = tick + Math.max(1, Math.round(world.getTps() / 5f));
            }
            if (delivered) {
                ParticleUtil.spawnParticleEffect(GLINT, at, store);
            }
        }
        return true;
    }

    private static AttachedBeam ray(int index, Vector3d hit) {
        return AttachedBeam.toPosition(index, WIDTH, WIDTH, null, hit);
    }

    /** Unvisited controllers include broken machines and unloaded chunks. Keep no saved or orphaned light. */
    void finish(long tick) {
        var heads = prisms.values().iterator();
        while (heads.hasNext()) {
            var head = heads.next();
            if (head.seen != tick || !head.ref.isValid()) {
                head.remove();
                heads.remove();
            }
        }
        var lower = drops.values().iterator();
        while (lower.hasNext()) {
            Light light = lower.next();
            if (light.seen != tick || !light.ref.isValid()) {
                light.remove();
                lower.remove();
            }
        }
        World world = null;
        var it = active.values().iterator();
        while (it.hasNext()) {
            Light light = it.next();
            if (light.seen != tick || !light.ref.isValid()) {
                light.remove();
                it.remove();
            } else if (world == null) {
                world = light.ref.getStore().getExternalData().getWorld();
            }
        }
        // Only beams that actually rendered this tick can make contact. Check each player once.
        if (world != null) {
            contacts.check(world, this::touching);
        }
        contacts.expire(tick);
    }

    private boolean touching(Box body, Vector3dc at, @Nullable Vector3dc previous) {
        for (var light : active.values()) {
            if (!light.guided && MiningRay.touches(light.source, light.hit, body, at, light.continuous ? previous : null)) {
                return true;
            }
        }
        return false;
    }

    /** A snapshot of the actual networked effect, independent of the machine's last saved target. */
    public record Trace(Vector3d source, Vector3d target, long deposit, boolean quarry, int networkId) {}

    @Nullable
    public static Trace inspect(World world, int x, int y, int z) {
        return trace(of(world).active.get(BlockPos.pack(x, y, z)));
    }

    public record Optics(int networkId, boolean moving, @Nullable Trace down) {}

    @Nullable
    public static Optics inspectPrism(World world, int x, int y, int z) {
        var beams = of(world);
        long controller = BlockPos.pack(x, y, z);
        var head = beams.prisms.get(controller);
        if (head == null || !head.ref.isValid()) {
            return null;
        }
        var id = head.ref.getStore().getComponent(head.ref, NetworkId.getComponentType());
        return id == null ? null : new Optics(id.getId(), head.moving(), trace(beams.drops.get(controller)));
    }

    @Nullable
    private static Trace trace(@Nullable Light light) {
        if (light == null || !light.ref.isValid()) {
            return null;
        }
        var store = light.ref.getStore();
        var transform = store.getComponent(light.ref, TransformComponent.getComponentType());
        var beam = store.getComponent(light.ref, BeamComponent.getComponentType());
        var network = store.getComponent(light.ref, NetworkId.getComponentType());
        if (transform == null || network == null || beam == null || beam.getBeams().size() != 1) {
            return null;
        }
        var ray = beam.getBeams().getFirst();
        if (ray.targetPosition() == null || ray.beamIndex() != Beam.getAssetMap().getIndexOrDefault(BEAM, -1)) {
            return null;
        }
        return new Trace(new Vector3d(transform.getPosition()), new Vector3d(ray.targetPosition()),
            light.deposit, light.quarry, network.getId());
    }
}
