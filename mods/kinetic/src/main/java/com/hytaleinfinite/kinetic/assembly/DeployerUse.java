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
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;

/** One stroke into the world. A change of tool, support or target cancels the stroke. */
record DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face) {
    enum Action { FINISH, CASE, BUILD, SOW, PLANT, GROW, FEED, PRESS, FILL, DRAIN, SCOOP, POUR }

    static boolean accepts(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        String id = stack.getItemId();
        return FluidContainers.empty(stack) || !FluidContainers.fluid(stack).isEmpty()
            || FarmSupplies.dressing(id) || FieldMaterials.plant(id) != null
            || CopperWork.tool(stack) || Burners.fuel(stack) || FieldMaterials.paving(stack)
            || CasingWork.FINISHES.containsKey(id) || BuilderEdits.supply(stack);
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
                || drive.isSwept(x, y, z) || drive.isSwept(x, y + 1, z)
                || BlockMotion.occupied(world, pos) || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return null;
        if (empty) return new DeployerUse(Action.PRESS, "", "", type, floor, face);
        String id = hand.getItemId();
        if (CopperWork.tool(hand)) {
            var surface = CopperWork.next(world, x, y, z, id);
            return surface == null ? null : new DeployerUse(Action.FINISH, id, surface, type, floor, face);
        }
        var liquid = Fluids.fluid(world, x, y, z);
        String carried = FluidContainers.fluid(hand);
        boolean filling = FluidContainers.empty(hand);
        if (filling || !carried.isEmpty()) {
            var port = FluidLookup.find(world, x, y, z, face.opposite());
            if (port != null) {
                if (filling && FluidContainers.supported(port.fluid()) && port.extract(port.fluid(), VOLUME, true) == VOLUME) {
                    return new DeployerUse(Action.FILL, id, port.fluid(), type, floor, face);
                }
                return !filling && port.insert(carried, VOLUME, true) == VOLUME
                    ? new DeployerUse(Action.DRAIN, id, carried, type, floor, face) : null;
            }
            // Only actual water and lava sources are portable. A flowing cell is never a free refill.
            var config = world.getGameplayConfig().getWorldConfig();
            if (!BlockType.EMPTY_KEY.equals(type.getId()) || Bonds.group(world, pos).length > 1) return null;
            if (filling) {
                if (!config.isBlockGatheringAllowed() || !Fluids.isSource(liquid)) return null;
                return switch (liquid.getId()) {
                    case "Water_Source" -> new DeployerUse(Action.SCOOP, id, "Water", type, floor, face);
                    case "Lava_Source" -> new DeployerUse(Action.SCOOP, id, "Lava", type, floor, face);
                    default -> null;
                };
            }
            return config.isBlockPlacementAllowed() && liquid == null && ("Water".equals(carried) || "Lava".equals(carried))
                ? new DeployerUse(Action.POUR, id, carried, type, floor, face) : null;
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

    @Nullable
    private ItemStack returned(@Nullable ItemStack hand) {
        return switch (action) {
            case FILL, SCOOP -> FluidContainers.fill(hand, product);
            case DRAIN, POUR -> FluidContainers.drain(hand);
            default -> null;
        };
    }

    boolean fits(Deployer arm) {
        var stack = returned(arm.hand());
        return stack == null || arm.output.insert(stack, true) == 1;
    }

    /** Recompute immediately before the world edit. Inventory is charged only after a successful edit. */
    boolean apply(World world, int x, int y, int z, Deployer arm) {
        var hand = arm.hand();
        if (!equals(plan(world, x, y, z, face, hand)) || !fits(arm)) return false;
        var result = returned(hand);
        boolean applied = switch (action) {
            case PRESS -> MachineControls.at(target).press(world, x, y, z);
            case FILL, DRAIN -> {
                var port = FluidLookup.find(world, x, y, z, face.opposite());
                yield port != null && (action == Action.FILL ? port.extract(product, VOLUME, false)
                    : port.insert(product, VOLUME, false)) == VOLUME;
            }
            case SCOOP -> Fluids.set(world, x, y, z, null, 0);
            case POUR -> Fluids.set(world, x, y, z, product + "_Source", 1);
            case GROW -> FarmSupplies.feed(world, x, y, z, hand, false);
            case FINISH -> CopperWork.apply(world, x, y, z, supply, product);
            case CASE -> CasingWork.apply(world, x, y, z, product);
            case FEED -> Burners.use(world, x, y, z, hand) == 1;
            case SOW, PLANT, BUILD -> Blocks.place(world, x, y, z, product, rotation());
        };
        if (applied && action != Action.PRESS) {
            if (action == Action.FINISH && WorkshopKit.CLOTH.equals(supply)) arm.wearCloth();
            else arm.consumeOne();
            if (result != null) arm.output.insert(result, false);
        }
        return applied;
    }

    String describe() {
        return switch (action) {
            case PRESS -> "Operate the control with an empty hand";
            case SCOOP, FILL -> "Collect a canister of " + FluidContainers.name(product);
            case DRAIN, POUR -> "Empty a canister of " + FluidContainers.name(product);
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
