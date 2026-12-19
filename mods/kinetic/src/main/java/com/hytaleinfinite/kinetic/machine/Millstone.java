package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "KineticMillstone": grinds what's put in it while it turns, the faster the faster it turns. It
 * takes one kind of thing at a time, and waits when it has no room for what it makes.
 */
public final class Millstone implements Component<ChunkStore>, ItemPorts.Station, BlockConfigSync.Configurable<Millstone> {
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
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), m -> m.input)
        .documentation("What it has to grind.")
        .add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), m -> m.output)
        .documentation("What it has ground.")
        .add()
        .append(new KeyedCodec<>("Progress", Codec.FLOAT), (m, v) -> m.progress = Float.isFinite(v) ? Math.max(0, v) : 0, m -> m.progress)
        .documentation("How far it's got with what it's grinding, in seconds of its recipe's time.")
        .add()
        .append(new KeyedCodec<>("Job", Codec.STRING), (m, v) -> m.job = v, m -> m.job)
        .documentation("The recipe owning any unfinished work.").add()
        .append(new KeyedCodec<>("Sample", Codec.STRING), (m, v) -> m.sample = v, m -> m.sample)
        .documentation("Optional ingredient selection for a shared feed.").add()
        .build();

    private String recipes = "Kinetic_Millstone";
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer(OUTPUT_SLOTS);
    private float progress;
    private String job = "";
    private String sample = "";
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
        Containers.copy(other.input, input);
        Containers.copy(other.output, output);
        progress = other.progress;
        job = other.job;
        sample = other.sample;
    }

    @Override
    public void copySettingsFrom(@Nonnull Millstone template) {
        recipes = template.recipes;
    }

    /** Whether it can grind a thing, however many of it that takes. */
    public boolean grinds(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (sample.isEmpty() || sample.equals(stack.getItemId()))
            && MachineRecipes.find(recipes, stack) != null;
    }

    public String sample() {
        return sample;
    }

    boolean select(@Nullable ItemStack stack) {
        if (!ItemStack.isEmpty(stack) && MachineRecipes.find(recipes, stack) == null) return false;
        sample = ItemStack.isEmpty(stack) ? "" : stack.getItemId();
        return true;
    }

    @Nullable
    ItemStack input() {
        return input.getItemStack((short) 0);
    }

    double fraction() {
        return grinding != null && grinding.getTimeSeconds() > 0 ? Math.clamp(progress / grinding.getTimeSeconds(), 0, 1) : 0;
    }

    /**
     * Grinds for {@code seconds}, turning at {@code rpm}. Returns whether it's at work: it isn't
     * when it's still, has too little to grind, or has no room for what it would make.
     */
    public boolean grind(float rpm, float seconds) {
        ItemStack stack = input.getItemStack((short) 0);
        CraftingRecipe recipe = MachineRecipes.find(recipes, stack);
        if (recipe == null || stack.getQuantity() < needed(recipe)) {
            grinding = null;
            progress = 0;
            job = "";
            full = false;
            return false;
        }
        if (rpm <= 0) {
            return false;
        }
        if (grinding != recipe) {
            if (!job.isEmpty() && !job.equals(recipe.getId())) progress = 0;
            job = recipe.getId();
            // Reserve the largest possible yield. Only roll once, after the mill has finished.
            full = !Containers.fits(output, MachineRecipes.possible(recipe));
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
        full = !Containers.fits(output, MachineRecipes.possible(recipe));
        if (full) {
            progress = time;
            return false;
        }
        List<ItemStack> made = MachineRecipes.made(recipe, ThreadLocalRandom.current());
        if (!input.removeItemStackFromSlot((short) 0, needed(recipe)).succeeded()) return false;
        if (!made.isEmpty()) output.addItemStacks(made);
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
        if (!output.isEmpty() || !orInput) return takeAll(output);
        grinding = null;
        progress = 0;
        job = "";
        return takeAll(input);
    }

    private static List<ItemStack> takeAll(SimpleItemContainer container) {
        List<ItemStack> items = Containers.stacks(container);
        container.clear();
        return items;
    }

    /** All it holds. */
    @Nonnull
    public List<ItemStack> contents() {
        List<ItemStack> items = Containers.stacks(input);
        items.addAll(Containers.stacks(output));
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
        for (ItemStack made : Containers.stacks(output)) {
            lines.add("Ground: " + Format.items(made));
        }
        if (!sample.isEmpty()) lines.add("Feed only · " + sample.replace('_', ' ') + " · crouch + F empty to clear");
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Millstone(this);
    }
}
