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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.CarriedPower;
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
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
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
public final class PoweredMachine implements Component<ChunkStore>, CarriedPower.Device, ItemPorts.Station, FluidPorts, BlockConfigSync.Configurable<PoweredMachine> {
    @Override public boolean advance(float seconds, boolean powered) {
        float before = progress;
        clearModules(0);
        if (powered) pause(true);
        else work(seconds, null);
        return before != progress || status == Status.WORKING;
    }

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
        .append(new KeyedCodec<>("ParallelWork", Codec.INTEGER), (m, v) -> m.parallelWork = Math.max(0, v), m -> m.parallelWork)
        .documentation("Extra batches worked on for the entire current cycle.").add()
        .append(new KeyedCodec<>("RecoveryWork", Codec.INTEGER), (m, v) -> m.recoveryWork = Math.max(0, v), m -> m.recoveryWork)
        .documentation("Extra pieces recovered throughout the current cycle.").add()
        .append(new KeyedCodec<>("Separated", FluidStore.CODEC),
            (m, v) -> m.separated.set(v.fluid(), v.amount()), m -> m.separated)
        .documentation("Uncollected centrifuge products. Only an outlet can drain this tank.").add()
        .append(new KeyedCodec<>("WashWater", Codec.INTEGER),
            (m, v) -> m.washWater.insert("Water", v, false), m -> m.washWater.amount())
        .documentation("Water delivered by a Fluid Module belongs to the centrifuge.").add()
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
    private int moduleCount;
    private int slotsUsed;
    private int speedModules;
    private int efficiencyModules;
    private int capacitors;
    private int yieldModules;
    private int processingModules;
    private int splicedModules;
    private int inventoryModules;
    private int fluidModules;
    private boolean controlled;
    private boolean gated;
    @Nullable
    private MachineModule.Control control;
    private boolean directPause;
    private long controlPos;
    private int moduleLimit = MachineModule.LIMIT;
    private int parallelWork;
    private int recoveryWork;
    private long energy;
    private final SimpleItemContainer input = new SimpleItemContainer((short) INPUTS);
    private final SimpleItemContainer output = new SimpleItemContainer((short) OUTPUTS);
    private float progress;
    private String progressRecipe = "";
    private boolean washOnly;
    private final FluidStore separated = new FluidStore(16_000);
    private final FluidAttachment washWater = new FluidAttachment();
    private boolean washing;

    /** What it's making, once it has made sure there's room for it. */
    @Nullable
    private CraftingRecipe making;
    // An incomplete Assembler order may wait indefinitely for a last fitting or joining part.
    @Nullable
    private Unmatched unmatched;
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
        moduleCount = other.moduleCount;
        slotsUsed = other.slotsUsed;
        speedModules = other.speedModules;
        efficiencyModules = other.efficiencyModules;
        capacitors = other.capacitors;
        yieldModules = other.yieldModules;
        processingModules = other.processingModules;
        splicedModules = other.splicedModules;
        inventoryModules = other.inventoryModules;
        controlled = other.controlled;
        gated = other.gated;
        control = other.control;
        controlPos = other.controlPos;
        fluidModules = other.fluidModules;
        moduleLimit = other.moduleLimit;
        parallelWork = other.parallelWork;
        recoveryWork = other.recoveryWork;
        Containers.copy(other.input, input);
        Containers.copy(other.output, output);
        progress = other.progress;
        progressRecipe = other.progressRecipe;
        washOnly = other.washOnly;
        separated.set(other.separated.fluid(), other.separated.amount());
        washWater.insert("Water", other.washWater.amount(), false);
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
    void clearModules(int bonusSlots) {
        moduleCount = slotsUsed = 0;
        speedModules = efficiencyModules = capacitors = 0;
        yieldModules = processingModules = splicedModules = inventoryModules = 0;
        fluidModules = 0;
        controlled = gated = false;
        control = null;
        moduleLimit = MachineModule.LIMIT + bonusSlots;
    }

