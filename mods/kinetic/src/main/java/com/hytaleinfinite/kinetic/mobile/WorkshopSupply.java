package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.CarriedHand;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import com.hytaleinfinite.kinetic.blueprint.ScrollPage;
import com.hytaleinfinite.kinetic.mobile.ToolSettings.Mode;
import com.hytaleinfinite.kinetic.mobile.WorkshopJobs.Stroke;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.farm.FieldMaterials.SAPLING;
import static com.hytaleinfinite.kinetic.farm.FieldMaterials.SEEDS;
import static com.hytaleinfinite.kinetic.farm.FieldMaterials.plant;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Only real, paid items leave a moving store. No synthetic player or general interaction dispatch. */
final class WorkshopSupply {
    private static final int WATER = 250;

    private WorkshopSupply() {}

    @Nullable
    static ToolSettings sample(String name, ToolSettings settings, ItemStack held) {
        String id = held.getItemId();
        Mode mode = settings.mode(name);
        if (ROLLER.equals(name)) return paving(held) ? settings.withSample(id) : null;
        if (mode != Mode.FEED) {
            if (mode == Mode.STRIKE && CarriedHand.tool(held)) mode = Mode.STRIKE;
            else if (LiquidMeasure.empty(held) || LiquidMeasure.drain(held) != null
                    || mode == Mode.USE && CarriedHand.prefersUse(held)) mode = Mode.USE;
            else if (FarmSupplies.dressing(id)) mode = Mode.DRESS;
            else if (plant(id) != null) mode = Mode.PLANT;
            else if (paving(held) || BuilderEdits.supply(held)) mode = Mode.BUILD;
            else if (CarriedHand.prefersUse(held)) mode = Mode.USE;
            else if (CarriedHand.tool(held)) mode = Mode.STRIKE;
            else if (CarriedHand.accepts(held)) mode = Mode.USE;
            else return null;
        }
        return new ToolSettings(mode.name(), id, settings.extended());
    }

    static boolean paving(ItemStack stack) {
        String id = stack.getItemId();
        return FieldMaterials.paving(stack)
            && BlockType.getAssetMap().getAsset(id).getFallingBlockSettings() == null;
    }

    static boolean floor(WorkshopJobs jobs, long pos) {
        BlockType type = jobs.block(pos);
        return type != null && !type.isUnknown() && type.isCubeDrawType()
            && (type.isFullySupportive() || WorkshopJobs.STONE.contains(type.getId()) || "Rock_Stone_Cobble".equals(type.getId()))
            && type.getBlockEntity() == null && BlockModule.getBlockEntity(jobs.world(), BlockPos.x(pos), BlockPos.y(pos),
                BlockPos.z(pos)) == null && !jobs.frame().contains(pos);
    }

    /** On a refusal, return the actual stack including its metadata to cargo. */
    static boolean spend(WorkshopJobs jobs, long pos, ItemStack preview, Predicate<ItemStack> action) {
        var paid = jobs.freight().extract(1, s -> preview.equals(s.withQuantity(1)), false);
        if (ItemStack.isEmpty(paid)) return false;
        if (action.test(paid)) return true;
        returnSupply(jobs, pos, paid);
        return false;
    }

    private static void returnSupply(WorkshopJobs jobs, long pos, ItemStack item) {
        if (jobs.freight().insert(item, false) != 1) {
            DroppedItems.scatter(jobs.world(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), List.of(item));
        }
    }

