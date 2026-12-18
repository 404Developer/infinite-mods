package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Windmill tools pass their targets without moving the physical source blocks or copying inventory. */
public final class RotorWorkshop {
    private final List<Pass> tools = new ArrayList<>();
    private final LongSet frame;
    private final long[] boxes;
    private double previous = Double.NaN;

    private RotorWorkshop(World world, long[] cells) {
        frame = new LongOpenHashSet(cells);
        var storage = new LongArrayList();
        for (long cell : cells) {
            String block = id(world, cell);
            if (head(block) && !socket(block)) tools.add(new Pass(cell, MountedMachines.operation(block), face(world, cell)));
            if (cargo(block) || BlockMotion.activeStorage(block) == null
                    && BlockMotion.storageCapacity(Blocks.type(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))) > 0)
                storage.add(cell);
        }
        boxes = storage.toLongArray();
    }

    @Nullable
    public static RotorWorkshop create(World world, long[] cells) {
        for (long cell : cells) if (head(id(world, cell))) return new RotorWorkshop(world, cells);
        return null;
    }

    public void turn(World world, long pivot, int axis, Matrix3d rotation, double angle, BooleanSupplier attached) {
        double change = Math.IEEEremainder(angle - previous, Math.TAU);
        previous = angle;
        if (!Double.isFinite(change) || Math.abs(change) < 1e-9) return;
        var stores = new ArrayList<MobileHold>(boxes.length);
        var tanks = new ArrayList<MobileHold>();
        boolean wait = false;
        for (long pos : boxes) {
            var hold = MobileHold.onBuild(world, pos);
            if (hold == null || hold.inTransit || hold.retired) return;
            stores.add(hold);
            if (hold.tank) tanks.add(hold);
            else wait |= hold.waitForSpace();
        }
        var freight = TrainJobs.cargo(stores);
        boolean worked = false;
        for (Pass pass : tools) {
            if (!attached.getAsBoolean()) break;
            var tool = MobileTool.at(world, pass.source);
            if (tool == null || !pass.name.equals(MountedMachines.operation(id(world, pass.source)))) continue;
            var radius = new Vector3d(BlockPos.x(pass.source) - BlockPos.x(pivot), BlockPos.y(pass.source) - BlockPos.y(pivot),
                BlockPos.z(pass.source) - BlockPos.z(pivot)).mul(rotation);
            long cell = BlockPos.offset(pivot, (int) Math.round(radius.x), (int) Math.round(radius.y), (int) Math.round(radius.z));
            var normal = pass.normal;
            Direction forward = cardinal(new Vector3d(normal.dx, normal.dy, normal.dz).mul(rotation));
            var tangent = new Vector3d().setComponent(axis, change).cross(radius);
            Direction way = tangent.lengthSquared() < 1e-16 ? (axis == 0 ? Direction.NORTH : Direction.EAST) : cardinal(tangent);
            var jobs = new WorkshopJobs(world, way, frame, LongSet.of(), freight, tanks, wait, tangent.length() * world.getTps(),
                () -> attached.getAsBoolean() && MobileTool.at(world, pass.source) == tool);
            if (pass.visit(jobs, tool, cell, forward)) {
                changed(world, pass.source);
                worked = true;
            }
        }
        if (worked) for (long box : boxes) changed(world, box);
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
        long at, next;
        Direction face;
        boolean paid;

        Pass(long source, String name, Direction normal) {
            this.source = source;
            this.name = name;
            this.normal = normal;
        }

        boolean visit(WorkshopJobs jobs, MobileTool tool, long cell, Direction forward) {
            if (at != cell || face != forward) {
                at = cell;
                face = forward;
                paid = false;
            }
            var world = jobs.world();
            long tick = world.getTick();
            if (paid || tick < next || !jobs.reachable(BlockPos.offset(cell, forward))) return false;
            ToolContact.apply(jobs, cell, name, forward);
            // Each stroke sees the current cell. Cooldown follows the spinning tool across cells.
            var stroke = jobs.plan(cell, name, forward, tool, false);
            if (stroke == null || !jobs.current(cell, tool, forward)) return false;
            next = tick + Math.max(2, Math.round(world.getTps() * stroke.seconds()));
            paid = stroke.action().getAsBoolean();
            return paid;
        }
    }
}
