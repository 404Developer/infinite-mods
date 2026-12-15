package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.elevator.Elevators.*;

/** Only connected, purpose-built floor panels travel. The rest of the shaft stays untouched. */
record ElevatorDeck(World world, long pulley, long center, int mask) {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES;
    private static final int CORE = 1 << 4;

    static int cell(int quarter) {
        return (quarter - 1) / 4;
    }

    static int height(String state) {
        return switch (state) {
            case "Sliding1" -> 1;
            case "Sliding2" -> 2;
            case "Sliding3" -> 3;
            default -> 4;
        };
    }

    static String sliding(int quarter) {
        return (quarter & 3) == 0 ? "Sliding" : "Sliding" + (quarter & 3);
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

    boolean contains(int dx, int dz) {
        return dx >= -1 && dx <= 1 && dz >= -1 && dz <= 1 && (mask & 1 << (dx + 3 * dz + 4)) != 0;
    }

    static long panel(long pos, int bit) {
        return BlockPos.offset(pos, bit % 3 - 1, 0, bit / 3 - 1);
    }

    @Nullable
    static ElevatorDeck find(World world, long pulley, long center) {
        int panels = 0;
        for (int bit = 0; bit < 9; bit++) {
            long pos = panel(center, bit);
            String id = id(world, pos);
            if (id.isEmpty() || CONTROLS.equals(id) && bit != 4) {
                return null;
            }
            if (PLATFORM.equals(id)) {
                panels |= 1 << bit;
            }
        }
        int mask = connected(panels);
        for (int bit = 0; bit < 9; bit++) {
            if ((mask & 1 << bit) == 0) {
                continue;
            }
            long pos = panel(center, bit);
            var part = ElevatorStop.at(world, pos);
            if (part == null || part.carrier != ElevatorStop.NONE && part.carrier != pulley) {
                return null;
            }
        }
        return new ElevatorDeck(world, pulley, center, mask);
    }

    /** Check a whole quarter step, including the headroom above the tallest passenger. */
    @Nullable
    String advance(int quarter, int next, boolean commit) {
        int dy = cell(next) - cell(quarter);
        int low = (Math.min(quarter, next) - 4) / 4;
        int high = (Math.max(quarter, next) + 7) / 4;
        for (int bit = 0; bit < 9; bit++) {
            if ((mask & 1 << bit) == 0) {
                continue;
            }
            long pos = panel(center, bit);
            String expected = bit == 4 ? CONTROLS : PLATFORM;
            if (height(state(world, pos)) != quarter - cell(quarter) * 4) {
                return "Remove new panels and reset with a crouching wrench";
            }
            if (!expected.equals(id(world, pos)) || !usable(pos, false) || attached(pos)) {
                return "Clear attachments or repair the platform";
            }
            int y = BlockPos.y(pos);
            for (int h = low; h <= high; h++) {
                if (h != y && !usable(BlockPos.offset(pos, 0, h - y, 0), true)) {
                    return "Clear the shaft and leave two blocks of headroom";
                }
            }
        }
        Passengers passengers = new Passengers();
        String wait = passengers.collect(this, quarter, next);
        if (wait != null || !commit) {
            return wait;
        }
        if (!relocate(dy, next)) {
            return "Could not move the whole platform";
        }
        passengers.carry(world);
        return null;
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

    private boolean attached(long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        BlockType moving = Blocks.type(world, x, y, z);
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            int bx = x - d.x(), by = y - d.y(), bz = z - d.z();
            if (by < 0) {
                continue;
            }
            BlockType near = Blocks.type(world, bx, by, bz);
            if (near == null || near.isUnknown() || BlockMotion.dependsOn(near, Blocks.rotation(world, bx, by, bz).index(), face, moving)) {
                return true;
            }
            if (by == y && !contains(bx - BlockPos.x(center), bz - BlockPos.z(center))) {
                String neighbour = Blocks.withoutState(near).getId();
                if (PLATFORM.equals(neighbour) || CONTROLS.equals(neighbour)) {
                    return true;
                }
            }
        }
        return false;
    }

    private record Edit(long pos, BlockType before, BlockType after, long carrier) {}

    /** Write the new row before removing the old one. Restore exactly the touched cells on refusal. */
    private boolean relocate(int dy, int next) {
        var edits = new ArrayList<Edit>();
        for (int pass = 0; pass <= (dy == 0 ? 0 : 1); pass++) {
            for (int bit = 0; bit < 9; bit++) {
                if ((mask & 1 << bit) == 0) {
                    continue;
                }
                long from = panel(center, bit);
                long pos = pass == 0 ? BlockPos.offset(from, 0, dy, 0) : from;
                BlockType original = type(world, pos);
                BlockType source = Blocks.withoutState(type(world, from));
                BlockType target = pass == 0 ? source.getBlockForState(sliding(next)) : BlockType.EMPTY;
                if (original == null || target == null) {
                    return false;
                }
                ElevatorStop stop = ElevatorStop.at(world, pos);
                edits.add(new Edit(pos, original, target, stop == null ? ElevatorStop.NONE : stop.carrier));
            }
        }
        int touched = 0;
        try {
            for (Edit edit : edits) {
                if (type(world, edit.pos) != edit.before) {
                    break;
                }
                touched++;
                if (!write(edit.pos, edit.after, pulley)) {
                    break;
                }
            }
            if (touched == edits.size() && edits.stream().allMatch(e -> type(world, e.pos) == e.after
                && (e.after == BlockType.EMPTY || ElevatorStop.at(world, e.pos) != null))) {
                return true;
            }
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("Elevator travel stopped in %s", world.getName());
        }
        while (touched > 0) {
            Edit edit = edits.get(--touched);
            if (type(world, edit.pos) == edit.after && !write(edit.pos, edit.before, edit.carrier)) {
                LOGGER.atSevere().log("Could not restore elevator panel at %s", BlockPos.toString(edit.pos));
            }
        }
        return false;
    }

    private boolean write(long pos, BlockType target, long carrier) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        BlockType before = type(world, pos);
        if (before == null) {
            return false;
        }
        if (Blocks.withoutState(before) == Blocks.withoutState(target)) {
            if (!Blocks.setState(world, x, y, z, target.isState() ? target.getCurrentInteractionState() : Blocks.DEFAULT_STATE)) {
                return false;
            }
        } else {
            var ref = Blocks.sectionRef(world, x, y, z);
            int index = target == BlockType.EMPTY ? BlockType.EMPTY_ID : BlockType.getAssetMap().getIndex(target.getId());
            if (ref == null || index < 0) {
                return false;
            }
            BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, index, target, 0, FillerBlockUtil.NO_FILLER, FLAGS);
        }
        if (type(world, pos) != target) {
            return false;
        }
        if (target == BlockType.EMPTY) {
            return true;
        }
        ElevatorStop stop = ElevatorStop.at(world, pos);
        if (stop == null) {
            return false;
        }
        stop.link = pulley;
        if (stop.carrier != carrier) {
            stop.carrier = carrier;
            BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }
}
