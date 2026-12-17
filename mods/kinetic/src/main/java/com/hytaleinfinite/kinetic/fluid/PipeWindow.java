package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** One visual sample per transfer step. Keep these transient readings off the saved component. */
final class PipeWindow {
    private Direction front;
    private String idle;
    private String moving;
    private String fluid;
    private Direction direction;
    private boolean needsSleeve;
    private GlassSleeve sleeve;
    private int largest;

    void align(FluidPipe pipe) {
        if (front != pipe.front()) {
            moving = null;
        }
        front = pipe.front();
        idle = pipe.glassState();
    }

    /** If two pumps share a line, show the largest successful transfer, using pump order for ties. */
    void sample(String id, Direction heading, int amount) {
        if (amount > largest) {
            largest = amount;
            if (!id.equals(fluid) || heading != direction) {
                fluid = id;
                direction = heading;
                moving = null;
            }
        }
    }

    @Nullable
    GlassSleeve sleeve() {
        return sleeve;
    }

    void clear(World world) {
        if (sleeve != null) {
            sleeve.remove(world);
            sleeve = null;
        }
    }

    /** Return true while moving so the last active interval always gets a following idle update. */
    boolean draw(World world, long pos) {
        boolean flowing = largest > 0;
        largest = 0;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.type(world, x, y, z);
        var base = Blocks.withoutState(block);
        boolean fitted = base != null && FluidPipe.BLOCK.equals(base.getId());
        if (base == null || !fitted && !FluidPipe.GLASS.equals(base.getId())) {
            clear(world);
            fluid = null;
            return false;
        }
        if (!flowing) {
            fluid = null;
        } else if (moving == null) {
            String label = PipeFluids.label(fluid);
            if ("Water".equals(label)) {
                label = PipeFluids.water(world, x, y, z);
            }
            if (fitted && base.getBlockForState(label + "Forward") == null) {
                label = "Water".equals(PipeFluids.label(fluid)) ? "Water" : "Other";
            }
            needsSleeve = !"Other".equals(label);
            moving = label + (direction == front ? "Forward" : "Reverse");
        }
        String state = flowing ? moving : idle;
        if (flowing && needsSleeve) {
            sleeve = GlassSleeve.show(world, pos, direction, sleeve);
            if (sleeve == null) {
                state = idle; // Keep the original glass and end caps if the model is unavailable.
            }
        } else {
            clear(world);
        }
        if (fitted && state.equals(Blocks.DEFAULT_STATE)) state = "Window";
        String current = block.isState() ? block.getCurrentInteractionState() : Blocks.DEFAULT_STATE;
        if (!state.equals(current) && !Blocks.setState(world, x, y, z, state)) {
            clear(world);
            Blocks.setState(world, x, y, z, idle);
        }
        return flowing;
    }

    String description() {
        return fluid == null ? "Sight glass empty" : FluidContainers.name(fluid) + " toward " + direction;
    }
}
