package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "KineticMillstone": grinds what's put in it while it turns, the faster the faster it turns. It
 * takes one kind of thing at a time, and waits when it has no room for what it makes.
 */
public final class Millstone implements Component<ChunkStore>, ItemPorts, BlockConfigSync.Configurable<Millstone> {
    public static final String ID = "KineticMillstone";
    /** How many stacks of what it has ground it holds. */
    public static final short OUTPUT_SLOTS = 9;
    /** The speed, in RPM, up to which grinding takes its recipe's time; at twice that it takes half. */
    public static final float BASE_RPM = 16;

    public static final BuilderCodec<Millstone> CODEC = BuilderCodec.builder(Millstone.class, Millstone::new)
        .documentation("Grinds items while it turns.")
        .append(new KeyedCodec<>("Recipes", Codec.STRING), (m, v) -> m.recipes = v, m -> m.recipes)
        .documentation("The machine whose recipes it follows: those with a bench requirement of this id.")
        .add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> copy(v, m.input), m -> m.input)
        .documentation("What it has to grind.")
        .add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> copy(v, m.output), m -> m.output)
        .documentation("What it has ground.")
        .add()
        .append(new KeyedCodec<>("Progress", Codec.FLOAT), (m, v) -> m.progress = v, m -> m.progress)
        .documentation("How far it's got with what it's grinding, in seconds of its recipe's time.")
        .add()
        .build();

    private String recipes = "Kinetic_Millstone";
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer(OUTPUT_SLOTS);
    private float progress;
    /** What it's grinding, once it has made sure there's room for what comes of it. */
    @Nullable
    private CraftingRecipe grinding;
    /** Whether it's held up for want of room, for the probe. */
    private boolean full;

    public Millstone() {
        input.setSlotFilter(FilterActionType.ADD, (short) 0, (action, container, slot, stack) -> grinds(stack));
    }

    private Millstone(Millstone other) {
        this();
        copySettingsFrom(other);
        copy(other.input, input);
        copy(other.output, output);
        progress = other.progress;
    }

    @Override
    public void copySettingsFrom(@Nonnull Millstone template) {
        recipes = template.recipes;
    }

    /** Whether it can grind a thing, however many of it that takes. */
    public boolean grinds(@Nullable ItemStack stack) {
        return MachineRecipes.find(recipes, stack) != null;
    }

    /**
     * Grinds for {@code seconds}, turning at {@code rpm}. Returns whether it's at work: it isn't
     * when it's still, has too little to grind, or has no room for what it would make.
     */
    boolean grind(float rpm, float seconds) {
        ItemStack stack = input.getItemStack((short) 0);
        CraftingRecipe recipe = MachineRecipes.find(recipes, stack);
        if (recipe == null || stack.getQuantity() < needed(recipe)) {
            grinding = null;
            progress = 0;
            full = false;
            return false;
        }
        if (rpm <= 0) {
            return false;
        }
        if (grinding != recipe) {
            if (grinding != null) {
                progress = 0; // Something else was put in.
            }
            full = !output.canAddItemStacks(CraftingManager.getOutputItemStacks(recipe));
            if (full) {
                return false;
            }
            grinding = recipe;
        }
        progress += Math.max(1, rpm / BASE_RPM) * seconds;
        float time = recipe.getTimeSeconds();
        if (progress < time) {
            return true;
        }
        List<ItemStack> made = CraftingManager.getOutputItemStacks(recipe);
        full = !output.canAddItemStacks(made);
        if (full) {
            progress = time;
            return false;
        }
        input.removeItemStackFromSlot((short) 0, needed(recipe));
        output.addItemStacks(made);
        // What's left of this tick goes into the next one, which first makes sure of room again.
        progress = Math.min(progress - time, time);
        grinding = null;
        return true;
    }

    private static int needed(CraftingRecipe recipe) {
        return Math.max(1, recipe.getInput()[0].getQuantity());
    }

    /** Whether more could be put in. */
    boolean hasRoom() {
        ItemStack stack = input.getItemStack((short) 0);
        return ItemStack.isEmpty(stack) || stack.getQuantity() < stack.getItem().getMaxStack();
    }

    /** Takes out all it has ground; or, if that's nothing and {@code orInput}, what it hasn't. */
    @Nonnull
    List<ItemStack> takeAll(boolean orInput) {
        return output.isEmpty() && orInput ? takeAll(input) : takeAll(output);
    }

    private static List<ItemStack> takeAll(SimpleItemContainer container) {
        List<ItemStack> items = held(container);
        container.clear();
        return items;
    }

    /** All it holds. */
    @Nonnull
    public List<ItemStack> contents() {
        List<ItemStack> items = held(input);
        items.addAll(held(output));
        return items;
    }

    private static List<ItemStack> held(ItemContainer container) {
        List<ItemStack> items = new ArrayList<>();
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            ItemStack stack = container.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) {
                items.add(stack);
            }
        }
        return items;
    }

    /** Any side takes what it grinds, and gives what it has ground. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(List.of(input), List.of(output));
    }

    /** What the probe says of it, turning at {@code rpm}. */
    void inspect(@Nonnull List<String> lines, float rpm) {
        ItemStack stack = input.getItemStack((short) 0);
        CraftingRecipe recipe = MachineRecipes.find(recipes, stack);
        if (recipe == null) {
            lines.add("Nothing to grind");
        } else if (stack.getQuantity() < needed(recipe)) {
            lines.add("Holds: " + Format.items(stack) + ", of the " + needed(recipe) + " it grinds at a time");
        } else {
            StringBuilder line = new StringBuilder(full ? "Full, with more to grind: " : rpm > 0 ? "Grinding: " : "To grind: ");
            line.append(Format.items(stack));
            float time = recipe.getTimeSeconds();
            if (!full && time > 0) {
                line.append(", ").append(Math.round(100 * Math.min(1, progress / time))).append("% through the next ").append(needed(recipe));
            }
            lines.add(line.toString());
        }
        for (ItemStack made : held(output)) {
            lines.add("Ground: " + Format.items(made));
        }
    }

    /** Puts one container's items in another's slots, as they are. */
    private static void copy(@Nullable ItemContainer from, SimpleItemContainer to) {
        for (short slot = 0; from != null && slot < Math.min(from.getCapacity(), to.getCapacity()); slot++) {
            ItemStack stack = from.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) {
                to.setItemStackForSlot(slot, stack, false);
            }
        }
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Millstone(this);
    }
}
