package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.HandlingFilter.Trait;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import java.util.Map;

import static com.hytaleinfinite.kinetic.handling.HandlingFilter.Trait.*;

record AttributeTests(SelfTest test) {
    private static final ItemStack CARD = new ItemStack(Handling.ATTRIBUTE, 1);

    private HandlingFilter only(Trait trait) {
        return HandlingFilter.read(CARD).resetProperties().cycle(trait);
    }

    private void pair(Trait trait, ItemStack first, ItemStack same, ItemStack other) {
        var rule = only(trait);
        var saved = HandlingFilter.read(RoutingTools.write(CARD, rule.sample(first)));
        test.expect(!rule.ready() && saved.ready() && saved.accepts(first) && saved.accepts(same)
            && !saved.accepts(other) && saved.cycle(trait).accepts(other) && !saved.cycle(trait).accepts(same),
            "saved " + trait + " compares the sample and supports inversion");
    }

    private static ItemStack name(ItemStack stack, String name) {
        return stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(Message.raw(name), Message.raw("")));
    }

    void check() {
        var item = new ItemStack("Ingredient_Bar_Iron");
        var copper = new ItemStack("Ingredient_Bar_Copper");
        var stick = new ItemStack("Ingredient_Stick");
        var tool = new ItemStack(Handling.WAND);
        var bags = only(STORAGE);
        test.expect(bags.accepts(new ItemStack("Utility_Bag_Seed")) && !bags.accepts(item)
            && !bags.accepts(new ItemStack("Ingredient_Hide_Light")), "Holds items requires actual container slots");
        var rules = Map.of(WASHABLE, Airing.WASHING.recipes(), CRUSHABLE, MachineRecipes.of("Kinetic_Crushing"),
            SMELTABLE, MachineRecipes.of("Furnace"), MILLABLE, MachineRecipes.of("Kinetic_Millstone"),
            PRESSABLE, MachineRecipes.of("Kinetic_Press"), SMOKABLE, Airing.SMOKING.recipes(),
            HAUNTABLE, Airing.HAUNTING.recipes(), SAWABLE, SawCuts.matching(null, ""));
        for (var entry : rules.entrySet()) {
            var samples = entry.getValue().stream().filter(r -> r.getInput() != null && r.getInput().length == 1)
                .map(r -> r.getInput()[0]).filter(q -> q.getItemId() != null && Item.getAssetMap().getAsset(q.getItemId()) != null)
                .map(q -> q.toItemStack()).distinct().limit(5).toList();
            var rule = only(entry.getKey());
            test.expect(!samples.isEmpty() && samples.stream().allMatch(rule::accepts) && !rule.accepts(tool),
                "test installed machine inputs for " + entry.getKey() + " with " + samples.size() + " examples");
        }
        var pressPart = rules.get(PRESSABLE).stream().filter(r -> r.getId().equals("Kinetic_Assembly_Train_Casing_03"))
            .findFirst().orElseThrow().getInput()[0].toItemStack();
        var sawPart = rules.get(SAWABLE).stream().filter(r -> r.getId().equals("Kinetic_Assembly_Train_Casing_05"))
            .findFirst().orElseThrow().getInput()[0].toItemStack();
        var blank = new ItemStack(pressPart.getItemId());
        var forPress = only(PRESSABLE);
        var forSaw = only(SAWABLE);
        test.expect(forPress.accepts(pressPart) && !forPress.accepts(sawPart) && !forPress.accepts(blank),
            "press filters check the actual step even when later passes use the same item");
        test.expect(forSaw.accepts(sawPart) && !forSaw.accepts(pressPart) && !forSaw.accepts(blank),
            "saw filters route the cooled casing only");
        pair(TAG, item, stick, new ItemStack("Ore_Copper_Stone"));
        pair(RESOURCE, item, copper, stick);
        pair(PACK, item, stick, tool);
        pair(NAME, name(item, "Order B"), name(copper, "Order B"), name(item, "Order C"));
        pair(COLOR, new ItemStack("Cloth_Block_Wool_Blue"), new ItemStack("Cloth_Block_Wool_Blue_Stairs"),
            new ItemStack("Cloth_Block_Wool_Blue_Light"));
        pair(FLUID, new ItemStack(LiquidMeasure.WATER), new ItemStack(FluidContainers.WATER), new ItemStack(LiquidMeasure.MILK));
        pair(BOOK, new ItemStack("Recipe_Book_Magic_Air"), new ItemStack("Recipe_Book_Magic_Void"),
            new ItemStack("Weapon_Spellbook_Fire"));
        var effect = Item.getAssetMap().getAssetMap().values().stream().filter(i -> i.getEffectsTooltip() != null)
            .filter(i -> i.getEffectsTooltip().toPacket().effects != null && i.getEffectsTooltip().toPacket().effects.length > 0)
            .findFirst().orElse(null);
        test.expect(effect != null, "find an installed item with listed effects");
        if (effect != null) pair(EFFECT, new ItemStack(effect.getId()), new ItemStack(effect.getId()), stick);
        var all = HandlingFilter.read(CARD).resetProperties();
        for (var trait : HandlingFilter.PROPERTIES) all = all.cycle(trait).cycle(trait);
        var saved = HandlingFilter.read(RoutingTools.write(CARD, all));
        test.expect(saved.count() == 28 && HandlingFilter.PROPERTIES.stream().allMatch(saved::inverted),
            "all 28 property bits and their inversions round-trip together");
    }
}
