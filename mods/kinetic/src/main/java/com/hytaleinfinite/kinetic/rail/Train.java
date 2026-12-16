package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;
import static com.hytaleinfinite.kinetic.rail.Wagon.*;

/** A short-lived view of the cars on loaded track. The two halves cross their joints in one operation. */
record Train(World world, Car head, @Nullable Car tail) {
    static final String NO_SUPPLY = "Waiting for a supply";
    private static final String UNLOADED = "Waiting for track to load";

    record Car(long pos, Rail rail, Wagon wagon) {
        void save(World world) { changed(world, pos, rail); }
    }

    @Nullable
    static Train find(World world, long pos, Rail rail) {
        Wagon w = rail.car;
        if (w == null) return null;
        Car here = new Car(pos, rail, w);
        if (w.link == 0) return new Train(world, here, null);
        Direction side = w.link > 0 ? w.in : w.out;
        long mate = offset(pos, side);
        Rail other = at(world, mate);
        if (other == null || other.car == null || other.car.link != -w.link
            || (w.link > 0 ? other.car.out : other.car.in) != side.opposite()) return null;
        Car there = new Car(mate, other, other.car);
        return w.link > 0 ? new Train(world, here, there) : new Train(world, there, here);
    }

    static void tick(World world, long pos, Rail rail) {
        Train train = find(world, pos, rail);
        if (train == null) {
            Wagon w = rail.car;
            if (w == null) return;
            long mate = offset(pos, w.link > 0 ? w.in : w.out);
            if (at(world, mate) == null && !endOfLine(world, mate)) {
                w.status = UNLOADED;
                return;
            }
            // Breaking one half releases only its own cargo. Park the other until the driver returns.
            w.phase = 0;
            w.link = 0;
            w.parked = true;
            w.status = "Coupling lost · F to resume";
            changed(world, pos, rail);
            return;
        }
        Wagon lead = train.head.wagon;
        if (lead.lastTick == world.getTick()) return;
        lead.lastTick = world.getTick();
        if (train.tail != null) train.tail.wagon.lastTick = lead.lastTick;
        train.travel();
    }

    void save() {
        head.save(world);
        if (tail != null) tail.save(world);
    }

    void brake(boolean parked) {
        head.wagon.parked = parked;
        head.wagon.assembly = "";
        if (tail != null) {
            tail.wagon.parked = parked;
            tail.wagon.assembly = "";
        }
        status("");
        save();
    }

    void line(int line) {
        head.wagon.line = line;
        head.wagon.dwell = ARRIVING;
        if (tail != null) tail.wagon.line = line;
        save();
    }

    void reverse() {
        head.wagon.reverse();
        if (tail != null) {
            tail.wagon.reverse();
            var orders = head.wagon.schedule;
            head.wagon.schedule = tail.wagon.schedule;
            tail.wagon.schedule = orders;
        }
        save();
    }

    private void status(String text) {
        if (head.wagon.status.equals(text) && (tail == null || tail.wagon.status.equals(text))) return;
        head.wagon.status = text;
        if (tail != null) tail.wagon.status = text;
        save();
    }

    private void halt(String text) {
        if (head.wagon.phase > 0) {
            // A bridge removed under the front wheels never takes the manifest with it.
            head.wagon.phase = 0;
            if (tail != null) tail.wagon.phase = 0;
            save();
        }
        status(text);
    }

