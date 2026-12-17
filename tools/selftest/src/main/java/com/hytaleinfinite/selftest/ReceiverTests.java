package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

record ReceiverTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BLOCK = "Kinetic_Riveted_Casing";

    // Reuse the two idle presses after the redirect test.
    void schedule() {
        test.step(318, () -> {
            var items = List.of(new ItemStack("Ingredient_Bar_Iron", 7),
                new ItemStack("Ingredient_Bar_Copper", 3).withMetadata("Label", Codec.INTEGER, 417));
            var sealed = Parcel.seal(items, "Finishing");
            var accepted = new ArrayList<Long>();
            var previews = new ArrayList<Long>();
            long rear = BlockPos.pack(x + 10, y, z + 6);
            long front = BlockPos.pack(x + 8, y, z + 4);
            boolean[] ready = {false};
            var rule = ParcelHandlers.registerReceiver(BLOCK, (next, at, face, delivery, simulate) -> {
                if (next != world || !(at == rear && face == NORTH || at == front && face == SOUTH)
                    || !delivery.contents().equals(items) || !"Finishing".equals(delivery.destination())
                    || !delivery.product().isEmpty()) return false;
                if (simulate) previews.add(at);
                else if (ready[0]) accepted.add(at);
                return simulate || ready[0];
            });
            test.place(x + 10, y, z + 6, BLOCK, UP);
            test.place(x + 8, y, z + 4, BLOCK, UP);
            test.place(x + 8, y, z + 5, "Kinetic_Repackager", UP);
            var packer = ItemLookup.find(world, x + 10, y, z + 5, null);
            var redirect = ItemLookup.find(world, x + 8, y, z + 5, null);
            test.expect(packer != null && redirect != null && packer.insert(sealed, true) == 1
                && previews.equals(List.of(rear)) && accepted.isEmpty()
                && packer.insert(sealed, false) == 1 && redirect.insert(sealed, false) == 1,
                "a custom receiver previews a complete manifest without moving it");
            test.later(34, () -> {
                test.expect(accepted.isEmpty() && loaded(8).equals(List.of(sealed)) && loaded(10).equals(List.of(sealed)),
                    "a refusal at contact leaves both packages intact for retry");
                ready[0] = true;
            });
            test.later(64, () -> {
                test.expect(accepted.size() == 2 && accepted.contains(front) && accepted.contains(rear)
                    && loaded(8).isEmpty() && loaded(10).isEmpty(),
                    "both front and rear handlers take their exact marked contents once · " + accepted);
                rule.close();
                test.expect(ParcelHandlers.receiver(world, rear) == null, "the external receiver can be unregistered");
                Blocks.place(world, x + 8, y, z + 4, "air", UP);
            });
        });
    }

    private List<ItemStack> loaded(int i) {
        var press = Freight.at(world, x + i, y, z + 5);
        return press == null ? List.of(ItemStack.EMPTY) : press.contents();
    }
}
