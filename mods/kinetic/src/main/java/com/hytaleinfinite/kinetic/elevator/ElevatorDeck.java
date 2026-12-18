package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.elevator.Elevator.STEPS;
import static com.hytaleinfinite.kinetic.elevator.ElevatorCabin.carries;
import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** The connected floor defines both the riding surface and the boundary for cabin glue. */
record ElevatorDeck(World world, long pulley, long center, CabinFloor floor, long joined) {
    static final String ANCHOR = "Kinetic_Elevator_Anchor";
    private static final int CORE = 1 << 4;
    private static final String[] SLIDING = new String[STEPS];
    private static final String[] RIDING = new String[STEPS];
    private static final Map<String, Integer> HEIGHTS = new HashMap<>();

    /** Display snapshots after a move need only the visible floor footprint. */
    ElevatorDeck(World world, long pulley, long center, int mask) {
        this(world, pulley, center, CabinFloor.of(mask), 0);
    }

    static {
        // Preserve the full and three fractional shapes already present in saved shafts.
        for (int i = 1; i <= STEPS; i++) {
            String state = i == STEPS ? "Sliding"
                : i % (STEPS / 4) == 0 ? "Sliding" + i / (STEPS / 4) : "SlidingStep" + i;
            SLIDING[i % STEPS] = state;
            HEIGHTS.put(state, i);
            RIDING[i % STEPS] = "SlidingRide" + i;
            HEIGHTS.put(RIDING[i % STEPS], i);
        }
    }

    static int cell(int step) {
        return Math.floorDiv(step - 1, STEPS);
    }

    static int height(String state) {
        return HEIGHTS.getOrDefault(state, STEPS);
    }

    static String sliding(int step) {
        return SLIDING[step % STEPS];
    }

    String support(int step) {
        return Passengers.of(world).supported(this) ? RIDING[step % STEPS] : sliding(step);
    }

    static int connected(int panels) {
        int last, found = CORE;
        do {
            last = found;
            int beside = (found & 0b011011011) << 1 | (found & 0b110110110) >> 1;
            found |= (beside | found >> 3 | found << 3) & panels;
        } while (found != last);
        return found;
    }

    int mask() { return floor.core(); }

    boolean contains(int dx, int dz) { return floor.contains(dx, dz); }

    static long panel(long pos, int bit) {
        return CabinCells.floor(pos, bit);
    }

    @Nullable
    static ElevatorDeck find(World world, long pulley, long center) {
        int panels = 0;
        for (int bit = 0; bit < 9; bit++) {
            long pos = panel(center, bit);
            if (BlockPos.x(pos) - BlockPos.x(center) != bit % 3 - 1
                || BlockPos.z(pos) - BlockPos.z(center) != bit / 3 - 1) return null;
            String id = id(world, pos);
            if (id.isEmpty() || CONTROLS.equals(id) && bit != 4) {
                return null;
            }
            if (PLATFORM.equals(id)) {
                var stop = ElevatorStop.at(world, pos);
                if (stop != null && stop.layer != 0) continue;
                panels |= 1 << bit;
            }
        }
        long joined = ElevatorCabin.joined(world, center, panels);
        int mask = connected(panels | (joined < 0 ? 0 : (int) (joined & 511)));
        for (int bit = 0; bit < 9; bit++) {
            if ((mask & (panels | CORE) & 1 << bit) == 0) {
                continue;
            }
            long pos = panel(center, bit);
            var part = ElevatorStop.at(world, pos);
            if (part == null || part.carrier != ElevatorStop.NONE && part.carrier != pulley) {
                return null;
            }
        }
        return new ElevatorDeck(world, pulley, center, CabinFloor.of(mask), joined);
    }

