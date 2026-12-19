package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.FunnelTransit;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Follow a rotating tool tip between physical stops. Keep payment and cargo on the real blocks. */
public final class RotorWorkshop {
    private final List<Pass> tools = new ArrayList<>();
    private final List<Pass> sockets = new ArrayList<>();
    private final List<MobileTool> connected = new ArrayList<>();
    private final LongSet frame;
    private final long[] boxes;
    private final LongArrayList controls = new LongArrayList();
    private double previous = Double.NaN;

    private RotorWorkshop(World world, long[] cells) {
        frame = new LongOpenHashSet(cells);
        var storage = new LongArrayList();
        for (long cell : cells) {
            String block = id(world, cell);
            if (LinearMotion.CONTROL.equals(block)) controls.add(cell);
            if (head(block)) (socket(block) ? sockets : tools).add(
                new Pass(cell, MountedMachines.operation(block), face(world, cell)));
            if (FunnelTransit.funnel(block)) tools.add(new Pass(cell, block, FunnelTransit.socket(world, cell)));
            var device = BlockMotion.activeStorage(block);
            if (device != null) {
                var rotation = Blocks.rotation(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                tools.add(new Pass(cell, block, device.outlet(rotation)));
            }
            if (cargo(block) || KineticTank.BLOCK.equals(block) || device == null
                    && BlockMotion.storageCapacity(Blocks.type(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))) > 0)
                storage.add(cell);
        }
        boxes = storage.toLongArray();
    }

    @Nullable
    public static RotorWorkshop create(World world, long[] cells) {
        for (long cell : cells) if (worker(id(world, cell))) {
            var rotor = new RotorWorkshop(world, cells);
            return rotor.tools.isEmpty() && rotor.sockets.isEmpty() ? null : rotor;
        }
        return null;
    }

    /** Windmill blocks sit at their starting cells under the displays. Stop on a grid
     * alignment and project the port and the occupied cells, never copies of the cargo. */
    public double alignment(double angle) {
        if (sockets.isEmpty()) return Double.NaN;
        double quarter = Math.PI / 2;
        if (!Double.isFinite(previous)) {
            double nearest = Math.rint(angle / quarter) * quarter;
            return Math.abs(angle - nearest) < 1e-6 ? nearest : Double.NaN;
        }
        double change = Math.IEEEremainder(angle - previous, Math.TAU);
        if (Math.abs(change) < 1e-9) return Double.NaN;
        double start = angle - change;
        double stop = change > 0 ? Math.floor(start / quarter + 1e-9) + 1 : Math.ceil(start / quarter - 1e-9) - 1;
        return (stop * quarter - angle) * Math.signum(change) <= 1e-9 ? stop * quarter : Double.NaN;
    }

    public boolean dock(World world, long pivot, Direction axis, double angle, BooleanSupplier attached) {
        var rotation = new Matrix3d();
        turn(rotation, axis.axis(), angle);
        var occupied = new LongOpenHashSet(frame);
        for (var it = frame.iterator(); it.hasNext();) occupied.add(project(pivot, it.nextLong(), rotation));
        var holds = new ArrayList<MobileHold>(boxes.length);
        var anchors = new LongArrayList(boxes.length);
        for (long source : boxes) {
            var hold = MobileHold.onBuild(world, source, frame);
            if (hold == null && KineticTank.BLOCK.equals(id(world, source))) continue;
            if (hold == null || hold.retired || hold.inTransit) {
                depart();
                return false;
            }
            anchors.add(source);
            holds.add(hold);
        }
        boolean busy = false;
        for (Pass port : sockets) {
            var arm = MobileTool.at(world, port.source);
            if (!attached.getAsBoolean() || arm == null || !port.name.equals(id(world, port.source))) continue;
            if (!connected.contains(arm)) {
                arm.reset();
                connected.add(arm);
            }
            boolean disabled = false;
            for (var it = controls.iterator(); it.hasNext();) {
                if (port.name.equals(MotionControl.disabledTool(world, it.nextLong()))) disabled = true;
            }
            if (disabled) {
                arm.reset();
                continue;
            }
            long cell = project(pivot, port.source, rotation);
            var d = port.normal;
            var face = cardinal(new Vector3d(d.dx, d.dy, d.dz).mul(rotation));
            var head = new TrainJobs.Head(cell, port.name, face, arm);
            var cargo = new Docking.Cargo(holds, () -> {
                if (!attached.getAsBoolean() || MobileTool.at(world, port.source) != arm) return false;
                for (int i = 0; i < holds.size(); i++) if (!holds.get(i).attached(world, anchors.getLong(i))) return false;
                return true;
            }, () -> {
                for (long box : boxes) changed(world, box);
            });
            busy |= TrainDock.pause(world, head, axis, occupied, cargo);
        }
        if (!busy) depart();
        return busy;
    }

