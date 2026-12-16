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

/** One transient native beam per working lens, shared by all viewers of this world's entity store. */
public final class MiningBeam implements Resource<EntityStore> {
    private static final String BEAM = "Circuitry_Mining_Beam";
    private static final String IMPACT = "Circuitry_Mining_Impact";
    private static final String GLINT = "Circuitry_Mining_Glint";
    private static final float WIDTH = .22f;
    private static ResourceType<EntityStore, MiningBeam> type;

    private static final class Light {
        final Ref<EntityStore> ref;
        final long started;
        long seen;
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
            var bend = new Vector3d(BlockPos.x(site.pos()) + .5, BlockPos.y(controller) + .5, BlockPos.z(site.pos()) + .5);
            render(world, active, controller, aperture, bend, site, false, true, false);
            render(world, drops, controller, bend, MiningRay.contact(bend, site.pos(), true, site.node()),
                site, delivered, true, true);
        } else {
            render(world, active, controller, aperture, MiningRay.contact(aperture, site.pos(), site.quarry(), site.node()),
                site, delivered, guided, true);
        }
    }

    private static void render(World world, Long2ObjectOpenHashMap<Light> lights, long controller, Vector3d aperture,
                               Vector3d hit, MiningTargets.Site site, boolean delivered, boolean guided, boolean impact) {
        var store = world.getEntityStore().getStore();
        long tick = world.getTick();
        int index = Beam.getAssetStore() == null ? -1 : Beam.getAssetMap().getIndexOrDefault(BEAM, -1);
        if (index < 0) {
            return;
        }

        var light = lights.get(controller);
        if (light == null || !light.ref.isValid()) {
            var ref = BeamComponent.spawn(store, new Vector3d(aperture), BeamComponent.NO_LIFETIME, ray(index, hit));
            if (ref == null || !ref.isValid()) {
                return;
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
                return; // finish() retires the incomplete entity this tick.
            }
            if (!transform.getPosition().equals(aperture)) {
                transform.setPosition(aperture);
            }
            var rays = beam.getBeams();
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
    }

    private static AttachedBeam ray(int index, Vector3d hit) {
        return AttachedBeam.toPosition(index, WIDTH, WIDTH, null, hit);
    }

    /** Unvisited controllers include broken machines and unloaded chunks. Keep no saved or orphaned light. */
    void finish(long tick) {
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
        Light light = of(world).active.get(BlockPos.pack(x, y, z));
        if (light == null || !light.ref.isValid()) {
            return null;
        }
        var store = world.getEntityStore().getStore();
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
