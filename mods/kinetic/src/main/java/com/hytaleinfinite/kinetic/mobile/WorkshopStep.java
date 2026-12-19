package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.FunnelTransit;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Work on the real cells before their carrier makes a one-block move. */
public final class WorkshopStep {
    public record Result(String status, boolean moved, boolean servicing) {
        public boolean ready() { return this == READY; }
        public boolean blocked() { return this == BLOCKED; }
        public boolean finished() { return this == END; }
    }
    private static final Result READY = new Result("Ready", false, false);
    private static final Result BLOCKED = new Result("Carriage blocked · check path and cargo", false, false);
    private static final Result DOCKED = new Result("Docked", false, true);
    private static final Result WAIT = new Result("Working", false, false);
    private static final Result END = new Result("End of track", false, false);

    private WorkshopStep() {}

    public static Result run(World world, long[] payload, Direction way, LongSet claimed, boolean end, boolean step) {
        return run(world, payload, way, claimed, end, step, 0);
    }

    public static Result run(World world, long[] payload, Direction way, LongSet claimed, boolean end, boolean step,
                             double blocksPerSecond) {
        if (payload.length == 0) return BLOCKED;
        var visit = prepare(world, payload, way, claimed, end, step, payload[0], LongSet.of(), blocksPerSecond);
        if (!visit.ready()) return visit;
        if (!HoldMove.translate(world, payload, way, true)) return BLOCKED;
        long[] to = new long[payload.length];
        for (int i = 0; i < payload.length; i++) {
            to[i] = BlockPos.offset(payload[i], way);
            claimed.add(payload[i]);
            claimed.add(to[i]);
        }
        arrived(world, to);
        return new Result("Workshop moving " + way, true, false);
    }

    /**
     * A piston or pulley must retain ownership of its head until the whole load is ready.
     * Jobs may finish here but only the carrier can commit its blocks and release the next stop.
     * Only retreating tips can vacate occupied cells during that commit.
     */
    public static Result prepare(World world, long[] payload, Direction way, LongSet claimed, boolean end,
                                 boolean step, long tip) {
        return prepare(world, payload, way, claimed, end, step, tip, LongSet.of(), 0);
    }

    /** A hoist with several drums vacates every attached hook in the same step. */
    public static Result prepare(World world, long[] payload, Direction way, LongSet claimed, boolean end,
                                 boolean step, long tip, LongSet retreating, double blocksPerSecond) {
        return visit(world, payload, way, claimed, end, step, tip, null, retreating, blocksPerSecond, false);
    }

    /** The lift validates its own shaft and passenger clearances. Its tools are making
     * a regular advancing stroke, not the final stationary visit at the end of a track. */
    public static Result cabin(World world, long[] payload, Direction way, long center) {
        return visit(world, payload, way, LongSet.of(), false, true, center, null, LongSet.of(), 0, true);
    }

    /** Check only the leading cutter. Storage and the whole cabin are rechecked at impact. */
    public static boolean canCut(World world, long head, Direction way) {
        String name = MountedMachines.operation(id(world, head));
        if (!DRILL.equals(name) && !SAW.equals(name) && !HARVESTER.equals(name)) return false;
        var jobs = new WorkshopJobs(world, way, LongSet.of(head), LongSet.of(),
            new ContainerPort(List.of(), List.of()), List.of(), false, 0);
        return jobs.canClear(head, BlockPos.offset(head, way));
    }

