package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.ui.AttributePage;
import java.util.List;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonString;

record ListFilterTests(SelfTest test, World world) {
    private static final String BAR = "Ingredient_Bar_Iron";
    private static ItemStack graded(int grade) {
        return new ItemStack(BAR, 6).withMetadata("Grade", Codec.INTEGER, grade);
    }
    private static ItemStack card(HandlingFilter filter) {
        return RoutingTools.write(new ItemStack(Handling.FILTER, 1), filter);
    }

    static void rules(SelfTest test) {
        var old = new BsonDocument("Samples", new BsonArray(List.of(new BsonString(BAR))));
        var plain = HandlingFilter.CODEC.decode(old, new ExtraInfo());
        test.expect(plain.accepts(graded(7)) && plain.sample(graded(1)) == plain,
            "old lists still match by type and skip a repeated sample");
        var list = plain.clear().matchData(true);
        for (int i = 0; i < 18; i++) list = list.sample(graded(i));
        test.expect(list.examples().size() == 18 && list.sample(graded(19)) == list
            && list.accepts(graded(17).withQuantity(1)) && !list.accepts(graded(18)),
            "all 18 individual grades count, stack quantity does not");
        var copy = HandlingFilter.read(ItemStack.CODEC.decode(ItemStack.CODEC.encode(card(list), new ExtraInfo()), new ExtraInfo()));
        var shorter = copy.remove(4);
        test.expect(copy.matchData() && copy.accepts(graded(4)) && !shorter.accepts(graded(4))
            && shorter.accepts(graded(5)) && shorter.matchData(false).accepts(graded(33)),
            "removing a specific grade preserves the other entries and the source card");
        var wrapper = new HandlingFilter().sample(card(shorter));
        var attr = new ItemStack(Handling.ATTRIBUTE, 1);
        wrapper = wrapper.sample(RoutingTools.write(attr, HandlingFilter.read(attr).change(true)));
        var combined = HandlingFilter.read(card(wrapper));
        test.expect(combined.accepts(graded(5)) && combined.accepts(attr) && !combined.accepts(graded(4))
            && combined.change(false).accepts(graded(4)) && !combined.change(false).accepts(graded(5)),
            "nested property and list rules share the parent's allow or deny choice");
        var deep = new HandlingFilter().sample(graded(7));
        for (int i = 1; i < 4; i++) deep = new HandlingFilter().sample(card(deep));
        test.expect(deep.accepts(graded(7)) && !new HandlingFilter().sample(card(deep)).ready(),
            "reject overly deep nests before a machine can evaluate them");
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hand.setActiveSlot((byte) 0, ref, store);
        var bar = hand.getInventory();
        bar.clear();
        bar.setItemStackForSlot((short) 0, new ItemStack(Handling.FILTER, 1));
        bar.setItemStackForSlot((short) 1, graded(6));
        var nested = card(new HandlingFilter().sample(new ItemStack("Ingredient_Stick", 1)));
        bar.setItemStackForSlot((short) 2, nested);
        test.expect(AttributePage.openList(visitor.ref(), world, null), "open the list editor from the active hand");
        test.later(6, () -> {
            test.expect(visitor.text("CardTitle").equals("Item Filter") && visitor.text("Page").equals("1 / 3"),
                "show the item editor with three pages of slots");
            visitor.click("Logic");
            visitor.click("Sample");
            visitor.click("Later");
            visitor.click("Sample");
        });
        test.later(14, () -> {
            var rule = HandlingFilter.read(bar.getItemStack((short) 0));
            test.expect(rule.matchData() && rule.accepts(graded(6)) && !rule.accepts(graded(7))
                && rule.accepts(new ItemStack("Ingredient_Stick", 1)) && visitor.text("Test1").equals("Card")
                && graded(6).equals(bar.getItemStack((short) 1)) && nested.equals(bar.getItemStack((short) 2)),
                "hotbar sampling leaves both the stack and nested rule in place");
            visitor.click("Rule0");
            visitor.click("Policy");
            visitor.click("Previous");
        });
        test.later(22, () -> {
            var rule = HandlingFilter.read(bar.getItemStack((short) 0));
            test.expect(rule.examples().size() == 1 && rule.denies() && rule.accepts(graded(6))
                && !rule.accepts(new ItemStack("Ingredient_Stick", 1)) && visitor.text("Page").equals("3 / 3"),
                "remove one entry and deny the nested match from the held editor");
            var replacement = new ItemStack(Handling.FILTER, 1);
            bar.setItemStackForSlot((short) 0, replacement);
            visitor.click("Sample");
            test.later(6, () -> {
                test.expect(!visitor.hasPage() && replacement.equals(bar.getItemStack((short) 0)),
                    "the old editor cannot overwrite a replacement card");
                bar.clear();
                then.run();
            });
        });
    }
}
