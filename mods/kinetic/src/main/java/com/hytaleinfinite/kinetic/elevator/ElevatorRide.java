package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.Arrays;
import java.util.BitSet;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Brief contact with a moving floor. The walker always owns both horizontal axes and look direction. */
final class ElevatorRide {
    static final double CONTACT = .12;
    private static final double EPSILON = 1e-7;
    final long pulley;
    final Ref<EntityStore> rider;
    private final CabinFloor panels;
    private final boolean item;
    private final double[] recent;
    private int oldest;
    private double feet;
    boolean prepared;
    boolean active;
    boolean visited;

    ElevatorRide(ElevatorDeck deck, Ref<EntityStore> rider, double feet, boolean item) {
        this.item = item;
        this.pulley = deck.pulley();
        this.panels = deck.floor();
        this.rider = rider;
        this.feet = feet;
        // Keep about an eighth of a second of actual support heights, including during a brake.
        recent = new double[Math.clamp(Math.ceilDiv(deck.world().getTps(), 8), 3, 8)];
        Arrays.fill(recent, feet);
    }

    /** Bounds relative to the current stance. A final sentinel bit marks any overhang. */
    record Body(double soles, double head, double bottom, BitSet columns) {
        static Body at(Ref<EntityStore> rider, Vector3d at, long pulley) {
            var bounds = rider.getStore().getComponent(rider, BoundingBox.getComponentType());
            var box = bounds == null ? null : bounds.getBoundingBox();
            double bottom = box == null ? 0 : box.min.y;
            double top = box == null ? 1.9 : box.max.y;
            double x = at.x - BlockPos.x(pulley);
            double z = at.z - BlockPos.z(pulley);
            // Allow exact contact with a wall or seam despite rounding at large world coordinates.
            double west = x + (box == null ? -.35 : box.min.x) + EPSILON;
            double east = x + (box == null ? .35 : box.max.x) - EPSILON;
            double north = z + (box == null ? -.35 : box.min.z) + EPSILON;
            double south = z + (box == null ? .35 : box.max.z) - EPSILON;
            var columns = new BitSet();
            int r = CabinCells.RADIUS;
            if (west < -r || east > r + 1 || north < -r || south > r + 1) columns.set(CabinCells.COLUMNS);
            for (int dx = Math.max(-r, (int) Math.floor(west)); dx <= r && dx < east; dx++) {
                for (int dz = Math.max(-r, (int) Math.floor(north)); dz <= r && dz < south; dz++) {
                    columns.set(CabinCells.column(dx, dz));
                }
            }
            return new Body(at.y + bottom, at.y + top, bottom, columns);
        }

        boolean fits(CabinFloor panels) {
            return panels.covers(columns) && head - soles <= 2 - 1.0 / Elevator.STEPS + EPSILON;
        }
    }

    /** Wait for a walker to land. Never take over another movement controller or an intentional jump. */
    @Nullable
    static String blocked(Ref<EntityStore> rider, @Nullable Player player, boolean supported) {
        var store = rider.getStore();
        var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        var mount = MountPlugin.getInstance() == null ? null : MountedComponent.getComponentType();
        if (player != null && player.getMountEntityId() > 0 || mount != null && store.getComponent(rider, mount) != null
            || state != null && (state.passenger || state.mounting)) {
            return "Dismount before boarding";
        }
        if (store.getComponent(rider, Teleport.getComponentType()) != null
            || store.getComponent(rider, PendingTeleport.getComponentType()) != null
            || store.getComponent(rider, DeathComponent.getComponentType()) != null) {
            return "Waiting for passengers";
        }
        // Allow an established walker to follow a descending car. A newcomer in free fall
        // must land on the native surface before the lift can support them.
        if (state != null && state.flying) {
            return "Stop flying and stand on the platform";
        }
        if (state != null && (state.jumping || state.climbing || state.swimming || state.gliding
            || state.mantling || state.sleeping || state.sitting || state.rolling
            || !supported && !state.onGround && state.fallingFar)) {
            return "Stand on the platform to ride";
        }
        return null;
    }

    /** Accept a late report from a surface we just crossed, never project ahead of the car. */
    boolean near(double soles) {
        // Even if the tick rate falls during a ride, never reach a whole block for a walker.
        if (Math.abs(soles - feet) > .75 + CONTACT) {
            return false;
        }
        double low = feet, high = feet;
        for (double earlier : recent) {
            low = Math.min(low, earlier);
            high = Math.max(high, earlier);
        }
        double tolerance = item ? .22 : CONTACT;
        return soles >= low - tolerance && soles <= high + tolerance;
    }

    /** Apply the committed height exactly once, even if a local collision already advanced the player. */
    boolean follow(double height, int tps, boolean arrived) {
        boolean moving = feet != height;
        if (!rider.isValid() || (moving ? !prepared : !active)) {
            return false;
        }
        var store = rider.getStore();
        var transform = store.getComponent(rider, TransformComponent.getComponentType());
        var player = store.getComponent(rider, Player.getComponentType());
        if (transform == null || blocked(rider, player, active) != null) {
            return false;
        }
        var at = transform.getPosition();
        Body body = Body.at(rider, at, pulley);
        if (!body.fits(panels) || !near(body.soles())) {
            return false;
        }
        // Once braked, leave normal ground contact alone. A delayed sample from the moving
        // floor can still be above or below the stopped surface for a few frames.
        double support = Elevator.supportAt(height) / (double) Elevator.STEPS;
        if (moving || body.soles() < support - EPSILON || body.soles() > height + EPSILON) {
            var next = new Vector3d(at.x, height - body.bottom(), at.z);
            if (player != null) transform.setPosition(next);
            else transform.teleportPosition(next);
        }
        // The server already moved loose items and creatures. A second velocity impulse
        // would launch them off a fast floor or push them through a descending one.
        double speed = arrived || player == null ? 0 : (height - feet) * tps;
        recent[oldest] = feet;
        oldest = (oldest + 1) % recent.length;
        feet = height;
        var velocity = store.getComponent(rider, Velocity.getComponentType());
        if (velocity != null) {
            // These are independent motion samples. A velocity instruction would also push the client.
            var client = velocity.getClientVelocity();
            velocity.setY(speed);
            if (client != null) {
                velocity.setClient(client.x, speed, client.z);
            }
        }
        if (player != null) player.setCurrentFallDistance(0);
        var movement = store.getComponent(rider, MovementStatesComponent.getComponentType());
        var state = movement == null ? null : movement.getMovementStates();
        if (state != null && (!state.onGround || state.falling || state.fallingFar)) {
            var grounded = new MovementStates(state);
            grounded.falling = grounded.fallingFar = false;
            grounded.onGround = true;
            movement.setMovementStates(grounded);
        }
        return !arrived;
    }
}