    boolean accepts(MachineModule.Upgrade kind) {
        if (MachineModule.includes(kind, MachineModule.Extra.YIELD)) {
            return isCentrifuge() || recipes.equals("Circuitry_Pulverizer") || recipes.equals("Circuitry_Grinder");
        }
        if (kind == MachineModule.Extra.FLUID) {
            return isCentrifuge();
        }
        return !MachineModule.includes(kind, MachineModule.Extra.RANGE) && kind != MachineModule.Extra.HARVEST;
    }

    /** Reject the entire fitting when even one of its effects or slots is unavailable. */
    public boolean canFit(String id) {
        var kind = MachineModule.kind(id);
        return kind != null && hasRoom(kind);
    }

    boolean hasRoom(MachineModule.Upgrade kind) {
        return accepts(kind) && slotsUsed + kind.slots() <= moduleLimit
            && !(kind == MachineModule.Extra.CONTROL && controlled);
    }

    boolean fit(MachineModule.Upgrade kind) {
        if (!hasRoom(kind)) {
            return false;
        }
        moduleCount++;
        slotsUsed += kind.slots();
        if (Integer.bitCount(kind.effects()) > 1) splicedModules++;
        if (MachineModule.speed(kind)) speedModules++;
        if (MachineModule.efficiency(kind)) efficiencyModules++;
        if (MachineModule.capacitor(kind)) capacitors++;
        if (MachineModule.includes(kind, MachineModule.Extra.YIELD)) yieldModules++;
        if (MachineModule.includes(kind, MachineModule.Extra.PROCESSING)) processingModules++;
        if (kind == MachineModule.Extra.INVENTORY) inventoryModules++;
        if (kind == MachineModule.Extra.FLUID) fluidModules++;
        if (kind == MachineModule.Extra.CONTROL) controlled = true;
        return true;
    }

    public int moduleCount() { return moduleCount; }
    public int slotsUsed() { return slotsUsed; }
    public int moduleLimit() { return moduleLimit; }
    public int speedModules() { return speedModules; }
    public int efficiencyModules() { return efficiencyModules; }
    public int capacitors() { return capacitors; }
    public int yieldModules() { return yieldModules; }
    public int processingModules() { return processingModules; }
    public int splicedModules() { return splicedModules; }
    public int inventoryModules() { return inventoryModules; }
    public int fluidModules() { return fluidModules; }
    public int controlModules() { return controlled ? 1 : 0; }
    public boolean gated() { return gated; }

    /** Last settled setting of the fitted module. A direct pause takes precedence on the display. */
    @Nullable
    public MachineModule.Control control() { return control; }

    public boolean pausedBySignal() { return status == Status.PAUSED && directPause; }

    void control(long pos, boolean run, MachineModule.Control mode) {
        controlPos = pos;
        control = mode;
        gated = !run;
    }

    boolean controlledBy(long pos) {
        return controlled && controlPos == pos;
    }

    void finishControl(World world) {
        if (controlled) {
            MachineModule.report(world, controlPos, this);
        }
    }

    /** Work is measured in ordinary, unboosted seconds, so fitting a module never jumps progress. */
    public float speedFactor() {
        return 1 + speedModules() * .5f;
    }

    /** One fifth per speed or efficiency module, one half per extra chamber. Spliced effects balance. */
    public long workCost() {
        if (speedModules() == 0 && efficiencyModules() == 0 && processingModules() == 0) {
            return energyPerTick;
        }
        int balance = 2 * (speedModules() - efficiencyModules()) + 5 * processingModules();
        long cost = energyPerTick * (2 + speedModules()) * (10 + Math.max(0, balance));
        return Math.max(1L, cost / (2 * (10 + Math.max(0, -balance))));
    }

    public long fittedCapacity() {
        return capacity + capacitors * MachineModule.EXTRA_CAPACITY;
    }

