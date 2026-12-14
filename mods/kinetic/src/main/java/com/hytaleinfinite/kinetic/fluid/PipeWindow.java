package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** One visual sample per transfer step. Keep these transient readings off the saved component. */
final class PipeWindow {
    private Direction front;
    private String idle;
    private String shown;
    private String moving;
    private String fluid;
    private Direction direction;
    private int largest;

    void align(FluidPipe pipe, int mask) {
        if (front != pipe.front()) {
            moving = null;
        }
        front = pipe.front();
        idle = pipe.state(mask);
    }

    /** If two pumps share a line, show the largest successful transfer, using pump order for ties. */
    void sample(String id, Direction heading, int amount) {
        if (amount > largest) {
            largest = amount;
            if (moving == null || !id.equals(fluid) || heading != direction) {
                fluid = id;
                direction = heading;
                String label = FluidContainers.supported(id) ? id : "Other";
                moving = label + (heading == front ? "Forward" : "Reverse");
            }
        }
    }

    /** Return true while moving so the last active interval always gets a following idle update. */
    boolean draw(World world, long pos) {
        boolean flowing = largest > 0;
        String state = flowing ? moving : idle;
        if (!flowing) {
            fluid = null;
        }
        largest = 0;
        if (!state.equals(shown) && Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), state)) {
            shown = state;
        }
        return flowing;
    }

    String description() {
        return fluid == null ? "Sight glass empty" : FluidContainers.name(fluid) + " toward " + direction;
    }
}
