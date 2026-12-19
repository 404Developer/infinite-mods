package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.FunnelTransit;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.RollerBed;
import com.hytaleinfinite.kinetic.mobile.TrainDock;
import com.hytaleinfinite.kinetic.mobile.TrainJobs;
import com.hytaleinfinite.kinetic.mobile.TrainJobs.Head;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A single departure attempt. Only the captured tools and freight outlive the world tick. */
final class TrainWorkshop {
    private static final double EPS = 1e-6;
    private final World world;
    private final Train train;
    private final LongSet frame = new LongOpenHashSet();
    private final LongSet claimed = new LongOpenHashSet();
    private final List<Mount> mounts = new ArrayList<>();
    private boolean platform, docking;
    private boolean retry;
    private String reason = WagonClearance.Result.BODY.message;

    /** Local stores come first. A drawbar shares supply holds, never station freight or mail. */
    private record Supplies(List<Train.Car> owners, List<MobileHold> holds) {
        static Supplies forCar(Train train, Train.Car source) {
            var car = source.wagon();
            var local = car.holds();
            if (!CartWorks.cart(car) || car.link == 0) return new Supplies(List.of(source), local);
            var owners = new ArrayList<Train.Car>();
            var holds = new ArrayList<>(local);
            owners.add(source);
            for (var member : train.cars()) {
                if (member.wagon() == car || !CartWorks.cart(member.wagon())) continue;
                var remote = member.wagon().holds();
                if (remote.isEmpty()) continue;
                owners.add(member);
                holds.addAll(remote);
            }
            return new Supplies(owners, holds);
        }

        boolean available(World world) {
            for (var owner : owners) {
                if (Railways.at(world, owner.pos()) != owner.rail() || owner.rail().car != owner.wagon()
                    || !Train.same(owner, owners.getFirst())) return false;
            }
            return true;
        }

        void save(World world) {
            for (var owner : owners) owner.save(world);
        }
    }

    private record Mount(Train.Car car, Head head, Direction way, TrainJobs jobs, Supplies supplies) {
        long next() { return offset(head.pos(), way); }
    }

    private final double speed;
    private final boolean rolling;

    private TrainWorkshop(Train train) {
        this.world = train.world();
        this.train = train;
        this.rolling = train.head().wagon().phase != 0;
        this.speed = Math.abs(train.head().wagon().drive.speed());
    }

    boolean stationary() { return platform; }

    /** A scheduled cargo check must be able to fill the carried stores before authorizing departure.
     * Only sockets may work while stationary. A new supply can arrive after an earlier link timed out. */
    static boolean platform(Train train, RailSchedule order) {
        var world = train.world();
        long tick = world.getTick();
        if (tick < order.dockWake || order.remaining >= 0 && order.dockWake != 0) return false;
        for (var car : train.cars()) {
            if (!equipped(car.wagon(), false)) continue;
            var visit = new TrainWorkshop(train);
            visit.platform = true;
            visit.retry = order.dockWake != 0;
            order.dockWake = 0;
            if (WagonClearance.inspect(train, null, visit) == WagonClearance.Result.CLEAR) order.dockWake = tick + world.getTps();
            return visit.docking;
        }
        order.dockWake = tick + world.getTps();
        return false;
    }

    static boolean ready(Train train, @Nullable Direction exit) {
        boolean moving = train.head().wagon().phase != 0;
        for (var car : train.cars()) {
            if (!equipped(car.wagon(), moving)) continue;
            if (!train.world().isInThread()) return false;
            // A brake set between rail centres must still allow the final fraction of travel.
            // The normal clearance pass runs next, without authorizing another tool stroke.
            if (train.head().wagon().parked) return moving;
            var visit = new TrainWorkshop(train);
            var clearance = WagonClearance.inspect(train, exit, visit);
            if (clearance == WagonClearance.Result.CLEAR) return true;
            var message = clearance == WagonClearance.Result.BODY ? visit.reason : clearance.message;
            for (var part : train.cars()) part.wagon().status = message;
            return false;
        }
        return true;
    }

    /** Freight-only wagons need the ordinary clearance pass, with no workshop preflight. */
    private static boolean equipped(Wagon wagon, boolean moving) {
        if (RailWorkshopCargo.aboard(wagon) == null) return false;
        for (var part : wagon.body.parts()) if (eligible(part.id(), moving)) return true;
        return false;
    }

