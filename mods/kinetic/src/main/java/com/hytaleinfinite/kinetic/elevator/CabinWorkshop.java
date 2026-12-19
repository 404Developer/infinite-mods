package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.machine.ShaftTool;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.TrainJobs;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import java.util.BitSet;
import javax.annotation.Nullable;

/** Service the tools at each actual position after the lift checks its shaft and passenger clearance. */
final class CabinWorkshop {
    private CabinWorkshop() {}

    @Nullable
    static BlockMotion.Settings capture(World world, long pos, String name) {
        if (MountedMachines.standard(name)) return ShaftTool.capture(world, pos, name);
        var tool = MobileTool.at(world, pos);
        if (tool == null) return null;
        var saved = tool.clone();
        return (where, to) -> TrainJobs.restoreTool(where, to, saved);
    }

    /** Only a cabin with working heads needs to slow down to visit each cell. */
    static boolean equipped(ElevatorDeck deck) {
        var columns = deck.floor().columns();
        for (int bit = columns.nextSetBit(0); bit >= 0; bit = columns.nextSetBit(bit + 1)) {
            long floor = CabinCells.floor(deck.center(), bit);
            for (int h = -CabinCells.RADIUS; h <= CabinCells.RADIUS; h++) {
                if (h == 0 || (h < 0 || h > 3) && (deck.joined() == null || !ElevatorCabin.carries(deck.joined(), bit, h))) continue;
                if (MobileWorkshop.head(Elevators.id(deck.world(), BlockPos.offset(floor, 0, h, 0)))) return true;
            }
        }
        return false;
    }

    @Nullable
    static String visit(ElevatorDeck deck, BitSet load, int dy) {
        var payload = new long[load.cardinality()];
        int index = 0;
        for (int i = load.nextSetBit(0); i >= 0; i = load.nextSetBit(i + 1)) {
            long floor = CabinCells.floor(deck.center(), CabinCells.column(i));
            payload[index++] = BlockPos.offset(floor, 0, CabinCells.layer(i), 0);
        }
        var result = WorkshopStep.cabin(deck.world(), payload, dy > 0 ? Direction.UP : Direction.DOWN, deck.center());
        return result.finished() ? null : result.status();
    }
}
