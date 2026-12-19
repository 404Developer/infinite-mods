package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.item.ItemLookup;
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
import com.hytaleinfinite.kinetic.handling.RoutingTools;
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
                   @Nullable LiquidMeasure measure, @Nullable Livestock animal, @Nullable UUID diner, @Nullable ItemStack transfer,
                   @Nullable MachineUse.Match interaction) {
    private DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face,
                        @Nullable LiquidMeasure measure, @Nullable Livestock animal, @Nullable UUID diner, @Nullable ItemStack transfer) {
        this(action, supply, product, target, support, face, measure, animal, diner, transfer, null);
    }

    private DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face,
                        @Nullable LiquidMeasure measure, @Nullable Livestock animal, @Nullable UUID diner) {
        this(action, supply, product, target, support, face, measure, animal, diner, null);
    }

    private DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face) {
        this(action, supply, product, target, support, face, null, null, null);
    }

    enum Action { INTERACT, TILL, PATH, STRIP, FINISH, CASE, BUILD, SOW, PLANT, GROW, FEED, TEND, SERVE, LIGHT, PRESS, THROW, FILL, DRAIN, SCOOP, POUR, LOAD, COLLECT }

    static boolean accepts(@Nullable ItemStack stack) {
        // A machine at the tip may request an ingredient with no separate action in the world.
        // Filter cards and address tags configure the supply slot and cannot displace a supply.
        return !ItemStack.isEmpty(stack) && stack.getItem() != null && stack.isValid() && !stack.isBroken()
            && !RoutingTools.card(stack);
    }

    static boolean uses(ItemStack stack) {
        String id = stack.getItemId();
        return MachineUse.accepts(stack) || surfaceTool(id) && !stack.isBroken() || "Furniture_Crude_Torch".equals(id) || Livestock.supply(id)
            || LiquidMeasure.empty(stack) || LiquidMeasure.drain(stack) != null
            || FarmSupplies.dressing(id) || FieldMaterials.plant(id) != null
            || CopperWork.tool(stack) || Burners.fuel(stack) || CasingWork.FINISHES.containsKey(id) || HandThrow.find(stack) != null;
    }

    private static boolean surfaceTool(String id) {
        return id.startsWith("Tool_Hoe_") || id.startsWith("Tool_Shovel_") || SequencedAssembly.hatchet(id);
    }

    @Nullable
    private static DeployerUse workSurface(World world, int x, int y, int z, BlockType type, BlockType floor,
                                           Direction face, ItemStack hand) {
        String id = hand.getItemId();
        long pos = BlockPos.pack(x, y, z);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (hand.isBroken() || !rules.isBlockPlacementAllowed() || !rules.isBlockGatheringAllowed()
                || !rules.isBlockBreakingAllowed(type) || Blocks.base(world, x, y, z) != pos
                || type.getBlockEntity() != null || Blocks.spaces(world, x, y, z).length != 1
                || Fluids.fluid(world, x, y, z) != null || Bonds.group(world, pos).length != 1
                || !BlockMotion.intact(world, pos)) return null;
        if (SequencedAssembly.hatchet(id)) {
            if (!com.hytaleinfinite.kinetic.machine.TreeFelling.trunk(type)
                    || !Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z))
                    || type.getBlockForState("Stripped") == null) return null;
            return new DeployerUse(Action.STRIP, id, "Stripped", type, floor, face);
        }
        if (!("Soil_Dirt".equals(type.getId()) || "Soil_Grass".equals(type.getId()))
                || !BlockMotion.clear(world, BlockPos.offset(pos, Direction.UP))) return null;
        return id.startsWith("Tool_Hoe_")
            ? new DeployerUse(Action.TILL, id, "Soil_Dirt_Tilled", type, floor, face)
            : new DeployerUse(Action.PATH, id, "Soil_Pathway", type, floor, face);
    }

    @Nullable
    static DeployerUse plan(World world, int x, int y, int z, Direction face, @Nullable ItemStack hand) {
        if (!world.isInThread() || y < 1) return null;
        long pos = BlockPos.pack(x, y, z);
        var type = Blocks.type(world, x, y, z);
        boolean empty = ItemStack.isEmpty(hand);
        if (!empty && !accepts(hand)) return null;
        if (type == null || type.isUnknown()) return null;
        var station = type == BlockType.EMPTY ? null : ItemLookup.hand(world, x, y, z, face.opposite(), hand);
        if (empty && station == null && MachineControls.at(type) == null && !MachineUse.acceptsEmpty(type)) return null;
        var floor = Blocks.type(world, x, y - 1, z);
        var drive = KineticNetworks.of(world);
        if (floor == null || floor.isUnknown()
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
        var match = MachineUse.find(world, x, y, z, face, type, hand);
        if (match != null) {
            return new DeployerUse(Action.INTERACT, empty ? "" : hand.getItemId(), match.key(), type, floor, face,
                null, null, null, match.offer().result(), match);
        }
        if (station != null) {
            if (empty) {
                if (!station.canExtract()) return null;
                var made = station.extract(1, item -> true, true);
                return ItemStack.isEmpty(made) || made.getQuantity() != 1 ? null
                    : new DeployerUse(Action.COLLECT, "", made.getItemId(), type, floor, face, null, null, null, made);
            }
            var one = hand.withQuantity(1);
            if (station.canInsert() && station.insert(one, true) == 1)
                return new DeployerUse(Action.LOAD, hand.getItemId(), "", type, floor, face, null, null, null, one);
            if (!LiquidMeasure.empty(hand) && LiquidMeasure.drain(hand) == null) return null;
        }
        if (empty) return MachineControls.at(type) == null ? null : new DeployerUse(Action.PRESS, "", "", type, floor, face);
        if (type == BlockType.EMPTY && Fluids.fluid(world, x, y, z) == null) {
            var shot = HandThrow.find(hand);
            if (shot != null) return new DeployerUse(Action.THROW, hand.getItemId(), shot.projectile().getId(), type, floor, face);
        }
        String id = hand.getItemId();
        if (surfaceTool(id)) return workSurface(world, x, y, z, type, floor, face, hand);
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
        // Let each block's own support rules decide. An ordinary cube can be placed across an air gap.
        var build = new DeployerUse(Action.BUILD, id, id, type, floor, face);
        return BuilderEdits.canPlace(world, new Vector3i(x, y, z), hand, build.rotation()) ? build : null;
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

    boolean fits(World world, Deployer arm) {
        if (interaction != null) return transfer == null || arm.output.insert(transfer, true) == transfer.getQuantity();
        if (action == Action.COLLECT) return transfer != null && arm.output.insert(transfer, true) == 1;
        if (action == Action.THROW) return arm.owner != null && arm.work().canThrow(world.getTick());
        if (diner != null && diner.equals(arm.served)) return false;
        return measure == null || arm.output.insert(measure.result(), true) == 1;
    }

    /** Recompute immediately before the world edit. Inventory is charged only after a successful edit. */
    boolean apply(World world, int x, int y, int z, Deployer arm) {
        var hand = arm.hand();
        if (!equals(plan(world, x, y, z, face, hand)) || !fits(world, arm)) return false;
        boolean applied = switch (action) {
            case INTERACT -> {
                if (!interaction.use(world, x, y, z, face, target, arm.owner)) yield false;
                switch (interaction.offer().cost()) {
                    case CONSUME -> arm.consumeOne();
                    case WEAR -> arm.wear();
                    case KEEP -> { }
                }
                if (transfer != null) arm.output.insert(transfer, false);
                yield true;
            }
            case LOAD, COLLECT -> {
                var port = ItemLookup.hand(world, x, y, z, face.opposite(), hand);
                if (port == null || transfer == null) yield false;
                if (action == Action.LOAD) {
                    if (port.insert(transfer, false) != 1) yield false;
                } else {
                    var taken = port.extract(1, item -> transfer.equals(item.withQuantity(1)), false);
                    if (ItemStack.isEmpty(taken)) yield false;
                    arm.output.insert(taken, false);
                }
                yield true;
            }
            case THROW -> HandThrow.launch(world, x, y, z, face, arm, product);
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
            case STRIP -> Blocks.setState(world, x, y, z, product);
            case TILL, PATH -> Blocks.place(world, x, y, z, product, RotationTuple.NONE);
            case GROW -> FarmSupplies.feed(world, x, y, z, hand, false);
            case FINISH -> CopperWork.apply(world, x, y, z, supply, product);
            case CASE -> CasingWork.apply(world, x, y, z, product);
            case FEED -> Burners.use(world, x, y, z, hand) == 1;
            case SOW, PLANT, BUILD -> Blocks.place(world, x, y, z, product, rotation());
        };
        if (applied && action == Action.BUILD && arm.owner != null) {
            var at = new Vector3i(x, y, z);
            MachineOwners.printed(world, product, at, arm.owner);
            com.hytaleinfinite.kinetic.freight.StockTuning.printed(world, product, at, arm.owner);
        }
        if (applied && action != Action.INTERACT && action != Action.THROW && action != Action.PRESS && action != Action.TEND
                && action != Action.LIGHT && action != Action.COLLECT) {
            if (action == Action.TILL || action == Action.PATH || action == Action.STRIP) arm.wear();
            else if (action == Action.FINISH && WorkshopKit.CLOTH.equals(supply)) arm.wearCloth();
            else arm.consumeOne();
            if (measure != null) arm.output.insert(measure.result(), false);
        }
        return applied;
    }

    String describe() {
        return switch (action) {
            case INTERACT -> interaction.offer().description();
            case LOAD -> "Supply one ingredient to the machine";
            case COLLECT -> "Collect one finished item";
            case THROW -> "Throw along the arm · The builder must be in this world";
            case SERVE -> "Offer one serving to a crouching player";
            case TEND -> animal.taming() ? "Tame the animal with one favourite crop"
                : animal.pair() != null ? "Feed both adults to raise a young animal"
                : animal.feeding() ? "Feed tamed livestock"
                : measure == null ? "Shear tamed livestock" : "Collect " + FluidContainers.name(measure.liquid());
            case LIGHT -> "Relight the fixture with a torch";
            case PRESS -> "Operate the control with an empty hand";
            case SCOOP, FILL -> "Collect " + measure.amount() + " mB of " + FluidContainers.name(product);
            case DRAIN, POUR -> "Pour " + measure.amount() + " mB of " + FluidContainers.name(product);
            case GROW -> FarmSupplies.TREE.equals(supply) ? "Grow a sapling to maturity" : "Advance the crop one stage";
            case STRIP -> "Strip the trunk in place";
            case TILL -> "Till the soil";
            case PATH -> "Make a soil path";
            case FEED -> "Refill the burner";
            case FINISH -> CopperWork.WAX.equals(supply) ? "Seal the copper" : "Polish the copper";
            case CASE -> "Wrap the stripped log in a casing";
            case SOW -> "Sow the tilled bed";
            case PLANT -> "Plant a sapling on soil";
            case BUILD -> "Place one block at the tip";
        };
    }
}