    private static long project(long pivot, long source, Matrix3d rotation) {
        var step = new Vector3d(BlockPos.x(source) - BlockPos.x(pivot), BlockPos.y(source) - BlockPos.y(pivot),
            BlockPos.z(source) - BlockPos.z(pivot));
        return offset(pivot, step.mul(rotation), null);
    }

    public void depart() {
        for (var arm : connected) arm.reset();
        connected.clear();
    }

    public void turn(World world, long pivot, int axis, double angle, BooleanSupplier attached) {
        double change = Math.IEEEremainder(angle - previous, Math.TAU);
        previous = angle;
        if (!tools.isEmpty() && Double.isFinite(change)) sweep(world, pivot, axis, angle, change, null, LongSet.of(), attached);
    }

    /** Indexed bearings already service the endpoints, including work that must stop the drive. */
    public void bearing(World world, long pivot, Direction axis, double start, double end, Map<Long, Long> platforms,
                        LongSet claimed, BooleanSupplier attached) {
        double radians = Math.PI / 2 * (axis.dx + axis.dy + axis.dz);
        sweep(world, pivot, axis.axis(), end * radians, (end - start) * radians, platforms, claimed, attached);
    }

    private void sweep(World world, long pivot, int axis, double angle, double change,
                       @Nullable Map<Long, Long> platforms, LongSet claimed, BooleanSupplier attached) {
        if (Math.abs(change) < 1e-9) return;
        var disabled = new java.util.HashSet<String>();
        for (var iter = controls.iterator(); iter.hasNext();) {
            String filter = MotionControl.disabledTool(world, iter.nextLong());
            if (filter != null) disabled.add(filter);
        }
        var stores = new ArrayList<MobileHold>(boxes.length);
        var tanks = new ArrayList<MobileHold>();
        boolean wait = false;
        for (long pos : boxes) {
            var hold = MobileHold.onBuild(world, pos, frame);
            if (hold == null && KineticTank.BLOCK.equals(id(world, pos))) continue;
            if (hold == null || hold.inTransit || hold.retired) return;
            stores.add(hold);
            if (hold.tank) tanks.add(hold);
            else wait |= hold.waitForSpace();
        }
        var freight = TrainJobs.cargo(stores);
        boolean worked = false;
        for (Pass pass : tools) {
            if (!attached.getAsBoolean()) break;
            if (disabled.contains(pass.name)) continue;
            var device = BlockMotion.activeStorage(pass.name);
            var funnel = FunnelTransit.funnel(pass.name) ? FunnelTransit.at(world, pass.source) : null;
            boolean body = device != null || funnel != null;
            var tool = body ? null : MobileTool.at(world, pass.source);
            if (!body && tool == null || !pass.name.equals(MountedMachines.operation(id(world, pass.source)))) continue;
            long axle = platforms == null ? pass.source : platforms.getOrDefault(pass.source, pass.source);
            // Outlets and funnels work when their bodies enter a cell. Cutting heads follow their tips.
            int reach = body ? 0 : DEPLOYER.equals(pass.name) && tool.extended() ? 2 : 1;
            var normal = pass.normal;
            var base = new Vector3d(BlockPos.x(axle) - BlockPos.x(pivot), BlockPos.y(axle) - BlockPos.y(pivot),
                BlockPos.z(axle) - BlockPos.z(pivot));
            var tip = new Vector3d(BlockPos.x(pass.source) - BlockPos.x(axle) + normal.dx * reach,
                BlockPos.y(pass.source) - BlockPos.y(axle) + normal.dy * reach,
                BlockPos.z(pass.source) - BlockPos.z(axle) + normal.dz * reach);
            // A carried platform stays level and only its spindle orbits the bearing.
            boolean level = axle != pass.source;
            if (!level) base.add(tip);
            double radius = new Vector3d(base).setComponent(axis, 0).length();
            int steps = Math.clamp((int) Math.ceil(3 * Math.abs(change) * radius), 1, 256);
            var rotation = new Matrix3d();
            var point = new Vector3d();
            var tangent = new Vector3d();
            var direction = new Vector3d();
            long first = offset(pivot, point.set(base), level ? tip : null);
            turn(rotation, axis, Math.copySign(Math.PI / 2, angle));
            long last = offset(pivot, point.set(base).mul(rotation), level ? tip : null);
            if (body) {
                turn(rotation, axis, angle - change);
                pass.at = offset(pivot, point.set(base).mul(rotation), level ? tip : null);
            }
            for (int i = 1; i <= steps; i++) {
                turn(rotation, axis, angle - change * (steps - i) / steps);
                point.set(base).mul(rotation);
                tangent.zero().setComponent(axis, change).cross(point);
                long target = offset(pivot, point, level ? tip : null);
                if (platforms != null && first != last && (target == first || target == last)) continue;
                if ((body || i < steps) && pass.at == target) continue;
                Direction forward = level ? normal : cardinal(direction.set(normal.dx, normal.dy, normal.dz).mul(rotation));
                long cell = BlockPos.offset(target, -forward.dx * reach, -forward.dy * reach, -forward.dz * reach);
                Direction way = radius < 1e-8 ? (forward.dx == 0 ? Direction.EAST : Direction.NORTH) : cardinal(tangent);
                var jobs = new WorkshopJobs(world, way, frame, claimed, freight, tanks, wait, tangent.length() * world.getTps(),
                    () -> attached.getAsBoolean() && MobileTool.at(world, pass.source) == tool);
                if (funnel != null) {
                    pass.at = target;
                    if (FunnelTransit.at(world, pass.source) != funnel) break;
                    if (!claimed.contains(cell) && Blocks.sectionRef(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) != null
                            && FunnelTransit.visit(world, cell, funnel, forward, freight)) {
                        changed(world, pass.source);
                        worked = true;
                    }
                } else if (device != null) {
                    pass.at = target;
                    if (!jobs.reachable(BlockPos.offset(cell, forward))) continue;
                    var stock = MobileHold.onBuild(world, pass.source);
                    if (stock == null) break;
                    int setting = BlockMotion.storageSetting(world, pass.source);
                    if (!device.validSetting(setting)) break;
                    worked |= stock.pass(world, cell, forward, setting, device, stores);
                    changed(world, pass.source);
                } else if (pass.visit(jobs, tool, cell, forward, target, radius < 1e-8)) {
                    changed(world, pass.source);
                    worked = true;
                }
                if (!attached.getAsBoolean()) break;
            }
        }
        if (worked) for (long box : boxes) changed(world, box);
    }

