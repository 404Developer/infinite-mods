package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.BeltGate.Mode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Items waiting for an exit stay on the belt, so breaking the tunnel never loses its load. */
public final class Tunnels {
    private Tunnels() {}

    private record Lane(int x, int y, int z, BeltGate gate, Direction moving) {
        BeltThing waiting(World world) {
            var ride = Belts.ride(world, x, y - 1, z);
            if (ride == null) {
                return null;
            }
            for (BeltThing thing : ride.belt().things) {
                if (thing.done != ride.index() && thing.at == ride.index() + .5
                    && gate.accepts(moving.opposite(), thing.items)) {
                    return thing;
                }
            }
            return null;
        }
    }

    /** A null port is the continuation of the source belt. It needs no new stack. */
    private record Exit(Lane lane, Direction side, ItemPort port) {
        int room(ItemStack stack) {
            return port == null ? stack.getQuantity() : port.insert(stack, true);
        }
    }

    private static List<Lane> group(World world, Lane home) {
        List<Lane> lanes = new ArrayList<>();
        lanes.add(home);
        if (home.gate.kind() != BeltGate.Kind.SORTER) {
            return lanes;
        }
        int dx = -home.moving.dz, dz = home.moving.dx;
        for (int sign : new int[]{-1, 1}) {
            for (int step = sign; ; step += sign) {
                int x = home.x + step * dx, z = home.z + step * dz;
                BeltGate gate = BeltGate.at(world, x, home.y, z);
                if (gate == null || gate.kind() != BeltGate.Kind.SORTER) {
                    break;
                }
                Direction facing = BeltRouting.travel(Belts.ride(world, x, home.y - 1, z));
                if (facing == null || facing.axis() != home.moving.axis()) {
                    break;
                }
                lanes.add(new Lane(x, home.y, z, gate, facing));
            }
        }
        lanes.sort(java.util.Comparator.comparingInt(l -> Math.abs(l.x - home.x) + Math.abs(l.z - home.z)));
        return lanes;
    }

    public static void setMode(World world, int x, int y, int z, Mode mode) {
        BeltGate gate = BeltGate.at(world, x, y, z);
        if (gate == null || gate.kind() != BeltGate.Kind.SORTER) {
            return;
        }
        Direction facing = BeltRouting.travel(Belts.ride(world, x, y - 1, z));
        if (facing == null) {
            gate.mode(mode);
            BlockEntities.markChanged(world, x, y, z);
            return;
        }
        for (Lane lane : group(world, new Lane(x, y, z, gate, facing))) {
            lane.gate.mode(mode);
            BlockEntities.markChanged(world, lane.x, lane.y, lane.z);
        }
    }

    private static List<Exit> exits(World world, List<Lane> lanes) {
        List<Exit> exits = new ArrayList<>();
        for (Lane lane : lanes) {
            for (Direction side : BeltGate.SIDES) {
                if (side.axis() == lane.moving.axis()) {
                    continue;
                }
                int x = lane.x + side.dx, z = lane.z + side.dz;
                BeltGate neighbour = BeltGate.at(world, x, lane.y, z);
                if (neighbour != null && neighbour.kind() == BeltGate.Kind.SORTER) {
                    continue;
                }
                ItemPort port = ItemLookup.find(world, x, lane.y - 1, z, side.opposite());
                if (port != null && port.canInsert()) {
                    exits.add(new Exit(lane, side, port));
                }
            }
            Direction d = lane.moving;
            int x = lane.x + d.dx, z = lane.z + d.dz;
            if (lane == lanes.getFirst()) {
                exits.add(new Exit(lane, d, null));
            } else {
                ItemPort port = ItemLookup.find(world, x, lane.y - 1, z, d.opposite());
                if (port != null && port.canInsert()) {
                    exits.add(new Exit(lane, d, port));
                }
            }
        }
        return exits;
    }

