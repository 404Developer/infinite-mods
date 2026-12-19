package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.rail.PackedCart;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.Arrays;

import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Pull three independently paid carts with both drawbars at their full span across chunk boundaries. */
record LongCartTests(SelfTest test, World world, int x, int y, int z) {
    private Rail rail(int i) { return Rail.at(world, x + i, y, z); }

    private void clear() {
        for (int i = 0; i <= 76; i++) for (int h = 4; h >= -1; h--) {
            if (Blocks.type(world, x + i, y + h, z) != BlockType.EMPTY)
                Blocks.place(world, x + i, y + h, z, "air", RotationTuple.NONE);
        }
    }

    private ItemStack cart(int i) {
        return new ItemStack(CartWorks.CART).withMetadata("WorkshopLot", Codec.INTEGER, i);
    }

    private void put(int i) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, cart(i));
        test.expect(RailOrders.use(world, x + i, y, z, hand, (short) 0, true) == PARKED
            && hand.isEmpty() && cart(i).equals(rail(i).frame()), "park marked Workshop Cart at " + i);
    }

    private void take(int i, int source) {
        var hand = new SimpleItemContainer((short) 1);
        test.expect(RailOrders.use(world, x + i, y, z, hand, (short) 0, true) == RECOVERED
            && cart(source).equals(hand.getItemStack((short) 0)), "recover only the frame marked " + source);
    }

    private boolean span(int first) {
        for (int i = 0; i <= 64; i++) {
            var rail = rail(first + i);
            if (rail == null || !rail.coupled() || rail.length() != 65 || rail.spacer() != (i % 32 != 0)) return false;
            if (!rail.spacer() && !cart(3 + i).equals(rail.frame())) return false;
        }
        return true;
    }

    int schedule() {
        test.step(1, this::clear);
        test.step(6, () -> {
            var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
            boolean ok = true;
            for (int i = 0; i <= 76; i++) {
                ok &= Blocks.place(world, x + i, y - 1, z, "Rock_Stone", RotationTuple.NONE);
                ok &= Blocks.place(world, x + i, y, z, Railways.TRACK.get(Rail.STRAIGHT), east);
            }
            test.expect(ok, "lay the long cart siding");
        });
        test.step(16, () -> {
            put(3);
            put(36);
            test.expect(CartWorks.cartCouplingRange() == 32 && CartWorks.couple(world, BlockPos.pack(x + 3, y, z)) == NO_ROOM
                && !rail(3).coupled() && !rail(36).coupled(), "33 blocks exceeds a Workshop Cart drawbar");
            take(36, 36);
            put(35);
            put(67);
            test.expect(RailOrders.wrench(world, x + 3, y, z, true) == COUPLED
                && RailOrders.wrench(world, x + 67, y, z, true) == COUPLED && span(3),
                "a cart accepts a 32-block joint at each end without closing either gap");
        });
        test.step(51, () -> {
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(19), new ExtraInfo()), new ExtraInfo());
            test.expect(saved.spacer() && saved.length() == 65 && saved.coupled()
                && !RailCouplers.entities(world, x + 19, y, z).isEmpty(),
                "the middle of the long drawbar saves as a track reservation with physical contacts");
            var hand = new SimpleItemContainer((short) 1);
            test.expect(RailOrders.use(world, x + 67, y, z, hand, (short) 0, false) == RELEASED, "start a 65-rail formation");
        });
        test.step(92, () -> {
            int end = front();
            test.expect(end > 67 && span(end - 64), "the moving carts keep both gaps · head at " + end);
            if (end > 0 && !rail(end).parked()) RailOrders.use(world, x + end, y, z, new SimpleItemContainer((short) 1), (short) 0, false);
        });
        test.step(134, () -> {
            int end = front();
            if (!test.expect(end > 67 && rail(end).parked() && span(end - 64), "the long cart stops with all three marked frames")) return;
            test.expect(RailOrders.wrench(world, x + end - 16, y, z, true) == UNLINKED && rail(end - 32).coupled()
                && !rail(end).coupled() && !rail(end - 16).occupied(), "cutting one long drawbar preserves the other");
            test.expect(RailOrders.wrench(world, x + end - 48, y, z, true) == UNLINKED
                && !rail(end - 32).coupled() && !rail(end - 48).occupied(), "cut the second long joint from its middle");
            take(end, 67);
            take(end - 32, 35);
            take(end - 64, 3);
        });
        service();
        packing();
        outlet();
        onboardFuel();
        test.step(616, this::clear);
        coasting();
        return 1372;
    }

    private void coasting() {
        test.step(622, () -> {
            var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
            for (int i = 0; i <= 76; i++) {
                test.place(x + i, y - 1, z, "Rock_Stone", Direction.UP);
                Blocks.place(world, x + i, y, z, Railways.TRACK.get(i == 6 ? Rail.POWERED : Rail.STRAIGHT), east);
            }
        });
        test.step(635, () -> {
            put(10);
            use(10, null, false, RELEASED);
        });
        test.step(755, () -> {
            int i = front();
            test.expect(i > 15 && i <= 20 && rail(i).speed() > 2 && rail(i).speed() < 2.5,
                "a manual push loses speed over level track · " + i + " / " + (i > 0 ? rail(i).speed() : 0));
        });
        test.step(1260, () -> {
            int i = front();
            if (!test.expect(i > 28 && i < 65 && rail(i).parked() && rail(i).phase() == 0 && rail(i).speed() == 0,
                "an unpowered cart coasts to rest at a rail centre without a stop · " + i)) return;
            take(i, 10);
            use(6, null, false, POWER);
            put(3);
            use(3, null, false, RELEASED);
        });
        test.step(1345, () -> {
            int i = front();
            test.expect(i > 10 && rail(i).speed() > 2.5, "powered rail renews the cart's momentum · " + i);
        });
        test.step(1371, this::clear);
    }

    private ItemStack use(int i, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var result = RailOrders.use(world, x + i, y, z, hand, (short) 0, crouch);
        test.expect(result == expected, "service cart at " + i + " expected " + expected + ", got " + result);
        return hand.getItemStack((short) 0);
    }

    private void service() {
        var engine = new ItemStack(CartWorks.FURNACE);
        var chest = new ItemStack(CartWorks.CHEST);
        var copper = new ItemStack("Ingredient_Bar_Copper", 12).withMetadata("WorkshopLot", Codec.INTEGER, 83);
        var charcoal = new ItemStack("Ingredient_Charcoal", 4);
        var freight = new ItemStack("Ingredient_Stick", 10).withMetadata("WorkshopLot", Codec.INTEGER, 85);
        test.step(159, () -> {
            use(8, chest, true, PARKED);
            use(10, engine, true, PARKED);
            use(8, copper, false, LOADED);
            use(8, charcoal, false, LOADED);
            use(8, freight, true, LOADED);
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(8), new ExtraInfo()), new ExtraInfo());
            test.expect(freight.equals(saved.cargo()) && saved.cartSupplies().equals(java.util.List.of(copper, charcoal))
                && saved.contents().size() == 4 && rail(8).clone().contents().equals(saved.contents()),
                "service supplies and the dedicated freight slot save independently");
            test.expect(RailOrders.wrench(world, x + 10, y, z, true) == COUPLED, "couple the two service carts");
            test.place(x + 10, y + 1, z, MobileWorkshop.DRILL, Direction.EAST);
            test.place(x + 11, y + 1, z, "Rock_Stone", Direction.UP);
        });
        test.step(177, () -> {
            test.expect(WagonBody.attach(world, BlockPos.pack(x + 10, y, z), false) == 1, "fit a single drill over the furnace cart");
            test.expect(rail(10).fuelDistance() == 0 && rail(8).cartSupplies().contains(charcoal),
                "a stationary furnace leaves freight and fuel untouched");
            use(10, null, false, RELEASED);
        });
        test.step(226, () -> {
            int i = front();
            if (!test.expect(i > 10 && rail(i).fuelDistance() > 3110 && rail(i).fuelDistance() < 3200,
                "the furnace drew one charcoal from the other car at departure · front " + i
                + " · range " + (i > 0 ? rail(i).fuelDistance() : 0) + " · " + (i > 2 ? rail(i - 2).cartSupplies() : ""))) return;
            if (!rail(i).parked()) use(i, null, false, PARKED);
        });
        test.step(259, () -> {
            int i = front(), back = i - 2;
            var stone = new ItemStack("Rock_Stone_Cobble");
            test.expect(Blocks.type(world, x + 11, y + 1, z) == BlockType.EMPTY && i > 10
                && rail(back).cartSupplies().contains(stone), "a drill stores its cut in the other cart · "
                    + (i > 2 ? rail(back).cartSupplies() : ""));
            if (!test.expect(i > 10 && rail(i).parked() && rail(back).cartSupplies().equals(java.util.List.of(copper, charcoal.withQuantity(3), stone))
                    && freight.equals(rail(back).cargo()),
                "only one item burned and the burnable station freight is intact")) return;
            test.expect(rail(i).phase() == 0 && rail(back).phase() == 0,
                "a brake applied during drilling settles both carts on their rail centres");
            int lowered = WagonBody.attach(world, BlockPos.pack(x + i, y, z), true);
            test.expect(lowered == 1, "set the drill down · " + lowered + " " + rail(i).bodyStatus());
            test.place(x + i, y + 1, z, "air", Direction.UP);
            test.expect(RailOrders.wrench(world, x + i - 1, y, z, true) == UNLINKED, "split the powered pair");
            test.expect(freight.equals(use(back, null, true, COLLECTED))
                && copper.equals(use(back, null, true, COLLECTED))
                && charcoal.withQuantity(3).equals(use(back, null, true, COLLECTED))
                && stone.equals(use(back, null, true, COLLECTED))
                && chest.equals(use(back, null, true, RECOVERED)), "empty the cart in order and return its paid frame");
            double range = rail(i).fuelDistance();
            var paid = use(i, null, true, RECOVERED);
            use(i, paid, true, PARKED);
            test.expect(rail(i).fuelDistance() == range, "unspent fuel stays with the recovered furnace");
            use(i, null, true, RECOVERED);
            use(12, engine, true, PARKED);
            use(12, freight, false, LOADED);
            use(12, null, false, RELEASED);
        });
        test.step(312, () -> {
            int i = front();
            test.expect(i > 12 && freight.equals(rail(i).cargo()) && rail(i).fuelDistance() == 0,
                    "a furnace cart leaves ordinary burnable freight intact by default · "
                        + (i > 0 ? rail(i).fuelDistance() : 0));
            if (i > 0 && !rail(i).parked()) use(i, null, false, PARKED);
        });
        test.step(350, () -> {
            int i = front();
            if (i < 0) return;
            use(i, null, true, COLLECTED);
            use(i, null, true, RECOVERED);
        });
    }

    /** A world with pickup disabled must still be able to unload items saved before the setting changed. */
    void restricted() {
        test.step(1, this::clear);
        test.step(6, () -> {
            for (int i = 0; i <= 8; i++) {
                test.place(x + i, y - 1, z, "Rock_Stone", Direction.UP);
                test.place(x + i, y, z, Railways.TRACK.get(Rail.STRAIGHT), Direction.UP);
            }
        });
        test.step(18, () -> {
            var stock = cart(99);
            var marked = new ItemStack("Ingredient_Bar_Copper", 13).withMetadata("CartLot", Codec.INTEGER, 106);
            long from = BlockPos.pack(x + 3, y, z);
            var bag = new SimpleItemContainer((short) 1);
            use(3, stock, true, PARKED);
            use(3, marked, false, LOADED);
            test.expect(PackedCart.pickup(world, from, bag) == PACK_DISABLED && bag.isEmpty() && stock.equals(rail(3).frame())
                    && marked.equals(rail(3).cargo()), "disabled pickup leaves the paid cart and marked load in place");
            // Recreate a previously stored item using the public rail save, then remove its original before import.
            var wagon = Rail.CODEC.encode(rail(3), new ExtraInfo()).asDocument().getDocument("Wagon");
            var raw = new org.bson.RawBsonDocument(wagon, new org.bson.codecs.BsonDocumentCodec()).getByteBuffer();
            var bytes = new byte[raw.remaining()];
            raw.get(bytes);
            var output = new java.io.ByteArrayOutputStream();
            try (var stream = new java.util.zip.GZIPOutputStream(output)) {
                stream.write(bytes);
            } catch (java.io.IOException failed) {
                throw new IllegalStateException(failed);
            }
            var saved = new ItemStack(PackedCart.ID).withMetadata("KineticCartV1", Codec.STRING,
                java.util.Base64.getEncoder().encodeToString(output.toByteArray()));
            test.expect(marked.equals(use(3, null, true, COLLECTED)) && PackedCart.pickup(world, from, bag) == RECOVERED
                    && stock.equals(bag.getItemStack((short) 0)), "ordinary frame recovery stays available with packing off");
            bag.setItemStackForSlot((short) 0, saved);
            test.expect(RailOrders.use(world, x + 3, y, z, bag, (short) 0, false) == PARKED && bag.isEmpty()
                    && stock.equals(rail(3).frame()) && marked.equals(rail(3).cargo()),
                "a previously packed cart still unpacks with its exact load");
        });
    }

    private void packing() {
        var stock = cart(98);
        var copper = new ItemStack("Ingredient_Bar_Copper", 19).withMetadata("CartLot", Codec.INTEGER, 96);
        var cargo = new ItemStack("Ingredient_Bar_Iron", 3).withMetadata("CartLot", Codec.INTEGER, 71);
        long from = BlockPos.pack(x + 3, y, z), to = BlockPos.pack(x + 46, y, z);
        var bag = new SimpleItemContainer((short) 1);
        test.step(368, () -> {
            use(3, stock, true, PARKED);
            use(3, cargo, false, LOADED);
            test.place(x + 3, y + 1, z, "Rock_Stone", Direction.UP);
            test.place(x + 3, y + 2, z, MobileWorkshop.CHEST, Direction.UP);
        });
        test.step(381, () -> {
            var chest = MobileHold.at(world, x + 3, y + 2, z);
            test.expect(chest != null && chest.port(null).insert(copper, false) == 19
                && Bonds.join(world, BlockPos.offset(from, Direction.UP), BlockPos.offset(from, 0, 2, 0)) == 1
                && WagonBody.attach(world, from, false) == 2, "mount the paid chest above the loaded cart");
            bag.setItemStackForSlot((short) 0, stock);
            test.expect(PackedCart.pickup(world, from, bag) == PACK_FULL && rail(3).body() != null
                && rail(3).contents().contains(copper), "no inventory slot leaves the complete cart in place");
            bag.clear();
            test.expect(PackedCart.pickup(world, from, bag) == PACKED && !rail(3).occupied()
                && PackedCart.pickup(world, from, bag) == NO_WAGON, "pack a paid frame and its body exactly once");
            test.place(x + 46, y + 2, z, "Rock_Stone", Direction.UP);
        });
        test.step(394, () -> {
            var item = bag.getItemStack((short) 0);
            if (!test.expect(!ItemStack.isEmpty(item) && PackedCart.ID.equals(item.getItemId()), "one unstackable cart kit")) return;
            var decoded = ItemStack.CODEC.decode(ItemStack.CODEC.encode(item, new ExtraInfo()), new ExtraInfo());
            bag.setItemStackForSlot((short) 0, decoded);
            test.expect(RailOrders.use(world, x + 46, y, z, bag, (short) 0, false) == NO_ROOM
                && !rail(46).occupied() && decoded.equals(bag.getItemStack((short) 0)), "obstructed destination preserves the sealed item");
            Blocks.place(world, x + 46, y + 2, z, "air", RotationTuple.NONE);
        });
        test.step(408, () -> {
            test.expect(RailOrders.use(world, x + 46, y, z, bag, (short) 0, false) == PARKED
                && bag.isEmpty() && rail(46).contents().size() == 5 && rail(46).contents().contains(copper)
                && stock.equals(rail(46).frame()) && cargo.equals(rail(46).cargo()), "restore exact inventory and glue in another chunk");
            test.expect(WagonBody.attach(world, to, true) == 2, "set the transported chest down again");
        });
        test.step(422, () -> {
            var chest = MobileHold.at(world, x + 46, y + 2, z);
            test.expect(chest != null && chest.contents().equals(java.util.List.of(copper))
                && Bonds.release(world, BlockPos.offset(to, Direction.UP)) == 1
                && cargo.equals(use(46, null, true, COLLECTED)), "both independent marked loads survived the move");
            test.expect(PackedCart.pickup(world, to, bag) == RECOVERED && stock.equals(bag.getItemStack((short) 0))
                && !rail(46).occupied(), "an empty cart returns the marked frame without a wrapper");
            var broken = new ItemStack(PackedCart.ID).withMetadata("KineticCartV1", Codec.STRING, "not a kit");
            test.expect(broken.equals(use(46, broken, false, PACK_INVALID)) && !rail(46).occupied(), "an invalid kit cannot create or replace a frame");
        });
    }

    private void outlet() {
        var iron = new ItemStack("Ingredient_Bar_Iron", 5).withMetadata("CartLot", Codec.INTEGER, 136);
        var bag = new SimpleItemContainer((short) 1);
        test.step(440, () -> {
            for (int k = 1; k <= 2; k++) test.place(x + 60, y - 1, z + k, "Rock_Stone", Direction.UP);
            test.expect(Blocks.place(world, x + 60, y, z + 1, Controls.DISPENSER, SignalPlacement.along(0, -1))
                && Blocks.place(world, x + 60, y, z + 2, "Signals_Lever", SignalPlacement.along(0, 1)), "lay a powered cart outlet");
            use(5, cart(137), true, PARKED);
            use(5, iron, false, LOADED);
            use(60, cart(138), true, PARKED);
        });
        test.step(454, () -> {
            var port = ItemLookup.find(world, x + 60, y, z + 1, Direction.UP);
            test.expect(PackedCart.pickup(world, BlockPos.pack(x + 5, y, z), bag) == PACKED
                && "program1".equals(ControlInteraction.adjust(world, BlockPos.pack(x + 60, y, z + 1), true))
                && port != null && com.hytaleinfinite.api.item.Containers.move(bag, (short) 0, port, 1) == 1
                && bag.isEmpty() && LeverInteraction.use(world, x + 60, y, z + 2), "try a loaded kit in a real dispenser");
        });
        test.step(477, () -> {
            var d = Controls.at(world, BlockPos.pack(x + 60, y, z + 1));
            test.expect(d != null && d.contents().size() == 1 && cart(138).equals(rail(60).frame()) && !rail(60).coupled(),
                "the dispenser will not couple or overwrite an existing cart");
            use(60, null, true, RECOVERED);
            LeverInteraction.use(world, x + 60, y, z + 2);
        });
        test.step(493, () -> LeverInteraction.use(world, x + 60, y, z + 2));
        test.step(524, () -> {
            var d = Controls.at(world, BlockPos.pack(x + 60, y, z + 1));
            test.expect(d != null && d.contents().isEmpty() && rail(60).parked() && cart(137).equals(rail(60).frame())
                && iron.equals(rail(60).cargo()), "the second rising edge restores exactly one paid, parked cart");
            if (rail(60).occupied()) {
                use(60, null, true, COLLECTED);
                use(60, null, true, RECOVERED);
            }
            for (int k = 2; k >= 1; k--) for (int j = 0; j >= -1; j--)
                Blocks.place(world, x + 60, y + j, z + k, "air", RotationTuple.NONE);
        });
    }

    private void onboardFuel() {
        var fuel = new ItemStack("Ingredient_Charcoal", 3);
        var freight = new ItemStack("Ingredient_Stick", 4);
        test.step(539, () -> {
            use(8, new ItemStack(CartWorks.CHEST), true, PARKED);
            use(10, new ItemStack(Railways.WAGON), true, PARKED);
            use(8, fuel, false, LOADED);
            use(10, freight, false, LOADED);
            test.expect(RailOrders.wrench(world, x + 10, y, z, true) == COUPLED, "attach a supply chest to an ordinary wagon");
        });
        test.step(556, () -> {
            test.expect(rail(9).cartSupplies().contains(fuel) && rail(10).fuelDistance() == 0,
                "a stopped service leaves fuel banked in the supply chest");
            use(10, null, false, RELEASED);
        });
        test.step(593, () -> {
            int i = front();
            test.expect(i > 10 && rail(i).fuelDistance() > 0 && freight.equals(rail(i).cargo())
                    && rail(i - 1).cartSupplies().equals(java.util.List.of(fuel.withQuantity(2))),
                "a train without a furnace burns one onboard charcoal and leaves burnable ordinary freight intact");
            if (i > 0 && !rail(i).parked()) use(i, null, false, PARKED);
        });
    }

    private int front() {
        for (int i = 76; i >= 0; i--) if (rail(i) != null && rail(i).frame() != null) return i;
        return -1;
    }
}