    /** Check the swept floor, two blocks for passengers and every wall and roof cell before writing. */
    @Nullable
    String advance(int step, int next, double feet, boolean commit) {
        if (!world.isInThread()) {
            return "Waiting for the elevator shaft to load";
        }
        int y = BlockPos.y(center);
        int dy = cell(next) - y;
        Elevator lift = at(world, pulley);
        ElevatorStop controls = ElevatorStop.at(world, center);
        if (lift == null || controls == null || step <= 0 || next <= 0 || cell(step) != y
            || Math.abs(next - step) > STEPS * Elevator.MAX_STEP || Math.abs(dy) > Elevator.MAX_STEP) {
            return "Check the elevator controls and pulley";
        }
        int load = ElevatorCabin.scan(this, controls.glue);
        if (load == ElevatorCabin.UNLOADED) {
            return "Waiting for the cabin to load";
        }
        if (load == ElevatorCabin.OUTSIDE) {
            return "Keep glued blocks over a connected floor up to three blocks wide and deep";
        }
        if (load == ElevatorCabin.DISCONNECTED) {
            return "Glue the walls and roof to the deck and centre the anchor above the controls";
        }
        if (lift.bonded >= 0 && lift.bonded != load) {
            return "Restore the glued cabin or reset with a crouching wrench";
        }

        int low = Math.min(step, next) / STEPS - 1 - y;
        // At high speed a move can land just past an integer height but still use the
        // previous support shape. Reserve headroom for the actual stance as well.
        int high = Math.max((int) Math.ceil(feet), Math.ceilDiv(Math.max(step, next), STEPS)) + 1 - y;
        var custom = new BitSet();
        for (int bit = 0; bit < 9; bit++) {
            if (!floor.columns().get(bit)) {
                continue;
            }
            long pos = panel(center, bit);
            String name = id(world, pos);
            if (bit == 4 && !CONTROLS.equals(name)) return "Check the elevator controls";
            if (bit != 4 && !PLATFORM.equals(name)) {
                if ((joined & 1L << bit) == 0 || MountedControl.handles(name)
                    || !ElevatorCabin.movable(world, pos) || !ElevatorCabin.full(world, pos)) {
                    return "Use intact full building blocks for the glued floor";
                }
                custom.set(CabinCells.slot(bit, 0));
            } else if (PLATFORM.equals(name)) {
                ElevatorStop panel = ElevatorStop.at(world, pos);
                if (panel == null || panel.layer != 0) return "Check the elevator floor";
                if (!panel.original.isEmpty()) {
                    if (!proxy(pos, panel, 0)) return "Restore the glued floor before travelling";
                    custom.set(CabinCells.slot(bit, 0));
                }
            }
            if (height(state(world, pos)) != step - y * STEPS) {
                return "Remove new panels and reset with a crouching wrench";
            }
            if (!usable(pos, false) || attached(pos, dy, carries(load, bit, 1))) {
                return "Clear attachments or repair the platform";
            }
            for (int h = low; h <= high; h++) {
                if (h != 0 && !carries(load, bit, h) && !usable(BlockPos.offset(pos, 0, h, 0), true)) {
                    return "Glue the cabin or clear the shaft and leave two blocks of headroom";
                }
            }
            // Reserve the full standing column even under a high window or a suspended sill.
            if ((carries(load, bit, 1) || carries(load, bit, 2))
                && BlockMotion.occupied(world, BlockPos.offset(pos, 0, 1, 0))) {
                return "Stand clear of the cabin walls";
            }
            for (int h = 1; h <= 3; h++) {
                if (!carries(load, bit, h)) {
                    continue;
                }
                long from = BlockPos.offset(pos, 0, h, 0);
                String block = id(world, from);
                if (h == 1 && BlockMotion.storageCapacity(type(world, from)) > 0) {
                    if (!ElevatorCabin.storage(world, from)) return "Close the chest and set it on an elevator platform";
                } else if (GATE.equals(block)) {
                    ElevatorStop door = ElevatorStop.at(world, from);
                    if (door == null || door.link != pulley || !ElevatorCabin.movable(world, from)) {
                        return "Connect the cabin gates to this shaft only";
                    }
                } else if (PLATFORM.equals(block)) {
                    if (!proxy(from, ElevatorStop.at(world, from), h)) return "Check the moving wall panels";
                    custom.set(CabinCells.slot(bit, h));
                } else if (!ElevatorCabin.movable(world, from)) {
                    return "Use intact building blocks for the cabin and remove attachments";
                } else if ((joined != 0 || controls.glue != 0) && !CabinFrames.parts().contains(block)
                        && !GATE.equals(block) && !MountedControl.handles(block) && ElevatorCabin.full(world, from)) {
                    custom.set(CabinCells.slot(bit, h));
                }
                if (!usable(from, false) || attached(from, 0, false)) {
                    return "Use intact building blocks for the cabin and remove attachments";
                }
                if (dy == 0) {
                    continue;
                }
                // Validate the whole sweep before committing either end. Keep the occupied
                // space below a descending roof available for the passengers moving with it.
                if (h > 1 && BlockMotion.occupied(world, from)) return "Clear the cabin walls and roof";
                for (int n = 1; n <= Math.abs(dy); n++) {
                    int offset = n * Integer.signum(dy);
                    long to = BlockPos.offset(from, 0, offset, 0);
                    if (h + offset != 0 && !carries(load, bit, h + offset) && !usable(to, true)) {
                        return "Clear the shaft above the cabin roof";
                    }
                    if (dy > 0 && !carries(load, bit, h + n) && BlockMotion.occupied(world, to)
                        || dy < 0 && h == 1 && BlockMotion.occupied(world, to)) {
                        return "Clear the cabin walls and roof";
                    }
                }
                if (dy < 0 && !carries(load, bit, h + 1) && BlockMotion.occupied(world, BlockPos.offset(from, 0, 1, 0))) {
                    return "Clear the cabin walls and roof";
                }
            }
        }
        if (!controls.custom.isEmpty() && !controls.custom.equals(custom)) {
            return "Restore the original cabin blocks before travelling";
        }
        if (commit) {
            if (!ElevatorShift.apply(this, load, dy, next, controls.glue & load, custom)) {
                return "Could not move the whole cabin";
            }
            // Freeze the footprint even when the first fraction of a trip stays in the same cell.
            lift.bonded = load;
        }
        return null;
    }

