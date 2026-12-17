package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.StockCategory;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import java.util.List;
import java.util.UUID;

record StockCategoryTests(SelfTest test, World world, int x, int y, int z) {
    void use(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var saved = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        var sample = new ItemStack("Ingredient_Stick");
        var card = RoutingTools.write(new ItemStack(Handling.FILTER), new HandlingFilter().sample(sample));
        bar.getInventory().setItemStackForSlot(slot, card, false);
        var link = Freight.at(world, x, y, z);
        var owner = visitor.ref().getUuid();
        var guest = new UUID(183, 9);
        visitor.open(FreightScreen.open(visitor.ref(), BlockModule.getBlockEntity(world, x, y, z)));
        test.later(5, () -> visitor.click("Categories"));
        test.later(10, () -> {
            test.expect(visitor.seen().contains("#CategoryPanel") && !visitor.seen().contains("#StockPager"),
                "categories replace the live stock list without overlapping page controls");
            visitor.click("NewGroup");
        });
        test.later(15, () -> {
            test.expect(link.categories().size() == 1 && visitor.seen().contains("#GroupRow0")
                && card.equals(bar.getInventory().getItemStack(slot)) && !link.addCategory(owner, card)
                && !link.addCategory(guest, card), "the owner samples a configured filter once and retains the item");
            visitor.click("Fold0");
        });
        test.later(20, () -> {
            var copy = Freight.CODEC.decode(Freight.CODEC.encode(link, new ExtraInfo()), new ExtraInfo());
            test.expect(!copy.categories().isEmpty() && copy.categories().getFirst().mode(owner) == StockCategory.Mode.FOLDED
                && copy.categories().getFirst().mode(guest) == StockCategory.Mode.OPEN
                && copy.categories().getFirst().matches(sample) && "Open".equals(visitor.text("Fold0Text")),
                "the saved filter and folded state keep other viewers independent");
            visitor.click("Categories");
        });
        test.later(25, () -> {
            test.expect(visitor.text("Item0").startsWith("+ ") && "4".equals(visitor.text("Count0"))
                && visitor.slots("Icon0").equals(List.of("1 " + Handling.FILTER)), "a folded category is one total with a filter icon");
            visitor.click("Pick0");
        });
        test.later(30, () -> {
            test.expect(visitor.slots("Icon0").equals(List.of("1 Ingredient_Stick")) && "0 / 9".equals(visitor.text("LineTotal")),
                "selecting the header unfolds its actual items without adding a filter to the order");
            visitor.click("Categories");
        });
        test.later(35, () -> visitor.click("Hide0"));
        test.later(40, () -> {
            var copy = link.clone();
            test.expect(!copy.categories().isEmpty() && copy.categories().getFirst().mode(owner) == StockCategory.Mode.HIDDEN
                && copy.categories().getFirst().mode(guest) == StockCategory.Mode.OPEN && !visitor.seen().contains("#GroupRow0"),
                "only the viewer who hid a category loses its row");
            visitor.click("ShowAll");
        });
        test.later(45, () -> {
            test.expect(visitor.seen().contains("#GroupRow0"), "restore hidden categories without changing the shared filters");
            visitor.click("DropGroup0");
        });
        test.later(50, () -> {
            test.expect(link.categories().isEmpty(), "remove the copied category without changing the order");
            test.expect(link.locked() && !link.outlet() && !link.toggleOutlet(guest)
                && visitor.text("Register").equals("0 / 27"), "the private payment outlet starts shut");
            visitor.click("Outlet");
        });
        test.later(55, () -> {
            var port = ItemLookup.find(world, x, y, z, Direction.UP);
            test.expect(link.clone().outlet() && port != null && port.canExtract() && !port.canInsert()
                && ItemLookup.find(world, x, y, z, Direction.WEST) == null, "only the outside of the register can pay out");
            visitor.click("Outlet");
        });
        test.later(60, () -> {
            test.expect(!link.outlet() && "Shut".equals(visitor.text("OutletText")), "close the outlet again");
            visitor.click("Take");
        });
        test.later(65, () -> {
            visitor.click(BlockScreen.CLOSE);
        });
        test.later(71, () -> {
            if (ItemStack.isEmpty(saved)) bar.getInventory().removeItemStackFromSlot(slot, false);
            else bar.getInventory().setItemStackForSlot(slot, saved, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            then.run();
        });
    }
}