    /** Cutters follow the advancing blade. Metered placement and docking stay tied to a single rail visit. */
    private static boolean eligible(String id, boolean moving) {
        if (!MobileWorkshop.head(id)) return false;
        if (!moving) return true;
        return switch (MountedMachines.operation(id)) {
            case MobileWorkshop.DRILL, MobileWorkshop.SAW, MobileWorkshop.HARVESTER, MobileWorkshop.PLOUGH -> true;
            default -> false;
        };
    }

    /** Called after the final, unmodified clearance test. The travel commit saves every car. */
    static void depart(Train train) {
        for (var car : train.cars()) {
            var wagon = car.wagon();
            var cargo = RailWorkshopCargo.aboard(wagon);
            if (cargo == null) continue;
            ContainerPort boxes = null;
            Supplies supplies = null;
            WagonPose pose = null;
            for (var part : wagon.body.parts()) {
                var device = BlockMotion.activeStorage(part.id());
                if (device != null || FunnelTransit.funnel(part.id())) {
                    if (wagon.turnMode == Wagon.PAUSE && wagon.in != wagon.out.opposite()) continue;
                    if (pose == null) pose = WagonPose.body(train.world(), car.pos(), wagon);
                    var center = pose.center(part.dx(), part.dy(), part.dz(), wagon.body.forward());
                    int turns = wagon.body.turns(heading(pose));
                    var rotation = RotationTuple.get(part.turned(turns));
                    var socket = device == null ? Direction.of(Blocks.rotate(rotation, 0, 0, 1)) : device.outlet(rotation);
                    long cell = pack((int) Math.floor(center.x), (int) Math.floor(center.y), (int) Math.floor(center.z));
                    if (device != null) {
                        if (supplies == null) supplies = Supplies.forCar(train, car);
                        if (cargo.pass(train.world(), cell, socket, part, device, supplies.holds)) supplies.save(train.world());
                    } else {
                        var gate = cargo.funnel(part);
                        if (gate == null) continue;
                        if (supplies == null) supplies = Supplies.forCar(train, car);
                        if (supplies.holds.isEmpty()) continue;
                        if (boxes == null) boxes = TrainJobs.cargo(supplies.holds);
                        if (FunnelTransit.visit(train.world(), cell, gate, socket, boxes)) supplies.save(train.world());
                    }
                    continue;
                }
                if (!MobileWorkshop.head(part.id())) continue;
                var tool = cargo.tool(part);
                if (tool != null) tool.reset();
            }
        }
    }

    /** The carried body follows the chord between paired pivots, which can differ from the lead rail. */
    boolean project(Train.Car car, List<WagonClearance.Frame> path, WagonBody body, int count) {
        var pose = path.getFirst().body();
        var cargo = RailWorkshopCargo.aboard(car.wagon());
        if (cargo == null || car.wagon().turnMode == Wagon.PAUSE && turning(path))
            return WagonClearance.sweep(frame, body, count, pose, pose);
        var edges = rolling ? new Int2LongOpenHashMap() : null;
        var end = path.getLast().body();
        var way = heading(car.wagon().turnMode == Wagon.LOCK ? path.getFirst().chassis() : pose);
        int turns = body.turns(heading(pose));
        var supplies = Supplies.forCar(train, car);
        var jobs = TrainJobs.begin(world, way, frame, claimed, supplies.holds, speed,
            () -> supplies.available(world)
                && car.wagon().body == body && RailWorkshopCargo.aboard(car.wagon()) == cargo);
        for (int i = 0; i < count; i++) {
            var part = body.parts().get(i);
            if (!eligible(part.id(), rolling)) continue;
            var tool = cargo.tool(part);
            if (tool == null) {
                reason = "Missing tool settings · Set down the carriage";
                return false;
            }
            var from = pose.center(part.dx(), part.dy(), part.dz(), body.forward());
            var face = MobileWorkshop.face(part.id(), RotationTuple.get(part.turned(turns)));
            if (face == null) return false;
            long cell = pack((int) Math.floor(from.x), (int) Math.floor(from.y), (int) Math.floor(from.z));
            if (MobileWorkshop.socket(part.id())) {
                if (!aligned(pose, from)) continue;
            }
            var track = MobileWorkshop.ROLLER.equals(part.id()) && face == Direction.DOWN && RollerBed.followsTrack(tool)
                ? trackBed(car, path.getFirst().chassis()) : null;
            if (track == null && !MobileWorkshop.socket(part.id())) {
                var to = end.center(part.dx(), part.dy(), part.dz(), body.forward());
                if (!approaches(from, to, way, face)) continue;
            }
            if (edges != null && face == way) edges.put(i, offset(cell, way));
            mounts.add(new Mount(car, new Head(cell, MountedMachines.operation(part.id()), face, tool, track), way, jobs, supplies));
        }
        return edges == null ? WagonClearance.sweep(frame, body, count, pose, pose)
            : WagonClearance.toolFrame(frame, body, count, pose, edges);
    }

