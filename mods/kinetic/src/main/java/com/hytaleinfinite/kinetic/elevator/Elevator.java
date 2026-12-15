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
import javax.annotation.Nullable;

/** The pulley owns the dispatch queue. Calls use landing heights so adding a floor cannot redirect a ride. */
public final class Elevator implements Component<ChunkStore> {
    static final String ID = "KineticElevator";
    static final int RANGE = 64;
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
        .append(new KeyedCodec<>("Brake", Codec.BOOLEAN), (e, v) -> e.brake = v, e -> e.brake)
        .documentation("Manual emergency brake.").add()
        .append(new KeyedCodec<>("Speed", Codec.INTEGER), (e, v) -> e.setting = Math.clamp(v, 0, 2), e -> e.setting)
        .documentation("Maximum speed setting.").add()
        .append(new KeyedCodec<>("Deck", Codec.INTEGER), (e, v) -> e.locked = v & 511, e -> e.locked)
        .documentation("Floor panels fitted when departing, with the cabin panel at bit four.").add()
        .append(new KeyedCodec<>("Quarter", Codec.INTEGER), (e, v) -> e.quarter = v, e -> e.quarter)
        .documentation("Passenger surface height in quarter blocks.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE), (e, v) -> e.phase = Double.isFinite(v) ? Math.clamp(v, -.25, .25) : 0, e -> e.phase)
        .documentation("Signed travel between physical steps.").add()
        .append(new KeyedCodec<>("Wait", Codec.DOUBLE), (e, v) -> e.dwell = Double.isFinite(v) ? Math.clamp(v, 0, DWELL) : 0, e -> e.dwell)
        .documentation("Remaining time for riders to step off.").add()
        .build();

    final ArrayDeque<Integer> requests = new ArrayDeque<>();
    int selected = -1;
    boolean descending;
    boolean brake;
    int setting = 2;
    int locked;
    int quarter = -1;
    double phase;
    double dwell;

    // Observations and acceleration are re-established on the first loaded tick.
    int[] floors = new int[0];
    boolean connected;
    double velocity;
    double closing = DOOR_TIME;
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
    public double height() { return quarter * .25 + phase; }
    public double speedLimit() { return 1.25 * (1 << setting); }
    public String status() { return status; }
    public int floor() { return connected && (quarter & 3) == 0 && phase == 0 ? number(quarter / 4) : 0; }
    public int destination() { return requests.isEmpty() ? 0 : number(requests.getFirst()); }

    int number(int y) {
        return Math.max(0, 1 + Arrays.binarySearch(floors, y));
    }

    boolean here(int y) {
        return connected && quarter == y * 4 && phase == 0;
    }

    boolean call(int y) {
        if (number(y) == 0) {
            return false;
        }
        if (here(y)) {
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

    /** The shaft supplies speed in either direction. Ease in and brake before the selected landing. */
    double nextSpeed(double rpm, double dt, double distance) {
        double cap = Math.min(speedLimit(), Math.abs(rpm) / 12.8);
        return Math.min(Math.min(cap, velocity + 5 * dt), Math.sqrt(10 * distance));
    }

    @Override
    public Elevator clone() {
        Elevator e = new Elevator();
        e.requests.addAll(requests);
        e.selected = selected;
        e.descending = descending;
        e.brake = brake;
        e.setting = setting;
        e.locked = locked;
        e.quarter = quarter;
        e.phase = phase;
        e.dwell = dwell;
        return e;
    }
}
