package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.kinetic.belt.BeltPath;
import org.joml.Vector3d;

final class BeltRiderTests {
    private BeltRiderTests() {}

    static void run(SelfTest test, World world, int line, int back, int y, int z) {
        var store = world.getEntityStore().getStore();
        var start = new Vector3d(line + .5, y + BeltPath.TOP + .02, z + 1.5);
        var npc = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(start), new Rotation3f());
        if (test.expect(npc != null && npc.first().isValid(), "a live chicken stands on the belt")) {
            var bird = npc.first();
            int footing = EntityEffect.getAssetMap().getIndex("Kinetic_Belt_Footing");
            test.later(8, () -> {
                if (!test.expect(bird.isValid(), "the moving belt keeps its rider")) return;
                var at = store.getComponent(bird, TransformComponent.getComponentType()).getPosition();
                var effects = store.getComponent(bird, EffectControllerComponent.getComponentType());
                test.expect(effects != null && effects.hasEffect(footing) && at.z > start.z + .05,
                    "creature walks more slowly and travels with the belt · " + at);
                Creatures.put(world, bird, new Vector3d(line, y + 4, z + 6.5));
            });
            test.later(28, () -> {
                if (!bird.isValid()) return;
                var effects = store.getComponent(bird, EffectControllerComponent.getComponentType());
                test.expect(effects != null && !effects.hasEffect(footing), "normal walking returns off the belt");
                store.removeEntity(bird, RemoveReason.REMOVE);
            });
        }

        var stone = BlockEntity.assembleDefaultBlockEntity(store.getResource(TimeResource.getResourceType()), "Rock_Stone",
            new Vector3d(back + .5, y + BeltPath.TOP + .5, z + 2.5));
        var loose = store.addEntity(stone, AddReason.SPAWN);
        if (test.expect(loose != null && loose.isValid(), "a loose physical block on a reverse belt")) {
            var bounds = store.getComponent(loose, BoundingBox.getComponentType());
            double bottom = bounds == null || bounds.getBoundingBox() == null ? 0 : bounds.getBoundingBox().min.y;
            store.getComponent(loose, TransformComponent.getComponentType()).teleportPosition(
                new Vector3d(back + .5, y + BeltPath.TOP - bottom + .01, z + 2.5));
            test.later(8, () -> {
                var transform = loose.isValid() ? store.getComponent(loose, TransformComponent.getComponentType()) : null;
                test.expect(transform != null && transform.getPosition().z < z + 2.45,
                    "a physical block moves toward the reverse outlet · " + (transform == null ? "removed" : transform.getPosition()));
                if (loose.isValid()) store.removeEntity(loose, RemoveReason.REMOVE);
            });
        }
    }
}
