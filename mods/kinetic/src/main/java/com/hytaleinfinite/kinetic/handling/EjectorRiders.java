package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Wind only while feet touch the plate. Brief velocity instructions leave collisions to the game. */
final class EjectorRiders {
    private static final VelocityConfig STEP = step();
    private final List<Ride> airborne = new ArrayList<>();

    boolean idle() { return airborne.isEmpty(); }
    private double charge;
    private long winding = -1;
    private long ready;

    private static VelocityConfig step() {
        var config = new VelocityConfig();
        config.setGroundResistance(0);
        config.setGroundResistanceMax(0);
        config.setAirResistance(0);
        config.setAirResistanceMax(0);
        return config;
    }

    private static boolean eligible(Ref<EntityStore> ref) {
        if (!ref.isValid()) return false;
        var store = ref.getStore();
        var states = Pushing.states(store, ref);
        return store.getComponent(ref, DeathComponent.getComponentType()) == null
            && store.getComponent(ref, Velocity.getComponentType()) != null
            && store.getComponent(ref, TransformComponent.getComponentType()) != null
            && (states == null || !(states.crouching || states.forcedCrouching || states.flying || states.gliding
                || states.climbing || states.mantling || states.sleeping || states.sitting || states.passenger
                || states.mounting || states.swimming));
    }

    void tick(Station at, boolean locked) {
        airborne.removeIf(ride -> !ride.advance());
        if (locked) winding = -1;
        if (!at.due() || locked || at.world().getTick() < ready) return;
        var h = at.unit();
        if (h.cargo != null || at.rpm() == 0) {
            charge = 0;
            winding = -1;
            return;
        }
        double top = at.y() + EjectorArc.PAD;
        var min = new Vector3d(at.x(), top - .12, at.z());
        var max = new Vector3d(at.x() + 1, top + .15, at.z() + 1);
        var arc = new EjectorArc(at, h.distance, h.rise);
        var nearby = Creatures.touching(at.world(), min, max);
        List<Ride> waiting = new ArrayList<>(nearby.size());
        for (var ref : nearby) {
            if (!eligible(ref)) continue;
            var store = ref.getStore();
            var feet = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            var box = bounds == null ? null : bounds.getBoundingBox();
            double sole = feet.y + (box == null ? 0 : box.min.y);
            if (Math.abs(sole - top) > .12 || Math.abs(feet.x - at.x() - .5) > .5
                || Math.abs(feet.z - at.z() - .5) > .5) continue;
            double height = box == null ? 1.9 : Math.max(.35, box.max.y - box.min.y);
            waiting.add(new Ride(ref, arc, height));
        }
        if (waiting.isEmpty()) {
            charge = 0;
            winding = -1;
            return;
        }
        long elapsed = at.world().getTick() - winding;
        if (winding < 0 || elapsed > 5) elapsed = 0;
        winding = at.world().getTick();
        charge = Math.min(1, charge + elapsed * 20 * at.rpm() / (256 * Math.hypot(h.distance, h.rise) * at.world().getTps()));
        h.status = "Winding for rider";
        if (charge < 1) return;
        int count = airborne.size();
        for (var ride : waiting) {
            var hit = arc.trace(0, 1, ride.height);
            if (!hit.unloaded() && hit.t() == 1 && ride.advance()) airborne.add(ride);
        }
        if (airborne.size() == count) {
            h.status = "Rider needs a clear path";
            return;
        }
        charge = 0;
        ready = at.world().getTick() + at.world().getTps();
        h.openTicks = Math.max(1, Math.round(.4f * at.world().getTps()));
        h.status = "Rider launched";
        at.sound("SFX_Kinetic_Eject");
    }

    private static final class Ride {
        final Ref<EntityStore> ref;
        final EjectorArc arc;
        final double height;
        final int steps;
        int tick;
        boolean triedGlider;

        Ride(Ref<EntityStore> ref, EjectorArc arc, double height) {
            this.ref = ref;
            this.arc = arc;
            this.height = height;
            // Give tall throws more time so the upward impulse stays bounded.
            double arch = .75 + .21 * arc.distance() + .55 * Math.abs(arc.rise());
            steps = Math.max(2, (int) Math.ceil(arc.world().getTps() * Math.sqrt(8 * arch / 28)));
        }

        boolean advance() {
            if (tick >= steps || !eligible(ref) || ref.getStore() != arc.world().getEntityStore().getStore()) return false;
            var store = ref.getStore();
            var pose = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            double now = (double) tick / steps, next = (tick + 1.0) / steps;
            var from = arc.point(now);
            if (pose.distanceSquared(from) > 6.25) return false;
            var hit = arc.trace(now, next, height);
            if (hit != null && (hit.unloaded() || hit.t() < 1)) return false;
            boolean player = store.getComponent(ref, Player.getComponentType()) != null;
            if (player && tick >= 2 && !triedGlider && pose.y > arc.y() + EjectorArc.PAD + .2) {
                var states = Pushing.states(store, ref);
                if (states != null && !states.onGround) {
                    triedGlider = true;
                    glide();
                }
            }
            var speed = arc.point(next).sub(from).mul(arc.world().getTps());
            var velocity = store.getComponent(ref, Velocity.getComponentType());
            velocity.addInstruction(speed, STEP, ChangeVelocityType.Set);
            tick++;
            return true;
        }

        /** Ask the held glider to open once, preserving its normal stamina and durability rules. */
        private void glide() {
            var store = ref.getStore();
            var held = InventoryComponent.getItemInHand(store, ref);
            if (ItemStack.isEmpty(held) || held.getItem().getGlider() == null) return;
            String id = held.getItem().getInteractions().get(InteractionType.Primary);
            var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
            if (root == null) return;
            var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
            if (manager == null || !manager.canRun(InteractionType.Primary, root)) return;
            var context = InteractionContext.forInteraction(manager, ref, InteractionType.Primary, store);
            var chain = manager.initChain(InteractionType.Primary, context, root, false);
            manager.queueExecuteChain(chain);
            // Client-driven gliders need an initial request when the server starts the chain.
            if (!root.needsRemoteSync()) manager.sendSyncPacket(chain, 0, List.of());
        }
    }
}
