package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.transport.Transport;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Mix native transport, framed branches and lined ducts on the same functioning runs. */
final class ConduitTests {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String STICK = "Ingredient_Stick";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private boolean seen;

    ConduitTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void schedule() {
        test.step(3, this::build);
        test.step(12, this::start);
        for (int i = 13; i < 74; i++) test.step(i, () -> seen |= Transport.showing(world, x + 3, y, z));
        test.step(76, this::verify);
        test.step(100, this::closed);
        test.step(150, this::resumed);
    }

    private void build() {
        for (String base : List.of("Cable", "Advanced_Cable", "Ultimate_Cable", "Item_Pipe", "Fluid_Pipe")) {
            strip("Framed_" + base, base);
            strip(base + "_Duct", base);
        }
        strip("Glass_Item_Pipe", "Item_Pipe");
        for (int i = 0; i < 8; i++) for (int j = 0; j <= 14; j++) {
            if (Blocks.type(world, x + i, y, z + j) != BlockType.EMPTY) Blocks.place(world, x + i, y, z + j, "air", UP);
        }
        row(0, CHEST, "Circuitry_Framed_Item_Pipe", "Circuitry_Item_Pipe_Duct", "Circuitry_Glass_Item_Pipe", "Circuitry_Item_Pipe", CHEST);
        row(3, TANK, "Circuitry_Framed_Fluid_Pipe", "Circuitry_Fluid_Pipe_Duct", "Circuitry_Fluid_Pipe", TANK);
        int dz = 6;
        for (String id : List.of("Cable", "Advanced_Cable", "Ultimate_Cable")) {
            row(dz, "Circuitry_" + id, "Circuitry_Framed_" + id, "Circuitry_" + id + "_Duct");
            dz += 3;
        }
    }

    private void strip(String variant, String base) {
        var recipe = CraftingRecipe.getAssetMap().getAsset("Circuitry_Strip_" + variant);
        test.expect(recipe != null && recipe.getInput().length == 1 && recipe.getInput()[0].getQuantity() == 1
            && ("Circuitry_" + variant).equals(recipe.getInput()[0].getItemId())
            && recipe.getPrimaryOutput().getQuantity() == 1
            && ("Circuitry_" + base).equals(recipe.getPrimaryOutput().getItemId()),
            "recover one " + base + " by stripping a " + variant);
    }

    private void row(int dz, String... ids) {
        for (int i = 0; i < ids.length; i++) test.place(x + i, y, z + dz, ids[i], UP);
    }

    private void source(int count) {
        BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z).getItemContainer()
            .setItemStackForSlot((short) 0, new ItemStack(STICK, count));
        FluidLookup.find(world, x, y, z + 3, EAST).insert("Water", 2_000, false);
    }

    private void start() {
        source(12);
        for (int dz : new int[]{0, 3}) PipeInteraction.adjust(world, x + 1, y, z + dz, new BlockHit(WEST, -.5, 0, 0));
        test.expect(ItemPipe.at(world, x + 1, y, z).pulls(WEST) && FluidPipe.at(world, x + 1, y, z + 3).pulls(WEST),
            "both framed joints accept a wrench pull");
        var nets = EnergyNetworks.of(world);
        long[] tiers = {25_000, 100_000, 4_194_304};
        for (int i = 0; i < tiers.length; i++) {
            int row = z + 6 + 3 * i;
            var group = nets.network(x, y, row);
            var feed = EnergyLookup.find(world, x, y, row, WEST);
            var end = EnergyLookup.find(world, x + 2, y, row, EAST);
            test.expect(group != null && group == nets.network(x + 2, y, row) && group.size() == 3
                    && EnergyCable.of(Blocks.type(world, x + 2, y, row)).maxTransfer() == tiers[i]
                    && feed.insert(459, false) == 459 && end.getAmount() == 459, "shared cable graph for tier " + tiers[i]);
        }
    }

    private int count() {
        var items = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 5, y, z).getItemContainer();
        return Containers.stacks(items).stream().mapToInt(ItemStack::getQuantity).sum();
    }

    private int water() { return FluidLookup.find(world, x + 4, y, z + 3, WEST).amount(); }

    private void toggle() {
        for (int dz : new int[]{0, 3}) PipeInteraction.adjust(world, x + 2, y, z + dz, new BlockHit(EAST, .5, 0, 0));
    }

    private void verify() {
        test.expect(seen && !Transport.showing(world, x + 3, y, z) && count() == 12 && water() == 2_000,
            "show one visual sample, then clear it after real delivery, got " + count() + " items and " + water() + " mB");
        toggle();
        source(4);
    }

    private void closed() {
        test.expect(count() == 12 && water() == 2_000, "a closed duct face severs the route on both networks");
        toggle();
    }

    private void resumed() {
        test.expect(count() == 16 && water() == 4_000, "opening the duct resumes both routes, got " + count() + " and " + water());
    }
}
