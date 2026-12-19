package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import javax.annotation.Nullable;

/** The pulley owns the dispatch queue. Calls use landing heights so adding a floor cannot redirect a ride. */
public final class Elevator implements Component<ChunkStore> {
    static final String ID = "KineticElevator";
    /** The visible floor and passengers move continuously over this supporting surface. */
    public static final int STEPS = 32;
    static final int RANGE = 384;
    static final int MAX_STEP = 4;
    static final double[] LIMITS = {1.25, 2.5, 5, 10, 20, 39.8};
    static final double DOOR_TIME = .25;
    static final double DWELL = 1.5;
    static ComponentType<ChunkStore, Elevator> type;
    public static final BuilderCodec<Elevator> CODEC = BuilderCodec.builder(Elevator.class, Elevator::new)
        .append(new KeyedCodec<>("Calls", Codec.INT_ARRAY), Elevator::restore, Elevator::calls)
        .documentation("Outstanding landing heights in order of request.").add()
        .append(new KeyedCodec<>("Selected", Codec.INTEGER), (e, v) -> e.selected = v, e -> e.selected)
        .documentation("Next destination selected on the cabin panel.").add()
        .append(new KeyedCodec<>("Descending", Codec.BOOLEAN), (e, v) -> e.descending = v, e -> e.descending)
        .documentation("Continue down the floor list until the lowest landing.").add()
        .append(new KeyedCodec<>("Detached", Codec.BOOLEAN), (e, v) -> e.detached = v, e -> e.detached)
        .documentation("Keep a deliberately released pulley disconnected until the next assembly.").add()
        .append(new KeyedCodec<>("Brake", Codec.BOOLEAN), (e, v) -> e.brake = v, e -> e.brake)
        .documentation("Manual emergency brake.").add()
        .append(new KeyedCodec<>("Speed", Codec.INTEGER), (e, v) -> e.setting = Math.clamp(v, 0, LIMITS.length - 1), e -> e.setting)
        .documentation("Maximum speed setting.").add()
        .append(new KeyedCodec<>("Deck", Codec.INTEGER), (e, v) -> e.locked = v & 511, e -> e.locked)
        .documentation("Floor panels fitted when departing, with the cabin panel at bit four.").add()
        .append(new KeyedCodec<>("Bonded", Codec.INTEGER), (e, v) -> e.bonded = v < 0 ? -1 : v & 0x7ffffff, e -> e.bonded)
        .documentation("Cabin blocks secured at departure in three layers of nine.").add()
        .append(new KeyedCodec<>("ExtendedCabin", Codec.INT_ARRAY),
            (e, v) -> CabinCells.readExtra(e.extension, v), e -> CabinCells.extra(e.extension))
        .documentation("Floor and cabin cells outside the original nine columns, locked throughout a trip.").add()
        .append(new KeyedCodec<>("Quarter", Codec.INTEGER), (e, v) -> {
            if (e.step == -1 && v > 0) e.step = v * (STEPS / 4);
        }, e -> e.step / (STEPS / 4))
        .documentation("Physical contact in older worlds that only stored quarter blocks.").add()
        .append(new KeyedCodec<>("SurfaceStep", Codec.INTEGER), (e, v) -> e.step = v, e -> e.step)
        .documentation("Supporting surface height in thirty-seconds of a block.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE), (e, v) -> e.phase = v >= 0 && v < 1.0 / STEPS ? v : 0, e -> e.phase)
        .documentation("Continuous distance past the supporting surface.").add()
        .append(new KeyedCodec<>("Wait", Codec.DOUBLE), (e, v) -> e.dwell = Double.isFinite(v) ? Math.clamp(v, 0, DWELL) : 0, e -> e.dwell)
        .documentation("Remaining time for riders to step off.").add()
        .build();

    final ArrayDeque<Integer> requests = new ArrayDeque<>();
    int selected = -1;
    boolean descending;
    boolean brake;
    boolean detached;
    int setting = LIMITS.length - 1;
    int locked;
    int bonded = -1;
    BitSet extension = new BitSet(0);
    int step = -1;
    double phase;
    double dwell;

    // Observations and acceleration are re-established on the first loaded tick.
    int[] floors = new int[0];
    final java.util.Map<Integer, String> names = new java.util.HashMap<>();
    final java.util.Map<Integer, String> codes = new java.util.HashMap<>();
    boolean connected;
    double velocity;
    private Trip trip;
    private double elapsed;
    double closing = DOOR_TIME;
    // Rebuilt from the loaded anchors each tick. Only the controls' pulley saves the itinerary.
    long primary = ElevatorStop.NONE;
    double cableHeight = Double.NaN;
    int cableRefresh;
    String status = "Looking for cabin controls";

    @Nullable
    public static Elevator at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    private void restore(int[] values) {
        requests.clear();
        if (values != null) {
            for (int y : values) {
                if (y > 0 && y < 2048 && !requests.contains(y)) {
                    requests.addLast(y);
                }
                if (requests.size() == RANGE) {
                    break;
                }
            }
        }
    }

    public int[] calls() { return requests.stream().mapToInt(Integer::intValue).toArray(); }
    public int stops() { return floors.length; }
    public boolean braked() { return brake; }
    public boolean detached() { return detached; }

    boolean parked() {
        return connected && primary == ElevatorStop.NONE && !brake && locked == 0 && requests.isEmpty()
            && velocity == 0 && phase == 0 && step > 0 && step % STEPS == 0;
    }
    public int step() { return step; }
    public double height() { return step / (double) STEPS + phase; }
    public double speedLimit() { return LIMITS[setting]; }
    public String status() { return status; }
    public int floor() { return connected && locked == 0 && step % STEPS == 0 && phase == 0 ? number(step / STEPS) : 0; }
    public String floorName(int number) {
        if (number < 1 || number > floors.length) return "";
        return names.getOrDefault(floors[number - 1], "Floor " + number);
    }
    public String floorCode(int number) {
        if (number < 1 || number > floors.length) return "";
        return codes.getOrDefault(floors[number - 1], Integer.toString(number));
    }

    String floorLabel(int number) {
        if (number < 1 || number > floors.length) return Integer.toString(number);
        int y = floors[number - 1];
        return floorCode(number) + (names.containsKey(y) ? " · " + names.get(y) : "");
    }

    public int destination() { return requests.isEmpty() ? 0 : number(requests.getFirst()); }

    int number(int y) {
        return Math.max(0, 1 + Arrays.binarySearch(floors, y));
    }

    boolean here(int y) {
        return connected && step == y * STEPS && phase == 0;
    }

    boolean docked(int y) {
        return locked == 0 && here(y) && number(y) > 0;
    }

    boolean call(int y) {
        if (number(y) == 0) {
            return false;
        }
        if (docked(y)) {
            dwell = DWELL;
        } else if (!requests.contains(y)) {
            if (requests.size() >= RANGE) {
                return false;
            }
            requests.addLast(y);
        }
        return true;
    }

    /** Default to the next floor, reversing at either end. The selector can skip intermediate stops. */
    int choice() {
        if (number(selected) > 0 && !here(selected)) {
            return selected;
        }
        int above = -1, below = -1;
        for (int y : floors) {
            if (y > height() && above < 0) {
                above = y;
            } else if (y < height()) {
                below = y;
            }
        }
        return below >= 0 && (descending || above < 0) ? below : above;
    }

    int cycle() {
        int start = number(choice());
        for (int i = 0; i < floors.length; i++) {
            int candidate = floors[(start + i) % floors.length];
            if (!here(candidate)) {
                selected = candidate;
                return number(selected);
            }
        }
        return 0;
    }

    record Move(int step, double phase, double speed, double time) {
        double feet() { return step / (double) STEPS + phase; }
    }

    /** Integrate a smooth velocity ramp at both ends. Position, speed and acceleration
     * join continuously at cruise and at the landings, even between server ticks. */
    private record Trip(double start, int target, double cap, double initial, double peak,
                        double ramp, double duration) {
        static Trip from(double start, int target, double cap, double initial) {
            double distance = Math.abs(target - start);
            double ramp = Math.clamp(Math.min(cap / 5, Math.sqrt(distance / 5)), .25, 3);
            // Each ramp has the mean of its two end speeds. A short run has no cruise.
            initial = Math.min(initial, Math.min(cap, distance / (1.5 * ramp)));
            double peak = Math.min(cap, distance / ramp - initial * .5);
            double duration = ramp + (distance - initial * ramp * .5) / peak;
            return new Trip(start, target, cap, initial, peak, ramp, duration);
        }

        private double ease(double seconds) {
            double t = seconds / ramp;
            return seconds * t * t * (1 - .5 * t);
        }

        double height(double time) {
            double sign = Math.signum(target - start);
            if (time < ramp) {
                return start + sign * (initial * time + (peak - initial) * ease(time));
            }
            double remaining = duration - time;
            if (remaining < ramp) return target - sign * peak * ease(remaining);
            return target - sign * peak * (remaining - ramp * .5);
        }
    }

    static int supportAt(double feet) {
        return (int) Math.floor(feet * STEPS + 1e-7);
    }

    /** The shaft supplies speed in either direction. Ease in and brake before the selected landing. */
    Move plan(int target, double rpm, double dt) {
        double from = height();
        if (from == target) return new Move(target * STEPS, 0, 0, 0);
        double cap = Math.min(MAX_STEP / dt, Math.min(speedLimit(), Math.abs(rpm) / 12.8));
        if (trip == null || velocity == 0 || trip.target != target || trip.cap != cap) {
            trip = Trip.from(from, target, cap, descending == (target < from) ? velocity : 0);
            elapsed = 0;
        }
        double time = elapsed + dt;
        if (time >= trip.duration - 1e-9) return new Move(target * STEPS, 0, 0, 0);
        double feet = trip.height(time);
        if (Math.abs(target - feet) < 1e-8) return new Move(target * STEPS, 0, 0, 0);
        int support = supportAt(feet);
        return new Move(support, Math.max(0, feet - support / (double) STEPS), Math.abs(feet - from) / dt, time);
    }

    /** Only advance the motion clock after the whole swept load committed. */
    void accept(Move move) {
        step = move.step;
        phase = move.phase;
        velocity = move.speed;
        elapsed = move.time;
    }

    void unlock() {
        locked = 0;
        bonded = -1;
        extension.clear();
        velocity = 0;
    }

    @Override
    public Elevator clone() {
        Elevator e = new Elevator();
        e.requests.addAll(requests);
        e.selected = selected;
        e.descending = descending;
        e.brake = brake;
        e.detached = detached;
        e.setting = setting;
        e.locked = locked;
        e.step = step;
        e.bonded = bonded;
        e.extension = (BitSet) extension.clone();
        e.phase = phase;
        e.dwell = dwell;
        return e;
    }
}