    /** Service the real positions of a mechanical bearing before each powered quarter turn. */
    public static Result rotary(World world, long[] payload, LongSet claimed, long pivot, Direction axis, int sign) {
        var spin = new Spin(pivot, AxialRotation.about(axis), sign);
        double rpm = KineticNetworks.of(world).speed(BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot));
        return visit(world, payload, spin.motion(payload[0]), claimed, false, true, pivot, spin, LongSet.of(), Math.abs(rpm) / 25.6, false);
    }

    private record Spin(long pivot, AxialRotation frame, int sign) {
        boolean onAxis(long pos, Direction face) {
            return face.axis() == frame.axis().axis() && AxialRotation.distance(pivot, pos, frame.right()) == 0
                && AxialRotation.distance(pivot, pos, frame.forward()) == 0;
        }

        Direction motion(long pos) {
            int x = AxialRotation.distance(pivot, pos, frame.right());
            int z = AxialRotation.distance(pivot, pos, frame.forward());
            var radial = Math.abs(x) >= Math.abs(z)
                ? (x >= 0 ? frame.right() : frame.right().opposite())
                : (z >= 0 ? frame.forward() : frame.forward().opposite());
            return frame.turn(radial, sign);
        }
    }

    private static Result visit(World world, long[] payload, Direction way, LongSet claimed, boolean end,
                                boolean step, long tip, Spin spin, LongSet retreating, double blocksPerSecond, boolean cabin) {
        var frame = new LongOpenHashSet(payload);
        if (frame.isEmpty() || frame.size() != payload.length || frame.size() > BlockMotion.MAX_BLOCKS) return BLOCKED;
        var disabled = new HashSet<String>();
        List<Long> heads = new ArrayList<>();
        List<Long> holds = new ArrayList<>();
        List<MobileHold> stores = new ArrayList<>();
        List<MobileHold> tanks = new ArrayList<>();
        List<ItemContainer> boxes = new ArrayList<>();
        boolean waitForSpace = false;
        for (long pos : payload) {
            if (claimed.contains(pos)) {
                return BLOCKED;
            }
            String block = id(world, pos);
            if (MountedMachines.SAW.equals(block) && !MountedMachines.emptySaw(world, pos))
                return new Result("Empty the saw table before moving", false, false);
            String name = MountedMachines.operation(block);
            if (LinearMotion.CONTROL.equals(name)) {
                String filter = MotionControl.disabledTool(world, pos);
                if (filter != null) disabled.add(filter);
            } else if (BlockMotion.activeStorage(block) != null) {
                if (BlockMotion.storage(world, pos) == null) return BLOCKED;
            } else if (cargo(name) || KineticTank.BLOCK.equals(block)
                    || BlockMotion.storageCapacity(BlockType.getAssetMap().getAsset(block)) > 0) {
                var hold = MobileHold.onBuild(world, pos, frame);
                if (hold == null && KineticTank.BLOCK.equals(block)) continue;
                if (hold == null || hold.inTransit || hold.retired) {
                    return BLOCKED;
                }
                holds.add(pos);
                stores.add(hold);
                if (hold.tank) tanks.add(hold);
                else {
                    boxes.add(hold.items);
                    waitForSpace |= hold.waitForSpace();
                }
            } else if (tool(name)) {
                if (MobileTool.at(world, pos) == null) {
                    return BLOCKED;
                }
                // A tool at the centre pointing along the spindle never visits a new
                // target when this turn lands. RotorWorkshop services it on a timer.
                if (spin == null || socket(name) || !spin.onAxis(pos, face(world, pos))) heads.add(pos);
            }
        }
        if (!disabled.isEmpty()) heads.removeIf(pos -> disabled.contains(MountedMachines.operation(id(world, pos))));
        // A dock can clear a full store before a cut, even when the departure lane is blocked.
        for (int i = 0; i < holds.size(); i++) {
            var hold = stores.get(i);
            if (!hold.tank) collect(world, holds.get(i), hold);
        }
        var station = new Docking(world, frame, holds, stores, way);
        boolean busy = false;
        for (long pos : heads) {
            String name = MountedMachines.operation(id(world, pos));
            if (socket(name)) {
                busy |= station.pause(pos, name, MobileTool.at(world, pos));
            }
        }
        if (busy || !step) {
            return busy ? DOCKED : WAIT;
        }
        var freight = new ContainerPort(boxes, boxes);
        var jobs = new WorkshopJobs(world, way, frame, claimed, freight, tanks, waitForSpace, blocksPerSecond);
        for (long pos : heads) {
            var tool = MobileTool.at(world, pos);
            Direction face = face(world, pos);
            String name = MountedMachines.operation(id(world, pos));
            if (tool == null || tool.done || end && (face.axis() == way.axis() || ROLLER.equals(name))) continue;
            var local = spin == null ? jobs : new WorkshopJobs(world, spin.motion(pos), frame, claimed, freight, tanks, waitForSpace, blocksPerSecond);
            var impact = ToolContact.impact(name, face, local.way());
            if (impact != null && !claimed.contains(BlockPos.offset(pos, impact))) ToolContact.apply(local, pos, name, face);
        }
        var passage = new BlockMotion.Passage(world, payload, way);
        if (spin == null && !end && !cabin) {
            for (long pos : payload) {
                long next = BlockPos.offset(pos, way);
                // Contact tools handle their own impacts. Never also push the target with the moving frame.
                boolean contact = heads.contains(pos)
                    && ToolContact.impact(MountedMachines.operation(id(world, pos)), face(world, pos), way) == way;
                if (claimed.contains(next) || way != Direction.UP && (contact ? BlockMotion.occupied(world, next) : passage.occupied(next))
                    || KineticNetworks.of(world).isSwept(BlockPos.x(next), BlockPos.y(next), BlockPos.z(next))) {
                    return BLOCKED;
                }
                if (next != tip && !retreating.contains(next) && !frame.contains(next) && !passage.landing(pos, next)
                    && (disabled.contains(MountedMachines.operation(id(world, pos))) || !jobs.canClear(pos, next))
                    && (disabled.contains(ROLLER) || !tunnelBelow(jobs, pos, next))) {
                    return BLOCKED;
                }
            }
        }
        boolean worked = false;
        for (long pos : heads) {
            String name = MountedMachines.operation(id(world, pos));
            if (!socket(name)) {
                var tool = MobileTool.at(world, pos);
                boolean complete = tool.done;
                var local = spin == null ? jobs : new WorkshopJobs(world, spin.motion(pos), frame, claimed, freight, tanks, waitForSpace, blocksPerSecond);
                busy |= local.waiting(pos, name, face(world, pos), tool, end);
                if (!complete && (tool.done || tool.workedAt(world.getTick()))) {
                    changed(world, pos);
                    worked = true;
                }
            }
        }
        if (worked) {
            for (long pos : holds) {
                changed(world, pos);
            }
        }
        if (busy || end || cabin) {
            return busy ? WAIT : END;
        }
        // Only the bearing knows the complete arc. It rechecks that arc before committing the turn.
        if (spin != null) return READY;
        // A refused or partial cut must not allow any part to overwrite what is still there.
        passage = new BlockMotion.Passage(world, payload, way);
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            if (next != tip && !retreating.contains(next) && !frame.contains(next) && !passage.landing(pos, next)) {
                return BLOCKED;
            }
        }
        return READY;
    }

    private static boolean tunnelBelow(WorkshopJobs jobs, long pos, long next) {
        long head = BlockPos.offset(pos, Direction.DOWN);
        if (!jobs.frame().contains(head) || !ROLLER.equals(id(jobs.world(), head))) return false;
        var tool = MobileTool.at(jobs.world(), head);
        return tool != null && tool.settings.mode(ROLLER).cutsTunnel() && jobs.canClear(head, next);
    }

    /** Only a successful carrier commit starts a fresh visit. A failed cap leaves paid work completed. */
    public static void arrived(World world, long[] payload) {
        arrived(world, payload, null);
    }

    static void arrived(World world, long[] payload, long[] before) {
        List<Long> funnels = null, devices = null;
        for (int i = 0; i < payload.length; i++) {
            long pos = payload[i];
            String name = id(world, pos);
            var device = BlockMotion.activeStorage(name);
            if (device != null) {
                if (before == null || before[i] != pos) {
                    if (devices == null) devices = new ArrayList<>();
                    devices.add(pos);
                }
            } else if (FunnelTransit.funnel(name)) {
                if (funnels == null) funnels = new ArrayList<>();
                funnels.add(pos);
            } else arrived(world, pos, name);
        }
        if (funnels == null && devices == null) return;
        var boxes = new ArrayList<ItemContainer>();
        var locations = new ArrayList<Long>();
        for (long pos : payload) {
            if (BlockMotion.activeStorage(id(world, pos)) != null) continue;
            var hold = MobileHold.onBuild(world, pos);
            if (hold == null || hold.tank || hold.retired || hold.inTransit) continue;
            boxes.add(hold.items);
            locations.add(pos);
        }
        boolean moved = false;
        if (devices != null) for (long pos : devices) {
            var device = BlockMotion.activeStorage(id(world, pos));
            if (device == null) continue;
            if (!boxes.isEmpty()) {
                var slots = BlockMotion.storage(world, pos);
                if (slots != null) moved |= device.refill(BlockMotion.storageSetting(world, pos), slots, boxes);
            }
            device.arrived(world, pos);
        }
        if (funnels != null && !boxes.isEmpty()) {
            var port = new ContainerPort(boxes, boxes);
            for (long pos : funnels) moved |= FunnelTransit.arrived(world, pos, port);
        }
        if (moved) for (long pos : locations) changed(world, pos);
    }

    private static void arrived(World world, long pos, String name) {
        if (CHEST.equals(name)) {
            var hold = MobileHold.at(world, pos);
            if (hold == null || hold.retired || hold.inTransit) return;
            hold.collectOnArrival = true;
            changed(world, pos);
        } else if (head(name)) {
            var tool = MobileTool.at(world, pos);
            if (tool == null) return;
            tool.reset();
            if (!socket(name)) tool.show("Moving", world.getTick() + Math.max(3, world.getTps() / 4));
            changed(world, pos);
        }
    }

    // The real chest lands before its picture. Take loose drops once, on arrival before
    // the next stroke or dock. HoldTracker handles a final stop with no subsequent step.
    static void collect(World world, long pos, MobileHold hold) {
        if (!hold.collectOnArrival) {
            return;
        }
        hold.collectOnArrival = false;
        var port = hold.port(null);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (port != null) {
            DroppedItems.collect(world, new Vector3d(x, y + .5, z), new Vector3d(x + 1, y + 1.5, z + 1), port);
        }
        // Persist consumption of the pickup even if the chest was full or no item landed.
        changed(world, pos);
    }
}
