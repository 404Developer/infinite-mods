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
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

/** Apply the stationary hand's rules to a single paid contact from a moving cargo hold. */
public final class CarriedHand {
    private CarriedHand() {}

    public record Contact(String key, BooleanSupplier run) {}

    /** Empty hands prefer a control at the target. Otherwise borrow a fitting supply from shared cargo. */
    @Nullable
    public static Contact mounted(World world, long pos, Direction face, Deployer arm, ContainerPort cargo,
                                  LongPredicate clear, BooleanSupplier current) {
        if (arm.excluded() || arm.spent() || arm.returnsFull()) {
            var item = arm.extract(64, stack -> cargo.insert(stack, true) > 0, true);
            return item == null ? null : new Contact(pos + "/stow/" + item.getItemId(),
                () -> current.getAsBoolean() && arm.stow(cargo));
        }
        var held = arm.hand();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        boolean operate = held == null && arm.supply().isEmpty() && !arm.punching()
            && DeployerUse.plan(world, x, y, z, face, null) != null;
        var refill = held == null && !operate ? cargo.extract(1, stack -> {
            var unit = stack.withQuantity(1);
            if (arm.insert(unit, true) != 1) return false;
            if (arm.punching()) {
                if (arm.supply().isEmpty() && !DeployerStrike.tool(unit)) return false;
                var trial = arm.clone();
                trial.insert(unit, false);
                return DeployerStrike.plan(world, x, y, z, face, trial) != null;
            }
            var use = DeployerUse.plan(world, x, y, z, face, unit);
            return use != null && use.action() != DeployerUse.Action.SERVE && use.fits(world, arm)
                && (use.action() != DeployerUse.Action.BUILD || BuilderEdits.fits(pos, use.supply(), use.rotation(), clear));
        }, true) : null;
        if (refill == null && held == null && !arm.supply().isEmpty()) return null;
        var preview = refill == null ? arm : arm.clone();
        if (refill != null && preview.insert(refill, false) != 1) return null;
        var mode = arm.punching();
        var rule = arm.supplyRule();
        String sample = arm.supply();
        BooleanSupplier ready = () -> current.getAsBoolean() && arm.punching() == mode && sample.equals(arm.supply())
            && arm.supplyRule() == rule && java.util.Objects.equals(held, arm.hand()) && !arm.returnsFull() && !arm.excluded();
        if (mode) {
            var hit = DeployerStrike.plan(world, x, y, z, face, preview);
            if (hit == null || !MachineOwners.available(world, arm, hit)
                    || hit.creature() != null && !KineticSettings.current().movingToolContact()) return null;
            return new Contact(strikeKey(pos, hit), () -> MachineOwners.permit(world, arm, hit) && ready.getAsBoolean()
                && load(cargo, arm, refill) && finish(arm, cargo, hit.apply(world, arm)));
        }
        var action = DeployerUse.plan(world, x, y, z, face, preview.hand());
        if (action == null || action.action() == DeployerUse.Action.SERVE || !action.fits(world, preview)
                || !MachineOwners.available(world, preview, action, x, y, z)) return null;
        BooleanSupplier space = () -> action.action() != DeployerUse.Action.BUILD
            || BuilderEdits.fits(pos, action.supply(), action.rotation(), clear);
        if (!space.getAsBoolean()) return null;
        return new Contact(useKey(pos, action), () -> MachineOwners.permit(world, arm, action, x, y, z, preview.hand())
            && ready.getAsBoolean() && space.getAsBoolean() && load(cargo, arm, refill)
            && finish(arm, cargo, action.apply(world, x, y, z, arm)));
    }

    private static boolean finish(Deployer arm, ContainerPort cargo, boolean applied) {
        if (applied) arm.stow(cargo);
        return applied;
    }

    private static boolean load(ContainerPort cargo, Deployer arm, @Nullable ItemStack refill) {
        if (refill == null) return true;
        if (arm.insert(refill, true) != 1) return false;
        var unit = cargo.extract(1, s -> refill.equals(s.withQuantity(1)), false);
        if (ItemStack.isEmpty(unit)) return false;
        if (arm.insert(unit, false) == 1) return true;
        cargo.insert(unit, false);
        return false;
    }

