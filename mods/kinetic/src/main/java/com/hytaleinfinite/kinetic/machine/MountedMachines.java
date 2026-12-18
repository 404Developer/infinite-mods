package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import javax.annotation.Nullable;

/** Standard shaft tools have a second, travel-driven use while attached to a moving build. */
public final class MountedMachines {
    public static final String DRILL = "Kinetic_Drill";
    public static final String SAW = "Kinetic_Mechanical_Saw";
    public static final String HARVESTER = "Kinetic_Harvester";
    private static ComponentType<ChunkStore, Harvester> harvesterType;

    private MountedMachines() {}

    public static void setup(ComponentType<ChunkStore, Harvester> type) {
        harvesterType = type;
        BlockMotion.registerFitting(Deployer.BLOCK, (world, pos) -> {
            var arm = Deployer.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            return arm == null ? null : arm.clone()::install;
        });
        BlockMotion.registerFitting(DRILL, MountedMachines::drill);
        BlockMotion.registerFitting(SAW, MountedMachines::saw);
        BlockMotion.registerFitting(HARVESTER, MountedMachines::harvester);
    }

    public static String operation(String block) {
        return switch (block) {
            case Deployer.BLOCK -> MobileWorkshop.DEPLOYER;
            case DRILL -> MobileWorkshop.DRILL;
            case SAW -> MobileWorkshop.SAW;
            case HARVESTER -> MobileWorkshop.HARVESTER;
            default -> block;
        };
    }

    @Nullable
    public static MobileTool head(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (type == null) return null;
        return switch (type.getId()) {
            case Deployer.BLOCK -> {
                var arm = Deployer.at(world, x, y, z);
                yield arm == null ? null : arm.mounted();
            }
            case DRILL -> {
                var drill = Drills.at(world, x, y, z);
                yield drill == null ? null : drill.head;
            }
            case SAW -> {
                var saw = Saws.at(world, x, y, z);
                yield saw == null ? null : saw.drive.head;
            }
            case HARVESTER -> {
                var harvester = BlockEntities.get(harvesterType, world, x, y, z);
                yield harvester == null ? null : harvester.head;
            }
            default -> null;
        };
    }

    public static boolean accepts(World world, long pos, long target) {
        var drill = Drills.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (drill == null || drill.material.isEmpty()) return true;
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(target), BlockPos.y(target), BlockPos.z(target)));
        return block != null && drill.material.equals(block.getId());
    }

    public static boolean emptySaw(World world, long pos) {
        var saw = Saws.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return saw != null && saw.load.isEmpty();
    }

    @Nullable
    private static BlockMotion.Settings drill(World world, long from) {
        var drill = Drills.at(world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from));
        if (drill == null) return null;
        var sample = drill.material;
        var head = drill.head.clone();
        return (where, to) -> {
            var next = Drills.at(where, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to));
            if (next == null) return false;
            // Progress belongs to the rock, not the bit. A different cell starts a fresh cut.
            next.reset();
            next.head = head.clone();
            next.material = sample;
            return mark(where, to);
        };
    }

    @Nullable
    private static BlockMotion.Settings saw(World world, long from) {
        var saw = Saws.at(world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from));
        if (saw == null || !saw.load.isEmpty()) return null;
        var sample = saw.sample;
        int selection = saw.selection;
        var head = saw.drive.head.clone();
        return (where, to) -> {
            var next = Saws.at(where, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to));
            if (next == null || !next.load.isEmpty()) return false;
            next.drive.reset();
            next.drive.head = head.clone();
            next.sample = sample;
            next.selection = selection;
            return mark(where, to);
        };
    }

    @Nullable
    private static BlockMotion.Settings harvester(World world, long from) {
        var machine = BlockEntities.get(harvesterType, world, BlockPos.x(from), BlockPos.y(from), BlockPos.z(from));
        if (machine == null) return null;
        var head = machine.head.clone();
        return (where, to) -> {
            var next = BlockEntities.get(harvesterType, where, BlockPos.x(to), BlockPos.y(to), BlockPos.z(to));
            if (next == null) return false;
            next.head = head.clone();
            return mark(where, to);
        };
    }

    private static boolean mark(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return true;
    }
}
