package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.bench.ProcessingBench;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** Process a detached bench without binding the processor to the track or any block under the train. */
final class TrainKitchen {
    private TrainKitchen() {}

    private record Job(CraftingRecipe recipe, int[] take, float seconds) {}

    @Nullable private static Job choose(ProcessingBench config, ItemContainer input, int tier, String wanted) {
        var stacks = new ArrayList<ItemStack>(input.getCapacity());
        for (short i = 0; i < input.getCapacity(); i++) stacks.add(input.getItemStack(i));
        var level = config.getTierLevel(tier);
        float speed = level == null ? 1 : 1 - level.getCraftingTimeReductionModifier();
        for (var recipe : MachineRecipes.of(config.getId())) {
            if (!wanted.isEmpty() && !wanted.equals(recipe.getId()) || recipe.isRestrictedByBenchTierLevel(config.getId(), tier)) continue;
            float seconds = recipe.getTimeSeconds() * speed;
            if (!Float.isFinite(seconds) || seconds <= 0) continue;
            var ingredients = MachineRecipes.ingredients(recipe);
            if (ingredients.isEmpty()) continue;
            int[] take = MachineRecipes.take(ingredients, stacks);
            if (take != null) return new Job(recipe, take, seconds);
        }
        return null;
    }

    /** All mutations are on the decoded working copy. A failed payment or full tray discards it. */
    @Nullable static BsonDocument advance(World world, String id, BsonDocument saved, int tier, float elapsed) {
        var work = ProcessingBenchBlock.CODEC.decode(saved, new ExtraInfo());
        var block = BlockType.getAssetMap().getAsset(id);
        if (!work.isActive() || block == null || !work.initializeBenchConfig(block)) return null;
        var config = work.getProcessingBench();
        var input = work.getInputContainer();
        var output = work.getOutputContainer();
        var fuel = work.getFuelContainer();
        String recipe = saved.getString("RecipeId", new BsonString("")).getValue();
        var job = choose(config, input, tier, recipe);
        if (job == null) return null;
        float heat = work.getFuelTime();
        float progress = work.getInputProgress();
        int extra = saved.getInt32("NextExtra", new BsonInt32(0)).getValue();
        if (fuel != null && fuel.getCapacity() > 0) {
            if (heat <= 0) {
                short slot = 0;
                while (slot < fuel.getCapacity() && ItemStack.isEmpty(fuel.getItemStack(slot))) slot++;
                if (slot == fuel.getCapacity()) return null;
                var stack = fuel.getItemStack(slot);
                heat = (float) stack.getItem().getFuelQuality();
                if (!Float.isFinite(heat) || heat <= 0 || !pay(fuel, slot, 1)) return null;
                var byproduct = config.getExtraOutput();
                if (byproduct != null && !byproduct.isIgnoredFuelSource(stack.getItem())) {
                    int interval = byproduct.getPerFuelItemsConsumed();
                    if (extra < 1) extra = interval;
                    if (interval > 0 && --extra == 0) {
                        for (var product : byproduct.getOutputs()) {
                            if (product.getItemId() == null || !give(output, List.of(new ItemStack(
                                    product.getItemId(), product.getQuantity(), product.getMetadata())))) return null;
                        }
                        extra = interval;
                    }
                }
            }
            elapsed = Math.min(elapsed, heat);
        }
        float amount = Math.min(elapsed, Math.max(0, job.seconds - progress));
        progress += amount;
        heat = Math.max(0, heat - amount);
        if (progress + 1e-5f >= job.seconds) {
            var results = MachineRecipes.made(job.recipe, ThreadLocalRandom.current());
            if (!give(output, results)) return null;
            for (short i = 0; i < job.take.length; i++)
                if (job.take[i] > 0 && !pay(input, i, job.take[i])) return null;
            progress = 0;
            job = choose(config, input, tier, "");
        }
        work.setLastTickGameTime(world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime());
        var result = ProcessingBenchBlock.CODEC.encode(work, new ExtraInfo()).asDocument();
        result.put("FuelTime", new BsonDouble(heat));
        result.put("Progress", new BsonDouble(progress));
        result.put("NextExtra", new BsonInt32(extra));
        result.put("Active", BsonBoolean.valueOf(job != null));
        if (job != null) result.put("RecipeId", new BsonString(job.recipe.getId()));
        else result.remove("RecipeId");
        return result;
    }

    private static boolean pay(ItemContainer box, short slot, int n) {
        var stack = box.getItemStack(slot);
        return !ItemStack.isEmpty(stack) && box.removeItemStackFromSlot(slot, stack, n, true, false).succeeded();
    }

    private static boolean give(ItemContainer tray, List<ItemStack> stacks) {
        for (var stack : stacks) if (!ItemStack.isEmpty(tray.addItemStack(stack).getRemainder())) return false;
        return true;
    }
}
