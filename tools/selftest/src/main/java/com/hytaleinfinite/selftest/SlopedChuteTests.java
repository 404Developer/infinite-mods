package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two bends, a filtered receiver and a straight bypass underneath the first bend. */
record SlopedChuteTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STICK = "Ingredient_Stick";
    private static final String CHUTE = "Kinetic_Chute";

    int schedule() {
        test.step(0, () -> {
            for (int i = 1; i <= 8; i++) {
                for (int j = 1; j <= 8; j++) {
                    for (int h = 5; h >= 0; h--) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
        });
        test.step(5, this::build);
        test.step(10, this::start);
        test.step(62, this::full);
        test.step(85, this::interrupt);
        test.step(117, this::resume);
        test.step(176, this::finish);
        test.step(207, () -> test.expect(count(3, 2, 3, STICK) == 5,
            "straightening an incline hands the remaining load to the vertical chest"));
        return 208;
    }

    private ItemContainer chest(int i, int h, int j) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + h, z + j).getItemContainer();
    }

    private int count(int i, int h, int j, String id) {
        return Containers.stacks(chest(i, h, j)).stream().filter(a -> a.getItemId().equals(id))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private boolean aim(Direction side) {
        return Chutes.aim(world, x + 3, y + 3, z + 3, side);
    }

    private void build() {
        test.place(x + 3, y + 2, z + 3, CHEST, UP);
        test.place(x + 3, y + 3, z + 3, CHUTE, UP);
        test.place(x + 3, y + 4, z + 3, CHEST, UP);
        test.place(x + 4, y + 2, z + 3, CHUTE, UP);
        test.place(x + 4, y + 1, z + 4, "Kinetic_Smart_Chute", UP);
        test.place(x + 4, y, z + 4, CHEST, UP);
        test.place(x + 6, y + 2, z + 6, CHUTE, UP);
        test.place(x + 5, y + 1, z + 6, CHUTE, UP);
        test.place(x + 6, y + 1, z + 5, CHUTE, UP);
    }

    private void start() {
        test.expect(!aim(WEST) && aim(EAST) && Chutes.aim(world, x + 4, y + 2, z + 3, SOUTH),
            "chutes incline only toward lower receivers");
        test.expect(Chutes.aim(world, x + 6, y + 2, z + 6, NORTH)
            && "SlopeNorth".equals(Blocks.state(world, x + 6, y + 2, z + 6))
            && Chutes.aim(world, x + 6, y + 2, z + 6, WEST)
            && "SlopeWest".equals(Blocks.state(world, x + 6, y + 2, z + 6))
            && Chutes.aim(world, x + 6, y + 2, z + 6, UP)
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 6, y + 2, z + 6)),
            "the rim resets either direction to a vertical run");
        Chutes.at(world, x + 4, y + 1, z + 4).sample(new ItemStack(IRON, 1));
        var supplies = chest(3, 4, 3);
        supplies.addItemStack(new ItemStack(STICK, 5));
        supplies.addItemStack(new ItemStack(IRON, 24));
    }

    private void full() {
        test.expect(count(4, 0, 4, IRON) == 24 && count(3, 4, 3, STICK) == 5 && count(3, 2, 3, IRON) == 0,
            "two bends follow the receiving filter, keeping other goods upstairs");
        var out = chest(4, 0, 4);
        for (short i = 0; i < out.getCapacity(); i++) {
            out.setItemStackForSlot(i, new ItemStack(STICK, 1));
        }
        chest(3, 4, 3).addItemStack(new ItemStack(IRON, 9));
    }

    private void interrupt() {
        test.expect(count(3, 4, 3, IRON) == 9, "a full chest blocks extraction across both bends");
        var first = Chutes.at(world, x + 3, y + 3, z + 3);
        test.expect(first.port(UP).insert(new ItemStack(IRON, 3), false) == 3, "load the incline by its top port");
        test.place(x + 4, y + 3, z + 3, "Rock_Stone", UP);
        chest(4, 0, 4).clear();
    }

    private void resume() {
        var first = Chutes.at(world, x + 3, y + 3, z + 3);
        Chute saved = Chute.CODEC.decode(Chute.CODEC.encode(first, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.outlet() == EAST && saved.items() != null && saved.items().getQuantity() == 3
            && "Blocked".equals(Blocks.state(world, x + 3, y + 3, z + 3))
            && count(3, 4, 3, IRON) == 9 && count(3, 2, 3, IRON) == 0,
            "a blocked incline saves both its direction and the original load without spilling");
        test.place(x + 4, y + 3, z + 3, "air", UP);
    }

    private void finish() {
        test.expect(count(4, 0, 4, IRON) == 12 && count(3, 4, 3, IRON) == 0
            && count(3, 4, 3, STICK) == 5 && count(3, 2, 3, IRON) == 0,
            "unblocking the incline delivers the exact two loads");
        test.expect(aim(EAST) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 3, y + 3, z + 3)),
            "wrenching the same side restores straight delivery");
    }
}
