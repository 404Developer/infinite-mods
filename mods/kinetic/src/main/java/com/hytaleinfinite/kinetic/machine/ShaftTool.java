package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import java.util.List;
import javax.annotation.Nullable;

/** One standard shaft machine removed from the world. Only a Deployer can travel with internal stock. */
public final class ShaftTool implements BlockMotion.Settings {
    public static final BuilderCodec<ShaftTool> CODEC = BuilderCodec.builder(ShaftTool.class, ShaftTool::new)
        .append(new KeyedCodec<>("Drill", Drill.CODEC), (s, v) -> s.drill = v, s -> s.drill)
        .documentation("Drill with a retained material filter.").add()
        .append(new KeyedCodec<>("Saw", Saw.CODEC), (s, v) -> s.saw = v, s -> s.saw)
        .documentation("Empty saw with a retained product selection and filter.").add()
        .append(new KeyedCodec<>("Harvester", Harvester.CODEC), (s, v) -> s.reel = v, s -> s.reel)
        .documentation("Harvester and the current visit.").add()
        .append(new KeyedCodec<>("Deployer", Deployer.CODEC), (s, v) -> s.arm = v, s -> s.arm)
        .documentation("Deployer, its owner, hand and all return slots.").add().build();

    @Nullable private Drill drill;
    @Nullable private Saw saw;
    @Nullable private Harvester reel;
    @Nullable private Deployer arm;

    private ShaftTool() {}

    @Nullable
    public static ShaftTool capture(World world, long pos, String block) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var source = new ShaftTool();
        switch (block) {
            case Deployer.BLOCK -> source.arm = Deployer.at(world, x, y, z);
            case MountedMachines.DRILL -> source.drill = Drills.at(world, x, y, z);
            case MountedMachines.SAW -> source.saw = Saws.at(world, x, y, z);
            case MountedMachines.HARVESTER -> source.reel = MountedMachines.harvester(world, x, y, z);
            default -> { return null; }
        }
        return source.matches(block) ? source.copy() : null;
    }

    public boolean matches(String id) {
        if ((arm == null ? 0 : 1) + (drill == null ? 0 : 1) + (saw == null ? 0 : 1) + (reel == null ? 0 : 1) != 1)
            return false;
        return switch (id) {
            case Deployer.BLOCK -> arm != null;
            case MountedMachines.DRILL -> drill != null;
            case MountedMachines.SAW -> saw != null && saw.load.isEmpty();
            case MountedMachines.HARVESTER -> reel != null;
            default -> false;
        };
    }

    public ShaftTool copy() {
        var copy = new ShaftTool();
        if (arm != null) copy.arm = arm.clone();
        if (drill != null) {
            copy.drill = drill.clone();
            copy.drill.reset();
        }
        if (saw != null) {
            copy.saw = saw.clone();
            copy.saw.drive.reset();
        }
        if (reel != null) copy.reel = reel.clone();
        return copy;
    }

    public MobileTool head() {
        if (arm != null) return arm.mounted();
        if (drill != null) return drill.head.bit(drill.material);
        if (saw != null) return saw.drive.head;
        return reel.head;
    }

    public List<ItemStack> contents() { return arm == null ? List.of() : arm.contents(); }

    @Override public boolean restore(World world, long pos) {
        if (arm != null) return arm.install(world, pos);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (drill != null) {
            var next = Drills.at(world, x, y, z);
            if (next == null) return false;
            next.reset();
            next.head = drill.head.clone();
            next.material = drill.material;
        } else if (saw != null) {
            var next = Saws.at(world, x, y, z);
            if (next == null || !next.load.isEmpty()) return false;
            next.restoreSettings(saw);
        } else if (reel != null) {
            var next = MountedMachines.harvester(world, x, y, z);
            if (next == null) return false;
            next.head = reel.head.clone();
        } else return false;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }
}
