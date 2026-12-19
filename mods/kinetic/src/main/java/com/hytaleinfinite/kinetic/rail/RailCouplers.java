package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A drawbar follows the reserved rail cells between two real frames. It owns no inventory. */
public final class RailCouplers {
    private static final ItemDisplays PARTS = new ItemDisplays();
    private static final Map<ChunkStore, Yard> YARDS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final long[] NONE = {};

    private RailCouplers() {}

    /** A direction change or a new train number must not swap the ends of an existing mechanism. */
    private record Pair(long first, long second) {
        static Pair of(Wagon front, Wagon rear) {
            return new Pair(Math.min(front.display, rear.display), Math.max(front.display, rear.display));
        }
    }

    private static final class Yard {
        final Map<Pair, Link> links = new HashMap<>();
        long serial;
    }

    /** Live solid sections of every drawbar touching a frame or crossing a spacer.
     * A released link still has contacts while its visible sections are withdrawing. */
    public static List<Ref<EntityStore>> entities(World world, int x, int y, int z) {
        Yard yard = YARDS.get(world.getChunkStore());
        if (yard == null || !world.isInThread() || yard.links.isEmpty()) return List.of();
        long pos = pack(x, y, z);
        var result = new ArrayList<Ref<EntityStore>>();
        for (Link link : yard.links.values()) {
            for (long rail : link.rails) {
                if (rail != pos) continue;
                for (var section : link.contacts) {
                    if (section != null) section.collect(world, result);
                }
                break;
            }
        }
        return List.copyOf(result);
    }

    /** Hit-test only the rendered joint from this frame toward the travel tail. A cut or hidden
     * drawbar immediately stops accepting clicks, even while its hardware is still retracting. */
    static List<Shown> parts(World world, long pos) {
        Yard yard = YARDS.get(world.getChunkStore());
        if (yard == null || !world.isInThread() || yard.links.isEmpty()) return List.of();
        var route = new ArrayList<Car>();
        if (!trace(world, pos, route)) return List.of();
        Wagon front = route.getFirst().wagon(), rear = route.getLast().wagon();
        if (!TrainLinks.visible(front, rear)) return List.of();
        Link link = yard.links.get(Pair.of(front, rear));
        if (link == null || !link.seen || link.gauge != route.getFirst().rail().gauge()
                || link.pitches != route.size() - 1) return List.of();
        boolean reverse = front.display != link.pair.first;
        for (int i = 0; i <= link.pitches; i++) {
            if (route.get(i).pos() != link.rails[reverse ? link.pitches - i : i]) return List.of();
        }
        // ItemDisplays looks up live entities by a packed key. Missing entities have null slots.
        var live = PARTS.shown(world, x(link.key), y(link.key), z(link.key));
        if (live.size() != link.parts.length) return List.of();
        var result = new ArrayList<Shown>(live.size());
        for (int i = 0; i < live.size(); i++) {
            Shown part = link.parts[i];
            if (part != null && live.get(i) != null) {
                result.add(new Shown(part.item(), new Vector3d(part.at()), part.yaw(), part.pitch(), part.scale()));
            }
        }
        return List.copyOf(result);
    }

    /** Walk only to the next real frame. A sleeping chunk farther down the train hides no local links. */
    private static boolean trace(World world, long pos, List<Car> route) {
        route.clear();
        Rail rail = Railways.at(world, pos);
        if (rail == null || rail.spacer() || !rail.coupled() || rail.index() + 1 >= rail.length()) return false;
        Wagon first = rail.car;
        // A long shared deck has no separate drawbar. Shorter pairs
        // remain addressable while an optional catch is being opened or closed.
        if (first.buddy > 3 || first.fromGate && GateTransit.views(world).hidden(first)) return false;
        Car car = new Car(pos, rail, first);
        route.add(car);
        while (route.size() < Train.MAX_LENGTH) {
            car = TrainLinks.adjacent(world, car, 1);
            if (car == null) return false;
            route.add(car);
            if (car.wagon().spacer) continue;
            if (car.wagon().fromGate && GateTransit.views(world).hidden(car.wagon())) return false;
            // Reservations under long frames are part of the joint. A cart drawbar may
            // span additional cells beyond the two facing buffers.
            int spacing = CartWorks.pitch(first, car.wagon());
            int cells = route.size() - 1;
            if (cells > 1 && (first.buddy > 0 || car.wagon().buddy < 0)) {
                return cells == spacing && first.buddy == cells && car.wagon().buddy == -cells;
            }
            return cells >= spacing;
        }
        return false;
    }

