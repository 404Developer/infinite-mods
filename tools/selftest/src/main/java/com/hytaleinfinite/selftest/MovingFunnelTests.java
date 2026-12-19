package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

record MovingFunnelTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack COPPER = new ItemStack("Ingredient_Bar_Copper", 7).withMetadata("Mine", Codec.INTEGER, 59);

    void schedule() {
        test.step(18, () -> {
            for (int i = 0; i < 6; i++) for (int j = -1; j <= 2; j++) test.place(x + i, y - 1, z + j, "Rock_Stone", UP);
            test.place(x, y, z + 2, ItemVault.BLOCK, UP);
            test.place(x, y, z + 1, "Rock_Stone", UP);
            test.expect(Blocks.place(world, x, y, z, "Kinetic_Filtered_Funnel", GatePlacement.towards(SOUTH)),
                "mount a funnel with a solid spacer between it and the vault");
            var gate = BeltGate.at(world, x, y, z);
            gate.amount(3);
            if (!gate.exact()) gate.toggleExact();
            gate.sample(0, COPPER);
            DroppedItems.drop(world, x + 1.4, y + .15, z + .25, new ItemStack("Ingredient_Stick", 4));
            DroppedItems.drop(world, x + 1.6, y + .15, z + .25, COPPER);
        });
        test.step(28, () -> {
            if (!test.expect(move(0), "the funnel and the separated cargo store move together")) return;
            var gate = BeltGate.at(world, x + 1, y, z);
            test.expect(gate != null && gate.exact() && gate.amount() == 3
                && COPPER.withQuantity(1).equals(gate.samples().getItemStack((short) 0)), "the travelling funnel keeps its sample and exact count");
            test.expect(contents(1).equals(List.of(COPPER.withQuantity(3))) && count(1, COPPER.getItemId()) == 4
                && count(1, "Ingredient_Stick") == 4, "one filtered batch reaches the distant vault without taking the wrong drop");
            // The next cell is inside native item merge range. Recover and verify the first remainder
            // before introducing a separate short stack with identical metadata.
            var first = recover(1);
            test.expect(first.contains(COPPER.withQuantity(4)) && first.contains(new ItemStack("Ingredient_Stick", 4))
                && first.size() == 2, "recover only four marked bars and four sticks from the first pass · " + first);
            DroppedItems.drop(world, x + 2.5, y + .15, z + .25, COPPER.withQuantity(2));
        });
        test.step(38, () -> {
            if (!test.expect(move(1), "pass over a short batch")) return;
            var stored = contents(2);
            var shortStack = recover(2);
            test.expect(stored.equals(List.of(COPPER.withQuantity(3))) && shortStack.equals(List.of(COPPER.withQuantity(2))),
                "too few items stay on the ground · cargo " + stored + " · floor " + shortStack);
            var gate = BeltGate.at(world, x + 2, y, z);
            gate.cycleFlow();
            test.place(x + 3, y, z, "Rock_Stone", UP);
            test.expect(!move(2) && contents(2).equals(List.of(COPPER.withQuantity(3))), "a blocked stroke pays nothing out");
            test.place(x + 3, y, z, "air", UP);
            test.place(x + 3, y, z - 1, "Rock_Stone", UP);
            test.expect(move(2) && contents(3).equals(List.of(COPPER.withQuantity(3))), "a sealed outlet leaves the batch on the carriage");
            test.expect(move(3) && contents(4).isEmpty(), "one successful feed takes the exact batch from shared storage");
        });
        test.step(46, () -> {
            int found = count(4, COPPER.getItemId());
            test.expect(found == 3, "one marked batch drops outside the lip at the arrival cell · " + found);
            DroppedItems.collect(world, new Vector3d(x - 1, y - 1, z - 1), new Vector3d(x + 7, y + 2, z + 3),
                ContainerPort.of(new SimpleItemContainer((short) 10)));
            test.place(x + 4, y, z, "air", UP);
            test.expect(Blocks.place(world, x + 4, y, z, "Kinetic_Funnel", GatePlacement.towards(SOUTH)),
                "change to a plain collecting funnel");
            DroppedItems.drop(world, x + 5.3, y + .15, z + .25, COPPER);
            DroppedItems.drop(world, x + 5.6, y + .15, z + .25, new ItemStack("Ingredient_Stick", 4));
        });
        test.step(57, () -> {
            var sticks = new ItemStack("Ingredient_Stick", 4);
            test.expect(move(4) && contents(5).size() == 2 && contents(5).containsAll(List.of(COPPER, sticks))
                && recover(5).isEmpty(), "a plain moving mouth gathers both whole stacks on one step");
            for (int i = 0; i < 6; i++) for (int j = -1; j <= 2; j++)
                for (int h = y; h >= y - 1; h--) Blocks.place(world, x + i, h, z + j, "air", UP);
        });
    }

    private List<ItemStack> recover(int i) {
        var low = new Vector3d(x + i, y - .25, z - .5);
        var recovered = new SimpleItemContainer((short) 4);
        DroppedItems.collect(world, low, new Vector3d(low).add(1, 1.75, 1.5), ContainerPort.of(recovered));
        return Containers.stacks(recovered);
    }

    private int count(int i, String id) {
        var low = new Vector3d(x + i, y - .25, z - .5);
        int total = 0;
        for (var ref : DroppedItems.within(world, low, new Vector3d(low).add(1, 1.75, 1.5))) {
            var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            if (item != null && item.getItemStack().getItemId().equals(id)) total += item.getItemStack().getQuantity();
        }
        return total;
    }

    private boolean move(int i) {
        var payload = new long[]{BlockPos.pack(x + i, y, z), BlockPos.pack(x + i, y, z + 1), BlockPos.pack(x + i, y, z + 2)};
        return WorkshopStep.run(world, payload, EAST, new LongOpenHashSet(), false, true).moved();
    }

    private List<ItemStack> contents(int i) {
        var slots = BlockMotion.storage(world, BlockPos.pack(x + i, y, z + 2));
        return slots == null ? List.of(ItemStack.EMPTY) : Containers.stacks(slots);
    }
}
