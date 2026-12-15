package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Direction;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A single leaf or the left half of an adjoining pair drives the motion of the doorway. */
record SignalGate(long pos, ControlDevice device, Direction front, boolean tall) {
    private static final double SECONDS = .4;
    private static final int[] HOLDS = {1, 3, 6, 0};

    static int delay(ControlDevice d) {
        return HOLDS[d.setting % HOLDS.length];
    }

    /** Local +X is the right jamb for both vertical and horizontal shutters. */
    private long beside(int side) {
        return offset(pos, front.dz * side, 0, -front.dx * side);
    }

    private boolean matches(@Nullable SignalGate other) {
        return other != null && tall == other.tall && front == other.front;
    }

    static void advance(World world, Map<Long, SignalGate> gates, double dt) {
        // Preserve established pairs before offering either side to a new neighbour.
        for (var gate : gates.values()) {
            gate.checkPartner(world, gates);
        }
        for (var gate : gates.values()) {
            if (gate.device.leaf == 0) {
                gate.pair(world, gates);
            }
        }
        for (var gate : gates.values()) {
            int side = gate.device.leaf;
            if (!gate.device.waiting && side <= 0) {
                gate.move(world, side == 0 ? null : gates.get(gate.beside(1)), dt);
            }
        }
    }

    private void checkPartner(World world, Map<Long, SignalGate> gates) {
        device.waiting = false;
        if (device.leaf == 0) {
            return;
        }
        long peer = beside(-device.leaf);
        var other = gates.get(peer);
        if (other == null && (!Controls.awake(world, peer)
                || Controls.id(world, peer).equals(tall ? Controls.DOOR : Controls.GATE))) {
            // An unloaded section, an unavailable upper cell or a component still loading.
            device.waiting = true;
            return;
        }
        if (!matches(other) || other.device.leaf != -device.leaf) {
            device.leaf = 0;
            Controls.save(world, pos);
        }
    }

    private void pair(World world, Map<Long, SignalGate> gates) {
        var other = gates.get(beside(1));
        int side = -1;
        if (!matches(other) || other.device.leaf != 0) {
            other = gates.get(beside(-1));
            side = 1;
        }
        if (!matches(other) || other.device.leaf != 0) {
            return;
        }
        device.leaf = side;
        other.device.leaf = -side;
        device.latched = other.device.latched = device.latched || other.device.latched;
        // Retain a custom setting when a second, fresh leaf is fitted.
        if (device.setting == 0) {
            device.setting = other.device.setting;
        }
        other.device.setting = device.setting;
        Controls.save(world, pos);
        Controls.save(world, other.pos);
    }

    static boolean adjust(World world, long pos, ControlDevice d, boolean wrench) {
        ControlDevice peer = null;
        long other = pos;
        Direction front = Controls.front(world, pos);
        boolean tall = Controls.DOOR.equals(Controls.id(world, pos));
        if (tall && !Controls.awake(world, offset(pos, Direction.UP))) {
            return false;
        }
        if (d.leaf != 0) {
            other = new SignalGate(pos, d, front, tall).beside(-d.leaf);
            peer = Controls.at(world, other);
            if (peer == null || peer.leaf != -d.leaf || !Controls.id(world, pos).equals(Controls.id(world, other))
                    || Controls.front(world, other) != front || tall && !Controls.awake(world, offset(other, Direction.UP))) {
                return false;
            }
        }
        if (wrench) {
            d.setting = (d.setting + 1) % HOLDS.length;
        } else {
            d.latched = !d.latched;
            d.remaining = 0;
        }
        Controls.save(world, pos);
        if (peer != null) {
            peer.latched = d.latched;
            peer.setting = d.setting;
            peer.remaining = d.remaining;
            Controls.save(world, other);
        }
        return true;
    }

    private boolean powered(World world) {
        return SignalInputs.level(world, x(pos), y(pos), z(pos)) > 0;
    }

    private boolean occupied(World world) {
        double a = front.dx == 0 ? .5 : .22;
        double b = front.dz == 0 ? .5 : .22;
        return !Creatures.touching(world, new Vector3d(x(pos) + .5 - a, y(pos), z(pos) + .5 - b),
            new Vector3d(x(pos) + .5 + a, y(pos) + (tall ? 2 : 1), z(pos) + .5 + b)).isEmpty();
    }

    private void move(World world, @Nullable SignalGate other, double dt) {
        double travel = device.travel;
        double hold = device.remaining;
        if (other != null) {
            travel = Math.min(travel, other.device.travel);
            hold = Math.max(hold, other.device.remaining);
        }
        // Even the shortest wire pulse must make it through the opening stroke.
        boolean input = powered(world) || other != null && other.powered(world);
        if (input) {
            hold = delay(device) + (1 - travel) * SECONDS;
        }
        boolean open = input || device.latched || hold > 0;
        boolean obstructed = !open && (device.travel > 0 || other != null && other.device.travel > 0)
            && (occupied(world) || other != null && other.occupied(world));
        open |= obstructed;
        int direction = open ? 1 : -1;
        boolean moving = open ? travel < 1 : device.travel > 0 || other != null && other.device.travel > 0;
        if (moving && device.motion != direction && (other == null || other.device.motion != direction)) {
            Controls.sound(world, pos, open ? "Door_Open" : "Door_Close");
        }
        double remaining = input && travel == 1 ? hold : Controls.countdown(hold, dt);
        drive(world, direction, remaining, input, obstructed, dt);
        if (other != null) {
            other.drive(world, direction, remaining, input, obstructed, dt);
        }
    }

    private void drive(World world, int direction, double remaining, boolean input, boolean obstructed, double dt) {
        double progress = device.travel + direction * dt / SECONDS;
        if (progress > 1 - 1e-8) {
            progress = 1;
        } else if (progress < 1e-8) {
            progress = 0;
        }
        device.obstructed = obstructed;
        if (device.travel != progress || device.remaining != remaining || device.powered != input) {
            device.powered = input;
            device.travel = progress;
            device.remaining = remaining;
            Controls.save(world, pos);
        }
        boolean moving = progress > 0 && progress < 1;
        device.motion = moving ? direction : 0;
        String state = moving ? "Moving" : progress == 1 ? "Open" : "Closed";
        Controls.show(world, pos, device.leaf > 0 ? state + "Right" : state);
        var frames = BlockFrames.of(world);
        if (moving) {
            frames.hold(x(pos), y(pos), z(pos), (float) (24 * progress));
        } else if (frames.frame(x(pos), y(pos), z(pos)) >= 0) {
            frames.letGo(x(pos), y(pos), z(pos));
        }
    }
}