    /** Called once after the chassis pass, including the last tick with no visible frames. */
    static void show(World world, long[] cars) {
        if (cars.length == 0) {
            Yard yard = YARDS.remove(world.getChunkStore());
            if (yard != null) {
                for (Link link : yard.links.values()) link.clear(world);
                PARTS.keep(world, NONE);
            }
            return;
        }
        Yard yard = YARDS.computeIfAbsent(world.getChunkStore(), ignored -> new Yard());
        for (Link link : yard.links.values()) link.seen = false;
        long[] pulls = CouplerTakeup.pairs(world);
        var route = new ArrayList<Car>();
        for (long pos : cars) {
            if (trace(world, pos, route)) connect(world, yard, route, pulls);
        }
        if (yard.links.isEmpty()) return;
        var sections = new Long2ByteOpenHashMap();
        long[] keys = new long[yard.links.size()];
        int count = 0;
        var it = yard.links.values().iterator();
        while (it.hasNext()) {
            Link link = it.next();
            if ((!link.seen && !link.withdraw(world)) || !link.draw(world, sections)) {
                link.clear(world);
                it.remove();
                continue;
            }
            keys[count++] = link.key;
        }
        PARTS.keep(world, count == keys.length ? keys : Arrays.copyOf(keys, count));
    }

    private static void connect(World world, Yard yard, List<Car> route, long[] pulls) {
        Wagon a = route.getFirst().wagon(), b = route.getLast().wagon();
        if (a.display == 0 || b.display == 0 || a.display == b.display
                || a.displayPos != route.getFirst().pos() || b.displayPos != route.getLast().pos()) return;
        boolean visible = TrainLinks.visible(a, b);
        Pair pair = Pair.of(a, b);
        boolean reverse = pair.first != a.display;
        int gauge = route.getFirst().rail().gauge();
        int occupied = CartWorks.pitch(a, b) - 1;
        Link link = yard.links.get(pair);
        if (link == null || link.gauge != gauge || link.pitches != route.size() - 1 || link.occupied != occupied) {
            if (!visible) return;
            if (link != null) link.clear(world);
            link = new Link(pair, ++yard.serial, gauge, route.size() - 1, occupied);
            yard.links.put(pair, link);
        }
        int skip = (reverse ? b : a).extended ? 1 : 0;
        for (int i = 0; i <= link.pitches; i++) {
            Car car = route.get(reverse ? link.pitches - i : i);
            if (car.rail().gauge() != gauge) return;
            link.rails[i] = car.pos();
            // Skip the axle cells for geometry while keeping them addressable for the wrench.
            int pin = i == 0 ? 0 : i == link.pitches ? link.pins.length - 1 : i - skip;
            if (car.wagon().spacer && (pin == 0 || pin == link.pins.length - 1)) continue;
            var pose = WagonPose.at(world, car.pos(), car.wagon());
            // Local +Z points back, towards increasing train indices.
            int sign = (i == 0) != reverse ? 1 : -1;
            if (car.wagon().extended) {
                // The long chassis follows the chord of its axles, including curve inset and
                // take-up motion. Its model pivot is eight pixels above the rail floor.
                var frame = LongBogies.show(world, car.pos(), car.wagon(), pose.oriented(car.wagon()), gauge)[0];
                int side = car.wagon().reversed ? -sign : sign;
                link.update(pin, onFrame(frame, side * 38));
                link.socket(i == 0 ? 0 : 1, onFrame(frame, side * 46));
                continue;
            }
            // The frame rotates around the rail cell centre, including pitch at ramp joints.
            double height = (gauge == 0 ? 11.5 : 21) / 32.0 - .5;
            link.update(pin, pose.center(0, height, 0, Direction.NORTH));
            if (i == 0 || i == link.pitches) {
                double reach = link.buffers() ? .5 : CouplerPath.REACH;
                link.socket(i == 0 ? 0 : 1, pose.center(0, height, sign * reach, Direction.NORTH));
            }
        }
        link.seen = true;
        // Only the new joint reels in. Existing links on the approaching train move rigidly
        // with their own sockets, even when one of those sockets also belongs to this pull.
        if (link.pins.length == 2) link.takeUp(visible ? progress(world, pulls, a.displayPos, b.displayPos) : 1);
        // An adjacent latch on a shared deck can open while both sockets keep moving.
        if (!visible) link.advance(link.frame - 1);
        else if (link.progress < 1 || link.frame == 0 && (!a.parked || !b.parked)) link.advance(link.closed());
        else link.advance(link.frame + 1);
    }

    private static Vector3d onFrame(Shown frame, int z) {
        return new Vector3d(0, 13 / 32.0, z / 32.0).rotateX(frame.pitch()).rotateY(frame.yaw()).add(frame.at());
    }

