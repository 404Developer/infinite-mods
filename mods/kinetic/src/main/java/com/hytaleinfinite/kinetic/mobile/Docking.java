package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Both stationary blocks and carried copies retain ownership of their inventory. */
record Docking(World world, LongSet frame, List<Long> holds, Direction way) {
    record Cargo(List<MobileHold> holds, BooleanSupplier valid, Runnable save) {}

    boolean pause(long pos, String name, MobileTool arm) {
        var boxes = new ArrayList<MobileHold>(holds.size());
        for (long at : holds) {
            var hold = MobileHold.at(world, at);
            if (hold == null || hold.retired || hold.inTransit) return true;
            boxes.add(hold);
        }
        var cargo = new Cargo(boxes, () -> {
            if (MobileTool.at(world, pos) != arm) return false;
            for (int i = 0; i < boxes.size(); i++)
                if (MobileHold.at(world, holds.get(i)) != boxes.get(i)) return false;
            return true;
        }, () -> holds.forEach(at -> changed(world, at)));
        return TrainDock.pause(world, new TrainJobs.Head(pos, name, face(world, pos), arm), way, frame, cargo);
    }
}
