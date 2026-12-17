package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.MarketCloth;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.ui.StockMarketPage;
import java.util.List;
import java.util.UUID;

record MarketClothTests(SelfTest test, World world, int x, int y, int z) {
    private static final UUID OWNER = new UUID(327, 9);
    private static final List<String> SAMPLE = List.of("Ingredient_Bar_Iron", "Ingredient_Stick",
        "Ingredient_Bar_Copper", "Kinetic_Shaft", "Kinetic_Cogwheel");

    private StockMarket at(int dx) { return StockMarket.at(world, x + dx, y, z); }

    private void set(int dx, String id, String command) {
        var hand = new SimpleItemContainer((short) 1);
        var item = new ItemStack(id);
        hand.setItemStackForSlot((short) 0, item);
        var counter = at(dx);
        String reply = counter.act(world, x + dx, y, z, hand, (short) 0, OWNER, command, counter.quote());
        test.expect(item.equals(hand.getItemStack((short) 0)) && !reply.equals("Unavailable"),
            "a display sample remains in the hand · " + reply);
    }

    private void place(int offset, String block) {
        test.expect(Blocks.place(world, x + offset, y, z, block, RotationTuple.NONE), "arrange market stand " + offset);
    }

    void schedule(Runnable then) {
        for (int i = 0; i <= 3; i++) {
            Blocks.place(world, x + i, y - 1, z, "Rock_Stone", RotationTuple.NONE);
            place(i, i == 3 ? "Kinetic_Sale_Table" : MarketCloth.ID);
        }
        test.later(5, () -> {
            test.expect(at(1) != null && at(1).kind() == StockMarket.TABLE && "Red".equals(at(1).cloth())
                && StockMarketPage.open(InstrumentSnapshot.viewer(), BlockModule.getBlockEntity(world, x + 1, y, z)) != null,
                "a red Market Cloth opens the same owner and customer controls as a Sale Table");
            for (var item : SAMPLE) set(1, item, "Add");
            set(3, SAMPLE.getFirst(), "Sample");
        });
        test.later(12, () -> {
            String state = Blocks.state(world, x + 1, y, z);
            var shown = MarketCloth.shown(world, x + 1, y, z);
            test.expect("ClothRedJoin10".equals(state) && "ClothRedJoin2".equals(Blocks.state(world, x, y, z))
                && "ClothRedJoin8".equals(Blocks.state(world, x + 2, y, z)), "matching edges fold into a continuous table · " + state);
            test.expect(shown.equals(SAMPLE.subList(0, 4).stream().map(ItemStack::new).toList()) && at(1).list().size() == 5
                && at(1).contents().isEmpty(), "four visible examples, all five listed, no drawer items · " + shown);
            test.expect(MarketCloth.shown(world, x + 3, y, z).equals(List.of(new ItemStack(SAMPLE.getFirst()))),
                "an existing stall shows its product in front of the counter");
            set(1, "Cloth_Block_Wool_Blue_Light", "Finish");
        });
        test.later(19, () -> {
            test.expect("ClothBlueLightJoin0".equals(Blocks.state(world, x + 1, y, z))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z)), "a different wool colour restores the border");
            set(1, "Kinetic_Plate_Bronze", "Finish");
            set(2, "Kinetic_Plate_Bronze", "Finish");
        });
        test.later(26, () -> {
            var copy = StockMarket.CODEC.decode(StockMarket.CODEC.encode(at(1), new ExtraInfo()), new ExtraInfo());
            test.expect("ClothBronzeJoin2".equals(Blocks.state(world, x + 1, y, z))
                && "Bronze".equals(copy.cloth()) && copy.list().equals(at(1).list()), "joined metal cloth retains all five samples");
            for (int i = 0; i <= 3; i++) {
                place(i, "air");
                Blocks.place(world, x + i, y - 1, z, "air", RotationTuple.NONE);
            }
        });
        test.later(33, () -> {
            test.expect(MarketCloth.shown(world, x + 1, y, z).isEmpty(), "unmounting cloth removes every sample");
            then.run();
        });
    }
}
