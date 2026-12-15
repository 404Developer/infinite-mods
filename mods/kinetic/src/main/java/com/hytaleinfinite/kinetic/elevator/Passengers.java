package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Validate everybody at the old surface before changing any part of the floor. */
final class Passengers {
    static final String WAITING = "Waiting for passengers";
    private record Ride(Ref<EntityStore> ref, Vector3d destination) {}
    private final List<Ride> riders = new ArrayList<>();

    @Nullable
    String collect(ElevatorDeck deck, int quarter, int next) {
        World world = deck.world();
        double feet = quarter * .25, to = next * .25;
        double low = Math.min(feet, to) - 1, high = Math.max(feet, to) + 2;
        int x = BlockPos.x(deck.center()), z = BlockPos.z(deck.center());
        var store = world.getEntityStore().getStore();
        var nearby = new LinkedHashSet<>(Creatures.touching(world, new Vector3d(x - 1, low, z - 1),
            new Vector3d(x + 2, high, z + 2)));
        // A player may have arrived since the last spatial index update.
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) {
                nearby.add(ref);
            }
        }
        for (var ref : nearby) {
            if (!ref.isValid()) {
                continue;
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            var at = transform.getPosition();
            if (Math.abs(at.x - x - .5) > 4 || Math.abs(at.z - z - .5) > 4) {
                continue;
            }
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            var box = bounds == null ? null : bounds.getBoundingBox();
            double bottom = box == null ? 0 : box.min.y;
            double top = box == null ? 1.9 : box.max.y;
            if (at.y + bottom >= high || at.y + top <= low) {
                continue;
            }
            double west = at.x - x + (box == null ? -.35 : box.min.x);
            double east = at.x - x + (box == null ? .35 : box.max.x);
            double north = at.z - z + (box == null ? -.35 : box.min.z);
            double south = at.z - z + (box == null ? .35 : box.max.z);
            boolean aboard = false;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (deck.contains(dx, dz) && west < dx + 1 && east > dx && north < dz + 1 && south > dz) {
                        aboard = true;
                    }
                }
            }
            if (!aboard) {
                continue;
            }
            if (store.getComponent(ref, Player.getComponentType()) == null || Math.abs(at.y + bottom - feet) > .12
                || top - bottom > 2 || west < -1 || east > 2 || north < -1 || south > 2) {
                return "Clear the platform edges and underside";
            }
            for (int dx = (int) Math.floor(west); dx < east; dx++) {
                for (int dz = (int) Math.floor(north); dz < south; dz++) {
                    if (!deck.contains(dx, dz)) {
                        return "Step fully onto the platform";
                    }
                }
            }
            if (store.getComponent(ref, Teleport.getComponentType()) != null
                || store.getComponent(ref, PendingTeleport.getComponentType()) != null) {
                return WAITING;
            }
            riders.add(new Ride(ref, new Vector3d(at.x, to - bottom, at.z)));
        }
        return null;
    }

    void carry(World world) {
        for (Ride rider : riders) {
            Creatures.put(world, rider.ref, rider.destination);
        }
    }
}