    public long portableCapacity() {
        return capacity + (MachineModule.LIMIT + Cores.MAX_BONUS_SLOTS) * MachineModule.EXTRA_CAPACITY;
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

    FluidAttachment washWater() {
        return washWater;
    }

    /** Use a single complete inlet per bucket. Removing the pump leaves its water available. */
    @Nullable
    public FluidAttachments.Feed feed(World world, int x, int y, int z) {
        var external = FluidAttachments.find(world, x, y, z);
        if ((washWater.amount() == 0 && fluidModules == 0)
                || (external != null && external.inlet().amount() >= washWater.amount())) {
            return external;
        }
        return new FluidAttachments.Feed(world, x, y, z, washWater);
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
        java.util.Map.entry("Circuitry_Production_Carrot", new Separation("Biofuel", 300)),
        java.util.Map.entry("Circuitry_Production_Pumpkin", new Separation("Biofuel", 400)),
        java.util.Map.entry("Circuitry_Production_Potato", new Separation("Biofuel", 500)),
        java.util.Map.entry("Circuitry_Production_Tomato", new Separation("Water", 500)),
        java.util.Map.entry("Circuitry_Production_Rice", new Separation("Biofuel", 500)),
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

    /** The recipe list changes on asset reload. Replacing even one stack invalidates a failed search. */
    private record Unmatched(List<CraftingRecipe> recipes, List<ItemStack> stacks) {
        boolean unchanged(List<CraftingRecipe> available, SimpleItemContainer tray, int slots) {
            if (recipes != available || stacks.size() != slots) {
                return false;
            }
            for (short i = 0; i < slots; i++) {
                if (stacks.get(i) != tray.getItemStack(i)) {
                    return false;
                }
            }
            return true;
        }
    }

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
            unmatched = null;
            status = Status.IDLE;
            return null;
        }
        List<CraftingRecipe> available = MachineRecipes.of(recipes);
        if (unmatched != null && unmatched.unchanged(available, input, inputSlots())) {
            status = Status.TOO_FEW;
            return null;
        }
        unmatched = null;
        List<ItemStack> held = ingredientsOnHand();
        // Finish a job already in progress even if another ingredient has just arrived.
        CraftingRecipe current = making;
        if (current == null && progress > 0) {
            current = available.stream().filter(this::inProgress).findFirst().orElse(null);
        }
        if (current != null && available.contains(current)) {
            var ingredients = MachineRecipes.ingredients(current);
            int[] amounts = ingredients.isEmpty() ? null : MachineRecipes.take(ingredients, held);
            if (amounts != null) {
                return new Batch(current, amounts, false);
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
        unmatched = new Unmatched(available, held);
        status = Status.TOO_FEW;
        return null;
    }

    private List<ItemStack> ingredientsOnHand() {
        List<ItemStack> held = new ArrayList<>(inputSlots());
        for (short i = 0; i < inputSlots(); i++) {
            held.add(input.getItemStack(i));
        }
        return held;
    }

    private void clearBatch() {
        making = null;
        progress = 0;
        progressRecipe = "";
        parallelWork = recoveryWork = 0;
    }

    /** Stop both the drive and the work clock, retaining the current batch and its progress. */
    void pause(boolean direct) {
        ticks++;
        status = Status.PAUSED;
        directPause = direct;
        worked = Long.MIN_VALUE / 2;
    }

    /** Works for a tick of so many seconds, if it can: see {@link #status} for how that went. */
    void work(float seconds, @Nullable FluidAttachments.Feed feed) {
        ticks++;
        boolean hasWater = feed != null && feed.inlet().ready();
        Batch batch = batch(hasWater);
        if (batch == null) {
            clearBatch();
            return;
        }
        CraftingRecipe recipe = batch.recipe;
        if (progress > 0 && !inProgress(recipe)) {
            clearBatch();
        }
        // A module moved here for just the last tick cannot claim a full cycle of work.
        int parallel = progress == 0 ? processingModules() : Math.min(parallelWork, processingModules());
        int recovery = progress == 0 ? yieldModules() : Math.min(recoveryWork, yieldModules());
        if (making != recipe || progress == 0 && recovery != recoveryWork) {
            making = null;
            if (preview(recipe, outputSlots(), recovery) == null) {
                status = Status.FULL;
                return;
            }
            making = recipe;
            washing = batch.wash;
            progressRecipe = recipe.getId();
            recoveryWork = recovery;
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
        SimpleItemContainer after = finishing ? preview(recipe, outputSlots(), recovery) : null;
        if (finishing && after == null) {
            status = Status.FULL;
            return;
        }
        if (finishing && !payInputs(batch.amounts, batch.wash, feed)) {
            status = batch.wash && (feed == null || !feed.inlet().ready()) ? Status.NO_WATER : Status.TOO_FEW;
            return;
        }
        status = Status.WORKING;
        longJob = longCycle > 0 && time(recipe) >= longCycle - NO_TIME;
        // The two-speed machines coast for three quarters of a second.
        litTicks = longCycle > 0 ? Math.round(.75f / seconds) : LIT_TICKS;
        energy -= cost;
        used.add(ticks, cost);
        worked = ticks;
        parallelWork = parallel;
        recoveryWork = recovery;
        progress += advance;
        if (after == null) {
            return;
        }
        complete(after, liquid);
        // Each extra chamber repeats this exact recipe, stopping at the first missing resource.
        // It cannot switch modes, substitute a cheaper job or borrow an earlier chamber's bucket.
        for (int i = 0; i < parallel; i++) {
            int[] amounts = repeat(batch);
            if (amounts == null || liquid != null && !liquid.fits(separated)) {
                break;
            }
            after = preview(recipe, outputSlots(), recovery);
            if (after == null || !payInputs(amounts, batch.wash, feed)) {
                break;
            }
            complete(after, liquid);
        }
        clearBatch();
    }

    @Nullable
    private int[] repeat(Batch batch) {
        if (inputSlots() == 1) {
            // Only this stack has been decremented. Use the same quantity as the original job,
            // including for furnace recipes whose ingredient is itself classified as fuel.
            ItemStack left = input.getItemStack((short) 0);
            return !ItemStack.isEmpty(left) && left.getQuantity() >= batch.amounts[0] ? batch.amounts : null;
        }
        var ingredients = MachineRecipes.ingredients(batch.recipe);
        return ingredients.isEmpty() ? null : MachineRecipes.take(ingredients, ingredientsOnHand());
    }

    /** Reserve all solids before spending water. Restore the original stacks on a rejected withdrawal. */
    private boolean payInputs(int[] amounts, boolean wash, @Nullable FluidAttachments.Feed feed) {
        if (wash && (feed == null || !feed.inlet().ready())) {
            return false;
        }
        ItemStack[] before = new ItemStack[amounts.length];
        for (short i = 0; i < amounts.length; i++) {
            if (amounts[i] > 0) {
                before[i] = input.getItemStack(i);
                if (ItemStack.isEmpty(before[i]) || before[i].getQuantity() < amounts[i]
                        || !input.removeItemStackFromSlot(i, amounts[i]).succeeded()) {
                    restore(before);
                    return false;
                }
            }
        }
        if (wash && !feed.spendBucket()) {
            restore(before);
            return false;
        }
        return true;
    }

    private void restore(ItemStack[] before) {
        for (short i = 0; i < before.length; i++) {
            if (!ItemStack.isEmpty(before[i])) {
                input.setItemStackForSlot(i, before[i], false);
            }
        }
    }

    /** Install the exact output reserved on this tick, then pack any complete set of pieces. */
    private void complete(SimpleItemContainer after, @Nullable Separation liquid) {
        Containers.copy(after, output);
        if (liquid != null) {
            separated.insert(liquid.fluid(), liquid.amount(), false);
        }
        pack();
    }

    private static int needed(CraftingRecipe recipe) {
        return Math.max(1, recipe.getInput()[0].getQuantity());
    }

    /** Try all products together on a copy of the first few output slots. */
    @Nullable
    private SimpleItemContainer preview(CraftingRecipe recipe, int slots, int recovery) {
        SimpleItemContainer after = new SimpleItemContainer((short) slots);
        Containers.copy(output, after);
        // Only raw deposits, harvested plants and dry concentrates carry a recoverable fraction.
        // Exclude recycled products, returned containers and separated fluids.
        String source = recipe.getInput()[0].getItemId();
        boolean ore = recovery > 0 && source != null && (source.startsWith("Ore_")
            || isCentrifuge() && source.startsWith("Circuitry_Concentrate_"));
        boolean crop = recovery > 0 && source != null && (source.startsWith("Plant_Crop_") || source.startsWith("Plant_Flower_"));
        ItemStack fines = null;
        for (ItemStack made : CraftingManager.getOutputItemStacks(recipe)) {
            String id = made.getItemId();
            if (ore && fine(id)) {
                made = made.withQuantity(made.getQuantity() + recovery);
                ore = false;
            } else if (ore && id.startsWith("Ore_") && source.startsWith(id + "_")) {
                // Look up the loose ore's real fraction. A pack may change or omit it.
                CraftingRecipe loose = MachineRecipes.find(recipes, made);
                if (loose != null) {
                    for (ItemStack product : CraftingManager.getOutputItemStacks(loose)) {
                        if (fine(product.getItemId())) {
                            fines = product.withQuantity(recovery);
                            break;
                        }
                    }
                }
                ore = false;
            } else if (crop && (id.equals("Circuitry_Biomass") || id.startsWith("Plant_Petals_"))) {
                made = made.withQuantity(made.getQuantity() + Math.min(3, recovery));
                crop = false;
            }
            if (!reserve(after, made)) {
                return null;
            }
        }
        return fines == null || reserve(after, fines) ? after : null;
    }

    private static boolean fine(String id) {
        return id.startsWith("Circuitry_Dust_Small_") || id.startsWith("Circuitry_Concentrate_Small_");
    }

    private static boolean reserve(SimpleItemContainer tray, ItemStack made) {
        var added = tray.addItemStack(made, false, false, true);
        return added.succeeded() && ItemStack.isEmpty(added.getRemainder());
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
        SimpleItemContainer first = preview(recipe, 1, 0);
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
            case PAUSED -> directPause || control == null ? "Turn off the direct signal to the machine"
                : "Control Module · " + control.hint;
            case NO_ENERGY -> "Needs energy, to work on: " + items;
            case NO_WATER -> "Needs 1,000 mB of water in one inlet";
            case DRAIN_OUTPUT -> "Drain " + outlet() + " before processing another batch";
            case WORKING -> "Working on: " + items + ", " + Math.round(100 * progressShare()) + "% through the next " + worksOn();
        });
        if (status == Status.PAUSED && !directPause && control != null) {
            lines.add(control.wrenchHint());
        }
        if (isCentrifuge()) {
            lines.add(separated.amount() == 0 ? "Fluid output empty" : "Fluid output · " + outlet());
        }
        lines.add("Modules " + slotsUsed + " / " + moduleLimit + " slots · " + moduleCount + " fitted");
        if (moduleCount() > 0 || moduleLimit > MachineModule.LIMIT) {
            lines.add("Speed ×" + Format.number(speedFactor()) + " · " + Format.number(workCost()) + " E per tick");
            lines.add(speedModules + " speed · " + efficiencyModules + " efficiency · " + splicedModules
                + " spliced · " + capacitors + " capacitors");
            if (processingModules() + yieldModules() + inventoryModules > 0) {
                lines.add(processingModules() + " extra batches · " + yieldModules() + " yield · " + inventoryModules + " inventory");
            }
            if (fluidModules + controlModules() > 0) {
                lines.add(fluidModules + " fluid · " + controlModules() + " control");
            }
            if (processingModules() > 0) {
                lines.add("Up to " + (1 + processingModules()) + " batches per cycle with enough materials and room");
            }
            if (yieldModules() > 0) {
                lines.add("+" + yieldModules() + " small pieces from " + (isCentrifuge() ? "dry concentrates"
                    : "ore or deposits · +" + Math.min(3, yieldModules()) + " biomass or petals from plants"));
            }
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
