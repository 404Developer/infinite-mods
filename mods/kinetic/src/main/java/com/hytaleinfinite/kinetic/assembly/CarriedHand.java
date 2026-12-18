package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import java.util.UUID;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

/** Apply the stationary hand's rules to a single paid contact from a moving cargo hold. */
public final class CarriedHand {
    private CarriedHand() {}

    public static boolean build(World world, long pos, Direction face, ItemStack supply, @Nullable UUID operator,
                                LongPredicate space, boolean simulate) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var build = DeployerUse.plan(world, x, y, z, face, supply);
        if (build == null || build.action() != DeployerUse.Action.BUILD
                || !BuilderEdits.fits(pos, supply.getItemId(), build.rotation(), space)) return false;
        if (simulate) return true;
        var arm = new Deployer();
        arm.owner = operator;
        return arm.insert(supply, false) == 1 && MachineOwners.permit(world, arm, build, x, y, z)
            && BuilderEdits.fits(pos, supply.getItemId(), build.rotation(), space) && build.apply(world, x, y, z, arm);
    }
}
