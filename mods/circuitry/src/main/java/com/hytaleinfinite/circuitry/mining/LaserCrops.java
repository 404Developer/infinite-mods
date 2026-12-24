package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.circuitry.machine.CropHarvest.Crop;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The laser can harvest a crop root, never the inventory or supporting soil underneath it. */
final class LaserCrops {
    private LaserCrops() {}

    @Nullable
    private static Crop inspect(World world, long pos, MiningMachine laser) {
        var mode = laser.spareYoung() ? CropHarvest.Mode.PICK : CropHarvest.Mode.ALLOW_YOUNG;
        return CropHarvest.inspect(world, pos, mode, laser.yieldLevel(), laser.voidList());
    }

    @Nullable
    static MiningTargets.Preview preview(World world, long pos, MiningMachine laser) {
        var crop = inspect(world, root(world, pos, laser), laser);
        return crop == null ? null : new MiningTargets.Preview(crop.product(), crop.fits(laser.output()));
    }

    /** A vertical survey meets the head of tall wheat first. Keep the original contact
     * for beam and sight checks. Never follow a filler below the plot's authorized floor. */
    private static long root(World world, long pos, MiningMachine laser) {
        var run = laser.plan.run;
        if (!world.isInThread() || !laser.locked() || run == null) return pos;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y < 2 || BlockPos.y(run.pos()) - (y - 1) > laser.plan.depth) return pos;
        long below = BlockPos.offset(pos, Direction.DOWN);
        return Blocks.origin(world, x, y, z) == below && Blocks.type(world, x, y, z) == Blocks.type(world, x, y - 1, z)
            ? below : pos;
    }

    /** Permit an armed filter to wait for growth, without treating other obstructions as crops. */
    static boolean young(World world, long pos, MiningMachine laser) {
        if (!world.isInThread() || !laser.spareYoung()) return false;
        pos = root(world, pos, laser);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.getFarming() == null || type.getGathering() == null
                || type.getGathering().isHarvestable() || Blocks.base(world, x, y, z) != pos) return false;
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        return plant != null && CropHarvest.growing(Blocks.withoutState(type), plant, Blocks.state(world, x, y, z));
    }

    static boolean cut(World world, long controller, MiningMachine laser, MiningTargets.Site site,
                       PlayerRef owner, List<ItemStack> collected, BooleanSupplier stillValid) {
        long pos = root(world, site.pos(), laser);
        var before = inspect(world, pos, laser);
        if (before == null || !before.type().getId().equals(site.metal()) || !before.product().equals(site.product())
                || !before.fits(laser.output()) || !permitted(world, laser, pos, before) || !stillValid.getAsBoolean()) return false;
        var actor = owner.getReference();
        var entities = world.getEntityStore().getStore();
        if (actor == null || !actor.isValid() || actor.getStore() != entities || !owner.getUuid().equals(laser.plan.owner)) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var tool = new ItemStack(MiningMachines.LASER);
        var grid = world.getChunkStore();
        var event = new BreakBlockEvent(grid, tool, new Vector3i(x, y, z), before.type());
        boolean allowed = QuarryGround.checkBreak(world, pos, () -> {
            entities.invoke(actor, event);
            return !event.isCancelled() && event.getChunkGrid() == grid && new Vector3i(x, y, z).equals(event.getTargetBlock())
                && event.getBlockType() == before.type() && tool.equals(event.getItemInHand());
        });
        // The root and upper stalk policies can change the reserve, route or controller.
        // Recheck the optical path and payer after the last policy callback.
        if (!allowed || !permitted(world, laser, pos, before) || !stillValid.getAsBoolean()
                || !actor.isValid() || actor != owner.getReference() || actor.getStore() != entities
                || !owner.getUuid().equals(laser.plan.owner)
                || root(world, site.pos(), laser) != pos || !before.equals(inspect(world, pos, laser))
                || !before.fits(laser.output())) return false;
        if (!laser.stillFitted(world, controller)) return false;

        return before.collect(world, laser.output(), collected::add);
    }

    private static boolean permitted(World world, MiningMachine laser, long pos, Crop before) {
        return LaserOperator.allowed(world, laser, pos, MachinePermissions.Kind.BREAK, before.product())
            && (!before.stalk() || LaserOperator.allowed(world, laser, BlockPos.offset(pos, Direction.UP),
                MachinePermissions.Kind.BREAK, before.product()));
    }
}
