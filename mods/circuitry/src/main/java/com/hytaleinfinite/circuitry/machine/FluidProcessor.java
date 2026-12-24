package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The controller retains all fractions when a deck is removed or a neighbouring chunk sleeps. */
public final class FluidProcessor implements BlockConfigSync.Configurable<FluidProcessor>, EnergyStorage, FluidPorts, ItemPorts.Station {
    public static final String ID = "CircuitryFluidProcessor";
    private static final long TAINTED_RESERVE = 500_000_000L;
    private static final int TAINTED_VOLUME = 16_000;
    public enum Status { IDLE, NEED_CHAMBER, NEED_FLUID, NEED_ITEM, NO_ENERGY, FULL, PAUSED, WORKING }

    public static final BuilderCodec<FluidProcessor> CODEC = BuilderCodec.builder(FluidProcessor.class, FluidProcessor::new)
        .documentation("Separates liquids or cools them into solids.")
        .append(new KeyedCodec<>("Chiller", Codec.BOOLEAN), (p, v) -> p.chiller = v, FluidProcessor::chiller)
        .documentation("Use cooling recipes.").add()
        .append(new KeyedCodec<>("Tainted", Codec.BOOLEAN), FluidProcessor::setTainted, FluidProcessor::tainted)
        .documentation("Use single-fraction refining.").add()
        .append(new KeyedCodec<>("Outlets", Codec.INTEGER), (p, v) -> p.swapped = v & 63, p -> p.swapped)
        .documentation("Faces reversed from the original front and bottom outlet arrangement.").add()
        .append(new KeyedCodec<>("SharedPipes", Codec.BOOLEAN), (p, v) -> p.sharedPipes = v, FluidProcessor::sharedPipes)
        .documentation("Allow both flow directions on a pipe face, including recovery of unused chiller feed.").add()
        .append(new KeyedCodec<>("Fraction", Codec.INTEGER), (p, v) -> p.fraction = Math.clamp(v, 0, 2), FluidProcessor::fraction)
        .documentation("Selected fluid fraction.").add()
        .append(new KeyedCodec<>("SolidsOnly", Codec.BOOLEAN), (p, v) -> p.solidsOnly = v, FluidProcessor::solidsOnly)
        .documentation("Discard liquid byproducts of solid-producing jobs. Off in earlier saves.").add()
        .append(new KeyedCodec<>("Burst", Codec.DOUBLE), (p, v) -> p.burst.restore(v), p -> p.burst.seconds())
        .documentation("Signed seconds of Burst charge or recovery.").add()
        .append(new KeyedCodec<>("RemainderE", Codec.DOUBLE), (p, n) -> p.remainderE = PowerClock.remainder(n), p -> p.remainderE)
        .documentation("Fraction of one energy unit carried into the next working tick.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (p, v) -> p.energy = v, FluidProcessor::getAmount)
        .documentation("Energy in the reserve.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (p, v) -> Containers.copy(v, p.input), FluidProcessor::input)
        .documentation("One optional ingredient slot.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (p, v) -> Containers.copy(v, p.output), FluidProcessor::output)
        .documentation("Finished items.").add()
        .append(new KeyedCodec<>("Transfer", SimpleItemContainer.CODEC), (p, v) -> Containers.copy(v, p.transfer), p -> p.transfer)
        .documentation("A completed intermediate, waiting for the next chamber.").add()
        .append(new KeyedCodec<>("Feed", FluidStore.CODEC), (p, v) -> p.feed.set(v.fluid(), v.amount()), p -> p.feed)
        .documentation("Feed tank.").add()
        .append(new KeyedCodec<>("Primary", FluidStore.CODEC), (p, v) -> p.restore(0, v), p -> p.products[0])
        .documentation("Liquid at the base outlet.").add()
        .append(new KeyedCodec<>("Middle", FluidStore.CODEC), (p, v) -> p.restore(1, v), p -> p.products[1])
        .documentation("Liquid in the first chamber.").add()
        .append(new KeyedCodec<>("Upper", FluidStore.CODEC), (p, v) -> p.restore(2, v), p -> p.products[2])
        .documentation("Liquid in the second chamber.").add()
        .append(new KeyedCodec<>("Selection", Codec.STRING), (p, v) -> p.selection = v, FluidProcessor::selection)
        .documentation("Preferred recipe or auto.").add()
        .append(new KeyedCodec<>("Batch", Codec.STRING), (p, v) -> p.batch = v, p -> p.batch)
        .documentation("Recipe that has already received energy.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (p, v) -> p.progress = v, p -> p.progress)
        .documentation("Completed work in base seconds.").add()
        .append(new KeyedCodec<>("ParallelWork", Codec.INTEGER), (p, v) -> p.parallelWork = Math.max(0, v), p -> p.parallelWork)
        .documentation("Processing chambers paid for throughout this cooling cycle.").add()
        .afterDecode(FluidProcessor::validate)
        .build();

    private boolean chiller;
    private boolean tainted;
    private boolean solidsOnly;
    private int fraction, multiplier = 1;
    private int swapped;
    private boolean sharedPipes;
    private float arcane = 1;
    final BurstDrive burst = new BurstDrive();
    private boolean surveyed;
    private UpgradeRack rack;

    public boolean tainted() { return tainted; }

    private void setTainted(boolean enabled) {
        if (tainted == enabled) return;
        tainted = enabled;
        // Both tanks stay with the controller, including when an existing save gains capacity.
        int capacity = tainted ? TAINTED_VOLUME : 8_000;
        feed = resized(feed, capacity);
        products[0] = resized(products[0], capacity);
    }

    private static FluidStore resized(FluidStore tank, int capacity) {
        var result = new FluidStore(capacity);
        result.set(tank.fluid(), tank.amount());
        return result;
    }
    public int fraction() { return fraction; }
    public boolean solidsOnly() { return tainted && solidsOnly; }

    public boolean toggleSolidsOnly() {
        if (!tainted || !batch.isEmpty()) return false;
        solidsOnly = !solidsOnly;
        edited = true;
        return true;
    }

    /** Only byproducts of this pass are optional. Never drain existing stock or void the sole product. */
    public boolean discardsLiquid(ProcessRecipe pass) {
        return solidsOnly() && pass.outputCount() > 0 && !pass.fluids().isEmpty();
    }
    public int multiplier() { return multiplier; }
    public float arcane() { return arcane; }
    boolean needsSurvey() { return !surveyed; }

    void survey(int stone, int crystals) {
        multiplier = 1 + (int) (2.1 * stone / 64);
        arcane = 1 + crystals / 8f;
        surveyed = true;
    }

    public void cycleFraction() {
        if (tainted && batch.isEmpty()) {
            fraction = (fraction + 1) % 3;
            edited = true;
        }
    }

    void rack(UpgradeRack value) {
        rack = value;
    }

    public List<ProcessRecipe.Product> yields(ProcessRecipe pass) {
        if (!tainted) return pass.products(chambers);
        if (discardsLiquid(pass)) return List.of();
        var fluids = pass.products(2);
        if (fluids.isEmpty()) return List.of();
        var product = fluids.get(Math.min(fraction, fluids.size() - 1));
        return List.of(new ProcessRecipe.Product(product.fluid(), product.amount() * multiplier));
    }
    private long energy;
    private double remainderE;
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer transfer = new SimpleItemContainer((short) 1);
    private FluidStore feed = new FluidStore(8_000);
    private final FluidStore[] products = {new FluidStore(8_000), new FluidStore(4_000), new FluidStore(4_000)};
    private String selection = ProcessRecipe.AUTO;
    private String batch = "";
    private double progress;
    private int parallelWork;
    private int chambers;
    private MachineModule.Upgrade module;
    private boolean cold;
    private Direction front = Direction.SOUTH;
    private Status status = Status.IDLE;
    private boolean edited;
    private long received;
    private long ticks;
    private final EnergyRate in = new EnergyRate();
    private final EnergyRate used = new EnergyRate();

    public FluidProcessor() {
        input.setSlotFilter(FilterActionType.ADD, (short) 0, (action, container, slot, stack) -> takes(stack));
    }

    public boolean chiller() { return chiller; }
    public boolean working() { return status == Status.WORKING; }
    public Status status() { return status; }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public FluidPort inlet() { return inlet; }
    /** Outlet zero is the base. One and two are the removable decks. */
    public FluidPort outlet(int index) { return products[index].output(); }

    /** The external base outlet remains output-only. A player can return a supported product through its gauge. */
    public FluidPort handProduct() {
        return new ProductFill(products[0], id -> reservedProduct(0, id));
    }

    /** An enabled physical deck is a store, never a recipe input. */
    int insertDeck(int index, String id, int amount, boolean simulate) {
        if (index < 1 || index > chambers || tainted) return 0;
        return new ProductFill(products[index], fluid -> reservedProduct(index, fluid)).insert(id, amount, simulate);
    }

    private int reservedProduct(int index, String id) {
        if (finishing || chiller || !FluidContainers.supported(id)) return -1;
        if (index == 0 && ProcessRecipe.REFINERY.stream().flatMap(recipe -> recipe.fluids().stream())
                .noneMatch(p -> (tainted || p.outlet() == 0) && id.equals(p.fluid()))) return -1;
        if (batch.isEmpty()) return 0;
        var active = recipe();
        var pass = active == null ? null : stage(active);
        if (pass == null) return -1;
        int reserved = 0;
        for (var product : yields(pass)) {
            if (product.outlet() != index) continue;
            if (!id.equals(product.fluid())) return -1;
            reserved += product.amount();
        }
        return reserved;
    }

    public int chambers() { return chambers; }
    public int speedModules() { return rack != null ? rack.speed() : MachineModule.speed(module) ? 1 : 0; }
    public int efficiencyModules() { return rack != null ? rack.efficiency() : MachineModule.efficiency(module) ? 1 : 0; }
    public int capacitors() { return rack != null ? rack.capacitors() : MachineModule.capacitor(module) ? 1 : 0; }
    public int processingModules() {
        return rack != null ? rack.processing() : MachineModule.includes(module, MachineModule.Extra.PROCESSING) ? 1 : 0;
    }
    public boolean cold() { return cold; }
    public float speedFactor() { return (float) workSpeed(0); }
    private double workSpeed(double seconds) {
        if (tainted) return Math.max(1, Math.round(.2 * Math.pow(Math.max(64, energy) * arcane, .45)));
        return (rack == null ? 1 + .5 * speedModules() : rack.speedFactor() * burst.factor(rack.burst(), seconds)) * (cold ? 2 : 1);
    }
    public long workCost() {
        if (tainted) return Math.max(64, energy);
        if (!chiller) return 64;
        // Use the workshop drive balance before applying the cold area's extra speed.
        int balance = 2 * (speedModules() - efficiencyModules()) + 5 * processingModules();
        double drive = rack == null ? 1 + .5 * speedModules() : rack.speedFactor();
        return Math.max(1L, (long) ((cold ? 16 : 32) * drive * (10 + Math.max(0, balance)) / (10 + Math.max(0, -balance))));
    }
    public long fittedCapacity() { return (tainted ? TAINTED_RESERVE : 50_000L)
        + (rack == null ? capacitors() * MachineModule.EXTRA_CAPACITY : rack.capacityBonus()); }
    public long inputLimit() { return (tainted ? TAINTED_RESERVE : chiller ? 256L : 512L)
        + (rack == null ? capacitors() * MachineModule.EXTRA_INPUT : rack.transferBonus()); }
    public float inPerTick() { return in.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public String selection() { return selection; }
    public List<ProcessRecipe> recipes() { return chiller ? ProcessRecipe.CHILLER : ProcessRecipe.REFINERY; }

    public boolean canSelect(ProcessRecipe recipe) {
        return matches(recipe) && (batch.isEmpty() || batch.equals(recipe.id()));
    }

    /** A choice cannot discard partial work or strand the contents of either inlet. */
    public boolean select(String id) {
        if (!ProcessRecipe.AUTO.equals(id)) {
            var recipe = find(id);
            if (recipe == null || !canSelect(recipe)) {
                return false;
            }
        }
        edited |= !selection.equals(id);
        selection = id;
        return true;
    }

    public void cycleRecipe() {
        List<ProcessRecipe> list = recipes();
        int start = 0;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id().equals(selection)) {
                start = i + 1;
                break;
            }
        }
        for (int i = start; i < list.size(); i++) {
            if (select(list.get(i).id())) {
                return;
            }
        }
        select(ProcessRecipe.AUTO);
    }

    @Nullable
    public ProcessRecipe recipe() {
        if (!batch.isEmpty()) {
            return find(batch);
        }
        if (!ProcessRecipe.AUTO.equals(selection)) {
            return find(selection);
        }
        if (feed.amount() == 0 && input.isEmpty()) {
            return null;
        }
        // The fired bead selects acid, while existing raw clay feeds keep the steam program.
        var held = input.getItemStack((short) 0);
        if (!chiller && !ItemStack.isEmpty(held) && ProcessRecipe.BEAD.equals(held.getItemId())
                && "CrudeOil".equals(feed.fluid())) return find("acid");
        // Plain lava can either cool into rock or split into fractions. Preserve a bare
        // boiler's usual automatic recipe and let a fitted chamber opt into distillation.
        if (!tainted && !chiller && chambers > 0 && "Lava".equals(feed.fluid()) && input.isEmpty()) {
            return find("fire");
        }
        for (var recipe : recipes()) {
            if (matches(recipe)) {
                return recipe;
            }
        }
        return null;
    }

    /** The stored intermediate determines the current pass, including between ticks and after reload. */
    public int stageIndex(ProcessRecipe recipe) {
        if (transfer.isEmpty()) {
            return 0;
        }
        String held = transfer.getItemStack((short) 0).getItemId();
        for (int i = 1; i < recipe.stages().size(); i++) {
            if (recipe.stages().get(i).inputItem().equals(held)) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    public ProcessRecipe stage(ProcessRecipe recipe) {
        int index = stageIndex(recipe);
        return index < 0 ? null : recipe.stages().isEmpty() ? recipe : recipe.stages().get(index);
    }

    public boolean hasIntermediate() { return !transfer.isEmpty(); }

    /** The dose for a started pass is unavailable for recovery from the feed. */
    public FluidPort feedReturn() {
        return new FeedReturn(feed.output(), this::reservedFeed);
    }

    private int reservedFeed() {
        var active = progress > 0 ? recipe() : null;
        var pass = active == null ? null : stage(active);
        return pass == null ? 0 : pass.inputAmount();
    }

    /** Empty containers take the opened deck's product. A chiller has only its inlet. */
    public boolean exchange(ItemContainer bag, short slot, int deck) {
        if (slot < 0 || slot >= bag.getCapacity() || deck < 0 || deck > chambers) {
            return false;
        }
        if (!FluidContainers.exchange(inlet, chiller ? feedReturn() : outlet(deck), bag, slot, bag.getItemStack(slot), bag)) return false;
        edited = true;
        return true;
    }

    /** Stop at a completed pass. Unfinished work is abandoned, without refunding its energy. */
    public boolean recover() {
        if (Containers.move(transfer, (short) 0, output, (short) 0, 1) != 1) {
            return false;
        }
        progress = 0;
        parallelWork = 0;
        batch = "";
        edited = true;
        return true;
    }

    private double elapsed(ProcessRecipe recipe) {
        double seconds = progress;
        int index = stageIndex(recipe);
        for (int i = 0; i < index; i++) {
            seconds += recipe.stages().get(i).seconds();
        }
        return seconds;
    }

    public float progressShare() {
        var recipe = recipe();
        return recipe == null ? 0 : (float) (elapsed(recipe) / recipe.seconds());
    }

    public float secondsLeft() {
        var recipe = recipe();
        return recipe == null ? 0 : (float) ((recipe.seconds() - elapsed(recipe)) / speedFactor());
    }

    @Nullable
    private ProcessRecipe find(String id) {
        for (var recipe : recipes()) {
            if (recipe.id().equals(id)) {
                return recipe;
            }
        }
        return null;
    }

    private boolean matches(ProcessRecipe recipe) {
        return matches(recipe, input.getItemStack((short) 0));
    }

    /** Check the same feed and ingredient rules before insertion and throughout the batch. */
    private boolean matches(ProcessRecipe recipe, @Nullable ItemStack stack) {
        if (feed.amount() > 0 && !feed.fluid().equals(recipe.inputFluid())) {
            return false;
        }
        if (ItemStack.isEmpty(stack) || recipe.inputItem().equals(stack.getItemId())) {
            return true;
        }
        if ("Soil_Clay".equals(recipe.inputItem()) && ProcessRecipe.BEAD.equals(stack.getItemId())) return true;
        // Full sand blocks share this resource. The sand family tag also covers half paths.
        if (!"Soil_Sand".equals(recipe.inputItem())) {
            return false;
        }
        var item = stack.getItem();
        var resources = item == null ? null : item.getResourceTypes();
        if (resources != null) {
            for (var resource : resources) {
                if ("Sands".equals(resource.id)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean allowed(ProcessRecipe recipe) {
        return (batch.isEmpty() || batch.equals(recipe.id()))
            && (ProcessRecipe.AUTO.equals(selection) || selection.equals(recipe.id()));
    }

    public boolean takes(@Nullable ItemStack stack) {
        if (chiller || ItemStack.isEmpty(stack)) {
            return false;
        }
        for (var recipe : recipes()) {
            if (allowed(recipe) && matches(recipe, stack)) {
                return true;
            }
        }
        return false;
    }

    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return feed.fluid(); }
        @Override public int amount() { return feed.amount(); }
        @Override public int capacity() { return chiller ? 4_000 : feed.capacity(); }
        @Override public boolean canExtract() { return chiller && sharedPipes; }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() && amount > 0 ? feedReturn().extract(id, amount, simulate) : 0;
        }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            if (amount <= 0 || amount() == capacity()) {
                return 0;
            }
            for (var recipe : recipes()) {
                if (id.equals(recipe.inputFluid()) && allowed(recipe) && matches(recipe)) {
                    return feed.insert(id, Math.min(amount, capacity() - amount()), simulate);
                }
            }
            return 0;
        }
    };

    public boolean sharedPipes() { return sharedPipes; }

    public void togglePipes() {
        sharedPipes = !sharedPipes;
        edited = true;
    }

    /** The wrench sets the primary tank for single-port callers even when pipes can reach both. */
    @Override @Nonnull
    public FluidPort fluidPort(@Nullable Direction side) {
        return chiller ? inlet : connection(side, isOutlet(side));
    }

    private FluidPort connection(@Nullable Direction side, boolean product) {
        return FluidStore.gated(product ? outlet(0) : inlet, () -> sharedPipes || isOutlet(side) == product);
    }

    @Override @Nonnull
    public List<FluidPort> fluidPorts(@Nullable Direction side) {
        if (chiller || !sharedPipes) return List.of(fluidPort(side));
        boolean first = isOutlet(side);
        return List.of(connection(side, first), connection(side, !first));
    }

    public boolean isOutlet(@Nullable Direction side) {
        return !chiller && side != null && ((side == Direction.DOWN || side == front) != ((swapped & 1 << side.ordinal()) != 0));
    }

    public void reverse(Direction side) {
        if (chiller) return;
        swapped ^= 1 << side.ordinal();
        edited = true;
    }

    void rotate(java.util.function.UnaryOperator<Direction> turn) {
        swapped = Direction.turnMask(swapped, turn);
        front = turn.apply(front);
    }

    @Override @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(chiller ? List.of() : List.of(input), List.of(output));
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return Math.max(energy, fittedCapacity()); }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0L, fittedCapacity()); }
    long portableCapacity() { return chiller ? 50_000L + UpgradeRack.maxStorageBonus(29) : fittedCapacity(); }
    void restoreEnergy(long amount) { energy = Math.clamp(amount, 0L, portableCapacity()); }

    @Override
    public long insert(long amount, boolean simulate) {
        long add = Math.max(0, Math.min(amount, Math.min(fittedCapacity() - energy, inputLimit() - received)));
        if (!simulate && add > 0) {
            received += add;
            energy += add;
            in.add(ticks, add);
        }
        return add;
    }

    List<ItemStack> contents() {
        var items = Containers.stacks(input);
        items.addAll(Containers.stacks(output));
        items.addAll(Containers.stacks(transfer));
        return items;
    }

    private void restore(int index, FluidStore source) {
        products[index].set(source.fluid(), source.amount());
    }

    private void validate() {
        restoreEnergy(energy);
        feed.set(feed.fluid(), Math.min(feed.amount(), inlet.capacity()));
        if (find(selection) == null) {
            selection = ProcessRecipe.AUTO;
        }
        var recipe = find(batch);
        var pass = recipe == null ? null : stage(recipe);
        if (pass == null || !Double.isFinite(progress) || progress < 0 || progress == 0 && transfer.isEmpty()) {
            batch = "";
            progress = 0;
            parallelWork = 0;
        } else {
            progress = Math.min(progress, pass.seconds());
        }
    }

    @Override
    public void copySettingsFrom(@Nonnull FluidProcessor template) {
        chiller = template.chiller;
        setTainted(template.tainted);
        validate();
    }

    @Override
    public FluidProcessor clone() {
        var copy = new FluidProcessor();
        copy.chiller = chiller;
        copy.setTainted(tainted);
        copy.swapped = swapped;
        copy.sharedPipes = sharedPipes;
        copy.fraction = fraction;
        copy.solidsOnly = solidsOnly;
        copy.burst.restore(burst.seconds());
        copy.energy = energy;
        copy.remainderE = remainderE;
        copy.selection = selection;
        copy.batch = batch;
        copy.progress = progress;
        copy.parallelWork = parallelWork;
        copy.configure(front, chambers, module, cold);
        copy.status = status;
        copy.feed.set(feed.fluid(), feed.amount());
        for (int i = 0; i < products.length; i++) {
            copy.restore(i, products[i]);
        }
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        Containers.copy(transfer, copy.transfer);
        return copy;
    }

    void configure(Direction facing, int decks, @Nullable MachineModule.Upgrade upgrade, boolean coldArea) {
        front = facing;
        chambers = chiller ? 0 : decks;
        module = chiller && MachineModule.chillerCompatible(upgrade) ? upgrade : null;
        cold = chiller && coldArea;
    }

    /** Reserve one complete dose before publishing the stack. A tray listener can take or replace
     * it immediately. Recheck both stores on every attempt and never overwrite the listener's changes. */
    private boolean cool(ProcessRecipe pass) {
        var product = new ItemStack(pass.outputItem(), pass.outputCount());
        int dose = pass.inputAmount();
        if (!output.canAddItemStackToSlot((short) 0, product, false, true) || !allowed(pass)
                || !pass.inputFluid().equals(feed.fluid()) || feed.amount() < dose) return false;
        feed.extract(pass.inputFluid(), dose, false);
        if (output.addItemStackToSlot((short) 0, product, true, false).succeeded()) return true;
        feed.insert(pass.inputFluid(), dose, false);
        return false;
    }

    private boolean finishing;

    /** Item listeners must not deposit liquid between the last room check and publishing the products. */
    private boolean finish(ProcessRecipe recipe, List<ProcessRecipe.Product> yields, boolean last) {
        if (chiller) return cool(recipe);
        finishing = true;
        try {
            return finishPass(recipe, yields, last);
        } finally {
            finishing = false;
        }
    }

    /** Take the ingredients, make the products and pay the final tick together on the world thread. */
    private boolean finishPass(ProcessRecipe recipe, List<ProcessRecipe.Product> yields, boolean last) {
        var source = transfer.isEmpty() ? input : transfer;
        var destination = last ? output : transfer;
        ItemStack held = source.getItemStack((short) 0);
        boolean needsItem = !recipe.inputItem().isEmpty();
        if (needsItem && !source.removeItemStackFromSlot((short) 0, 1).succeeded()) {
            return false;
        }
        if (recipe.outputCount() > 0) {
            ItemStack previous = destination.getItemStack((short) 0);
            var added = destination.addItemStack(new ItemStack(recipe.outputItem(), recipe.outputCount() * (last ? multiplier : 1)), false, false, true);
            if (!added.succeeded() || !ItemStack.isEmpty(added.getRemainder())) {
                destination.setItemStackForSlot((short) 0, previous, false);
                if (needsItem) {
                    source.setItemStackForSlot((short) 0, held, false);
                }
                return false;
            }
        }
        feed.extract(recipe.inputFluid(), recipe.inputAmount(), false);
        for (var result : yields) {
            products[result.outlet()].insert(result.fluid(), result.amount(), false);
        }
        return true;
    }

    private boolean room(ProcessRecipe recipe, List<ProcessRecipe.Product> yields, boolean last) {
        for (var result : yields) {
            if (products[result.outlet()].insert(result.fluid(), result.amount(), true) != result.amount()) {
                return false;
            }
        }
        if (!last || recipe.outputCount() == 0) {
            return true;
        }
        var held = output.getItemStack((short) 0);
        return ItemStack.isEmpty(held) || recipe.outputItem().equals(held.getItemId())
            && held.getQuantity() + recipe.outputCount() * multiplier <= held.getItem().getMaxStack()
            && output.canAddItemStackToSlot((short) 0, new ItemStack(recipe.outputItem()), false, true);
    }

    boolean tick(double seconds, boolean paused) {
        ticks++;
        received = 0;
        boolean changed = edited;
        edited = false;
        if (paused) {
            status = Status.PAUSED;
            return changed;
        }
        var recipe = recipe();
        var pass = recipe == null ? null : stage(recipe);
        double speed = workSpeed(seconds);
        double due = tainted || pass == null ? workCost() :
            remainderE + PowerClock.work(workCost(), seconds, pass.seconds() - progress, speed);
        if (recipe == null || pass == null) {
            status = Status.IDLE;
        } else if (!tainted && chambers < recipe.requiredChambers()) {
            status = Status.NEED_CHAMBER;
        } else if (!pass.inputFluid().equals(feed.fluid()) || feed.amount() < pass.inputAmount()) {
            status = Status.NEED_FLUID;
        } else if (transfer.isEmpty() && !pass.inputItem().isEmpty() && (input.isEmpty() || !matches(pass))) {
            status = Status.NEED_ITEM;
        } else if (energy < PowerClock.whole(due)) {
            status = Status.NO_ENERGY;
        } else {
            boolean last = stageIndex(recipe) + 1 >= recipe.stages().size();
            var yields = yields(pass);
            // The whole reserve buys one pulse of work. Faster servers must neither divide
            // the paid work nor spend the reserve more than twenty times per second.
            if (tainted && WorldTicks.steps(ticks - 1, (int) Math.round(1 / seconds), 20) == 0) return changed;
            double next = progress + (tainted ? .05 : PowerClock.duration(seconds)) * speed;
            boolean complete = next >= pass.seconds() - 1e-6;
            int parallel = progress == 0 ? processingModules() : Math.min(parallelWork, processingModules());
            if (!room(pass, yields, last) || complete && !finish(pass, yields, last)) {
                status = Status.FULL;
                return changed;
            }
            long cost = PowerClock.whole(due);
            remainderE = PowerClock.remainder(due);
            energy -= cost;
            used.add(ticks, cost);
            batch = complete && last ? "" : recipe.id();
            progress = complete ? 0 : next;
            parallelWork = complete ? 0 : parallel;
            if (chiller && complete) {
                for (int i = 0; i < parallel; i++) {
                    if (!cool(pass)) break;
                }
            }
            // One pulse can finish several identical batches. Never carry unused work to a different feed.
            if (tainted && complete && last && recipe.stages().isEmpty()) {
                double surplus = next - pass.seconds();
                while (surplus > 1e-6 && feed.amount() >= pass.inputAmount()
                        && (pass.inputItem().isEmpty() || !input.isEmpty()) && matches(pass) && room(pass, yields, true)) {
                    if (surplus < pass.seconds() - 1e-6) {
                        batch = recipe.id();
                        progress = surplus;
                        break;
                    }
                    if (!finish(pass, yields, true)) break;
                    surplus -= pass.seconds();
                }
            }
            status = Status.WORKING;
            changed = true;
        }
        return changed;
    }
}
