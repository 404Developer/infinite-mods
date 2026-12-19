package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.MarketCloth;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.freight.StockTuning;
import com.hytaleinfinite.kinetic.ui.StockMarketPage;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;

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

    private void clearStand(int offset) {
        int px = x + offset;
        var recovered = new ArrayList<ItemStack>();
        boolean removed = ScatterOnBreak.collect(world, BlockPos.pack(px, y, z),
            () -> Blocks.place(world, px, y, z, "air", RotationTuple.NONE), recovered::add);
        test.expect(removed && recovered.size() <= 1, "a cleared market stand leaves no loose samples");
    }

    ItemStack lift() {
        var drops = new ArrayList<ItemStack>();
        boolean removed = ScatterOnBreak.collect(world, BlockPos.pack(x, y, z),
            () -> Blocks.place(world, x, y, z, "air", RotationTuple.NONE), drops::add);
        test.expect(removed && drops.size() == 1 && MarketCloth.ID.equals(drops.getFirst().getItemId()),
            "one cloth recovered with no duplicate samples · " + drops.size());
        return drops.isEmpty() ? new ItemStack(MarketCloth.ID) : drops.getFirst();
    }

    void replace(PretendPlayer visitor, ItemStack cloth, boolean cancelled) {
        var actor = visitor.ref().getReference();
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(cloth, new ExtraInfo()), new ExtraInfo());
        var event = new PlaceBlockEvent(world.getChunkStore(), saved, new Vector3i(x, y, z), RotationTuple.NONE);
        actor.getStore().invoke(actor, event);
        test.expect(!event.isCancelled(), "the stored offer is valid at the new location");
        if (cancelled) event.setCancelled(true);
        // A separate blank block placed on the same tick must not inherit a cancelled offer.
        place(0, MarketCloth.ID);
    }

    private void fresh(PretendPlayer visitor) {
        var actor = visitor.ref().getReference();
        for (int i = 0; i < 4; i++) {
            String id = i % 2 == 0 ? MarketCloth.ID : "Kinetic_Sale_Table";
            var at = new Vector3i(x + i, y, z);
            var proposal = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(id), at, RotationTuple.NONE);
            if (i < 3) actor.getStore().invoke(actor, proposal);
            test.expect(!proposal.isCancelled(), "a blank shop can be placed");
            if (i == 2) proposal.setCancelled(true);
            place(i, id);
            if (i == 3) StockTuning.printed(world, id, at, visitor.ref().getUuid());
        }
    }

    private void rights(PretendPlayer visitor) {
        var items = new SimpleItemContainer((short) 1);
        items.setItemStackForSlot((short) 0, new ItemStack(SAMPLE.getFirst()));
        for (int i : List.of(0, 1, 3)) {
            var shop = at(i);
            var user = visitor.ref().getUuid();
            if (!test.expect(shop != null && shop.editable(user) && !shop.editable(OWNER),
                    "the builder controls a blank shop before the first edit at " + i)) continue;
            test.expect("Owner controls only".equals(shop.act(world, x + i, y, z, items, (short) 0, OWNER, "Sample", shop.quote()))
                    && shop.sample() == null, "a visitor cannot claim the builder's empty shop");
            var saved = StockMarket.CODEC.decode(StockMarket.CODEC.encode(shop.clone(), new ExtraInfo()), new ExtraInfo());
            test.expect(saved.editable(user) && !saved.editable(OWNER), "preserve the blank counter's builder on reload");
            shop.act(world, x + i, y, z, items, (short) 0, user, "Sample", shop.quote());
            test.expect(shop.sample() != null && !shop.editable(OWNER), "the actual builder can finish opening the shop");
        }
        test.expect(at(2) != null && at(2).editable(OWNER), "a cancelled build cannot claim a later empty cloth");
    }

    private void movePostbox(PretendPlayer visitor) {
        place(0, Freight.POSTBOX_ITEM);
        var box = Freight.at(world, x, y, z);
        box.address("Mill");
        var received = Parcel.seal(List.of(new ItemStack(SAMPLE.getFirst())), "Mill");
        var sent = Parcel.seal(List.of(new ItemStack(SAMPLE.getLast())), "Workshop");
        var face = ItemLookup.find(world, x, y, z, Direction.WEST);
        test.expect(face.insert(received, false) == 1 && face.insert(sent, false) == 1
            && FreightSystem.paint(world, x, y, z, new ItemStack("Cloth_Block_Wool_Blue_Light")),
            "paint a Postbox holding both incoming and outgoing mail");
        var drops = new ArrayList<ItemStack>();
        boolean removed = ScatterOnBreak.collect(world, BlockPos.pack(x, y, z),
            () -> Blocks.place(world, x, y, z, "air", RotationTuple.NONE), drops::add);
        test.expect(removed && drops.size() == 3 && drops.remove(sent) && drops.remove(received)
            && drops.size() == 1 && Freight.POSTBOX_ITEM.equals(drops.getFirst().getItemId()),
            "taking down a Postbox returns one shell and both original parcels");
        if (drops.size() != 1) return;
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(drops.getFirst(), new ExtraInfo()), new ExtraInfo());
        var ref = visitor.ref().getReference();
        for (int i = 0; i < 2; i++) {
            var event = new PlaceBlockEvent(world.getChunkStore(), saved, new Vector3i(x + i, y, z), RotationTuple.NONE);
            ref.getStore().invoke(ref, event);
            test.expect(!event.isCancelled(), "replace a saved Postbox shell");
            if (i == 1) event.setCancelled(true);
            place(i, Freight.POSTBOX_ITEM);
        }
    }

    void schedule(PretendPlayer visitor, Runnable then) {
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
            var sheet = new SimpleItemContainer((short) 1);
            sheet.setItemStackForSlot((short) 0, ShoppingListUse.write(new ItemStack(ShoppingListUse.ITEM), copy.list()));
            at(1).act(world, x + 1, y, z, sheet, (short) 0, OWNER, "Read", at(1).quote());
            set(1, "Ingredient_Bar_Iron", "Price");
            set(1, "Ingredient_Bar_Iron", "Enable");
            test.expect(at(1).bundle() && at(1).enabled(), "price and open the entire display as one lot");
            var source = new MarketClothTests(test, world, x + 1, y, z);
            var packed = source.lift();
            test.expect(new ItemStack(MarketCloth.ID).equals(lift()), "a blank red cloth stacks with newly made cloths");
            source.replace(visitor, packed, true);
            replace(visitor, packed, false);
        });
        test.later(31, () -> {
            test.expect(at(0).bundle() && at(0).list().equals(SAMPLE.stream().map(ItemStack::new).toList())
                && "Bronze".equals(at(0).cloth()) && new ItemStack("Ingredient_Bar_Iron").equals(at(0).price())
                && !at(0).enabled() && at(0).contents().isEmpty() && at(0).editable(OWNER)
                && !at(0).editable(visitor.ref().getUuid()), "a moved offer keeps its entire lot, price, finish and owner, closed");
            test.expect(at(1).sample() == null && "Red".equals(at(1).cloth()), "a cancelled placement cannot seed a later shop");
            for (int i = 0; i <= 3; i++) {
                clearStand(i);
            }
        });
        test.later(38, () -> {
            test.expect(MarketCloth.shown(world, x + 1, y, z).isEmpty(), "unmounting cloth removes every sample");
            fresh(visitor);
        });
        test.later(43, () -> {
            rights(visitor);
            for (int i = 0; i <= 3; i++) clearStand(i);
            movePostbox(visitor);
        });
        test.later(49, () -> {
            var painted = Freight.at(world, x, y, z);
            var plain = Freight.at(world, x + 1, y, z);
            test.expect(painted != null && "Blue_Light".equals(painted.enamel()) && painted.contents().isEmpty()
                && !"Mill".equals(painted.destination()) && plain != null && "Red".equals(plain.enamel()),
                "only enamel follows a replaced Postbox and cancelled paint never transfers");
            for (int i = 0; i <= 3; i++) {
                if (i < 2) clearStand(i);
                Blocks.place(world, x + i, y - 1, z, "air", RotationTuple.NONE);
            }
            then.run();
        });
    }
}
