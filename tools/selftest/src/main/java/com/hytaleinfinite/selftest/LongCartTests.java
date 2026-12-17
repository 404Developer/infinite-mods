package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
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
        test.step(365, this::clear);
        return 366;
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
        });
        test.step(177, () -> {
            test.expect(rail(10).fuelDistance() == 0 && rail(8).cartSupplies().contains(charcoal),
                "a stationary furnace leaves freight and fuel untouched");
            use(10, null, false, RELEASED);
        });
        test.step(226, () -> {
            int i = front();
            if (!test.expect(i > 10 && rail(i).fuelDistance() > 475 && rail(i).fuelDistance() < 512,
                "the furnace drew one charcoal from the other car at departure · front " + i
                + " · range " + (i > 0 ? rail(i).fuelDistance() : 0) + " · " + (i > 2 ? rail(i - 2).cartSupplies() : ""))) return;
            if (!rail(i).parked()) use(i, null, false, PARKED);
        });
        test.step(259, () -> {
            int i = front(), back = i - 2;
            if (!test.expect(i > 10 && rail(i).parked() && rail(back).cartSupplies().equals(java.util.List.of(copper, charcoal.withQuantity(3)))
                    && freight.equals(rail(back).cargo()),
                "only one item burned and the burnable station freight is intact")) return;
            test.expect(RailOrders.wrench(world, x + i - 1, y, z, true) == UNLINKED, "split the powered pair");
            test.expect(freight.equals(use(back, null, true, COLLECTED))
                && copper.equals(use(back, null, true, COLLECTED))
                && charcoal.withQuantity(3).equals(use(back, null, true, COLLECTED))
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
            test.expect(i > 12 && freight.withQuantity(9).equals(rail(i).cargo()) && rail(i).fuelDistance() > 300
                    && rail(i).fuelDistance() < 342, "a stick in the firebox gives its own fuel value and preserves marked leftovers · "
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

    private int front() {
        for (int i = 76; i >= 0; i--) if (rail(i) != null && rail(i).frame() != null) return i;
        return -1;
    }
}