    static void replant(WorkshopJobs jobs, long pos, String trunk) {
        if (!jobs.clear(pos) || !jobs.world().getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return;
        String packet = SAPLING + trunk.substring("Wood_".length(), trunk.lastIndexOf("_Trunk"));
        String plant = plant(packet);
        if (plant == null || !id(jobs.world(), BlockPos.offset(pos, Direction.DOWN)).startsWith("Soil_")) return;
        var sapling = jobs.freight().extract(1, s -> packet.equals(s.getItemId()), true);
        if (!ItemStack.isEmpty(sapling)) spend(jobs, pos, sapling, paid -> put(jobs, pos, plant));
    }

    static boolean put(WorkshopJobs jobs, long pos, String id) {
        return jobs.clear(pos) && Blocks.place(jobs.world(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), id, Direction.UP);
    }

    @Nullable
    static Stroke plan(WorkshopJobs jobs, long pos, Direction forward, MobileTool tool) {
        var world = jobs.world();
        var settings = tool.settings;
        Mode mode = settings.mode(DEPLOYER);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        long gap = BlockPos.offset(pos, forward.opposite());
        long base = settings.extended() ? BlockPos.offset(gap, forward.opposite()) : gap;
        java.util.function.BooleanSupplier attached = () -> jobs.current(base, tool, forward) && tool.settings == settings
            && (!settings.extended() || jobs.clear(gap));
        if (tool.arm != null) {
            var contact = CarriedHand.mounted(world, pos, forward, tool.arm, jobs.freight(), jobs::clear,
                () -> attached.getAsBoolean() && jobs.reachable(pos));
            return contact == null ? null : new Stroke(contact.key(), .2, contact.run());
        }
        if (mode == Mode.STRIKE) {
            var item = jobs.freight().extract(1, s -> settings.accepts(s.getItemId()) && CarriedHand.tool(s), true);
            if (item == null) {
                tool.status = "Supply a working tool or melee weapon in cargo";
                return null;
            }
            var hit = CarriedHand.strike(world, pos, forward, tool, item, jobs.freight(), jobs.waitForSpace(),
                () -> attached.getAsBoolean() && jobs.reachable(pos));
            return hit == null ? null : new Stroke(hit.key(), .2, hit.run());
        }
        if (mode == Mode.USE) {
            var unit = settings.sample().isEmpty() ? null
                : jobs.freight().extract(1, s -> settings.accepts(s.getItemId()) && CarriedHand.accepts(s), true);
            if (!settings.sample().isEmpty() && unit == null) {
                tool.status = "Supply the matching item in cargo";
                return null;
            }
            var contact = CarriedHand.use(world, pos, forward, tool, unit, jobs.freight(), jobs.waitForSpace(),
                () -> attached.getAsBoolean() && jobs.reachable(pos));
            if (contact == null) return null;
            return new Stroke(contact.key(), .2, contact.run());
        }
        if (mode == Mode.FEED) {
            var into = ItemLookup.find(world, x, y, z, forward.opposite());
            if (into == null || !into.canInsert() || jobs.frame().contains(into.storageBase(pos))) return null;
            var offer = jobs.freight().extract(1, s -> settings.accepts(s.getItemId())
                && into.insert(s.withQuantity(1), true) == 1, true);
            if (ItemStack.isEmpty(offer)) return null;
            return new Stroke(pos + "/supply/" + offer.getItemId(), .2,
                () -> spend(jobs, pos, offer, paid -> into.insert(paid, false) == 1));
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        if (mode == Mode.PRINT) return print(jobs, pos, tool, attached);
        if (mode == Mode.WATER) return water(jobs, pos, tool);
        if (mode == Mode.DRESS) {
            var kind = FarmSupplies.canFeed(world, x, y, z, FarmSupplies.TREE) ? FarmSupplies.TREE : FarmSupplies.DRESSING;
            if (!settings.accepts(kind) || !FarmSupplies.canFeed(world, x, y, z, kind)) return null;
            var dressing = jobs.freight().extract(1, s -> kind.equals(s.getItemId()), true);
            if (ItemStack.isEmpty(dressing)) {
                tool.status = "Supply " + (FarmSupplies.TREE.equals(kind) ? "Tree" : "Field") + " Dressing in cargo";
                return null;
            }
            return new Stroke(pos + "/dress/" + id(world, pos), .2,
                () -> spend(jobs, pos, dressing, paid -> FarmSupplies.feed(world, x, y, z, paid, false)));
        }
        if (!jobs.clear(pos)) return null;
        if (mode == Mode.BUILD && !settings.sample().isEmpty()) {
            var offer = jobs.freight().extract(1, s -> settings.accepts(s.getItemId()) && (paving(s) || BuilderEdits.supply(s)), true);
            if (ItemStack.isEmpty(offer)) {
                tool.status = "Supply the matching building item in cargo";
                return null;
            }
            if (!floor(jobs, BlockPos.offset(pos, Direction.DOWN)) && !floor(jobs, BlockPos.offset(pos, forward))) return null;
            if (!CarriedHand.build(world, pos, forward, offer, tool, jobs::clear, true)) return null;
            return new Stroke(pos + "/build/" + offer.getItemId(), .15,
                () -> spend(jobs, pos, offer, paid -> CarriedHand.build(world, pos, forward, paid, tool,
                    cell -> attached.getAsBoolean() && jobs.clear(cell), false)));
        }
        long below = BlockPos.offset(pos, Direction.DOWN);
        boolean tilled = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) != null;
        boolean dirt = id(world, below).startsWith("Soil_") && !tilled;
        boolean support = !tilled && floor(jobs, below);
        var offer = jobs.freight().extract(1, s -> {
            String item = s.getItemId();
            if (!settings.accepts(item)) return false;
            if (item.startsWith(SEEDS)) return mode != Mode.BUILD && tilled && plant(item) != null;
            if (item.startsWith(SAPLING)) return mode == Mode.PLANT && dirt && plant(item) != null;
            return mode != Mode.PLANT && support && paving(s);
        }, true);
        if (ItemStack.isEmpty(offer)) {
            tool.status = "Check the sample, supplies and supporting ground";
            return null;
        }
        String crop = plant(offer.getItemId());
        String target = crop != null ? crop : offer.getItemId();
        return new Stroke(pos + "/place/" + target, .15,
            () -> spend(jobs, pos, offer, paid -> put(jobs, pos, target)));
    }

    @Nullable
    private static Stroke print(WorkshopJobs jobs, long pos, MobileTool tool, java.util.function.BooleanSupplier attached) {
        var drawing = tool.settings.drawing();
        if (drawing == null || !jobs.reachable(pos) || BlockMotion.occupied(jobs.world(), pos)) return null;
        var world = jobs.world();
        var cargo = jobs.freight();
        var sheet = cargo.extract(1, s -> ScrollPage.ITEM.equals(s.getItemId()) && s.getQuantity() == 1
            && drawing.material(world, s, pos) != null, true);
        if (ItemStack.isEmpty(sheet)) {
            tool.status = "Check the pinned drawing and the head's path";
            return null;
        }
        java.util.function.BooleanSupplier current = () -> attached.getAsBoolean() && tool.settings.drawing() == drawing
            && sheet.equals(cargo.extract(1, sheet::equals, true))
            && drawing.fits(world, sheet, pos, p -> p == pos
                ? jobs.reachable(p) && !BlockMotion.occupied(world, p) : jobs.clear(p));
        if (!current.getAsBoolean()) return null;
        var id = drawing.material(world, sheet, pos);
        var material = cargo.extract(1, s -> drawing.accepts(world, sheet, pos, s), true);
        if (ItemStack.isEmpty(material)) {
            tool.status = "Supply " + id.replace('_', ' ');
            return null;
        }
        return new Stroke(pos + "/print/" + drawing.stamp(), .15, () -> spend(jobs, pos, material,
            paid -> drawing.place(world, sheet, pos, paid, current, empty -> returnSupply(jobs, pos, empty))));
    }

    @Nullable
    private static Stroke water(WorkshopJobs jobs, long pos, MobileTool tool) {
        var world = jobs.world();
        long ground = id(world, pos).startsWith("Plant_Crop_") ? BlockPos.offset(pos, Direction.DOWN) : pos;
        if (!jobs.available(ground)) return null;
        int x = BlockPos.x(ground), y = BlockPos.y(ground), z = BlockPos.z(ground);
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
        if (soil == null || soil.hasExternalWater()) return null;
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        if (soil.getWateredUntil() != null && soil.getWateredUntil().isAfter(now)) return null;
        for (var tank : jobs.tanks()) {
            if (tank.retired || tank.inTransit || tank.liquid.extract("Water", WATER, true) != WATER) continue;
            return new Stroke(ground + "/water", .2, () -> {
                if (tank.liquid.extract("Water", WATER, false) != WATER) return false;
                soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
                BlockEntities.markChanged(world, x, y, z);
                return true;
            });
        }
        tool.status = "Supply 250 mB of water in a Mobile Tank";
        return null;
    }
}