    public static boolean accepts(ItemStack sample) {
        return DeployerUse.accepts(sample);
    }

    public static boolean prefersUse(ItemStack sample) {
        return DeployerUse.uses(sample);
    }

    public static boolean tool(ItemStack held) {
        return DeployerStrike.tool(held);
    }

    @Nullable
    public static Contact strike(World world, long pos, Direction face, MobileTool head, ItemStack tool,
                                 ContainerPort cargo, boolean wait, BooleanSupplier current) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var arm = Deployer.carrying(head);
        arm.switchMode();
        if (arm.insert(tool, false) != 1) return null;
        var hit = DeployerStrike.plan(world, x, y, z, face, arm);
        if (hit == null || !MachineOwners.available(world, arm, hit)
                    || hit.creature() != null && !KineticSettings.current().movingToolContact()) return null;
        if (wait && hit.creature() == null && !WorkshopDrops.strike(world, pos, face, tool, cargo, true)) return null;
        return new Contact(strikeKey(pos, hit), () -> MachineOwners.permit(world, arm, hit) && current.getAsBoolean()
            && (!wait || hit.creature() != null || WorkshopDrops.strike(world, pos, face, tool, cargo, true))
            && pay(world, pos, cargo, arm, () -> hit.apply(world, arm)));
    }

    /** Empty selections try the control first and then borrow a compatible item for this contact. */
    @Nullable
    public static Contact use(World world, long pos, Direction face, MobileTool head, @Nullable ItemStack sample,
                              ContainerPort cargo, boolean wait, BooleanSupplier current) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (sample == null && DeployerUse.plan(world, x, y, z, face, null) == null) {
            sample = cargo.extract(1, stack -> {
                var use = DeployerUse.plan(world, x, y, z, face, stack.withQuantity(1));
                return use != null && use.action() != DeployerUse.Action.SERVE && use.action() != DeployerUse.Action.BUILD;
            }, true);
            if (ItemStack.isEmpty(sample)) return null;
        }
        var action = DeployerUse.plan(world, x, y, z, face, sample);
        if (action == null || action.action() == DeployerUse.Action.SERVE || action.action() == DeployerUse.Action.BUILD) return null;
        var arm = Deployer.carrying(head);
        if (sample != null && arm.insert(sample, false) != 1 || !MachineOwners.available(world, arm, action, x, y, z)) return null;
        return new Contact(useKey(pos, action), () -> MachineOwners.permit(world, arm, action, x, y, z) && current.getAsBoolean()
            && pay(world, pos, cargo, arm, () -> {
                if (wait && (action.action() == DeployerUse.Action.COLLECT || action.interaction() != null)
                        && action.transfer() != null && cargo.insert(action.transfer(), true) != action.transfer().getQuantity()) return false;
                if (wait && action.measure() != null && cargo.insert(action.measure().result(), true) != 1) return false;
                return action.apply(world, x, y, z, arm);
            }));
    }

    private static String strikeKey(long pos, DeployerStrike hit) {
        String key = pos + "/strike/" + (hit.tool() == null ? "empty" : hit.tool().getItemId()) + "/" + hit.block().getId();
        if (hit.creature() != null) key += "/" + hit.creature().getIndex();
        return key;
    }

    private static String useKey(long pos, DeployerUse action) {
        String key = pos + "/use/" + action.action() + "/" + action.supply() + "/" + action.product() + "/" + action.target().getId();
        if (action.animal() != null) key += "/" + action.animal().animal().getIndex();
        return key;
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

    public static boolean build(World world, long pos, Direction face, ItemStack supply, MobileTool head,
                                LongPredicate space, boolean simulate) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var build = DeployerUse.plan(world, x, y, z, face, supply);
        if (build == null || build.action() != DeployerUse.Action.BUILD
                || !BuilderEdits.fits(pos, supply.getItemId(), build.rotation(), space)) return false;
        var arm = Deployer.carrying(head);
        if (!MachineOwners.available(world, arm, build, x, y, z, supply)) return false;
        if (simulate) return true;
        return arm.insert(supply, false) == 1 && MachineOwners.permit(world, arm, build, x, y, z)
            && BuilderEdits.fits(pos, supply.getItemId(), build.rotation(), space) && build.apply(world, x, y, z, arm);
    }
}