    private static double progress(World world, long[] pulls, long a, long b) {
        for (int i = 0; i < pulls.length; i += 2) {
            long fixed = pulls[i], moving = pulls[i + 1];
            if (fixed == a && moving == b || fixed == b && moving == a) {
                return CouplerTakeup.progress(world, fixed);
            }
        }
        return 1;
    }

    private static final class Link {
        private static final int LATCH = 6;
        final Pair pair;
        final long key;
        final int gauge, pitches, occupied, slide;
        final long[] rails;
        final Vector3d[] pins;
        final Vector3d[] sockets = new Vector3d[2];
        Shown[] parts;
        CouplerContacts[] contacts;
        double progress = 1;
        boolean seen, changed;
        int frame;

        Link(Pair pair, long key, int gauge, int pitches, int occupied) {
            this.pair = pair;
            this.key = key;
            this.gauge = gauge;
            this.pitches = pitches;
            this.occupied = occupied;
            int spans = pitches - occupied;
            slide = 8 + Math.min(8, spans - 1);
            rails = new long[pitches + 1];
            pins = new Vector3d[spans + 1];
            parts = new Shown[buffers() ? CouplerPath.REEL_SLOTS : CouplerPath.slots(spans)];
            contacts = new CouplerContacts[parts.length];
        }

        boolean buffers() { return occupied > 0 && pins.length == 2; }

        int closed() { return slide + LATCH; }

        void takeUp(double next) {
            if (progress == next) return;
            if (parts.length < CouplerPath.REEL_SLOTS) {
                // Reserve temporary slots without changing the existing bar, sleeve or latch.
                parts = Arrays.copyOf(parts, CouplerPath.REEL_SLOTS);
                contacts = Arrays.copyOf(contacts, parts.length);
            }
            progress = next;
            changed = true;
        }

        void update(int i, Vector3d point) {
            if (pins[i] == null || !point.equals(pins[i])) {
                pins[i] = point;
                changed = true;
            }
        }

        void socket(int end, Vector3d point) {
            if (sockets[end] == null || !point.equals(sockets[end])) {
                sockets[end] = point;
                changed = true;
            }
        }

        void advance(int next) {
            int bounded = Math.clamp(next, 0, closed());
            if (bounded != frame) {
                changed = true;
                frame = bounded;
            }
        }

        /** A deliberate cut leaves both ends parked. Lost frames, sleeping track and new traffic
         * retire the old displays immediately so nothing hangs from an absent socket. */
        boolean withdraw(World world) {
            if (progress < 1 || frame <= 1) return false;
            Rail first = Railways.at(world, rails[0]), last = Railways.at(world, rails[pitches]);
            if (!anchored(first, pair.first) || !anchored(last, pair.second)
                    || Train.same(first.car, last.car)) return false;
            for (int i = 1; i < pitches; i++) {
                Rail rail = Railways.at(world, rails[i]);
                if (rail == null || rail.gauge() != gauge || rail.occupied()) return false;
            }
            advance(frame - 1);
            return true;
        }

        private boolean anchored(Rail rail, long id) {
            return rail != null && rail.gauge() == gauge && rail.parked() && rail.phase() == 0
                && rail.car.display == id;
        }

        boolean draw(World world, Long2ByteOpenHashMap sections) {
            if (frame == 0) return false;
            if (changed) {
                var path = new CouplerPath(pins, sockets, buffers());
                if (buffers()) {
                    if (!path.buffers(parts, gauge, pins, occupied, progress, ease(frame, slide),
                            ease(frame - slide, LATCH))) return false;
                } else if (progress < 1) {
                    if (!path.reel(parts, gauge, progress)) return false;
                } else {
                    if (!path.valid()) return false;
                    path.place(parts, gauge, ease(frame, slide), ease(frame - slide, LATCH));
                }
                changed = false;
            }
            for (Shown part : parts) {
                if (part != null && !WagonDisplays.loaded(world, part.at(), sections)) return false;
            }
            PARTS.show(world, key, parts);
            var live = PARTS.shown(world, x(key), y(key), z(key));
            for (int i = 0; i < parts.length; i++) {
                Shown part = parts[i];
                if (part == null || live.size() <= i || live.get(i) == null
                        || !part.item().getItemId().equals(live.get(i).getItemId())) {
                    if (contacts[i] != null) {
                        contacts[i].remove(world);
                        contacts[i] = null;
                    }
                } else {
                    if (contacts[i] == null) contacts[i] = new CouplerContacts(part);
                    contacts[i].move(world, part);
                }
            }
            return true;
        }

        void clear(World world) {
            for (var section : contacts) {
                if (section != null) section.remove(world);
            }
        }

        private static double ease(int tick, int length) {
            double t = Math.clamp(tick / (double) length, 0, 1);
            return t * t * (3 - 2 * t);
        }
    }
}
