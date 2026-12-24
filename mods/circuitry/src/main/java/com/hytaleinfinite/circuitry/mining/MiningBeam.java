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
import com.hypixel.hytale.math.vector.Rotation3f;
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
        boolean targeted;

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
        var head = prisms.get(controller);
        long age = head != null ? (head.flight.stopping ? 0 : tick - head.started)
            : light == null ? 0 : Math.max(0, tick - light.started);
        return MiningRay.aperture(controller, front, age, rate);
    }

    /** A locked plot redirects the light at the top of the open shaft. Never draw through its walls. */
    void aim(World world, long controller, Vector3d aperture, MiningTargets.Site site, boolean delivered, boolean guided) {
        var center = guided ? QuarryPrism.destination(world, controller, aperture, site) : null;
        if (center == null) {
            var old = prisms.remove(controller);
            if (old != null) {
                old.remove();
                remove(active.remove(controller));
                remove(drops.remove(controller));
            }
            render(world, active, controller, aperture, MiningRay.contact(aperture, site.pos(), site.quarry(), site.node()),
                site, delivered, guided, true, 1);
            return;
        }

        var head = prisms.get(controller);
        if (head == null || !head.ref.isValid()) {
            head = QuarryPrism.spawn(world, controller, aperture, center, site);
            if (head == null) return;
            prisms.put(controller, head);
        }
        if (head.flight.stopping) head.started = world.getTick();
        int steps = Math.ceilDiv(head.owner.cost(), MiningMachine.Kind.LASER.charge);
        var cue = head.flight.aim(center, QuarryPrism.depth(center, site), steps);
        head.site = site;
        if (!project(world, controller, head, aperture, delivered, cue)) {
            head.remove();
            prisms.remove(controller);
            remove(active.remove(controller));
            remove(drops.remove(controller));
        }
    }

    private static void remove(@Nullable Light light) {
        if (light != null) light.remove();
    }

    private boolean project(World world, long controller, QuarryPrism head, Vector3d aperture, boolean delivered,
                            QuarryFlight.Cue cue) {
        if (!head.show(world, controller, aperture)) return false;
        var flight = head.flight;
        boolean surveying = head.owner.status() == MiningMachine.Status.SCANNING;
        if ((flight.moving() || surveying) && flight.across() > 0 && !head.upperClear(world, controller, aperture)) {
            shutter(active.get(controller), world.getTick());
            shutter(drops.get(controller), world.getTick());
            return true;
        }
        var pose = QuarryPrism.pose(aperture, flight.center);
        String particle = switch (cue) {
            case LAUNCH -> "Circuitry_Quarry_Launch";
            case CHARGE -> "Circuitry_Quarry_Charge";
            case FOCUS -> "Circuitry_Quarry_Focus";
            case STOW -> "Circuitry_Quarry_Stow";
            case NONE -> null;
        };
        if (particle != null && !world.getPlayerRefs().isEmpty()) {
            var location = cue == QuarryFlight.Cue.FOCUS ? pose.inlet() : MiningRay.bezel(controller, aperture);
            ParticleUtil.spawnParticleEffect(particle, location, world.getEntityStore().getStore());
        }
        if (cue == QuarryFlight.Cue.STOW) return false;
        var site = head.site;
        double upper = flight.across();
        if (upper == 0) {
            shutter(active.get(controller), world.getTick());
        } else if (!render(world, active, controller, aperture, MiningRay.front(aperture, pose.inlet(), upper),
                site, false, true, false, upper)) {
            return false;
        }
        double lower = flight.down();
        if (lower == 0) {
            // Publish the downward axis during charge, before the shaft has any visible width.
            if (!flight.moving() && !flight.stopping) {
                return render(world, drops, controller, pose.outlet(), MiningRay.shaft(pose.outlet(), .125),
                    site, false, true, false, 0);
            }
            shutter(drops.get(controller), world.getTick());
            return true;
        }
        double depth = flight.shaftDepth() * lower;
        if (flight.moving() || flight.stopping || surveying) {
            depth = head.visibleDepth(world, pose.outlet(), depth);
            if (depth <= 0) {
                shutter(drops.get(controller), world.getTick());
                return true;
            }
        }
        return render(world, drops, controller, pose.outlet(), MiningRay.shaft(pose.outlet(), depth),
            site, delivered, true, flight.focused() && !surveying, lower);
    }

    private boolean idle(long controller, QuarryPrism head) {
        var world = head.ref.getStore().getExternalData().getWorld();
        if (!head.loaded(world, controller)) return false;
        // A sparse plot can take multiple survey slices to find the next face. Keep the rig
        // powered on its last clear path, without impact effects or a second launch.
        if (!head.flight.stopping && head.owner.locked() && head.owner.status() == MiningMachine.Status.SCANNING) {
            var aperture = aperture(controller, head.front, world.getTick(), Math.max(1, world.getTps()));
            return project(world, controller, head, aperture, false, QuarryFlight.Cue.NONE);
        }
        if (!head.upperClear(world, controller, head.home)) return false;
        var cue = head.flight.stop(head.home);
        return project(world, controller, head, head.home, false, cue);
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

    private boolean render(World world, Long2ObjectOpenHashMap<Light> lights, long controller, Vector3d aperture,
                           Vector3d hit, MiningTargets.Site site, boolean delivered, boolean guided, boolean impact,
                           double length) {
        var store = world.getEntityStore().getStore();
        long tick = world.getTick();
        int index = Beam.getAssetStore() == null ? -1 : Beam.getAssetMap().getIndexOrDefault(BEAM, -1);
        if (index < 0) {
            return false;
        }

        float width = (float) (WIDTH * Math.sqrt(length));
        var endpoint = "Power".equals(site.metal()) ? MiningRay.receiver(world, aperture, site.pos(), hit) : hit;
        var light = lights.get(controller);
        if (light == null || !light.ref.isValid()) {
            var ref = BeamComponent.spawn(store, new Vector3d(aperture), BeamComponent.NO_LIFETIME, ray(index, endpoint, width));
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
            if (lights == drops) {
                var transform = store.getComponent(ref, TransformComponent.getComponentType());
                if (transform == null) return false;
                transform.setRotation(new Rotation3f((float) (-Math.PI / 2), 0, 0));
                transform.teleportPosition(aperture);
            }
        } else {
            var transform = store.getComponent(light.ref, TransformComponent.getComponentType());
            var beam = store.getComponent(light.ref, BeamComponent.getComponentType());
            if (transform == null || beam == null) {
                return false; // finish() retires the incomplete entity this tick.
            }
            var rays = beam.getBeams();
            if (!transform.getPosition().equals(aperture)) {
                if (lights == drops || guided && rays.isEmpty()) {
                    // A shaft moves in pre-eased steps. Publish both ends at the same X/Z each tick
                    // so a separately interpolated source cannot trail the absolute endpoint.
                    transform.teleportPosition(aperture);
                } else {
                    transform.setPosition(aperture);
                }
            }
            if (rays.size() != 1 || rays.getFirst().beamIndex() != index || rays.getFirst().sourceScale() != width
                    || !endpoint.equals(rays.getFirst().targetPosition())) {
                beam.set(List.of(ray(index, endpoint, width)));
            }
        }
        if (site.pos() != light.deposit) {
            light.sparkAt = tick;
        }
        light.continuous = light.started < tick && light.seen == tick - 1
            && light.deposit == site.pos() && light.quarry == site.quarry();
        light.source = aperture;
        light.hit = hit; // Player contact ends at the original authorized face.
        light.deposit = site.pos();
        light.quarry = site.quarry();
        light.guided = guided;
        light.targeted = "Recharge".equals(site.metal()) || "Hunter".equals(site.metal());
        light.seen = tick;
        if (impact && !world.getPlayerRefs().isEmpty() && (delivered || tick >= light.sparkAt)) {
            var at = MiningRay.sparks(aperture, endpoint, site.quarry() && site.node());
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

    private static AttachedBeam ray(int index, Vector3d hit, float width) {
        return AttachedBeam.toPosition(index, width, width, null, hit);
    }

    /** Unvisited controllers include broken machines and unloaded chunks. Keep no saved or orphaned light. */
    void finish(long tick, int rate) {
        var heads = prisms.long2ObjectEntrySet().fastIterator();
        while (heads.hasNext()) {
            var entry = heads.next();
            var head = entry.getValue();
            long controller = entry.getLongKey();
            if (!head.ref.isValid() || head.seen != tick && !idle(controller, head)) {
                head.remove();
                remove(active.remove(controller));
                remove(drops.remove(controller));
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
            } else if (world == null && !light.guided && !light.targeted) {
                world = light.ref.getStore().getExternalData().getWorld();
            }
        }
        contacts.advance(tick, rate);
        // Targeted shots resolve their own hit. A player crossing one cannot take mining beam damage.
        if (world != null) {
            contacts.check(world, this::touching);
        }
    }

    private boolean touching(Box body, Vector3dc at, @Nullable Vector3dc previous) {
        for (var light : active.values()) {
            if (!light.guided && !light.targeted && MiningRay.touches(light.source, light.hit, body, at, light.continuous ? previous : null)) {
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
        return id == null ? null : new Optics(id.getId(), head.flight.moving(), trace(beams.drops.get(controller)));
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
        if (ray.sourceScale() <= 0 || ray.targetScale() <= 0 || ray.targetPosition() == null
                || ray.beamIndex() != Beam.getAssetMap().getIndexOrDefault(BEAM, -1)) {
            return null;
        }
        return new Trace(new Vector3d(transform.getPosition()), new Vector3d(ray.targetPosition()),
            light.deposit, light.quarry, network.getId());
    }
}
