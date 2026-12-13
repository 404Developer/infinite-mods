package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/** A rear-driven tree saw, or a through-driven table carrying one job past the blade. */
public final class Saw implements Component<ChunkStore> {
    public static final String ID = "KineticSaw";
    static final String RECIPES = "Kinetic_Mechanical_Saw";
    static final int EXIT = 20;
    public static final BuilderCodec<Saw> CODEC = BuilderCodec.builder(Saw.class, Saw::new)
        .append(new KeyedCodec<>("Load", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.load), s -> s.load)
        .documentation("The incoming item, or the products travelling off the table.").add()
        .append(new KeyedCodec<>("Cut", Codec.BOOLEAN), (s, v) -> s.cut = v, s -> s.cut)
        .documentation("Whether the blade has already processed the item.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (s, v) -> s.remaining = v, s -> s.remaining)
        .documentation("Steps to the blade or the discharge edge.").add()
        .build();

    final Drill drive = new Drill();
    final SimpleItemContainer load = new SimpleItemContainer((short) 9);
    private final ContainerPort products = new ContainerPort(List.of(), List.of(load));
    boolean cut;
    int remaining;

    public Saw() {}

    @Override
    public Saw clone() {
        Saw copy = new Saw();
        Containers.copy(load, copy.load);
        copy.cut = cut;
        copy.remaining = remaining;
        return copy;
    }

    public List<ItemStack> contents() {
        return Containers.stacks(load);
    }

    @Nullable
    ItemStack first() {
        for (short i = 0; i < load.getCapacity(); i++) {
            ItemStack item = load.getItemStack(i);
            if (!ItemStack.isEmpty(item)) {
                return item;
            }
        }
        return null;
    }

    @Nullable
    private static CraftingRecipe singleCut(@Nullable ItemStack item) {
        CraftingRecipe recipe = MachineRecipes.find(RECIPES, item);
        return recipe != null && recipe.getInput()[0].getQuantity() == 1 ? recipe : null;
    }

    private static int duration(ItemStack item) {
        CraftingRecipe recipe = singleCut(item);
        return recipe == null ? 10 : Math.max(1, Math.round(recipe.getTimeSeconds() * 20));
    }

    int insert(ItemStack stack, boolean simulate) {
        if (!load.isEmpty() || ItemStack.isEmpty(stack)) {
            return 0;
        }
        if (!simulate) {
            load.setItemStackForSlot((short) 0, stack.withQuantity(1), false);
            remaining = duration(stack);
            cut = false;
        }
        return 1;
    }

    ContainerPort products() {
        return products;
    }

    /** From half a block before the centre to half a block beyond it. */
    double offset(ItemStack stack) {
        return cut ? .5 * (1 - remaining / (double) EXIT) : -.5 * remaining / duration(stack);
    }

    /** One twentieth of a second. Use integral time left on both sides of the cut. */
    boolean advance(float rpm) {
        remaining = Math.max(0, (int) (remaining - Math.clamp(rpm / 24, 1, 128)));
        if (cut || remaining >= 5) {
            return false;
        }
        CraftingRecipe recipe = singleCut(first());
        boolean processed = false;
        if (recipe != null) {
            List<ItemStack> result = MachineRecipes.made(recipe, ThreadLocalRandom.current());
            if (new SimpleItemContainer(load.getCapacity()).canAddItemStacks(result)) {
                load.clear();
                load.addItemStacks(result);
                processed = true;
            }
        }
        cut = true;
        remaining = EXIT;
        return processed;
    }
}
