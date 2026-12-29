package com.hytaleinfinite.circuitry.machine;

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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.circuitry.energy.PowerClock;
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
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.equipment.AirframeRefit;
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
import com.hytaleinfinite.circuitry.fluid.FluidAttachments;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "CircuitryMachine": a machine that waits for the ingredients of a recipe, energy to run it
 * and room for all its products together.
 */
public final class PoweredMachine implements Component<ChunkStore>, CarriedPower.Device, ItemPorts.Station, FluidPorts, BlockConfigSync.Configurable<PoweredMachine> {
    @Override public boolean advance(float seconds, boolean powered) {
        double before = progress;
        clearModules(0);
        if (powered) pause(true);
        else work(seconds, null);
        return before != progress || status == Status.WORKING;
    }

    public static final String ID = "CircuitryMachine";
    public static final String ASSEMBLER = "Circuitry_Assembler";
    public static final String FOUNDRY = "Circuitry_Foundry";
    public static final String CENTRIFUGE = "Circuitry_Centrifuge";
    public static final String SPLICER = "Circuitry_Module_Splicer";
    public static final String WASHING = "Circuitry_Washing";
    public static final String POWDERING = "Circuitry_Powdering";
    public static final String DEALLOYING = "Circuitry_Dealloying";
    public static final String GRADING = "Circuitry_Grading";
    public static final String SEPARATING = "Circuitry_Separating";
    public static final String LEACHING = "Circuitry_Leaching";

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
        .append(new KeyedCodec<>("InputMode", Codec.STRING),
            (m, v) -> m.inputMode = InputMode.read(v, InputMode.ORDERED), m -> m.inputMode.name())
        .documentation("How automated deliveries fill the Assembler and Foundry.")
        .add()
        .append(new KeyedCodec<>("Selective", Codec.BOOLEAN), (m, v) -> m.selective = v, PoweredMachine::selective)
        .documentation("Choose the alternate Grinder, Centrifuge or Powered Furnace products.").add()
        .append(new KeyedCodec<>("MinimumParts", Codec.INTEGER), (m, v) -> m.minimumParts = v == 3 || v == 4 ? v : 0,
            PoweredMachine::minimumParts)
        .documentation("Wait for an Assembler bill with at least this many ingredient entries.").add()
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (m, v) -> m.builder = v, m -> m.builder)
        .documentation("Installer who can authorize the Module Splicer press or the Pulverizer's exposed rollers.").add()
        .append(new KeyedCodec<>("ExposedRollers", RollerGuard.CODEC), (m, v) -> m.rollers = v, m -> m.rollers)
        .documentation("Explicit permission for crushing contact on this builder's original Pulverizer.").add()
        .append(new KeyedCodec<>("RackSignal", SplicerRack.Signal.CODEC), (m, v) -> m.rackSignal = v, PoweredMachine::savedSignal)
        .documentation("Explicit authorization to press installed fittings on a rising edge at the original site.").add()
        .append(new KeyedCodec<>("PowderAlloys", Codec.BOOLEAN), (m, v) -> m.powderAlloys = v, m -> m.powderAlloys)
        .documentation("Prefer intact alloy powders to recovered base metals in a Pulverizer.").add()
        .append(new KeyedCodec<>("Dealloying", Codec.BOOLEAN), (m, v) -> m.dealloying = v, PoweredMachine::dealloying)
        .documentation("Recover ordinary Steel Dust from Spring Steel. Other feeds keep their Powder program.").add()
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
        .append(new KeyedCodec<>("RemainderE", Codec.DOUBLE), (m, n) -> m.remainderE = PowerClock.remainder(n), m -> m.remainderE)
        .documentation("Fraction of one energy unit carried into the next working tick.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, m -> m.energy)
        .documentation("Energy stored now.")
        .add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), m -> m.input)
        .documentation("What it has to work on.")
        .add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), m -> m.output)
        .documentation("What it has made.")
        .add()
        .append(new KeyedCodec<>("Burst", Codec.DOUBLE), (m, v) -> m.burst.restore(v), m -> m.burst.seconds())
        .documentation("Signed seconds of Burst charge or recovery.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (m, v) -> m.progress = Double.isFinite(v) ? Math.max(0, v) : 0, m -> m.progress)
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
            (m, v) -> m.washWater.insert("Water", v, false), m -> m.washWater.ready() ? m.washWater.amount() : 0)
        .documentation("Legacy wash water in millibuckets.").add()
        .append(new KeyedCodec<>("Reagent", FluidAttachment.CODEC),
            (m, v) -> m.washWater = v, m -> m.washWater)
        .documentation("Liquid delivered by hand or by a Fluid Module.").add()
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
    private boolean powderAlloys;
    private boolean dealloying;
    private boolean selective;
    private int minimumParts;
    private float speed = 1;
    private float minimumTime = 1;
    private float longCycle;
    private boolean longJob;
    private int litTicks = LIT_TICKS;
    private int inputSlots = 1;
    private InputMode inputMode = InputMode.ORDERED;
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
    private int synergy, acceptors, bursts, bankExtenders;
    private final BurstDrive burst = new BurstDrive();
    private int yieldModules;
    private int processingModules;
    private int splicedModules;
    private int inventoryModules;
    private int fluidModules;
    private final List<MachineModule> plumbing = new ArrayList<>();
    private boolean connected;
    private final LongArrayList controls = new LongArrayList(0);
    private boolean gated;
    @Nullable
    private MachineModule.Control control;
    private boolean directPause;
    private int moduleLimit = MachineModule.LIMIT;
    private int parallelWork;
    private int recoveryWork;
    private long energy;
    UUID builder;
    @Nullable RollerGuard rollers;
    SplicerRack.Signal rackSignal;
    private SplicerRack.Signal signalSnapshot;
    boolean pressing;
    private double remainderE;
    private final SimpleItemContainer input = new SimpleItemContainer((short) INPUTS);
    private final SimpleItemContainer output = new SimpleItemContainer((short) OUTPUTS);
    private double progress;
    private String progressRecipe = "";
    private boolean washOnly;
    private final FluidStore separated = new FluidStore(16_000);
    private boolean publishing;
    private FluidAttachment washWater = new FluidAttachment();
    private boolean washing;

    /** What it's making, once it has made sure there's room for it. */
    @Nullable
    private CraftingRecipe making;
    // An incomplete Assembler order may wait indefinitely for a last fitting or joining part.
    @Nullable
    private TrayState<List<CraftingRecipe>> unmatched;
    @Nullable
    private TrayState<CraftingRecipe> checkedRefit;
    private boolean refitBlocked;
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
        inputMode = other.inputMode;
        powderAlloys = other.powderAlloys;
        dealloying = other.dealloying;
        selective = other.selective;
        minimumParts = other.minimumParts;
        energy = other.energy;
        builder = other.builder;
        rollers = other.rollers == null ? null : other.rollers.copy();
        // A copied press must be authorized again at its new site.
        remainderE = other.remainderE;
        moduleCount = other.moduleCount;
        slotsUsed = other.slotsUsed;
        speedModules = other.speedModules;
        efficiencyModules = other.efficiencyModules;
        capacitors = other.capacitors;
        synergy = other.synergy;
        acceptors = other.acceptors;
        bankExtenders = other.bankExtenders;
        bursts = other.bursts;
        burst.restore(other.burst.seconds());
        yieldModules = other.yieldModules;
        processingModules = other.processingModules;
        splicedModules = other.splicedModules;
        inventoryModules = other.inventoryModules;
        controls.addAll(other.controls);
        gated = other.gated;
        control = other.control;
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
        washWater = other.washWater.clone();
    }

    @Override
    public void copySettingsFrom(@Nonnull PoweredMachine template) {
        signalSnapshot = null;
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
        synergy = acceptors = bursts = bankExtenders = 0;
        yieldModules = processingModules = splicedModules = inventoryModules = 0;
        fluidModules = 0;
        plumbing.clear();
        controls.clear();
        gated = false;
        control = null;
        moduleLimit = Math.max(recipes.equals("Circuitry_Grinder") ? 5 : MachineModule.LIMIT, MachineModule.LIMIT + bonusSlots);
    }

    void extend(boolean powerBank) {
        int ceiling = switch (recipes) {
            case "Circuitry_Pulverizer" -> 9;
            case "Circuitry_Grinder" -> 33;
            case "Circuitry_Assembler" -> 31;
            default -> 30;
        };
        moduleLimit = Math.min(ceiling, moduleLimit + 4);
        if (powerBank && bankExtenders < (ceiling == 9 ? 2 : 7)) bankExtenders++;
    }

    boolean recharge(float seconds) {
        return burst.advance(bursts, status == Status.WORKING, seconds);
    }

    boolean splicer() { return SPLICER.equals(recipes); }
    boolean pulverizer() { return RollerGuard.ID.equals(recipes); }
    boolean remembersBuilder() { return splicer() || pulverizer(); }
    boolean grinding() { return status == Status.WORKING && progress > 0; }

    public void installedBy(UUID installer) {
        if (remembersBuilder()) builder = installer;
        rollers = null;
    }

    void payForRack() {
        energy -= SplicerRack.COST;
        used.add(ticks, SplicerRack.COST);
        worked = ticks;
        status = Status.WORKING;
    }

    boolean accepts(MachineModule.Upgrade kind) {
        if (splicer() && MachineModule.canSplice(kind)) return true;
        if (kind == MachineModule.Extra.QUARRY || kind == MachineModule.Extra.HUNTER) return false;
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
        return accepts(kind) && (UpgradeRack.extendsRack(kind) || slotsUsed + kind.slots() <= moduleLimit);
    }

    boolean fit(MachineModule.Upgrade kind) {
        if (!hasRoom(kind)) {
            return false;
        }
        if (UpgradeRack.extendsRack(kind)) return true;
        moduleCount++;
        slotsUsed += kind.slots();
        effect(kind);
        return true;
    }

    void effect(MachineModule.Upgrade kind) {
        if (!accepts(kind)) return;
        if (kind == MachineModule.Extra.SYNERGY) synergy++;
        if (kind == MachineModule.Extra.ACCEPTOR) acceptors++;
        // Physical extenders were counted by extend() before assigning sockets. Hearts only add the bonus.
        if (kind == MachineModule.Extra.BANK) bankExtenders++;
        if (kind == MachineModule.Extra.BURST) bursts++;
        if (Integer.bitCount(kind.effects()) > 1) splicedModules++;
        if (MachineModule.speed(kind)) speedModules++;
        if (MachineModule.efficiency(kind)) efficiencyModules++;
        if (MachineModule.capacitor(kind)) capacitors++;
        if (MachineModule.includes(kind, MachineModule.Extra.YIELD)) yieldModules++;
        if (MachineModule.includes(kind, MachineModule.Extra.PROCESSING)) processingModules++;
        if (kind == MachineModule.Extra.INVENTORY) inventoryModules++;
        if (kind == MachineModule.Extra.FLUID) fluidModules++;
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
    public int controlModules() { return controls.size(); }
    public boolean gated() { return gated; }

    /** Prefer a closed gate for the pause hint. A direct signal still takes precedence. */
    @Nullable
    public MachineModule.Control control() { return control; }

    public boolean pausedBySignal() { return status == Status.PAUSED && directPause; }

    void control(long pos, boolean run, MachineModule.Control mode) {
        controls.add(pos);
        // All gates must agree. Independent meter outputs never override an earlier pause.
        if (control == null || control == MachineModule.Control.METER || !run && !gated) control = mode;
        gated |= !run;
    }

    boolean controlledBy(long pos) {
        return controls.contains(pos);
    }

    void finishControl(World world) {
        for (int i = 0; i < controls.size(); i++) {
            MachineModule.report(world, controls.getLong(i), this);
        }
    }

    /** Work is measured in ordinary, unboosted seconds, so fitting a module never jumps progress. */
    public float speedFactor() {
        return (float) workSpeed(0);
    }

    private double workSpeed(double seconds) { return driveSpeed() * burst.factor(bursts, seconds); }

    /** Burst spends its stored seconds to accelerate progress at the drive's usual power draw. */
    private float driveSpeed() { return 1 + speedModules() * .5f + synergy * .75f; }

    public long nextCost(int rate) {
        double length = SPLICER.equals(recipes) ? 2 : making == null ? Double.POSITIVE_INFINITY : time(making);
        return PowerClock.whole(due(1.0 / Math.max(1, rate), length));
    }

    private double due(double seconds, double length) {
        return remainderE + PowerClock.work(workCost(), seconds, length - progress, workSpeed(seconds));
    }

    /** One fifth per speed or efficiency module, one half per extra chamber. Spliced effects balance. */
    public long workCost() {
        if (speedModules() == 0 && efficiencyModules() == 0 && processingModules() == 0 && synergy == 0) {
            return energyPerTick;
        }
        int balance = 2 * (speedModules() - efficiencyModules()) + 5 * processingModules();
        long cost = energyPerTick * (long) (4 * driveSpeed()) * (10 + Math.max(0, balance));
        return Math.max(1L, cost / (4 * (10 + Math.max(0, -balance))));
    }

    public long fittedCapacity() {
        return capacity + capacitors * MachineModule.EXTRA_CAPACITY + 500_000L * acceptors + UpgradeRack.BANK_CAPACITY * bankExtenders;
    }

    public long portableCapacity() {
        return capacity + UpgradeRack.maxStorageBonus(33);
    }

    public boolean powderAlloys() {
        return powderAlloys && "Circuitry_Pulverizer".equals(recipes);
    }

    /** Never change the purchase a queued stack or a partially paid job represents. */
    public boolean toggleAlloys() {
        if (!"Circuitry_Pulverizer".equals(recipes) || !input.isEmpty() || progress > 0) return false;
        powderAlloys = !powderAlloys;
        dealloying = false;
        return true;
    }

    public boolean dealloying() { return powderAlloys() && dealloying; }

    /** Recycle, Powder, Steel. Keep the two-way switch for callers choosing an explicit base program. */
    public boolean cycleAlloys() {
        if (!powderAlloys() || dealloying) return toggleAlloys();
        if (!input.isEmpty() || progress > 0) return false;
        dealloying = true;
        return true;
    }

    private boolean canSelectProduct() {
        return isCentrifuge() || "Circuitry_Grinder".equals(recipes) || "Furnace".equals(recipes);
    }

    public boolean selective() { return selective && canSelectProduct(); }

    public int minimumParts() { return ASSEMBLER.equals(recipes) ? minimumParts : 0; }

    /** Only change the program on an empty feed. Existing save files keep the ordinary products. */
    public boolean cycleProgram() {
        if (!input.isEmpty() || progress > 0) return false;
        if (ASSEMBLER.equals(recipes)) {
            minimumParts = minimumParts == 0 ? 3 : minimumParts == 3 ? 4 : 0;
        } else if (canSelectProduct()) {
            selective = !selective;
        } else {
            return false;
        }
        unmatched = null;
        return true;
    }

    /** A different program only replaces ordinary recipes where a matching alternative exists. */
    @Nullable
    public CraftingRecipe singleRecipe(@Nullable ItemStack stack) {
        if (dealloying()) {
            var base = MachineRecipes.find(DEALLOYING, stack);
            if (base != null) return base;
        }
        if (powderAlloys()) {
            var powder = MachineRecipes.find(POWDERING, stack);
            if (powder != null) return powder;
        }
        if (selective() && "Furnace".equals(recipes)) {
            // Two native bills share the same Aqua stone resource. Keep the installed ingredients and output.
            var standard = MachineRecipes.find(recipes, stack);
            if (standard == null || !"Rock_Aqua".equals(standard.getInput()[0].getResourceTypeId())) return standard;
            for (var recipe : MachineRecipes.of(recipes)) {
                if (recipe.getInput().length == 1 && "Rock_Aqua".equals(recipe.getInput()[0].getResourceTypeId())
                        && recipe.getPrimaryOutput() != null && "Rock_Kenolite".equals(recipe.getPrimaryOutput().getItemId())
                        && CraftingManager.matches(recipe.getInput()[0], stack)) return recipe;
            }
            return standard;
        }
        if (selective()) {
            var alternate = MachineRecipes.find(isCentrifuge() ? SEPARATING : GRADING, stack);
            if (alternate != null) return alternate;
        }
        return MachineRecipes.find(recipes, stack);
    }

    /** A stored container can share the empty item's ID. Never turn its contents into scrap. */
    private static boolean occupied(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        return switch (stack.getItemId()) {
            case MobContainer.ITEM -> !MobContainer.emptyCarriers(stack);
            case "Container_Bucket", "Furniture_Temple_Wind_Chest_Small", "Bench_Furnace", "Bench_Campfire",
                 "Alchemy_Cauldron" -> !stack.isStackableWith(new ItemStack(stack.getItemId()));
            default -> false;
        };
    }

    /** Whether there's something it makes of this, however many of it that takes. */
    public boolean takes(@Nullable ItemStack stack) {
        if (occupied(stack)) return false;
        if (SPLICER.equals(recipes)) return Splicing.accepts(stack);
        if (inputSlots() == 1) {
            return (washOnly() ? MachineRecipes.find(WASHING, stack) : singleRecipe(stack)) != null
                || isCentrifuge() && (MachineRecipes.find(WASHING, stack) != null || reaction(stack, null) != null);
        }
        if (ItemStack.isEmpty(stack)) return false;
        var base = ASSEMBLER.equals(recipes) ? AirframeRefit.base(stack) : stack;
        for (var recipe : MachineRecipes.of(recipes)) {
            if (recipe.getInput().length < minimumParts()) continue;
            var item = AirframeRefit.applies(recipe) ? base : stack;
            for (var ingredient : MachineRecipes.ingredients(recipe)) {
                if (CraftingManager.matches(ingredient.clone(1), item)) return true;
            }
        }
        return false;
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

    /** Separate the wash inlet from the product outlet even when the product is also water. */
    public boolean exchange(ItemContainer bag, short slot, ItemStack held, boolean collect) {
        FluidPort target = !collect ? washWater : separated.amount() > 0 ? separated.output() : feedReturn(washWater);
        return isCentrifuge() && FluidContainers.exchange(target,
            bag, slot, held, bag);
    }

    /** Return surplus from the inlet shown on the centrifuge. During a reload wait for recipe resolution. */
    public FluidPort feedReturn(FluidAttachment inlet) {
        return new FeedReturn(inlet.returnPort(), () -> reservedFeed(inlet));
    }

    private int reservedFeed(FluidAttachment inlet) {
        if (progress <= 0) return 0;
        if (making == null) return inlet.amount();
        if (!washing || !inProgress(making)) return 0;
        var dose = measure(making, "CircuitryInlet");
        if (!(dose == null ? "Water" : dose.fluid).equals(inlet.fluid())) return 0;
        return dose == null ? 1000 : dose.amount;
    }

    /** One inlet pays the entire dose. Never drain the wrong reagent when another inlet is fuller. */
    @Nullable
    public FluidAttachments.Feed feed(World world, int x, int y, int z) {
        var hand = washWater.amount() == 0 && fluidModules == 0 ? null : new FluidAttachments.Feed(world, x, y, z, washWater);
        return FluidAttachments.find(world, x, y, z, hand, this::priority);
    }

    /** A hand deposit can prime the integral tank even without a piped inlet. */
    public FluidAttachments.Feed handFeed(World world, int x, int y, int z) {
        var selected = feed(world, x, y, z);
        return selected != null ? selected : new FluidAttachments.Feed(world, x, y, z, washWater);
    }

    private int priority(FluidAttachment inlet) {
        if (inlet.amount() == 0) return 0;
        var held = input.getItemStack((short) 0);
        if (ItemStack.isEmpty(held)) return 0;
        if (making != null && inProgress(making) && washing) {
            var paid = measure(making, "CircuitryInlet");
            return (paid == null ? "Water" : paid.fluid).equals(inlet.fluid()) ? 4 : 0;
        }
        var recipe = reaction(held, inlet.fluid());
        if (recipe != null) {
            var dose = measure(recipe, "CircuitryInlet");
            return dose != null && inlet.amount() >= dose.amount ? 3 : 1;
        }
        return "Water".equals(inlet.fluid()) && MachineRecipes.find(WASHING, held) != null ? (inlet.ready() ? 2 : 1) : 0;
    }

    void couple(MachineModule module) {
        plumbing.add(module);
    }

    boolean plumbingChanged() {
        boolean attached = !plumbing.isEmpty();
        if (connected == attached) return false;
        connected = attached;
        return true;
    }

    private boolean connectedInlet() {
        for (var module : plumbing) if (module.connectedTo(this)) return true;
        return false;
    }

    /** Keep the product port first for older connections. A fitted Centrifuge can also take reagent. */
    @Override
    public List<FluidPort> fluidPorts(@Nullable Direction side) {
        if (!isCentrifuge()) return List.of();
        return connectedInlet() ? List.of(separated.output(), FluidStore.gated(washWater, this::connectedInlet))
            : List.of(separated.output());
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return isCentrifuge() ? separated.output() : null;
    }

    /** Only recipe-defined co-products can return by hand. Ordinary automation still sees an output. */
    public FluidPort handProduct() {
        return new ProductFill(separated, this::reservedProduct);
    }

    private int reservedProduct(String id) {
        if (!isCentrifuge() || !FluidContainers.supported(id)) return -1;
        if (progress > 0 && !inProgress(making)) return -1;
        var paid = making == null ? null : separation(making);
        if (paid != null && (progress > 0 || publishing)) {
            return id.equals(paid.fluid) && paid.amount > 0 ? paid.amount : -1;
        }
        for (var bench : List.of(CENTRIFUGE, SEPARATING, WASHING, LEACHING, "Circuitry_Reaction")) {
            for (var recipe : MachineRecipes.of(bench)) {
                var product = separation(recipe);
                if (product != null && product.amount > 0 && id.equals(product.fluid)) return 0;
            }
        }
        return -1;
    }

    public String outlet() {
        return separated.amount() == 0 ? "" : FluidContainers.name(separated.fluid()) + " " + Format.number(separated.amount()) + " mB";
    }

    /** The item recipe accounts for solids and the original empty container. */
    private record Separation(String fluid, int amount) {
        boolean fits(FluidStore port) {
            return amount > 0 && port.insert(fluid, amount, true) == amount;
        }
    }

    /** Read the co-product from the primary preview. Ordinary output stacks carry no machine metadata. */
    @Nullable
    private static Separation separation(CraftingRecipe recipe) {
        return measure(recipe, "CircuitryFluid");
    }

    @Nullable
    private static Separation measure(CraftingRecipe recipe, String key) {
        var primary = recipe.getPrimaryOutput();
        var metadata = primary == null ? null : primary.getMetadata();
        if (metadata == null || !metadata.containsKey(key)) return null;
        var instruction = metadata.get(key);
        if (instruction.isDocument()) {
            var data = instruction.asDocument();
            if (data.isString("Id") && data.isNumber("Amount")) {
                String id = data.getString("Id").getValue();
                double amount = data.getNumber("Amount").doubleValue();
                if (amount > 0 && amount <= 16_000 && amount == (int) amount && FluidContainers.supported(id)) {
                    return new Separation(id, (int) amount);
                }
            }
        }
        // A malformed co-product must never silently consume the input.
        return new Separation("", -1);
    }

    public String reagentHint() {
        var dose = making == null ? null : measure(making, "CircuitryInlet");
        return dose == null ? "Needs 1,000 mB of water in one inlet"
            : "Needs " + Format.number(dose.amount) + " mB of " + FluidContainers.name(dose.fluid);
    }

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

    /** A changed recipe, new recipe list or replaced stack invalidates the previous check. */
    private record TrayState<T>(T source, List<ItemStack> stacks) {
        boolean unchanged(T available, SimpleItemContainer tray, int slots) {
            if (source != available || stacks.size() != slots) {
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
    private CraftingRecipe reaction(@Nullable ItemStack stack, @Nullable String reagent) {
        if (ItemStack.isEmpty(stack)) return null;
        if (selective()) {
            var chosen = metered(LEACHING, stack, reagent);
            if (chosen != null) return chosen;
        }
        var candidate = metered("Circuitry_Reaction", stack, reagent);
        if (candidate != null && !inProgress(candidate) && "Water".equals(reagent)) {
            // Keep existing bulk washes. A started small dose also survives a hopper topping up its slot.
            var bulk = MachineRecipes.find(WASHING, stack);
            if (bulk != null && stack.getQuantity() >= needed(bulk)) return null;
        }
        return candidate;
    }

    @Nullable
    private CraftingRecipe metered(String bench, ItemStack stack, @Nullable String reagent) {
        CraftingRecipe candidate = null;
        for (var recipe : MachineRecipes.of(bench)) {
            if (recipe.getInput().length != 1 || !CraftingManager.matches(recipe.getInput()[0].clone(1), stack)) continue;
            var dose = measure(recipe, "CircuitryInlet");
            if (dose == null || dose.amount <= 0 || reagent != null && !reagent.equals(dose.fluid)) continue;
            if (inProgress(recipe)) return recipe;
            if (candidate == null) candidate = recipe;
            if (progress == 0 || reagent != null) break;
        }
        return candidate;
    }

    private static boolean supplied(@Nullable Separation dose, @Nullable FluidAttachments.Feed feed) {
        return dose == null || feed != null && dose.amount > 0 && dose.fluid.equals(feed.inlet().fluid())
            && feed.inlet().amount() >= dose.amount;
    }

    @Nullable
    private Batch batch(@Nullable FluidAttachments.Feed feed) {
        // A restored inventory may have bypassed slot filters. Leave the item available for withdrawal.
        for (short i = 0; i < inputSlots(); i++) {
            if (!occupied(input.getItemStack(i))) continue;
            status = Status.TOO_FEW;
            return null;
        }
        boolean hasWater = feed != null && feed.inlet().ready();
        if (inputSlots() == 1) {
            ItemStack stack = input.getItemStack((short) 0);
            CraftingRecipe recipe = singleRecipe(stack);
            boolean wash = false;
            // Only pick a new route between batches. Keep paid work across mode changes and reloads.
            if (isCentrifuge() && !inProgress(recipe)) {
                CraftingRecipe wet = MachineRecipes.find(WASHING, stack);
                if (wet != null && stack.getQuantity() < needed(wet) && !inProgress(wet)) {
                    var smaller = reaction(stack, "Water");
                    if (smaller != null) wet = smaller;
                }
                CraftingRecipe process = reaction(stack, feed == null ? "" : feed.inlet().fluid());
                if (progress > 0 && !inProgress(wet)) {
                    CraftingRecipe saved = reaction(stack, null);
                    if (inProgress(saved)) process = saved;
                }
                if (process != null && !inProgress(wet)) {
                    recipe = process;
                    wash = true;
                } else if (washOnly || inProgress(wet) || wet != null && (hasWater || recipe == null)) {
                    recipe = wet != null ? wet : reaction(stack, null);
                    wash = true;
                } else if (recipe == null) {
                    recipe = reaction(stack, null);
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
        if (inProgress(current) && available.contains(current)) {
            var ingredients = MachineRecipes.ingredients(current);
            int[] amounts = ingredients.isEmpty() ? null : MachineRecipes.take(ingredients, AirframeRefit.forRecipe(current, held));
            if (amounts != null) {
                return new Batch(current, amounts, false);
            }
        }
        // Two of the materials for a winding also make frames. Select the most
        // specific complete bill, and never replace a cycle that already paid.
        Batch best = null;
        int min = minimumParts();
        for (CraftingRecipe recipe : available) {
            if (recipe.getInput().length < min) continue;
            var ingredients = MachineRecipes.ingredients(recipe);
            if (ingredients.isEmpty()) continue;
            int[] amounts = MachineRecipes.take(ingredients, AirframeRefit.forRecipe(recipe, held));
            if (amounts != null) {
                best = new Batch(recipe, amounts, false);
                if (!ASSEMBLER.equals(recipes) || ingredients.size() >= inputSlots()) return best;
                min = ingredients.size() + 1;
            }
        }
        if (best != null) return best;
        unmatched = new TrayState<>(available, held);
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

    @Override public boolean releaseForTransfer() {
        energy = 0;
        input.clear();
        output.clear();
        separated.set("", 0);
        clearBatch();
        return true;
    }

    private void clearBatch() {
        making = null;
        progress = 0;
        progressRecipe = "";
        parallelWork = recoveryWork = 0;
    }

    /** Stop both the drive and the work clock, retaining the current batch and its progress. */
    private void splice(float seconds) {
        if (!output.isEmpty()) {
            status = Status.FULL;
            return;
        }
        var job = Splicing.plan(this);
        if (job == null) {
            status = input.isEmpty() ? Status.IDLE : Status.TOO_FEW;
            progress = 0;
            return;
        }
        if (!job.key().equals(progressRecipe)) {
            progressRecipe = job.key();
            progress = 0;
        }
        double due = due(seconds, 2);
        long cost = PowerClock.whole(due);
        if (energy < cost) {
            status = Status.NO_ENERGY;
            return;
        }
        status = Status.WORKING;
        worked = ticks;
        remainderE = PowerClock.remainder(due);
        energy -= cost;
        used.add(ticks, cost);
        progress += PowerClock.duration(seconds) * workSpeed(seconds);
        if (progress + NO_TIME >= 2 && payInputs(job.costs(), null, null)) {
            output.setItemStackForSlot((short) 0, job.result());
            progress = 0;
            progressRecipe = "";
        }
    }

    void pause(boolean direct) {
        ticks++;
        status = Status.PAUSED;
        directPause = direct;
        worked = Long.MIN_VALUE / 2;
    }

    /** Works for a tick of so many seconds, if it can: see {@link #status} for how that went. */
    void work(float seconds, @Nullable FluidAttachments.Feed feed) {
        ticks++;
        if (SPLICER.equals(recipes)) {
            splice(seconds);
            return;
        }
        Batch batch = batch(feed);
        if (batch == null) {
            checkedRefit = null;
            refitBlocked = false;
            clearBatch();
            return;
        }
        CraftingRecipe recipe = batch.recipe;
        if (progress > 0 && !inProgress(recipe)) {
            clearBatch();
        }
        if (!AirframeRefit.applies(recipe)) {
            checkedRefit = null;
            refitBlocked = false;
        } else if (checkedRefit == null || !checkedRefit.unchanged(recipe, input, inputSlots())) {
            // Decoding a tank and rebuilding a charged display on every idle tick is expensive.
            // The final preview still computes the real output from the then-current stacks.
            checkedRefit = new TrayState<>(recipe, ingredientsOnHand());
            refitBlocked = AirframeRefit.result(recipe, input, batch.amounts) == null;
        }
        if (refitBlocked) {
            status = Status.TOO_FEW;
            return;
        }
        // A module moved here for just the last tick cannot claim a full cycle of work.
        int parallel = progress == 0 ? processingModules() : Math.min(parallelWork, processingModules());
        int recovery = progress == 0 ? yieldModules() : Math.min(recoveryWork, yieldModules());
        if (making != recipe || progress == 0 && recovery != recoveryWork) {
            making = null;
            if (preview(recipe, outputSlots(), recovery, batch.amounts) == null) {
                status = Status.FULL;
                return;
            }
            making = recipe;
            washing = batch.wash;
            progressRecipe = recipe.getId();
            recoveryWork = recovery;
        }
        Separation dose = batch.wash ? measure(recipe, "CircuitryInlet") : null;
        if (batch.wash && dose == null) dose = new Separation("Water", 1000);
        if (!supplied(dose, feed)) {
            status = Status.NO_WATER;
            worked = Long.MIN_VALUE / 2;
            return;
        }
        Separation liquid = isCentrifuge() ? separation(recipe) : null;
        if (liquid != null && !liquid.fits(separated)) {
            status = Status.DRAIN_OUTPUT;
            worked = Long.MIN_VALUE / 2;
            return;
        }
        double due = due(seconds, time(recipe));
        long cost = PowerClock.whole(due);
        if (energy < cost) {
            status = Status.NO_ENERGY;
            return;
        }
        // Verify space again before spending the bucket and the last tick of energy.
        double advance = PowerClock.duration(seconds) * workSpeed(seconds);
        boolean finishing = progress + advance >= time(recipe) - NO_TIME;
        SimpleItemContainer after = finishing ? preview(recipe, outputSlots(), recovery, batch.amounts) : null;
        if (finishing && after == null) {
            status = Status.FULL;
            return;
        }
        if (finishing) {
            // Input listeners can inspect the gauge even on a single-tick recipe before progress advances.
            publishing = true;
            try {
                if (!payInputs(batch.amounts, dose, feed)) {
                    status = !supplied(dose, feed) ? Status.NO_WATER : Status.TOO_FEW;
                    return;
                }
            } finally {
                publishing = false;
            }
        }
        status = Status.WORKING;
        longJob = longCycle > 0 && time(recipe) >= longCycle - NO_TIME;
        // The two-speed machines coast for three quarters of a second.
        litTicks = longCycle > 0 ? Math.round(.75f / seconds) : LIT_TICKS;
        remainderE = PowerClock.remainder(due);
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
            after = preview(recipe, outputSlots(), recovery, amounts);
            if (after == null || !payInputs(amounts, dose, feed)) {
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
        return ingredients.isEmpty() ? null : MachineRecipes.take(ingredients, AirframeRefit.forRecipe(batch.recipe, ingredientsOnHand()));
    }

    /** Reserve all solids before spending water. Restore the original stacks on a rejected withdrawal. */
    private boolean payInputs(int[] amounts, @Nullable Separation dose, @Nullable FluidAttachments.Feed feed) {
        if (!supplied(dose, feed)) {
            return false;
        }
        ItemStack[] before = new ItemStack[amounts.length];
        for (short i = 0; i < amounts.length; i++) {
            if (amounts[i] > 0) {
                before[i] = input.getItemStack(i);
                if (ItemStack.isEmpty(before[i]) || occupied(before[i]) || before[i].getQuantity() < amounts[i]
                        || !input.removeItemStackFromSlot(i, amounts[i]).succeeded()) {
                    restore(before);
                    return false;
                }
            }
        }
        if (dose != null && (feed == null || !feed.spend(dose.fluid, dose.amount))) {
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
    private SimpleItemContainer preview(CraftingRecipe recipe, int slots, int recovery, @Nullable int[] amounts) {
        SimpleItemContainer after = new SimpleItemContainer((short) slots);
        Containers.copy(output, after);
        if (amounts != null && AirframeRefit.applies(recipe)) {
            var made = AirframeRefit.result(recipe, input, amounts);
            return made != null && reserve(after, made) ? after : null;
        }
        // Hytale populates an empty Output array with PrimaryOutput during asset loading. A liquid-only
        // recipe uses that preview for its icon. Never mint the preview canister or discard a real solid.
        var primary = recipe.getPrimaryOutput();
        var data = primary == null ? null : primary.getMetadata();
        if (isCentrifuge() && data != null && data.containsKey("CircuitryLiquidOnly")) {
            var liquid = separation(recipe);
            return data.isBoolean("CircuitryLiquidOnly") && data.getBoolean("CircuitryLiquidOnly").getValue()
                && liquid != null && liquid.amount > 0 && recipe.getOutputs().length == 1
                && recipe.getOutputs()[0] == primary ? after : null;
        }
        // Only raw deposits, harvested plants and dry concentrates carry a recoverable fraction.
        // Exclude recycled products, returned containers and separated fluids.
        String source = recipe.getInput()[0].getItemId();
        boolean seam = source != null && source.startsWith("Circuitry_Seam_");
        boolean ore = recovery > 0 && source != null && (source.startsWith("Ore_") || seam && !source.endsWith("_Uranium")
            || isCentrifuge() && source.startsWith("Circuitry_Concentrate_"));
        boolean crop = recovery > 0 && source != null && (source.startsWith("Plant_Crop_") || source.startsWith("Plant_Flower_"));
        boolean grinder = recovery > 0 && "Circuitry_Grinder".equals(recipes) && source != null
            && (ore || source.equals("Circuitry_Uranium_Ore") || source.equals("Circuitry_Seam_Uranium")
                || source.equals("Circuitry_Uranite_Crystal")
                || source.equals("Circuitry_Raw_Uranium") || source.equals("Rock_Shale") || source.equals("Rock_Shale_Cobble"));
        boolean first = true;
        ItemStack fines = null;
        for (ItemStack made : CraftingManager.getOutputItemStacks(recipe)) {
            String id = made.getItemId();
            if (grinder && !first && !id.equals(source) && (fine(id) || id.startsWith("Ore_")
                    || id.equals("Circuitry_Carbon_Dust") || id.equals("Circuitry_Prism_Dust"))) {
                // Double all mineral byproducts. Further modules keep their extra first-fraction bonus.
                int extra = ore && fine(id) ? recovery - 1 : 0;
                made = made.withQuantity(2 * made.getQuantity() + extra);
                ore = false;
            } else if (ore && fine(id)) {
                made = made.withQuantity(made.getQuantity() + recovery);
                ore = false;
            } else if (ore && id.startsWith("Ore_") && (source.startsWith(id + "_")
                    || seam && source.equals("Circuitry_Seam_" + id.substring(4)))) {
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
            first = false;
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
        SimpleItemContainer first = preview(recipe, 1, 0, null);
        if (first != null && output.removeItemStackFromSlot((short) 1, needed(recipe)).succeeded()) {
            output.setItemStackForSlot((short) 0, first.getItemStack((short) 0));
        }
    }

    /** How many slots it has for what it makes. */
    public int outputSlots() {
        return Math.max(1, Math.min(outputSlots, OUTPUTS));
    }

    /** How long it takes over a recipe, in seconds. */
    private double time(CraftingRecipe recipe) {
        // Raw cobalt and silver use the same five-second powered cycle as their dusts.
        // Leave native furnace assets and other recipes for these metals alone.
        float seconds = recipe.getTimeSeconds();
        if ("Furnace".equals(recipes) && recipe.getInput().length == 1 && needed(recipe) == 1
                && recipe.getOutputs().length == 1 && recipe.getOutputs()[0].getQuantity() == 1) {
            String ore = recipe.getInput()[0].getItemId();
            String bar = recipe.getOutputs()[0].getItemId();
            if (("Ore_Cobalt".equals(ore) && "Ingredient_Bar_Cobalt".equals(bar))
                    || ("Ore_Silver".equals(ore) && "Ingredient_Bar_Silver".equals(bar))) seconds = 10;
        }
        // The asset stores single-precision seconds. Remove sub-microsecond noise before pricing a job.
        double length = Math.max(Math.max(0.01f, minimumTime), seconds / Math.max(0.01f, speed));
        return Math.round(length * 1_000_000) / 1_000_000.0;
    }

    public boolean refitBlocked() { return status == Status.TOO_FEW && refitBlocked; }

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
        if (SPLICER.equals(recipes)) return (float) Math.min(1, progress / 2);
        return making == null ? 0 : (float) Math.min(1, progress / time(making));
    }

    /** How much longer that takes it, in seconds. */
    public float secondsLeft() {
        if (SPLICER.equals(recipes)) return (float) (Math.max(0, 2 - progress) / speedFactor());
        return making == null ? 0 : (float) (Math.max(0, time(making) - progress) / speedFactor());
    }

    /** How many of what's put in it's worked on at a time; 0 if it has nothing to work on. */
    public int worksOn() {
        if (SPLICER.equals(recipes)) return 1;
        if (inputSlots() > 1) {
            return making == null ? 0 : MachineRecipes.ingredients(making).stream().mapToInt(i -> i.getQuantity()).sum();
        }
        CraftingRecipe recipe = making != null ? making
            : washOnly() ? MachineRecipes.find(WASHING, input.getItemStack((short) 0))
            : singleRecipe(input.getItemStack((short) 0));
        if (recipe == null && isCentrifuge()) {
            recipe = MachineRecipes.find(WASHING, input.getItemStack((short) 0));
            if (recipe == null) recipe = reaction(input.getItemStack((short) 0), null);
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
        long limit = maxTransfer + capacitors * MachineModule.EXTRA_INPUT + acceptors * 5_000L + UpgradeRack.BANK_TRANSFER * bankExtenders;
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

    private boolean routesInputs() {
        return ASSEMBLER.equals(recipes) || FOUNDRY.equals(recipes);
    }

    public InputMode inputMode() { return inputMode; }

    public void cycleInputMode() {
        if (routesInputs()) inputMode = inputMode.next(false);
    }

    /** Controllers select how deliveries enter. Only finished products can leave these ports. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        if (routesInputs()) return new WorkshopPort(this, side, new ContainerPort(List.of(), List.of(output)));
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
    void inspect(@Nonnull List<String> lines, int tps) {
        String items = Containers.stacks(input).stream().map(Format::items).collect(Collectors.joining(", "));
        lines.add(switch (status) {
            case IDLE -> "Nothing to work on";
            case TOO_FEW -> refitBlocked ? "Empty the tank and use a plain Utility Pack with room for the combined charge"
                : inputSlots() > 1 ? "Waiting for matching ingredients. Holds " + items
                : "Holds: " + items + ", of the " + worksOn() + " it works on at a time";
            case FULL -> "Full, with more to work on: " + items;
            case PAUSED -> directPause || control == null ? "Turn off the direct signal to the machine"
                : "Control Module · " + control.hint;
            case NO_ENERGY -> "Needs energy, to work on: " + items;
            case NO_WATER -> reagentHint();
            case DRAIN_OUTPUT -> "Drain " + outlet() + " before processing another batch";
            case WORKING -> "Working on: " + items + ", " + Math.round(100 * progressShare()) + "% through the next " + worksOn();
        });
        if (status == Status.PAUSED && !directPause && control != null) {
            lines.add(control.wrenchHint());
        }
        if (isCentrifuge()) {
            lines.add(separated.amount() == 0 ? "Fluid output empty" : "Fluid output · " + outlet());
        }
        if (routesInputs()) lines.add(inputMode.hint(inputSlots()));
        if (selective()) lines.add("Furnace".equals(recipes) ? "Aqua Cobble → Kenolite Rock" : "Selective separation");
        if (minimumParts() > 0) lines.add("Waiting for recipes with at least " + minimumParts() + " ingredients");
        if ("Circuitry_Pulverizer".equals(recipes)) {
            lines.add(dealloying() ? "Program: Steel" : powderAlloys() ? "Program: Powder" : "Program: Recycle");
        }
        lines.add("Modules " + slotsUsed + " / " + moduleLimit + " slots · " + moduleCount + " fitted");
        burst.inspect(lines);
        if (moduleCount() > 0 || moduleLimit > MachineModule.LIMIT) {
            lines.add("Speed ×" + Format.number(speedFactor()) + " · " + Format.number(PowerClock.average(workCost(), tps)) + " E per tick");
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
    public PoweredMachine cloneSerializable() {
        var copy = clone();
        var settings = savedSignal();
        // Chunk saves encode a detached copy. Keep that copy inert even if installed as a live block.
        if (settings != null) copy.signalSnapshot = settings.snapshot();
        return copy;
    }

    private SplicerRack.Signal savedSignal() {
        return rackSignal != null ? rackSignal : signalSnapshot;
    }

    @Override
    public PoweredMachine clone() {
        return new PoweredMachine(this);
    }
}