    private void travel() {
        Wagon w = head.wagon;
        if (!RailRiders.ready(this)) return;
        if (w.phase < 0) {
            if (!clear(null)) return;
            roll(Math.min(-w.phase, pace()));
            save();
            return;
        }
        if (w.phase == 0) {
            if (w.parked) {
                if (UNLOADED.equals(w.status) || tail != null && UNLOADED.equals(tail.wagon.status)) status("");
                return;
            }
            if (head.rail.kind() == ASSEMBLER && CartWorks.arrive(this)) return;
            if (head.rail.kind() == STOP && high(world, head.pos)) {
                RailDispatch.pulse(this);
                status("Held by signal");
                return;
            }
            if (!RailRiders.driven(this)) {
                if (w.schedule != null) {
                    String wait = RailDispatch.service(this);
                    if (wait != null) {
                        status(wait);
                        return;
                    }
                } else if (head.rail.kind() == STOP && head.rail.line() == w.line && !serve()) return;
            }
            if (head.rail.kind() == POWERED && !on(world, head.pos, head.rail)) {
                status("Brake · Apply a signal or use F");
                return;
            }
        }

        long target = offset(head.pos, w.out);
        if (!loaded(world, target)) {
            halt(UNLOADED);
            return;
        }
        Rail next = at(world, target);
        if (next == null) {
            if (w.phase == 0 && !RailRiders.driven(this) && head.rail.kind() == STOP && endOfLine(world, target)
                && TrackPath.connects(world, head.pos, w.in)) {
                if (tail != null && !TrackPath.connects(world, tail.pos, tail.wagon.in)) {
                    long back = offset(tail.pos, tail.wagon.in);
                    halt(loaded(world, back) ? "Extend the track past the second car" : UNLOADED);
                    return;
                }
                reverse();
                if (tail != null) sound(world, head.pos, "Depart");
            } else {
                halt("End of track · Add rail or reverse");
            }
            return;
        }
        Direction from = w.out.opposite();
        Direction to = TrackPath.route(this, target, next, from);
        if (to == null) {
            halt("Rail ends do not meet");
            return;
        }
        if (next.occupied() || TrackPath.reserved(world, target, head.pos)) {
            halt("Track occupied");
            return;
        }
        if (w.phase == 0) {
            String wait = RailDispatch.blocked(this, target, next, to);
            if (wait != null) {
                halt(wait);
                return;
            }
        }
        if (!clear(to)) return;
        if (w.phase == 0) {
            if (head.rail.kind() == POWERED) {
                w.boost = BOOST;
                if (tail != null) tail.wagon.boost = BOOST;
            }
            if (head.rail.kind() == STOP && head.rail.line() == w.line) sound(world, head.pos, "Depart");
        }
        roll(Math.min(HALF - w.phase, pace()));
        if (w.phase == HALF) {
            // The following car inherits the exact route taken through a switch, even if its input changed.
            if (tail != null) {
                tail.wagon.enter(w.in, w.out);
                tail.rail.car = null;
            }
            head.rail.car = tail == null ? null : tail.wagon;
            w.enter(from, to);
            next.car = w;
            changed(world, target, next);
        }
        save();
    }

    int pace() {
        return RailRiders.speed(this, head.wagon.boost > 0 ? 2 : 1);
    }

    private boolean clear(@Nullable Direction nextExit) {
        if (head.wagon.body == null && head.wagon.fitting == null
            && (tail == null || tail.wagon.body == null && tail.wagon.fitting == null)) return true;
        if (WagonClearance.clear(this, nextExit)) return true;
        status("Wagon body blocked · Clear the space around the track");
        return false;
    }

    private void roll(int amount) {
        head.wagon.status = "";
        head.wagon.advance(amount);
        if (tail != null) {
            tail.wagon.status = "";
            tail.wagon.advance(amount);
        }
    }

    private boolean serve() {
        Wagon lead = head.wagon;
        if (lead.dwell == SERVED) return true;
        if (lead.dwell == ARRIVING) {
            lead.dwell = 0;
            lead.boost = 0;
            if (tail != null) tail.wagon.boost = 0;
            save();
            sound(world, head.pos, "Arrive");
        }
        if (lead.dwell > 0) {
            status("");
            if (--lead.dwell == 0) lead.dwell = SERVED;
            head.save(world);
            return lead.dwell == SERVED;
        }
        if (lead.retry > 0) {
            lead.retry--;
            return false;
        }
        RailService.transfer(world, head.pos, head.rail.mode(), head);
        if (tail != null) RailService.transfer(world, head.pos, head.rail.mode(), tail);
        boolean loaded = lead.cargo != null || tail != null && tail.wagon.cargo != null;
        if (head.rail.mode() == loaded) {
            lead.retry = 7;
            status(loaded ? "Output blocked · Make room beside or below the stop" : NO_SUPPLY);
            return false;
        }
        lead.dwell = head.rail.dwell();
        status("");
        head.save(world);
        return false;
    }
}
