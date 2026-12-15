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
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidAttachments;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "CircuitryMachine": a machine that waits for the ingredients of a recipe, energy to run it
 * and room for all its products together.
 */
public final class PoweredMachine implements Component<ChunkStore>, EnergyStorage, ItemPorts, FluidPorts, BlockConfigSync.Configurable<PoweredMachine> {
    public static final String ID = "CircuitryMachine";
    public static final String CENTRIFUGE = "Circuitry_Centrifuge";
    public static final String WASHING = "Circuitry_Washing";

    public static final BuilderCodec<PoweredMachine> CODEC = BuilderCodec.builder(PoweredMachine.class, PoweredMachine::new)
        .documentation("Uses energy to make things by recipes.")
        .append(new KeyedCodec<>("Recipes", Codec.STRING), (m, v) -> m.recipes = v, m -> m.recipes)
        .documentation("The machine whose recipes it follows: those with a bench requirement of this id.")
        .add()
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (m, v) -> m.speed = v, m -> m.speed)
        .documentation("How many times as fast as the recipes say it works.")
        .add()
        .append(new KeyedCodec<>("MinimumTime", Codec.FLOAT), (m, v) -> m.minimumTime = v, m -> m.minimumTime)
        .documentation("Shortest job in seconds, including for recipes with no time. Defaults to one second.")
        .add()
        .append(new KeyedCodec<>("LongCycle", Codec.FLOAT), (m, v) -> m.longCycle = v, m -> m.longCycle)
        .documentation("Time in seconds from which to use the longer WorkingLong animation and sound. Zero for a single cycle.")
        .add()
        .append(new KeyedCodec<>("EnergyPerTick", Codec.LONG), (m, v) -> m.energyPerTick = v, m -> m.energyPerTick)
        .documentation("Energy it uses each tick while it works.")
        .add()
        .append(new KeyedCodec<>("InputSlots", Codec.INTEGER), (m, v) -> m.inputSlots = v, m -> m.inputSlots)
        .documentation("How many slots it takes ingredients from, up to four. With several, order doesn't matter.")
        .add()
        .append(new KeyedCodec<>("OutputSlots", Codec.INTEGER), (m, v) -> m.outputSlots = v, m -> m.outputSlots)
        .documentation("How many slots it has for what it makes: up to " + PoweredMachine.OUTPUTS + ".")
        .add()
        .append(new KeyedCodec<>("Packs", Codec.STRING), (m, v) -> m.packs = v, m -> m.packs)
        .documentation("The bench for combining pieces from the second output into the first once per job. Empty for none.")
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
        .append(new KeyedCodec<>("ProgressRecipe", Codec.STRING), (m, v) -> m.progressRecipe = v, m -> m.progressRecipe)
        .documentation("Which recipe the saved work belongs to.")
        .add()
        .append(new KeyedCodec<>("Separated", FluidStore.CODEC),
            (m, v) -> m.separated.set(v.fluid(), v.amount()), m -> m.separated)
        .documentation("Uncollected centrifuge products. Only an outlet can drain this tank.").add()
        .append(new KeyedCodec<>("WashOnly", Codec.BOOLEAN), (m, v) -> m.washOnly = v, PoweredMachine::washOnly)
        .documentation("Hold concentrates for water instead of starting a dry batch.")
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
        /** A water recipe is waiting on a full bucket in its attachment. */
        NO_WATER,
        DRAIN_OUTPUT,
        PAUSED,
        WORKING
    }

    /** The most slots a machine can have for what it makes. */
    private static final int OUTPUTS = 3;
    /** A two by two tray at most. */
    private static final int INPUTS = 4;
    /** Less time than this, in seconds, is none: it's only what's lost in adding up. */
    private static final float NO_TIME = 1e-3f;
    /** How long it looks at work after it last was, in ticks: one with too little energy works on and off. */
    private static final int LIT_TICKS = 30;

    private String recipes = "";
    private float speed = 1;
    private float minimumTime = 1;
    private float longCycle;
    private boolean longJob;
    private int litTicks = LIT_TICKS;
    private int inputSlots = 1;
    private int outputSlots = 1;
    private String packs = "";
    private long energyPerTick = 32;
    private long capacity = 10_000;
    private long maxTransfer = 256;
    private int speedModules;
    private int efficiencyModules;
    private int capacitors;
    private long energy;
    private final SimpleItemContainer input = new SimpleItemContainer((short) INPUTS);
    private final SimpleItemContainer output = new SimpleItemContainer((short) OUTPUTS);
    private float progress;
    private String progressRecipe = "";
    private boolean washOnly;
    private final FluidStore separated = new FluidStore(16_000);
    private boolean washing;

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
        for (short each = 0; each < INPUTS; each++) {
            input.setSlotFilter(FilterActionType.ADD, each, (action, container, slot, stack) -> slot < inputSlots() && takes(stack));
        }
        for (short each = 0; each < OUTPUTS; each++) {
            output.setSlotFilter(FilterActionType.ADD, each, (action, container, slot, stack) -> slot < outputSlots());
        }
    }

    private PoweredMachine(PoweredMachine other) {
        this();
        copySettingsFrom(other);
        energy = other.energy;
        speedModules = other.speedModules;
        efficiencyModules = other.efficiencyModules;
        capacitors = other.capacitors;
        Containers.copy(other.input, input);
        Containers.copy(other.output, output);
        progress = other.progress;
        progressRecipe = other.progressRecipe;
        washOnly = other.washOnly;
        separated.set(other.separated.fluid(), other.separated.amount());
    }

    @Override
    public void copySettingsFrom(@Nonnull PoweredMachine template) {
        recipes = template.recipes;
        speed = template.speed;
        minimumTime = template.minimumTime;
        longCycle = template.longCycle;
        inputSlots = template.inputSlots;
        outputSlots = template.outputSlots;
        packs = template.packs;
        energyPerTick = template.energyPerTick;
        capacity = template.capacity;
        maxTransfer = template.maxTransfer;
        energy = Math.min(energy, portableCapacity());
    }

    // Derived from the installed modules before work begins. Never persist a neighbour's bonus.
    void clearModules() {
        speedModules = efficiencyModules = capacitors = 0;
    }

    boolean fit(MachineModule.Kind kind) {
        if (speedModules + efficiencyModules + capacitors >= MachineModule.LIMIT) {
            return false;
        }
        switch (kind) {
            case SPEED -> speedModules++;
            case EFFICIENCY -> efficiencyModules++;
            case CAPACITOR -> capacitors++;
        }
        return true;
    }

    public int speedModules() { return speedModules; }
    public int efficiencyModules() { return efficiencyModules; }
    public int capacitors() { return capacitors; }

    /** Work is measured in ordinary, unboosted seconds, so fitting a module never jumps progress. */
    public float speedFactor() {
        return 1 + speedModules * .5f;
    }

    /** Net speed modules add a fifth to the cost per job. Net efficiency divides it instead. */
    public long workCost() {
        if (speedModules == 0 && efficiencyModules == 0) {
            return energyPerTick;
        }
        int balance = speedModules - efficiencyModules;
        long cost = energyPerTick * (2 + speedModules) * (5 + Math.max(0, balance));
        return Math.max(1L, cost / (2 * (5 + Math.max(0, -balance))));
    }

    public long fittedCapacity() {
        return capacity + capacitors * MachineModule.EXTRA_CAPACITY;
    }

    public long portableCapacity() {
        return capacity + MachineModule.LIMIT * MachineModule.EXTRA_CAPACITY;
    }

    /** Whether there's something it makes of this, however many of it that takes. */
    public boolean takes(@Nullable ItemStack stack) {
        if (inputSlots() == 1) {
            return MachineRecipes.find(washOnly() ? WASHING : recipes, stack) != null
                || isCentrifuge() && MachineRecipes.find(WASHING, stack) != null;
        }
        return !ItemStack.isEmpty(stack) && MachineRecipes.of(recipes).stream()
            .flatMap(r -> MachineRecipes.ingredients(r).stream())
            .anyMatch(i -> CraftingManager.matches(i.clone(1), stack));
    }

    public int inputSlots() {
        return Math.clamp(inputSlots, 1, INPUTS);
    }

    public boolean isCentrifuge() {
        return CENTRIFUGE.equals(recipes);
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return isCentrifuge() ? separated.output() : null;
    }

    public String outlet() {
        return separated.amount() == 0 ? "" : FluidContainers.name(separated.fluid()) + " " + Format.number(separated.amount()) + " mB";
    }

    /** The item recipe accounts for solids and the original empty container. */
    private record Separation(String fluid, int amount) {
        boolean fits(FluidStore port) {
            return port.insert(fluid, amount, true) == amount;
        }
    }

    private static final java.util.Map<String, Separation> SEPARATIONS = java.util.Map.ofEntries(
        java.util.Map.entry("Circuitry_Separation_Shale", new Separation("CrudeOil", 250)),
        java.util.Map.entry("Circuitry_Separation_Broken_Shale", new Separation("CrudeOil", 250)),
        java.util.Map.entry("Circuitry_Separation_Corn", new Separation("Biofuel", 250)),
        java.util.Map.entry("Circuitry_Industry_Biofuel", new Separation("Biofuel", 400)),
        java.util.Map.entry("Circuitry_Separation_Hay", new Separation("Biofuel", 750)),
        java.util.Map.entry("Circuitry_Separation_Dough", new Separation("Biofuel", 1000)),
        java.util.Map.entry("Circuitry_Separation_Tar", new Separation("HeavyOil", 750)),
        java.util.Map.entry("Circuitry_Separation_Resin", new Separation("Diesel", 500)),
        java.util.Map.entry("Circuitry_Separation_Solids", new Separation("Naphtha", 500)),
        java.util.Map.entry("Circuitry_Separation_Polymer", new Separation("Water", 500)),
        java.util.Map.entry("Circuitry_Separation_Condensate", new Separation("Water", 1000))
    );

    public boolean washOnly() {
        return isCentrifuge() && washOnly;
    }

    public void toggleWashOnly() {
        if (isCentrifuge()) {
            washOnly = !washOnly;
        }
    }

    public boolean washing() {
        return making != null && washing;
    }

    /** A matching recipe and the exact amounts to remove from its slots when the work finishes. */
    private record Batch(CraftingRecipe recipe, int[] amounts, boolean wash) {}

    private boolean inProgress(@Nullable CraftingRecipe recipe) {
        return progress > 0 && recipe != null && progressRecipe.equals(recipe.getId());
    }

    @Nullable
    private Batch batch(boolean hasWater) {
        if (inputSlots() == 1) {
            ItemStack stack = input.getItemStack((short) 0);
            CraftingRecipe recipe = MachineRecipes.find(recipes, stack);
            boolean wash = false;
            // Only pick a new route between batches. Keep paid work across mode changes and reloads.
            if (isCentrifuge() && !inProgress(recipe)) {
                CraftingRecipe wet = MachineRecipes.find(WASHING, stack);
                if (washOnly || inProgress(wet) || wet != null && (hasWater || recipe == null)) {
                    recipe = wet;
                    wash = true;
                }
            }
            if (recipe == null || stack.getQuantity() < needed(recipe)) {
                status = recipe == null ? Status.IDLE : Status.TOO_FEW;
                return null;
            }
            return new Batch(recipe, new int[] {needed(recipe)}, wash);
        }

        if (input.isEmpty()) {
            status = Status.IDLE;
            return null;
        }
        List<ItemStack> held = new ArrayList<>(inputSlots());
        for (short i = 0; i < inputSlots(); i++) {
            held.add(input.getItemStack(i));
        }
        // Finish a job already in progress even if another ingredient has just arrived.
        List<CraftingRecipe> available = MachineRecipes.of(recipes);
        if (making != null && available.contains(making)) {
            int[] amounts = MachineRecipes.take(MachineRecipes.ingredients(making), held);
            if (amounts != null) {
                return new Batch(making, amounts, false);
            }
        }
        for (CraftingRecipe recipe : available) {
            var ingredients = MachineRecipes.ingredients(recipe);
            if (ingredients.isEmpty()) {
                continue;
            }
            int[] amounts = MachineRecipes.take(ingredients, held);
            if (amounts != null) {
                return new Batch(recipe, amounts, false);
            }
        }
        status = Status.TOO_FEW;
        return null;
    }

    /** Stop both the drive and the work clock, retaining the current batch and its progress. */
    void pause() {
        ticks++;
        status = Status.PAUSED;
        worked = Long.MIN_VALUE / 2;
    }

    /** Works for a tick of so many seconds, if it can: see {@link #status} for how that went. */
    void work(float seconds, @Nullable FluidAttachments.Feed feed) {
        ticks++;
        boolean hasWater = feed != null && feed.inlet().ready();
        Batch batch = batch(hasWater);
        if (batch == null) {
            making = null;
            progress = 0;
            progressRecipe = "";
            return;
        }
        CraftingRecipe recipe = batch.recipe;
        if (making != recipe) {
            if (!progressRecipe.isEmpty() && !progressRecipe.equals(recipe.getId())) {
                progress = 0; // Something else was put in.
            }
            making = null;
            if (!hasRoomFor(recipe)) {
                status = Status.FULL;
                return;
            }
            making = recipe;
            washing = batch.wash;
            progressRecipe = recipe.getId();
        }
        if (batch.wash && !hasWater) {
            status = Status.NO_WATER;
            worked = Long.MIN_VALUE / 2;
            return;
        }
        Separation liquid = isCentrifuge() ? SEPARATIONS.get(recipe.getId()) : null;
        if (liquid != null && !liquid.fits(separated)) {
            status = Status.DRAIN_OUTPUT;
            worked = Long.MIN_VALUE / 2;
            return;
        }
        long cost = workCost();
        if (energy < cost) {
            status = Status.NO_ENERGY;
            return;
        }
        // Verify space again before spending the bucket and the last tick of energy.
        float advance = seconds * speedFactor();
        boolean finishing = progress + advance >= time(recipe) - NO_TIME;
        if (finishing && !hasRoomFor(recipe)) {
            status = Status.FULL;
            return;
        }
        if (finishing && batch.wash && (feed == null || !feed.spendBucket())) {
            status = Status.NO_WATER;
            return;
        }
        status = Status.WORKING;
        longJob = longCycle > 0 && time(recipe) >= longCycle - NO_TIME;
        // The two-speed machines coast for three quarters of a second.
        litTicks = longCycle > 0 ? Math.round(.75f / seconds) : LIT_TICKS;
        energy -= cost;
        used.add(ticks, cost);
        worked = ticks;
        progress += advance;
        if (!finishing) {
            return;
        }
        for (short i = 0; i < batch.amounts.length; i++) {
            if (batch.amounts[i] > 0) {
                input.removeItemStackFromSlot(i, batch.amounts[i]);
            }
        }
        put(recipe);
        if (liquid != null) {
            separated.insert(liquid.fluid(), liquid.amount(), false);
        }
        pack();
        // The next one first makes sure of room again.
        making = null;
        progress = 0;
        progressRecipe = "";
    }

    private static int needed(CraftingRecipe recipe) {
        return Math.max(1, recipe.getInput()[0].getQuantity());
    }

    private boolean hasRoomFor(CraftingRecipe recipe) {
        return preview(recipe, outputSlots()) != null;
    }

    /** Try all products together on a copy of the first few output slots. */
    @Nullable
    private SimpleItemContainer preview(CraftingRecipe recipe, int slots) {
        SimpleItemContainer after = new SimpleItemContainer((short) slots);
        Containers.copy(output, after);
        for (ItemStack made : CraftingManager.getOutputItemStacks(recipe)) {
            if (!ItemStack.isEmpty(after.addItemStack(made, false, false, true).getRemainder())) {
                return null;
            }
        }
        return after;
    }

    /** Puts what a recipe makes with what it has made before, once there's room for it. */
    private void put(CraftingRecipe recipe) {
        CraftingManager.getOutputItemStacks(recipe).forEach(made -> output.addItemStack(made, false, false, true));
    }

    /** Only the second output feeds the first. The third keeps accumulating the secondary metal. */
    private void pack() {
        if (packs.isEmpty() || outputSlots() < 2) {
            return;
        }
        ItemStack pieces = output.getItemStack((short) 1);
        CraftingRecipe recipe = MachineRecipes.find(packs, pieces);
        if (recipe == null || pieces.getQuantity() < needed(recipe)) {
            return;
        }
        SimpleItemContainer first = preview(recipe, 1);
        if (first != null && output.removeItemStackFromSlot((short) 1, needed(recipe)).succeeded()) {
            output.setItemStackForSlot((short) 0, first.getItemStack((short) 0));
        }
    }

    /** How many slots it has for what it makes. */
    public int outputSlots() {
        return Math.max(1, Math.min(outputSlots, OUTPUTS));
    }

    /** How long it takes over a recipe, in seconds. */
    private float time(CraftingRecipe recipe) {
        return Math.max(Math.max(0.01f, minimumTime), recipe.getTimeSeconds() / Math.max(0.01f, speed));
    }

    @Nonnull
    public Status status() {
        return status;
    }

    /** Whether it looks at work: whether it is, or was a moment ago. */
    public boolean isLit() {
        return ticks - worked <= litTicks;
    }

    String workingState() {
        return longJob ? "WorkingLong" : PoweredMachines.WORKING;
    }

    /** How far it's got with what it's working on, from 0 to 1. */
    public float progressShare() {
        return making == null ? 0 : Math.min(1, progress / time(making));
    }

    /** How much longer that takes it, in seconds. */
    public float secondsLeft() {
        return making == null ? 0 : Math.max(0, time(making) - progress) / speedFactor();
    }

    /** How many of what's put in it's worked on at a time; 0 if it has nothing to work on. */
    public int worksOn() {
        if (inputSlots() > 1) {
            return making == null ? 0 : MachineRecipes.ingredients(making).stream().mapToInt(i -> i.getQuantity()).sum();
        }
        CraftingRecipe recipe = making != null ? making
            : MachineRecipes.find(washOnly() ? WASHING : recipes, input.getItemStack((short) 0));
        if (recipe == null && isCentrifuge()) {
            recipe = MachineRecipes.find(WASHING, input.getItemStack((short) 0));
        }
        return recipe == null ? 0 : needed(recipe);
    }

    /** What it has to work on, in the first inputSlots() slots. */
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
        energy = Math.max(0, Math.min(amount, fittedCapacity()));
    }

    /** Keep a broken machine's full reserve while the player rebuilds its module rack. */
    public void restoreEnergy(long amount) {
        energy = Math.max(0, Math.min(amount, portableCapacity()));
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long limit = maxTransfer + capacitors * MachineModule.EXTRA_INPUT;
        long accepted = Math.max(0, Math.min(amount, Math.min(limit, fittedCapacity() - energy)));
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
        return Math.max(energy, fittedCapacity());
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
        String items = Containers.stacks(input).stream().map(Format::items).collect(Collectors.joining(", "));
        lines.add(switch (status) {
            case IDLE -> "Nothing to work on";
            case TOO_FEW -> inputSlots() > 1 ? "Waiting for matching ingredients. Holds " + items
                : "Holds: " + items + ", of the " + worksOn() + " it works on at a time";
            case FULL -> "Full, with more to work on: " + items;
            case PAUSED -> "Paused by a signal";
            case NO_ENERGY -> "Needs energy, to work on: " + items;
            case NO_WATER -> "Needs an attachment with 1,000 mB of water";
            case DRAIN_OUTPUT -> "Drain " + outlet() + " before processing another batch";
            case WORKING -> "Working on: " + items + ", " + Math.round(100 * progressShare()) + "% through the next " + worksOn();
        });
        if (isCentrifuge()) {
            lines.add(separated.amount() == 0 ? "Fluid output empty" : "Fluid output · " + outlet());
        }
        if (speedModules + efficiencyModules + capacitors > 0) {
            lines.add("Speed ×" + Format.number(speedFactor()) + " · " + Format.number(workCost()) + " E per tick");
            lines.add(speedModules + " speed · " + efficiencyModules + " efficiency · " + capacitors + " capacitors");
        }
        if (energy > fittedCapacity()) {
            lines.add("Charging paused until below " + Format.number(fittedCapacity()) + " E");
        }
        for (ItemStack made : Containers.stacks(output)) {
            lines.add("Made: " + Format.items(made));
        }
    }

    @Override
    public Component<ChunkStore> clone() {
        return new PoweredMachine(this);
    }
}