    /** Read the actual rail height, independent of the pitch and overhang of the carried roller. */
    private static RollerBed.Track trackBed(Train.Car car, WagonPose chassis) {
        var rail = car.rail();
        long center = car.pos();
        boolean half = rail.shape() == Rail.RAMP;
        if (rail.flex() != null) {
            var point = rail.flex().point(.5);
            int units = (int) Math.round((point.y - .5) * 2);
            center = pack((int) Math.floor(point.x), Math.floorDiv(units, 2), (int) Math.floor(point.z));
            half = (units & 1) != 0;
        }
        return new RollerBed.Track(center, heading(chassis), rail.wide() ? 2 : 1, half);
    }

    /** Exact diagonals always use the X axis so reversing on a bend preserves the physical face. */
    private static boolean turning(List<WagonClearance.Frame> path) {
        var first = path.getFirst().body();
        for (var step : path) {
            var here = step.body();
            if (Math.min(Math.abs(here.dx()), Math.abs(here.dz())) > EPS
                || Math.abs(here.dx() - first.dx()) > EPS || Math.abs(here.dz() - first.dz()) > EPS) return true;
        }
        return false;
    }

    static Direction heading(WagonPose pose) {
        double x = pose.dx(), z = pose.dz();
        if (Math.abs(x) + EPS >= Math.abs(z)) return x > 0 ? Direction.EAST : Direction.WEST;
        return z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    static boolean aligned(WagonPose pose, Vector3d center) {
        return Math.abs(pose.pitch()) < EPS && Math.min(Math.abs(pose.dx()), Math.abs(pose.dz())) < EPS
            && Math.abs(center.x - Math.floor(center.x) - .5) < EPS
            && Math.abs(center.y - Math.floor(center.y) - .5) < EPS
            && Math.abs(center.z - Math.floor(center.z) - .5) < EPS;
    }

    /** The inside end of a long rigid deck may actually move backwards on a bend. */
    static boolean approaches(Vector3d from, Vector3d to, Direction way, Direction face) {
        double progress = (to.x - from.x) * way.dx + (to.z - from.z) * way.dz;
        if (progress <= EPS) return false;
        if (face != way) return true;
        double position = way.dx == 0 ? from.z : from.x;
        double edge = Math.floor(position) + (way.sign() > 0 ? 1 : 0);
        return progress + .5 > Math.abs(edge - position) + EPS;
    }

    /** Called only once the entire train has passed its structural and passenger checks. */
    boolean work(LongSet own, LongSet sweep) {
        frame.addAll(own);
        if (Railways.intersects(world, own, sweep)) return false;
        if (platform) {
            if (!RailSpace.open(world, own, sweep)) return false;
            if (retry) {
                for (var mount : mounts) {
                    var head = mount.head;
                    if (MobileWorkshop.socket(head.name()) && head.tool().done()) head.tool().reset();
                }
            }
            docking = dock();
            return !docking;
        }
        protect(own, sweep);

        // Only discount the specific leading cells that a real mounted tool can work on.
        // All other obstructions, including unavailable sections, prevent the first stroke.
        var pending = new LongOpenHashSet();
        for (var mount : mounts) {
            long next = mount.next();
            int layers = MobileWorkshop.ROLLER.equals(mount.head.name()) ? 2 : 1;
            for (int h = 0; h < layers; h++, next = offset(next, Direction.UP)) {
                if (sweep.contains(next) && !frame.contains(next) && occupied(next) && mount.jobs.canClear(mount.head, next)) {
                    pending.add(next);
                    sweep.remove(next);
                }
            }
        }
        if (!RailSpace.open(world, own, sweep)) return false;
        if (!rolling && dock()) return false;

        boolean winding = false;
        for (var mount : mounts) {
            var head = mount.head;
            if (MobileWorkshop.socket(head.name()) || head.tool().done()) continue;
            mount.jobs.contact(head);
            boolean clearing = pending.contains(mount.next());
            if (head.face() == mount.way && !clearing) {
                // A plough works below its blade. An extended hand can work past a clear leading cell.
                boolean reaches = MobileWorkshop.DEPLOYER.equals(head.name()) && head.tool().extended();
                if ((!MobileWorkshop.PLOUGH.equals(head.name()) && !reaches) || occupied(mount.next())) continue;
            }
            boolean wait = mount.jobs.waiting(head);
            if (head.tool().done() || head.tool().workedAt(world.getTick())) {
                // A successful cut may expose another cell before the wheels reach the next centre.
                if (rolling) head.tool().reset();
                mount.supplies.save(world);
            }
            if (wait) {
                reason = "Working · " + label(head.name());
                winding = true;
            } else if (clearing && occupied(mount.next()) && !head.tool().status().isBlank()) {
                reason = head.tool().status();
            }
        }
        if (winding) return false;
        for (long pos : pending) if (occupied(pos)) return false;
        return true;
    }

    private boolean occupied(long pos) {
        return Blocks.type(world, x(pos), y(pos), z(pos)) != BlockType.EMPTY;
    }

    /** Run every socket, including a second fluid or item connection on the same carriage. */
    private boolean dock() {
        boolean paused = false;
        for (var mount : mounts) {
            var head = mount.head;
            if (!MobileWorkshop.socket(head.name()) || head.tool().done()) continue;
            var supplies = mount.supplies;
            boolean waiting = TrainDock.pause(world, head, mount.way, frame, supplies.holds,
                () -> supplies.available(world), () -> supplies.save(world));
            if (waiting || head.tool().done()) mount.car.save(world);
            if (waiting) {
                reason = head.tool().status().isBlank() ? "Transferring cargo" : head.tool().status();
                paused = true;
            }
        }
        return paused;
    }

    /** Side-facing tools may reach beyond the moving body. Protect those cells from working
     * through other trains, and keep placed material out of our own incoming clearance. */
    private void protect(LongSet own, LongSet sweep) {
        var reach = new LongOpenHashSet();
        for (var mount : mounts) {
            var head = mount.head;
            long pos = head.pos();
            int distance = MobileWorkshop.socket(head.name()) ? 4 : head.tool().extended() ? 2 : 1;
            for (int i = 0; i < distance; i++) {
                pos = offset(pos, head.face());
                reach.add(pos);
            }
            if (MobileWorkshop.ROLLER.equals(head.name()) && head.face() == Direction.DOWN) {
                if (head.track() == null) RollerBed.reach(reach, head.pos(), mount.way, head.tool());
                else head.track().reach(reach);
                reach.add(mount.next());
                reach.add(offset(mount.next(), Direction.UP));
            } else if (MobileWorkshop.PLOUGH.equals(head.name())) {
                reach.add(offset(head.pos(), Direction.DOWN));
            }
        }
        // The whole sweep is already clear of other trains. Only check reach beyond that.
        var targets = reach.iterator();
        while (targets.hasNext()) {
            long pos = targets.nextLong();
            if (!sweep.contains(pos)) continue;
            if (!frame.contains(pos) && !occupied(pos)) claimed.add(pos);
            targets.remove();
        }
        if (reach.isEmpty() || !Railways.intersects(world, own, reach)) return;
        for (long pos : reach) {
            if (Railways.intersects(world, own, LongSet.of(pos))) frame.add(pos);
        }
    }

    private static String label(String id) {
        return switch (id) {
            case MobileWorkshop.DRILL -> "Drilling";
            case MobileWorkshop.SAW -> "Sawing";
            case MobileWorkshop.HARVESTER -> "Harvesting";
            case MobileWorkshop.DEPLOYER -> "Deploying";
            case MobileWorkshop.PLOUGH -> "Ploughing";
            case MobileWorkshop.ROLLER -> "Laying road";
            default -> "Mobile workshop";
        };
    }
}
