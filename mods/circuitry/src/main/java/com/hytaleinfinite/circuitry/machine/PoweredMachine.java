package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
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
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "CircuitryMachine": a machine that works by recipes, and needs energy to. It takes one kind of
 * thing at a time, and waits while it has too little energy, or no room for what it makes.
 */
public final class PoweredMachine implements Component<ChunkStore>, EnergyStorage, ItemPorts, BlockConfigSync.Configurable<PoweredMachine> {
    public static final String ID = "CircuitryMachine";

    public static final BuilderCodec<PoweredMachine> CODEC = BuilderCodec.builder(PoweredMachine.class, PoweredMachine::new)
        .documentation("Uses energy to make things by recipes.")
        .append(new KeyedCodec<>("Recipes", Codec.STRING), (m, v) -> m.recipes = v, m -> m.recipes)
        .documentation("The machine whose recipes it follows: those with a bench requirement of this id.")
        .add()
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (m, v) -> m.speed = v, m -> m.speed)
        .documentation("How many times as fast as the recipes say it works.")
        .add()
        .append(new KeyedCodec<>("EnergyPerTick", Codec.LONG), (m, v) -> m.energyPerTick = v, m -> m.energyPerTick)
        .documentation("Energy it uses each tick while it works.")
        .add()
        .append(new KeyedCodec<>("OutputSlots", Codec.INTEGER), (m, v) -> m.outputSlots = v, m -> m.outputSlots)
        .documentation("How many slots it has for what it makes: up to " + PoweredMachine.OUTPUTS + ".")
        .add()
        .append(new KeyedCodec<>("Packs", Codec.STRING), (m, v) -> m.packs = v, m -> m.packs)
        .documentation("The bench by whose recipes it packs what it has made, as soon as there's enough of it: small heaps of dust into big ones, say. Empty for none.")
        .add()
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (m, v) -> m.capacity = v, m -> m.capacity)
        .documentation("Most energy it holds.")
        .add()
        .append(new KeyedCodec<>("MaxTransfer", Codec.LONG), (m, v) -> m.maxTransfer = v, m -> m.maxTransfer)
        .documentation("Most energy that goes in in one transfer.")
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, m -> m.energy)
        .documentation("Energy stored now.")
        .add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), m -> m.input)
        .documentation("What it has to work on.")
        .add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), m -> m.output)
        .documentation("What it has made.")
        .add()
        .append(new KeyedCodec<>("Progress", Codec.FLOAT), (m, v) -> m.progress = v, m -> m.progress)
        .documentation("How far it's got with what it's working on, in seconds.")
        .add()
        .build();

    /** How a machine is getting on. */
    public enum Status {
        /** It has nothing to work on. */
        IDLE,
        /** It has less of something than it works on at a time. */
        TOO_FEW,
        /** It has no room for what it would make. */
        FULL,
        /** It has too little energy. */
        NO_ENERGY,
        WORKING
    }

    /** The most slots a machine can have for what it makes. */
    private static final int OUTPUTS = 2;
    /** The least time it takes over anything, in seconds, whatever its recipe says: some say none. */
    private static final float LEAST_TIME = 1;
    /** Less time than this, in seconds, is none: it's only what's lost in adding up. */
    private static final float NO_TIME = 1e-3f;
    /** How long it looks at work after it last was, in ticks: one with too little energy works on and off. */
    private static final int LIT_TICKS = 30;

    private String recipes = "";
    private float speed = 1;
    private int outputSlots = 1;
    private String packs = "";
    private long energyPerTick = 32;
    private long capacity = 10_000;
    private long maxTransfer = 256;
    private long energy;
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer((short) OUTPUTS);
    private float progress;

    /** What it's making, once it has made sure there's room for it. */
    @Nullable
    private CraftingRecipe making;
    private Status status = Status.IDLE;
    /** Ticks since it loaded, the last of them that it worked on, and how much energy went in and was used on each. */
    private long ticks;
    private long worked = Long.MIN_VALUE / 2;
    private final EnergyRate in = new EnergyRate();
    private final EnergyRate used = new EnergyRate();

    public PoweredMachine() {
        input.setSlotFilter(FilterActionType.ADD, (short) 0, (action, container, slot, stack) -> takes(stack));
        for (short each = 0; each < OUTPUTS; each++) {
            output.setSlotFilter(FilterActionType.ADD, each, (action, container, slot, stack) -> slot < outputSlots);
        }
    }

    private PoweredMachine(PoweredMachine other) {
        this();
        copySettingsFrom(other);
        energy = other.energy;
        Containers.copy(other.input, input);
        Containers.copy(other.output, output);
        progress = other.progress;
    }

    @Override
    public void copySettingsFrom(@Nonnull PoweredMachine template) {
        recipes = template.recipes;
        speed = template.speed;
        outputSlots = template.outputSlots;
        packs = template.packs;
        energyPerTick = template.energyPerTick;
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energy = Math.min(energy, capacity);
    }

    /** Whether there's something it makes of this, however many of it that takes. */
    public boolean takes(@Nullable ItemStack stack) {
        return MachineRecipes.find(recipes, stack) != null;
    }

    /** Works for a tick of so many seconds, if it can: see {@link #status} for how that went. */
    void work(float seconds) {
        ticks++;
        ItemStack stack = input.getItemStack((short) 0);
        CraftingRecipe recipe = MachineRecipes.find(recipes, stack);
        if (recipe == null || stack.getQuantity() < needed(recipe)) {
            status = recipe == null ? Status.IDLE : Status.TOO_FEW;
            making = null;
            progress = 0;
            return;
        }
        if (making != recipe) {
            if (making != null) {
                progress = 0; // Something else was put in.
            }
            if (!hasRoomFor(recipe)) {
                status = Status.FULL;
                return;
            }
            making = recipe;
        }
        if (energy < energyPerTick) {
            status = Status.NO_ENERGY;
            return;
        }
        status = Status.WORKING;
        energy -= energyPerTick;
        used.add(ticks, energyPerTick);
        worked = ticks;
        progress += seconds;
        if (progress < time(recipe) - NO_TIME) {
            return;
        }
        if (hasRoomFor(recipe)) {
            input.removeItemStackFromSlot((short) 0, needed(recipe));
            put(recipe);
            pack();
        }
        // The next one first makes sure of room again.
        making = null;
        progress = 0;
    }

    private static int needed(CraftingRecipe recipe) {
        return Math.max(1, recipe.getInput()[0].getQuantity());
    }

    private boolean hasRoomFor(CraftingRecipe recipe) {
        // Room for them all at once, and not for each by itself.
        SimpleItemContainer after = new SimpleItemContainer((short) outputSlots());
        Containers.copy(output, after);
        return CraftingManager.getOutputItemStacks(recipe).stream()
            .allMatch(made -> ItemStack.isEmpty(after.addItemStack(made, false, false, true).getRemainder()));
    }

    /** Puts what a recipe makes with what it has made before, once there's room for it. */
    private void put(CraftingRecipe recipe) {
        CraftingManager.getOutputItemStacks(recipe).forEach(made -> output.addItemStack(made, false, false, true));
    }

    /** Packs what it has made, if it's a machine that does. */
    private void pack() {
        for (short slot = 0; slot < outputSlots() && !packs.isEmpty(); slot++) {
            ItemStack made = output.getItemStack(slot);
            CraftingRecipe recipe = MachineRecipes.find(packs, made);
            while (recipe != null && !ItemStack.isEmpty(made) && made.getQuantity() >= needed(recipe) && hasRoomFor(recipe)) {
                output.removeItemStackFromSlot(slot, needed(recipe));
                put(recipe);
                made = output.getItemStack(slot);
            }
        }
    }

    /** How many slots it has for what it makes. */
    public int outputSlots() {
        return Math.max(1, Math.min(outputSlots, OUTPUTS));
    }

    /** How long it takes over a recipe, in seconds. */
    private float time(CraftingRecipe recipe) {
        return Math.max(LEAST_TIME, recipe.getTimeSeconds() / Math.max(0.01f, speed));
    }

    @Nonnull
    public Status status() {
        return status;
    }

    /** Whether it looks at work: whether it is, or was a moment ago. */
    public boolean isLit() {
        return ticks - worked <= LIT_TICKS;
    }

    /** How far it's got with what it's working on, from 0 to 1. */
    public float progressShare() {
        return making == null ? 0 : Math.min(1, progress / time(making));
    }

    /** How much longer that takes it, in seconds. */
    public float secondsLeft() {
        return making == null ? 0 : Math.max(0, time(making) - progress);
    }

    /** How many of what's put in it's worked on at a time; 0 if it has nothing to work on. */
    public int worksOn() {
        CraftingRecipe recipe = MachineRecipes.find(recipes, input.getItemStack((short) 0));
        return recipe == null ? 0 : needed(recipe);
    }

    /** What it has to work on, in its one slot. */
    @Nonnull
    public SimpleItemContainer input() {
        return input;
    }

    /** What it has made, in the first {@link #outputSlots} of its slots. */
    @Nonnull
    public SimpleItemContainer output() {
        return output;
    }

    /** Energy going in each tick, over the last second. */
    public float inPerTick() {
        return in.perTick(ticks);
    }

    /** Energy it uses each tick, over the last second. */
    public float usedPerTick() {
        return used.perTick(ticks);
    }

    /** Sets how much energy it holds, none of which counts as having gone in. */
    public void setEnergy(long amount) {
        energy = Math.max(0, Math.min(amount, capacity));
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(amount, Math.min(maxTransfer, capacity - energy)));
        if (!simulate) {
            energy += accepted;
            in.add(ticks, accepted);
        }
        return accepted;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        return 0;
    }

    @Override
    public long getAmount() {
        return energy;
    }

    @Override
    public long getCapacity() {
        return capacity;
    }

    @Override
    public boolean canExtract() {
        return false;
    }

    /** Any side takes what it works on, and gives what it has made. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(List.of(input), List.of(output));
    }

    /** All the items it holds. */
    @Nonnull
    public List<ItemStack> contents() {
        List<ItemStack> items = Containers.stacks(input);
        items.addAll(Containers.stacks(output));
        return items;
    }

    /** What the probe says of it. */
    void inspect(@Nonnull List<String> lines) {
        ItemStack stack = input.getItemStack((short) 0);
        String items = ItemStack.isEmpty(stack) ? "" : Format.items(stack);
        lines.add(switch (status) {
            case IDLE -> "Nothing to work on";
            case TOO_FEW -> "Holds: " + items + ", of the " + worksOn() + " it works on at a time";
            case FULL -> "Full, with more to work on: " + items;
            case NO_ENERGY -> "Needs energy, to work on: " + items;
            case WORKING -> "Working on: " + items + ", " + Math.round(100 * progressShare()) + "% through the next " + worksOn();
        });
        for (ItemStack made : Containers.stacks(output)) {
            lines.add("Made: " + Format.items(made));
        }
    }

    @Override
    public Component<ChunkStore> clone() {
        return new PoweredMachine(this);
    }
}