    private boolean proxy(long pos, @Nullable ElevatorStop stop, int layer) {
        return stop != null && stop.carrier == pulley && stop.layer == layer
            && state(world, pos).startsWith("Sliding") && ElevatorShift.original(stop) != null;
    }

    /** Only empty, loaded, undamaged cells can receive a panel. Occupants are checked as a group. */
    private boolean usable(long pos, boolean empty) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y < 0 || KineticNetworks.of(world).isSwept(x, y, z)) {
            return false;
        }
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null || empty && !BlockType.EMPTY_KEY.equals(id(world, pos))
            || Blocks.base(world, x, y, z) != pos || Assemblies.parts(world, pos).length != 0
            || Fluids.fluid(world, x, y, z) != null) {
            return false;
        }
        var store = world.getChunkStore().getStore();
        int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
        var health = store.getComponent(section, BlockHealthModule.get().getBlockHealthSectionComponentType());
        if (health != null && (health.isDamaged(index) || health.isFragile(index))) {
            return false;
        }
        var data = store.getComponent(section, BlockComponentSection.getComponentType());
        return !empty || data == null || !data.hasBlockComponents(index);
    }

    private boolean attached(long pos, int floorShift, boolean carriesAbove) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        BlockType moving = Blocks.type(world, x, y, z);
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            int bx = x - d.x(), by = y - d.y(), bz = z - d.z();
            if (by < 0) {
                continue;
            }
            BlockType near = Blocks.type(world, bx, by, bz);
            if (carriesAbove && by == y + 1 && ElevatorCabin.storage(world, BlockPos.pack(bx, by, bz))) continue;
            if (near == null || near.isUnknown()
                || near.hasSupport() && BlockMotion.dependsOn(near, Blocks.rotation(world, bx, by, bz).index(), face, moving)) {
                return true;
            }
            if (by == y && !contains(bx - BlockPos.x(center), bz - BlockPos.z(center))) {
                if (isPanel(near)) {
                    return true;
                }
                // Don't arrive alongside a loose panel and accidentally annex it to the deck.
                for (int n = 1; n <= Math.abs(floorShift); n++) {
                    BlockType beside = Blocks.type(world, bx, by + n * Integer.signum(floorShift), bz);
                    if (beside == null || beside.isUnknown() || isPanel(beside)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isPanel(BlockType type) {
        String name = Blocks.withoutState(type).getId();
        return PLATFORM.equals(name) || CONTROLS.equals(name);
    }
}
