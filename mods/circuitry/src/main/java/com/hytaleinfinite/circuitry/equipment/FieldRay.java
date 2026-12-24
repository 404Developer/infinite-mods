package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.builtin.beam.AttachedBeam;
import com.hypixel.hytale.builtin.beam.BeamComponent;
import com.hypixel.hytale.builtin.beam.asset.Beam;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.mining.BeamMaterials;
import java.util.ArrayList;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Stop at unloaded space and the first living hitbox. Only optical beams cross liquids. */
public record FieldRay(Vector3d end, @Nullable Vector3i block, Vector3i face, @Nullable Ref<EntityStore> target) {
    static final int RAIL_RANGE = 128;

    public static FieldRay aim(World world, Ref<EntityStore> player, Vector3d eye, Vector3d direction, double reach) {
        return cast(world, player, eye, direction, reach, false, false);
    }

    static FieldRay rail(World world, Ref<EntityStore> player, Vector3d eye, Vector3d direction, boolean beam) {
        return cast(world, player, eye, direction, RAIL_RANGE, false, beam);
    }

    /** A Use ray can also hit interactable props such as a moving control or seat. */
    public static FieldRay interact(World world, Ref<EntityStore> player, Vector3d eye, Vector3d direction, double reach) {
        return cast(world, player, eye, direction, reach, true, false);
    }

    private static FieldRay cast(World world, Ref<EntityStore> player, Vector3d eye, Vector3d direction, double reach,
                                 boolean interact, boolean beam) {
        var ray = new Vector3d(direction).normalize();
        var cell = new Vector3i((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z));
        var face = new Vector3i();
        var plane = new Vector3d();
        for (int i = 0; i < 3; i++) {
            double step = ray.get(i);
            plane.setComponent(i, step == 0 ? Double.POSITIVE_INFINITY
                : (cell.get(i) + (step > 0 ? 1 : 0) - eye.get(i)) / step);
        }
        Vector3i hit = null;
        double distance = 0;
        while (distance < reach) {
            var material = Blocks.type(world, cell.x, cell.y, cell.z);
            if (material == null || !beam && Fluids.fluid(world, cell.x, cell.y, cell.z) != null) break;
            if (material != BlockType.EMPTY && !(beam && BeamMaterials.passes(material))) {
                hit = cell;
                break;
            }
            int axis = plane.x < plane.y ? plane.x < plane.z ? 0 : 2 : plane.y < plane.z ? 1 : 2;
            double step = ray.get(axis);
            distance = plane.get(axis);
            face.zero().setComponent(axis, step > 0 ? -1 : 1);
            cell.sub(face);
            plane.setComponent(axis, distance + Math.abs(1 / step));
        }
        distance = Math.min(reach, distance);
        var end = new Vector3d(eye).fma(distance, ray);
        var from = new Vector3d(eye).min(end).sub(.1, .1, .1);
        var to = new Vector3d(eye).max(end).add(.1, .1, .1);
        Ref<EntityStore> first = null;
        var store = player.getStore();
        var bodies = Creatures.touching(world, from, to);
        if (interact && EntityModule.get() != null) {
            bodies = new ArrayList<>(bodies);
            var props = new ArrayList<Ref<EntityStore>>();
            store.getResource(EntityModule.get().getEntitySpatialResourceType()).getSpatialStructure()
                .collectBox(from.sub(2, 2, 2), to.add(2, 2, 2), props);
            for (var prop : props) {
                if (!prop.isValid() || bodies.contains(prop) || store.getComponent(prop, Interactable.getComponentType()) == null) continue;
                var actions = store.getComponent(prop, Interactions.getComponentType());
                if (actions == null || actions.getInteractionId(InteractionType.Use) == null) continue;
                bodies.add(prop);
            }
        }
        for (var other : bodies) {
            if (other.equals(player)) continue;
            var bounds = store.getComponent(other, BoundingBox.getComponentType());
            var body = store.getComponent(other, TransformComponent.getComponentType());
            if (bounds == null || body == null) continue;
            var box = bounds.getBoundingBox();
            var min = new Vector3d(body.getPosition()).add(box.min);
            var max = new Vector3d(body.getPosition()).add(box.max);
            var interval = new Vector2d();
            if (Intersectiond.intersectRayAab(eye, ray, min, max, interval) && interval.x < distance) {
                distance = Math.max(0, interval.x);
                end.set(eye).fma(distance, ray);
                first = other;
                hit = null;
            }
        }
        return new FieldRay(end, hit, face, first);
    }

    public static boolean hurt(World world, Ref<EntityStore> player, Ref<EntityStore> target, float amount) {
        if (!player.isValid() || !target.isValid() || target.equals(player)
                || target.getStore() != player.getStore()) return false;
        if (!world.getWorldConfig().isPvpEnabled()
                && target.getStore().getComponent(target, Player.getComponentType()) != null) return false;
        return Creatures.hurt(world, target, "Physical", amount, player);
    }

    static void flash(World world, Vector3d from, Vector3d to, float width) {
        var store = world.getEntityStore().getStore();
        int index = Beam.getAssetStore() == null ? -1 : Beam.getAssetMap().getIndexOrDefault("Circuitry_Mining_Beam", -1);
        if (index >= 0 && from.distanceSquared(to) > .01) {
            BeamComponent.spawn(store, from, .13f, AttachedBeam.toPosition(index, width, width, null, to));
        }
        ParticleUtil.spawnParticleEffect("Circuitry_Mining_Impact", to, store);
    }

    void explode(World world, Ref<EntityStore> player, Predicate<Ref<EntityStore>> permitted) {
        for (var other : Creatures.touching(world, new Vector3d(end).sub(6, 6, 6), new Vector3d(end).add(6, 6, 6))) {
            if (!other.isValid() || !player.isValid() || other.equals(target)) continue;
            var body = other.getStore().getComponent(other, TransformComponent.getComponentType());
            if (body == null) continue;
            var delta = new Vector3d(body.getPosition()).add(0, .8, 0).sub(end);
            double distance = delta.length();
            if (distance > 6) continue;
            if (distance > .1) {
                var check = aim(world, player, new Vector3d(end).fma(.05, delta), delta, distance);
                if (!other.equals(check.target)) continue;
            }
            if (permitted.test(other)) hurt(world, player, other, (float) (20 * (1 - distance / 6)));
        }
    }
}
