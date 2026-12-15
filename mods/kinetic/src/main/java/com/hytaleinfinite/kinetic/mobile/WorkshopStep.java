package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** One world-thread visit to a work carriage. Only an actual screw step may advance the frame. */
public final class WorkshopStep {
    public record Result(String status, boolean moved, boolean servicing) {}
    private static final Result BLOCKED = new Result("Carriage blocked · check path and cargo", false, false);
    private static final Result DOCKED = new Result("Docked", false, true);
    private static final Result WAIT = new Result("Working", false, false);
    private static final Result END = new Result("End of track", false, false);

    private WorkshopStep() {}

    public static Result run(World world, long[] payload, Direction way, LongSet claimed, boolean end, boolean step) {
        var frame = new LongOpenHashSet(payload);
        List<Long> heads = new ArrayList<>();
        List<Long> holds = new ArrayList<>();
        List<ItemContainer> boxes = new ArrayList<>();
        for (long pos : payload) {
            if (claimed.contains(pos)) {
                return BLOCKED;
            }
            String name = id(world, pos);
            if (cargo(name)) {
                var hold = MobileHold.at(world, pos);
                if (hold == null || hold.inTransit || hold.retired) {
                    return BLOCKED;
                }
                holds.add(pos);
                if (!hold.tank) {
                    collect(world, pos, hold);
                    boxes.add(hold.items);
                }
            } else if (tool(name)) {
                if (MobileTool.at(world, pos) == null) {
                    return BLOCKED;
                }
                heads.add(pos);
            }
        }
        var station = new Docking(world, frame, holds, way);
        boolean busy = false;
        for (long pos : heads) {
            String name = id(world, pos);
            if (socket(name)) {
                busy |= station.pause(pos, name, MobileTool.at(world, pos));
            }
        }
        if (busy || !step) {
            return busy ? DOCKED : WAIT;
        }
        var freight = new ContainerPort(boxes, boxes);
        var jobs = new WorkshopJobs(world, way, frame, claimed, freight);
        if (!end) {
            for (long pos : payload) {
                long next = BlockPos.offset(pos, way);
                if (claimed.contains(next) || BlockMotion.occupied(world, next)
                    || KineticNetworks.of(world).isSwept(BlockPos.x(next), BlockPos.y(next), BlockPos.z(next))) {
                    return BLOCKED;
                }
                if (!frame.contains(next) && !BlockMotion.clear(world, next)
                    && (face(world, pos) != way || !jobs.canDig(id(world, pos), next))) {
                    return BLOCKED;
                }
            }
        }
        boolean worked = false;
        for (long pos : heads) {
            String name = id(world, pos);
            if (!socket(name)) {
                var tool = MobileTool.at(world, pos);
                boolean complete = tool.done;
                busy |= jobs.waiting(pos, name, tool, end);
                worked |= !complete && tool.done;
            }
        }
        if (worked) {
            for (long pos : holds) {
                changed(world, pos);
            }
        }
        if (busy || end) {
            return busy ? WAIT : END;
        }
        // A refused or partial cut must not allow any part to overwrite what is still there.
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            if (!frame.contains(next) && !BlockMotion.clear(world, next)) {
                return BLOCKED;
            }
        }
        if (!HoldMove.translate(world, payload, way)) {
            return BLOCKED;
        }
        for (long pos : payload) {
            long next = BlockPos.offset(pos, way);
            claimed.add(pos);
            claimed.add(next);
        }
        for (long pos : heads) {
            long next = BlockPos.offset(pos, way);
            var tool = MobileTool.at(world, next);
            if (tool != null) {
                tool.reset();
                if (!socket(id(world, next))) {
                    tool.show("Moving", world.getTick() + Math.max(3, world.getTps() / 4));
                }
            }
        }
        return new Result("Workshop moving " + way, true, false);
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
