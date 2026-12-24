package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import java.util.List;
import javax.annotation.Nullable;

/** Fit wings or a larger power supply while keeping the pilot's actual flight pack. */
public final class AirframeRefit {
    private AirframeRefit() {}

    public static boolean applies(CraftingRecipe recipe) {
        return recipe.getId().startsWith("Circuitry_Workshop_Assembler_Refit_");
    }

    /** Meter lamps have different asset IDs. Only refit bills treat them as interchangeable. */
    public static ItemStack base(ItemStack stack) {
        var piece = Equipment.of(stack);
        return piece == null || !piece.jetpack() && piece != Equipment.PACK || piece.id().equals(stack.getItemId())
            ? stack : new ItemStack(piece.id());
    }

    public static List<ItemStack> forRecipe(CraftingRecipe recipe, List<ItemStack> held) {
        return applies(recipe) ? held.stream().map(AirframeRefit::base).toList() : held;
    }

    /** An enchanted or personalized secondary pack must never disappear as a common component. */
    @SuppressWarnings("deprecation")
    private static boolean plainSupply(ItemStack pack) {
        var data = pack.getMetadata();
        if (data == null || data.isEmpty()) return true;
        var display = ItemDisplayMetadata.KEYED_CODEC;
        for (var key : data.keySet()) {
            if (!ItemEnergy.KEY.getKey().equals(key) && !display.getKey().equals(key)) return false;
        }
        var original = pack.getFromMetadataOrNull(display);
        if (original == null) return !data.containsKey(display.getKey());
        var meter = Equipment.charged(new ItemStack(Equipment.PACK.id()), Equipment.energy(pack))
            .getFromMetadataOrNull(display);
        return meter != null && original.getName() != null && original.getDescription() != null
            && original.getName().getFormattedMessage().equals(meter.getName().getFormattedMessage())
            && original.getDescription().getFormattedMessage().equals(meter.getDescription().getFormattedMessage());
    }

    @Nullable
    public static ItemStack result(CraftingRecipe recipe, ItemContainer input, int[] amounts) {
        var outputs = MachineRecipes.possible(recipe);
        if (outputs.size() != 1) return null;
        var stock = outputs.getFirst();
        var target = Equipment.of(stock);
        if (target == null || !target.jetpack()) return null;
        ItemStack original = null;
        long energy = 0;
        for (short i = 0; i < amounts.length; i++) {
            if (amounts[i] == 0) continue;
            var stack = input.getItemStack(i);
            if (ItemStack.isEmpty(stack)) return null;
            var kind = Equipment.of(stack);
            if (kind != null && kind.jetpack()) {
                if (original != null || Equipment.fuel(stack) > target.fuelCapacity()) return null;
                original = stack;
                energy += Equipment.energy(stack);
            } else if (kind == Equipment.PACK) {
                if (!plainSupply(stack)) return null;
                energy += Equipment.energy(stack);
            } else if (PortableTank.SMALL.equals(stack.getItemId())) {
                var tank = PortableTank.unpack(stack);
                if (tank == null || tank.amount() != 0) return null;
            }
        }
        if (original == null || energy > target.capacity()) return null;
        var result = Equipment.model(original, target.id());
        var key = ItemDisplayMetadata.KEYED_CODEC;
        var previous = original.getFromMetadataOrNull(key);
        if (previous != null) {
            var title = previous.getName();
            if (title == null || title.getFormattedMessage().equals(original.getItem().getTranslationMessage().getFormattedMessage())) {
                title = stock.getItem().getTranslationMessage();
            }
            var text = previous.getDescription();
            if (text != null && text.getFormattedMessage().children != null
                    && text.getFormattedMessage().children.length >= 3
                    && "circuitry.equipment.charge".equals(text.getFormattedMessage().children[0].messageId)) {
                text = text.getChildren().getLast();
            }
            // The meter can wrap an enchantment line, which in turn wraps the factory instructions.
            var lines = text == null ? null : text.getFormattedMessage().children;
            boolean enchanted = lines != null && lines.length == 3 && "circuitry.soul.ranks".equals(lines[0].messageId);
            var instructions = enchanted ? text.getChildren().getLast() : text;
            if (instructions == null || instructions.getFormattedMessage()
                    .equals(original.getItem().getDescriptionTranslationMessage().getFormattedMessage())) {
                var updated = stock.getItem().getDescriptionTranslationMessage();
                text = enchanted ? Message.join(text.getChildren().getFirst(), text.getChildren().get(1), updated) : updated;
            }
            result = result.withMetadata(key, new ItemDisplayMetadata(title, text));
        }
        return energy == 0 && previous == null && Equipment.fuel(original) == 0 ? result : Equipment.charged(result, energy);
    }
}
