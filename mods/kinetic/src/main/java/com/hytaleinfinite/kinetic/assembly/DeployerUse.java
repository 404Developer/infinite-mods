package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.workshop.CasingWork;
import com.hytaleinfinite.kinetic.workshop.CopperWork;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;

/** One stroke into the world. A change of tool, support or target cancels the stroke. */
record DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face,
                   @Nullable LiquidMeasure measure, @Nullable Livestock animal, @Nullable UUID diner) {
    private DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face) {
        this(action, supply, product, target, support, face, null, null, null);
    }

    enum Action { FINISH, CASE, BUILD, SOW, PLANT, GROW, FEED, TEND, SERVE, LIGHT, PRESS, FILL, DRAIN, SCOOP, POUR }

    static boolean accepts(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        return MealService.food(stack) || uses(stack) || FieldMaterials.paving(stack) || BuilderEdits.supply(stack);
    }

    static boolean uses(ItemStack stack) {
        String id = stack.getItemId();
        return "Furniture_Crude_Torch".equals(id) || Livestock.supply(id)
            || LiquidMeasure.empty(stack) || LiquidMeasure.drain(stack) != null
            || FarmSupplies.dressing(id) || FieldMaterials.plant(id) != null
            || CopperWork.tool(stack) || Burners.fuel(stack) || CasingWork.FINISHES.containsKey(id);
    }

    @Nullable
    static DeployerUse plan(World world, int x, int y, int z, Direction face, @Nullable ItemStack hand) {
        if (!world.isInThread() || y < 1) return null;
        long pos = BlockPos.pack(x, y, z);
        var type = Blocks.type(world, x, y, z);
        boolean empty = ItemStack.isEmpty(hand);
        if (empty ? MachineControls.at(type) == null : hand.getItem() == null) return null;
        var floor = Blocks.type(world, x, y - 1, z);
        var drive = KineticNetworks.of(world);
        if (type == null || floor == null || type.isUnknown() || floor.isUnknown()
                || drive.isSwept(x, y, z) || drive.isSwept(x, y + 1, z)) return null;
        if (BlockMotion.occupied(world, pos)) {
            if (empty || !Blocks.isClear(type) || Fluids.fluid(world, x, y, z) != null) return null;
            if (MealService.food(hand)) {
                var diner = MealService.request(world, x, y, z);
                return diner == null ? null : new DeployerUse(Action.SERVE, hand.getItemId(), "", type, floor,
                    face, null, null, diner);
            }
            if (!Livestock.supply(hand.getItemId()) || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return null;
            var animal = Livestock.plan(world, x, y, z, hand);
            return animal == null ? null : new DeployerUse(Action.TEND, hand.getItemId(), animal.role(), type, floor,
                face, animal.milk(), animal, null);
        }
        if (BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return null;
        if (empty) return new DeployerUse(Action.PRESS, "", "", type, floor, face);
        String id = hand.getItemId();
        if (id.equals("Furniture_Crude_Torch") && MachineControls.lightChange(type) != null) {
            if (!"Off".equals(Blocks.state(world, x, y, z)) || Fluids.fluid(world, x, y, z) != null) return null;
            return new DeployerUse(Action.LIGHT, id, "", type, floor, face);
        }
        if (CopperWork.tool(hand)) {
            var surface = CopperWork.next(world, x, y, z, id);
            return surface == null ? null : new DeployerUse(Action.FINISH, id, surface, type, floor, face);
        }
        var liquid = Fluids.fluid(world, x, y, z);
        if (Livestock.SHEARS.equals(id)) return null;
        boolean filling = LiquidMeasure.empty(hand);
        var drain = LiquidMeasure.drain(hand);
        if (filling || drain != null) {
            var port = FluidLookup.find(world, x, y, z, face.opposite());
            if (port != null) {
                var unit = filling ? LiquidMeasure.fill(hand, port.fluid()) : drain;
                if (unit == null) return null;
                int amount = unit.amount();
                int accepted = filling ? port.extract(unit.liquid(), amount, true) : port.insert(unit.liquid(), amount, true);
                return accepted != amount ? null : new DeployerUse(filling ? Action.FILL : Action.DRAIN,
                    id, unit.liquid(), type, floor, face, unit, null, null);
            }
            // A world source costs one full measure. Cups, bottles and flowing cells stay put.
            var config = world.getGameplayConfig().getWorldConfig();
            if (!BlockType.EMPTY_KEY.equals(type.getId()) || Bonds.group(world, pos).length > 1) return null;
            if (filling) {
                if (!config.isBlockGatheringAllowed() || !Fluids.isSource(liquid)) return null;
                var unit = LiquidMeasure.fill(hand, switch (liquid.getId()) {
                    case "Water_Source" -> "Water";
                    case "Lava_Source" -> "Lava";
                    default -> "";
                });
                return unit != null && unit.amount() == VOLUME
                    ? new DeployerUse(Action.SCOOP, id, unit.liquid(), type, floor, face, unit, null, null) : null;
            }
            String carried = drain.liquid();
            return config.isBlockPlacementAllowed() && liquid == null && drain.amount() == VOLUME
                    && ("Water".equals(carried) || "Lava".equals(carried))
                ? new DeployerUse(Action.POUR, id, carried, type, floor, face, drain, null, null) : null;
        }
        if (liquid != null || Blocks.base(world, x, y, z) != pos || Bonds.group(world, pos).length > 1) return null;

        // Wood can be fuel or a building material. The target, including its intake rule, decides.
        var burner = Burners.at(world, x, y, z);
        if (burner != null && burner.insert(hand, true) == 1) {
            return new DeployerUse(Action.FEED, id, "", type, floor, face);
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        if (FarmSupplies.dressing(id)) {
            return FarmSupplies.canFeed(world, x, y, z, id)
                ? new DeployerUse(Action.GROW, id, "", type, floor, face) : null;
        }
        String casing = CasingWork.FINISHES.get(id);
        if (casing != null && CasingWork.ready(world, x, y, z)) {
            return new DeployerUse(Action.CASE, id, casing, type, floor, face);
        }
        if (!BlockMotion.clear(world, pos)) return null;
        String plant = FieldMaterials.plant(id);
        if (plant != null) {
            if (Blocks.base(world, x, y - 1, z) != BlockPos.offset(pos, Direction.DOWN)
                    || drive.isSwept(x, y - 1, z) || !BlockMotion.clear(world, BlockPos.offset(pos, Direction.UP))) return null;
            boolean bed = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) != null;
            boolean tree = id.startsWith(FieldMaterials.SAPLING);
            if (tree ? bed || !floor.getId().startsWith("Soil_") : !bed) return null;
            return new DeployerUse(tree ? Action.PLANT : Action.SOW, id, plant, type, floor, face);
        }
        // Build on a floor, against a wall or under a ceiling. A support never supplies an item.
        BlockType support = solid(world, x, y - 1, z);
        if (support == null && face != Direction.DOWN) {
            support = solid(world, x + face.dx, y + face.dy, z + face.dz);
        }
        if (support == null) return null;
        var build = new DeployerUse(Action.BUILD, id, id, type, support, face);
        return FieldMaterials.paving(hand) || BuilderEdits.canPlace(world, new Vector3i(x, y, z), hand, build.rotation())
            ? build : null;
    }

    /** Point shafts back at the hand and keep doors and furniture upright. */
    RotationTuple rotation() {
        if (action != Action.BUILD) return RotationTuple.NONE;
        var block = BlockType.getAssetMap().getAsset(product);
        if (block == null) return RotationTuple.NONE;
        return switch (block.getVariantRotation()) {
            case None -> RotationTuple.NONE;
            case Pipe, DoublePipe -> RotationTuple.get(Blocks.rotationFacing(face.opposite()));
            default -> {
                int angle = face.dx > 0 ? 270 : face.dx < 0 ? 90 : face.dz > 0 ? 180 : 0;
                yield RotationTuple.of(Rotation.ofDegrees(angle), Rotation.None, Rotation.None);
            }
        };
    }

    @Nullable
    private static BlockType solid(World world, int x, int y, int z) {
        var support = Blocks.type(world, x, y, z);
        if (support == null || support.isUnknown() || !support.isCubeDrawType()
                || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z) || KineticNetworks.of(world).isSwept(x, y, z)
                || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
        String id = support.getId();
        return support.isFullySupportive() || id.startsWith("Rock_") || id.startsWith("Soil_")
            || id.startsWith("Wood_") ? support : null;
    }

    boolean fits(Deployer arm) {
        if (diner != null && diner.equals(arm.served)) return false;
        return measure == null || arm.output.insert(measure.result(), true) == 1;
    }

    /** Recompute immediately before the world edit. Inventory is charged only after a successful edit. */
    boolean apply(World world, int x, int y, int z, Deployer arm) {
        var hand = arm.hand();
        if (!equals(plan(world, x, y, z, face, hand)) || !fits(arm)) return false;
        boolean applied = switch (action) {
            case SERVE -> MealService.serve(world, diner, arm);
            case TEND -> animal.use(world, arm);
            case PRESS, LIGHT -> MachineControls.at(target).press(world, x, y, z);
            case FILL, DRAIN -> {
                var port = FluidLookup.find(world, x, y, z, face.opposite());
                int amount = measure.amount();
                yield port != null && (action == Action.FILL ? port.extract(product, amount, false)
                    : port.insert(product, amount, false)) == amount;
            }
            case SCOOP -> Fluids.set(world, x, y, z, null, 0);
            case POUR -> Fluids.set(world, x, y, z, product + "_Source", 1);
            case GROW -> FarmSupplies.feed(world, x, y, z, hand, false);
            case FINISH -> CopperWork.apply(world, x, y, z, supply, product);
            case CASE -> CasingWork.apply(world, x, y, z, product);
            case FEED -> Burners.use(world, x, y, z, hand) == 1;
            case SOW, PLANT, BUILD -> Blocks.place(world, x, y, z, product, rotation());
        };
        if (applied && action != Action.PRESS && action != Action.TEND && action != Action.LIGHT) {
            if (action == Action.FINISH && WorkshopKit.CLOTH.equals(supply)) arm.wearCloth();
            else arm.consumeOne();
            if (measure != null) arm.output.insert(measure.result(), false);
        }
        return applied;
    }

    String describe() {
        return switch (action) {
            case SERVE -> "Offer one serving to a crouching player";
            case TEND -> animal.pair() != null ? "Feed both adults to raise a young animal"
                : animal.feeding() ? "Feed tamed livestock"
                : measure == null ? "Shear tamed livestock" : "Collect " + FluidContainers.name(measure.liquid());
            case LIGHT -> "Relight the fixture with a torch";
            case PRESS -> "Operate the control with an empty hand";
            case SCOOP, FILL -> "Collect " + measure.amount() + " mB of " + FluidContainers.name(product);
            case DRAIN, POUR -> "Pour " + measure.amount() + " mB of " + FluidContainers.name(product);
            case GROW -> FarmSupplies.TREE.equals(supply) ? "Grow a sapling to maturity" : "Advance the crop one stage";
            case FEED -> "Refill the burner";
            case FINISH -> CopperWork.WAX.equals(supply) ? "Seal the copper" : "Polish the copper";
            case CASE -> "Wrap the stripped log in a casing";
            case SOW -> "Sow the tilled bed";
            case PLANT -> "Plant a sapling on soil";
            case BUILD -> "Place one block against the support";
        };
    }
}
