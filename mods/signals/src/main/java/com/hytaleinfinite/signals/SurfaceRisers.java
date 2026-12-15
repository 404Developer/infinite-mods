package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Automatic steps add just a slim return strip. The fitted face below remains its only item. */
final class SurfaceRisers {
    private final Map<Step, Strip> strips = new HashMap<>();

    private record Step(long pos, Direction up, Direction side) {
        ItemDisplays.Shown model(boolean lit) {
            String id = "Signals_Surface_Rise_" + "XYZ".charAt(up.axis()) + "_" + "XYZ".charAt(side.axis())
                + (lit ? "_On" : "_Off");
            // The upper end meets the two-texel lead on the next tread.
            var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5)
                .add(up.dx / 16.0, up.dy / 16.0, up.dz / 16.0)
                .add(side.dx * 15 / 32.0, side.dy * 15 / 32.0, side.dz * 15 / 32.0);
            return new ItemDisplays.Shown(new ItemStack(id, 1), at, 0, 2f);
        }
    }

    // Do not retain the whole entity store after a world is closed.
    private static final class Strip {
        boolean used;
        boolean lit;
        UUID id;
        WeakReference<Ref<EntityStore>> weak;

        @Nullable
        Ref<EntityStore> live(World world) {
            if (id == null) {
                return null;
            }
            var ref = weak.get();
            if (ref == null || !ref.isValid()) {
                ref = world.getEntityStore().getRefFromUUID(id);
            }
            return ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore() ? ref : null;
        }

        void update(World world, Step step, boolean on) {
            var ref = live(world);
            if (ref != null) {
                if (lit == on) {
                    return;
                }
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
            lit = on;
            id = null;
            var store = world.getEntityStore().getStore();
            ref = ItemDisplays.spawn(store, step.model(lit));
            if (ref != null && ref.isValid()) {
                var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
                if (uuid == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                } else {
                    id = uuid.getUuid();
                    weak = new WeakReference<>(ref);
                }
            }
        }
    }

    void begin() {
        for (Strip strip : strips.values()) {
            strip.used = false;
        }
    }

    void show(World world, long pos, Direction normal, Direction side, boolean lit) {
        var step = new Step(pos, normal, side);
        var strip = strips.computeIfAbsent(step, ignored -> new Strip());
        strip.used = true;
        strip.update(world, step, lit);
    }

    void finish(World world) {
        strips.values().removeIf(strip -> {
            if (strip.used) {
                return false;
            }
            var ref = strip.live(world);
            if (ref != null) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
            return true;
        });
    }

    void refresh(World world) {
        for (var entry : strips.entrySet()) {
            Strip strip = entry.getValue();
            strip.update(world, entry.getKey(), strip.lit);
        }
    }
}