    private static long offset(long pivot, Vector3d point, @Nullable Vector3d rest) {
        if (rest != null) point.add(rest);
        return BlockPos.offset(pivot, (int) Math.round(point.x), (int) Math.round(point.y), (int) Math.round(point.z));
    }

    private static void turn(Matrix3d rotation, int axis, double angle) {
        switch (axis) {
            case 0 -> rotation.rotationX(angle);
            case 1 -> rotation.rotationY(angle);
            default -> rotation.rotationZ(angle);
        }
    }

    private static Direction cardinal(Vector3d v) {
        int axis = v.maxComponent();
        int sign = v.get(axis) < 0 ? -1 : 1;
        return Direction.of(axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0);
    }

    private static final class Pass {
        final long source;
        final String name;
        final Direction normal;
        long at;
        boolean paid;

        Pass(long source, String name, Direction normal) {
            this.source = source;
            this.name = name;
            this.normal = normal;
        }

        boolean visit(WorkshopJobs jobs, MobileTool tool, long cell, Direction forward, long target,
                      boolean stationary) {
            var world = jobs.world();
            long tick = world.getTick();
            if (at != target) {
                at = target;
                paid = false;
            }
            if ((stationary ? tick < tool.nextAxial : paid) || !jobs.reachable(target)) return false;
            ToolContact.apply(jobs, cell, name, forward);
            var stroke = jobs.plan(cell, name, forward, tool, false);
            if (stroke == null || !jobs.current(cell, tool, forward)) return false;
            paid = stroke.action().getAsBoolean();
            if (stationary && paid) tool.nextAxial = tick + Math.max(1, world.getTps());
            return paid;
        }
    }
}
