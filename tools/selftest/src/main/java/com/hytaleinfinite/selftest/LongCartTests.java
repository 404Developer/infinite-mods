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
        test.step(169, this::clear);
        return 170;
    }

    private int front() {
        for (int i = 76; i >= 0; i--) if (rail(i) != null && rail(i).frame() != null) return i;
        return -1;
    }
}
