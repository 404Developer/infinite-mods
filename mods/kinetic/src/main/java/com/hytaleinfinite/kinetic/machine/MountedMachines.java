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
        for (var block : java.util.List.of(Deployer.BLOCK, DRILL, SAW, HARVESTER))
            BlockMotion.registerFitting(block, (world, pos) -> ShaftTool.capture(world, pos, block));
    }

    @Nullable static Harvester harvester(World world, int x, int y, int z) {
        return BlockEntities.get(harvesterType, world, x, y, z);
    }

    public static boolean standard(String name) { return !name.equals(operation(name)); }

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
                yield drill == null ? null : drill.head.bit(drill.material);
            }
            case SAW -> {
                var saw = Saws.at(world, x, y, z);
                yield saw == null ? null : saw.drive.head;
            }
            case HARVESTER -> {
                var harvester = harvester(world, x, y, z);
                yield harvester == null ? null : harvester.head;
            }
            default -> null;
        };
    }

    public static boolean emptySaw(World world, long pos) {
        var saw = Saws.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return saw != null && saw.load.isEmpty();
    }

}
