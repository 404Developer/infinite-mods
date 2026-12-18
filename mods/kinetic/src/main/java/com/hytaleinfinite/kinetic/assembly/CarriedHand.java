package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.mobile.WorkshopDrops;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

/** Apply the stationary hand's rules to a single paid contact from a moving cargo hold. */
public final class CarriedHand {
    private CarriedHand() {}

    public record Contact(String key, BooleanSupplier run) {}

    public static boolean accepts(ItemStack sample) {
        return DeployerUse.uses(sample);
    }

    public static boolean tool(ItemStack held) {
        return DeployerStrike.tool(held);
    }

    @Nullable
    public static Contact strike(World world, long pos, Direction face, @Nullable UUID operator, ItemStack tool,
                                 ContainerPort cargo, boolean wait, BooleanSupplier current) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var arm = new Deployer();
        arm.owner = operator;
        arm.switchMode();
        if (!MachineOwners.present(world, arm) || arm.insert(tool, false) != 1) return null;
        var hit = DeployerStrike.plan(world, x, y, z, face, arm);
        if (hit == null || hit.creature() != null && !KineticSettings.current().movingToolContact()) return null;
        if (wait && hit.creature() == null && !WorkshopDrops.strike(world, pos, face, tool, cargo, true)) return null;
        String key = pos + "/strike/" + tool.getItemId() + "/" + hit.block().getId();
        if (hit.creature() != null) key += "/" + hit.creature().getIndex();
        return new Contact(key, () -> MachineOwners.permit(world, arm, hit) && current.getAsBoolean()
            && (!wait || hit.creature() != null || WorkshopDrops.strike(world, pos, face, tool, cargo, true))
            && pay(world, pos, cargo, arm, () -> hit.apply(world, arm)));
    }

    /** Only a loaded sample requests an item. An empty selection operates controls without taking cargo. */
    @Nullable
    public static Contact use(World world, long pos, Direction face, @Nullable UUID operator, @Nullable ItemStack sample,
                              ContainerPort cargo, boolean wait, BooleanSupplier current) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var action = DeployerUse.plan(world, x, y, z, face, sample);
        if (action == null || action.action() == DeployerUse.Action.SERVE || action.action() == DeployerUse.Action.BUILD) return null;
        var arm = new Deployer();
        arm.owner = operator;
        if (!MachineOwners.present(world, arm) || sample != null && arm.insert(sample, false) != 1) return null;
        String key = pos + "/use/" + action.action() + "/" + action.supply() + "/" + action.product() + "/" + action.target().getId();
        if (action.animal() != null) key += "/" + action.animal().animal().getIndex();
        return new Contact(key, () -> MachineOwners.permit(world, arm, action, x, y, z) && current.getAsBoolean()
            && pay(world, pos, cargo, arm, () -> {
                if (wait && action.measure() != null && cargo.insert(action.measure().result(), true) != 1) return false;
                return action.apply(world, x, y, z, arm);
            }));
    }

    /** After permission, borrow exactly one actual supply and return any tool, vessel or drops at the same stop. */
    private static boolean pay(World world, long pos, ContainerPort cargo, Deployer arm, BooleanSupplier action) {
        var unit = arm.hand();
        if (unit != null && ItemStack.isEmpty(cargo.extract(1, s -> unit.equals(s.withQuantity(1)), false))) return false;
        try {
            return action.getAsBoolean();
        } finally {
            if (arm.hand() != null) store(world, pos, cargo, arm.hand());
            for (var stack : arm.products()) store(world, pos, cargo, stack);
        }
    }

    private static void store(World world, long pos, ContainerPort cargo, ItemStack stack) {
        int rest = stack.getQuantity() - cargo.insert(stack, false);
        if (rest > 0) DroppedItems.scatter(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), List.of(stack.withQuantity(rest)));
    }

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