    static boolean route(World world, int x, int y, int z, BeltGate gate, BeltThing thing, Direction moving) {
        if (!gate.accepts(moving.opposite(), thing.items)) {
            return true;
        }
        long now = world.getTick();
        if (gate.ready > now) {
            return true;
        }
        Lane home = new Lane(x, y, z, gate, moving);
        List<Lane> lanes = group(world, home);
        if (gate.mode() == Mode.SYNC && gate.released != thing && lanes.size() > 1) {
            List<BeltThing> batch = new ArrayList<>();
            for (Lane lane : lanes) {
                BeltThing waiting = lane.waiting(world);
                if (waiting == null || waiting == lane.gate.released) {
                    return true;
                }
                batch.add(waiting);
            }
            for (int i = 0; i < lanes.size(); i++) {
                BeltGate member = lanes.get(i).gate;
                member.released = batch.get(i);
                member.ready = now + BeltRouting.ticks(world, 2);
            }
            return true;
        }
        List<Exit> exits = exits(world, lanes);
        if (gate.kind() == BeltGate.Kind.TUNNEL) {
            return peel(world, home, exits, thing);
        }
        if (gate.ready == 0 && (exits.size() > 1 || lanes.size() > 1)) {
            gate.ready = now + BeltRouting.ticks(world, 2);
            return true;
        }
        // Matching side filters have priority. Unfiltered exits are the fallback.
        List<Exit> preferred = new ArrayList<>(), open = new ArrayList<>();
        for (Exit e : exits) {
            if (e.lane.gate.accepts(e.side, thing.items)) {
                (e.lane.gate.filtered(e.side) ? preferred : open).add(e);
            }
        }
        boolean done = distribute(world, home, thing, preferred);
        if (!done && (!forced(gate.mode()) || preferred.isEmpty())) {
            done = distribute(world, home, thing, open);
        }
        gate.ready = done ? 0 : now + BeltRouting.ticks(world, 10);
        if (done) {
            gate.released = null;
            BeltRouting.pulse(world, x, y, z, gate);
        }
        return !done;
    }

    /** Basic tunnels send one to each side while keeping at least one on the through belt. */
    private static boolean peel(World world, Lane home, List<Exit> exits, BeltThing thing) {
        ItemStack one = thing.items.withQuantity(1);
        int take = Math.min(thing.items.getQuantity() - 1, exits.size() - 1);
        for (int i = 0; i < take; i++) {
            if (exits.get(i).room(one) == 0) {
                return true;
            }
        }
        for (int i = 0; i < take; i++) {
            if (exits.get(i).port.insert(one, false) > 0) {
                thing.items = thing.items.withQuantity(thing.items.getQuantity() - 1);
            }
        }
        BeltRouting.pulse(world, home.x, home.y, home.z, home.gate);
        return false;
    }

    private static boolean forced(Mode mode) {
        return mode == Mode.FORCED_ROUND_ROBIN || mode == Mode.FORCED_SPLIT;
    }

    private static boolean distribute(World world, Lane home, BeltThing thing, List<Exit> targets) {
        if (targets.isEmpty()) {
            return false;
        }
        BeltGate gate = home.gate;
        Mode mode = gate.mode();
        int n = targets.size();
        int start = switch (mode) {
            case NEAREST, SYNC -> 0;
            case RANDOM -> ThreadLocalRandom.current().nextInt(n);
            default -> gate.cursor % n;
        };
        Collections.rotate(targets, -start);
        boolean split = mode == Mode.SPLIT || mode == Mode.FORCED_SPLIT;
        int size = thing.items.getQuantity();
        int[] counts = new int[n];
        int left = size;
        if (split) {
            int[] space = new int[n];
            for (int i = 0; i < n; i++) {
                space[i] = targets.get(i).room(thing.items);
            }
            // Distribute remainders in order. A forced split reserves the full share on every exit.
            while (left > 0) {
                int before = left;
                for (int i = 0; i < n && left > 0; i++) {
                    if (counts[i] < space[i]) {
                        counts[i]++;
                        left--;
                    } else if (forced(mode)) {
                        return false;
                    }
                }
                if (before == left) {
                    break;
                }
            }
        } else {
            for (int i = 0; i < n; i++) {
                int fits = targets.get(i).room(thing.items);
                if (forced(mode) && fits < size) {
                    return false;
                }
                if (fits > 0) {
                    counts[i] = Math.min(size, fits);
                    break;
                }
            }
        }
        int next = start;
        boolean through = false;
        int remaining = size;
        for (int i = 0; i < n; i++) {
            if (counts[i] == 0) {
                continue;
            }
            Exit e = targets.get(i);
            if (e.port == null) {
                through = true;
            } else {
                int sent = e.port.insert(thing.items.withQuantity(counts[i]), false);
                if (sent == 0) {
                    continue;
                }
                remaining -= sent;
                // Commit every successful insertion before consulting another inventory.
                thing.items = remaining == 0 ? ItemStack.EMPTY : thing.items.withQuantity(remaining);
                if (e.lane != home) {
                    BeltRouting.pulse(world, e.lane.x, e.lane.y, e.lane.z, e.lane.gate);
                }
            }
            next = (start + i + 1) % n;
        }
        if (through || remaining < size) {
            gate.cursor = split ? (start + size - left) % n : next;
            BlockEntities.markChanged(world, home.x, home.y, home.z);
        }
        return through || remaining == 0;
    }
}
