package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** One departure attempt. Mounted tools and stores belong to the wagon, never to the cells underneath it. */
public final class TrainJobs {
    public record Head(long pos, String name, Direction face, MobileTool tool, @Nullable RollerBed.Track track) {
        public Head(long pos, String name, Direction face, MobileTool tool) { this(pos, name, face, tool, null); }
    }

    private final WorkshopJobs jobs;

    private TrainJobs(WorkshopJobs jobs) {
        this.jobs = jobs;
    }

    /** The wagon's item holds in assembly order. Never access a detached hold during a swap. */
    public static ContainerPort cargo(List<MobileHold> holds) {
        List<ItemContainer> boxes = new ArrayList<>();
        for (var hold : holds) if (!hold.retired && !hold.inTransit && !hold.tank) boxes.add(hold.items);
        return new ContainerPort(boxes, boxes);
    }

    public static TrainJobs begin(World world, Direction way, LongSet frame, LongSet claimed, List<MobileHold> holds,
                                  double blocksPerSecond) {
        return begin(world, way, frame, claimed, holds, blocksPerSecond, null);
    }

    /** Use the live holds. A stroke replans its exact target and supply on every visit, including impact. */
    public static TrainJobs begin(World world, Direction way, LongSet frame, LongSet claimed, List<MobileHold> holds,
                                  double blocksPerSecond, @Nullable java.util.function.BooleanSupplier aboard) {
        boolean waitForSpace = false;
        List<MobileHold> tanks = new ArrayList<>();
        for (var hold : holds) {
            if (hold.retired || hold.inTransit) continue;
            if (hold.tank) tanks.add(hold);
            else waitForSpace |= hold.waitForSpace();
        }
        return new TrainJobs(new WorkshopJobs(world, way, frame, claimed, cargo(holds), tanks, waitForSpace, blocksPerSecond, aboard));
    }

    private boolean active(Head head) {
        long pos = head.pos;
        return tool(head.name) && !socket(head.name) && !head.tool.done && jobs.frame().contains(pos)
            && !jobs.claimed().contains(pos) && jobs.world().isInThread()
            && Blocks.sectionRef(jobs.world(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null;
    }

    /** Only admit a preflight obstruction in the leading cell. Final clearance is still mandatory. */
    public boolean canClear(Head head, long next) {
        if (!active(head)) return false;
        long low = BlockPos.offset(head.pos, jobs.way());
        if (next != low && !(ROLLER.equals(head.name) && head.tool.settings.mode(ROLLER) == ToolSettings.Mode.TUNNEL
                && next == BlockPos.offset(low, Direction.UP))) return false;
        return jobs.canClear(head.name, head.face, head.tool, next);
    }

    /** A leading blade may touch a living obstruction even where there is no block to cut. */
    public void contact(Head head) {
        if (!active(head)) return;
        // Swept air is reserved against construction by the work planner.
        // Another train or a passenger still has the normal frame and mount protection.
        ToolContact.apply(jobs, head.pos, head.name, head.face);
    }

    /** True while winding up. The carrier saves completed work and resets it only on departure. */
    public boolean waiting(Head head) {
        if (!active(head)) return false;
        var tool = head.tool;
        long tick = jobs.world().getTick();
        // A signal stop or a sleeping chunk cannot finish a stroke on its own.
        if (!tool.target.isEmpty() && tick > tool.seen + 1) tool.target = "";
        tool.seen = tick;
        tool.status = "";
        if (!jobs.waiting(head.pos, head.name, head.face, tool, false, head.track)) return false;
        tool.status = "Working";
        return true;
    }

    /**
     * Reserve the placed hold for synchronous assembly. Existing pipes lose access immediately.
     * Removing the reserved block suppresses loose drops. Cancel if the block stays in place.
     */
    @Nullable
    public static MobileHold captureHold(World world, long pos) {
        if (!world.isInThread()) return null;
        var source = MobileHold.at(world, pos);
        if (source == null || source.retired || source.inTransit
            || !(source.tank ? TANK : CHEST).equals(id(world, pos))) return null;
        var saved = source.clone();
        source.inTransit = true;
        return saved;
    }

    public static void cancelHold(World world, long pos) {
        if (!world.isInThread()) return;
        var source = MobileHold.at(world, pos);
        if (source != null && !source.retired) source.inTransit = false;
    }

    /** Close cached ports on the detached copy only after set-down commits. */
    public static void retireHold(MobileHold hold) {
        hold.retired = true;
    }

    /** Reinstall into an empty shell only. The carrier retains its saved copy until every part succeeds. */
    public static boolean restoreHold(World world, long pos, MobileHold saved) {
        if (!world.isInThread() || saved.retired || saved.inTransit) return false;
        var shell = MobileHold.at(world, pos);
        if (shell == null || shell == saved || shell.retired || shell.inTransit || shell.tank != saved.tank
            || shell.filled() || !(saved.tank ? TANK : CHEST).equals(id(world, pos))) return false;
        shell.restore(saved);
        shell.collectOnArrival = saved.collectOnArrival;
        changed(world, pos);
        return true;
    }

    /** A stroke that already paid at this stop remains complete. Transient windup is never restored. */
    public static boolean restoreTool(World world, long pos, MobileTool saved) {
        if (!world.isInThread() || !tool(id(world, pos)) || MobileTool.at(world, pos) == null) return false;
        MobileTool.restore(world, pos, saved.settings, saved.done);
        return true;
    }
}
