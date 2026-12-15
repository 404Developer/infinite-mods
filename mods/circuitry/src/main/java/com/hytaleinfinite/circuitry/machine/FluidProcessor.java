package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The controller retains all fractions when a deck is removed or a neighbouring chunk sleeps. */
public final class FluidProcessor implements BlockConfigSync.Configurable<FluidProcessor>, EnergyStorage, FluidPorts, ItemPorts {
    public static final String ID = "CircuitryFluidProcessor";
    public enum Status { IDLE, NEED_FLUID, NEED_ITEM, NO_ENERGY, FULL, PAUSED, WORKING }

    public static final BuilderCodec<FluidProcessor> CODEC = BuilderCodec.builder(FluidProcessor.class, FluidProcessor::new)
        .documentation("Separates liquids or cools them into solids.")
        .append(new KeyedCodec<>("Chiller", Codec.BOOLEAN), (p, v) -> p.chiller = v, FluidProcessor::chiller)
        .documentation("Use cooling recipes.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (p, v) -> p.energy = v, FluidProcessor::getAmount)
        .documentation("Energy in the reserve.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (p, v) -> Containers.copy(v, p.input), FluidProcessor::input)
        .documentation("One optional ingredient slot.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (p, v) -> Containers.copy(v, p.output), FluidProcessor::output)
        .documentation("Finished items.").add()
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
        .afterDecode(FluidProcessor::validate)
        .build();

    private boolean chiller;
    private long energy;
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final FluidStore feed = new FluidStore(8_000);
    private final FluidStore[] products = {new FluidStore(8_000), new FluidStore(4_000), new FluidStore(4_000)};
    private String selection = ProcessRecipe.AUTO;
    private String batch = "";
    private double progress;
    private int chambers;
    private MachineModule.Kind module;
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
    public int chambers() { return chambers; }
    public int speedModules() { return module == MachineModule.Kind.SPEED ? 1 : 0; }
    public int efficiencyModules() { return module == MachineModule.Kind.EFFICIENCY ? 1 : 0; }
    public int capacitors() { return module == MachineModule.Kind.CAPACITOR ? 1 : 0; }
    public boolean cold() { return cold; }
    public float speedFactor() { return (1 + .5f * speedModules()) * (cold ? 2 : 1); }
    public long workCost() {
        if (!chiller) {
            return 64;
        }
        // A single drive uses the same speed and efficiency tradeoff as a workshop machine.
        long cost = speedModules() > 0 ? 57 : efficiencyModules() > 0 ? 26 : 32;
        return cold ? cost / 2 : cost;
    }
    public long fittedCapacity() { return 50_000L + capacitors() * MachineModule.EXTRA_CAPACITY; }
    public long inputLimit() { return (chiller ? 256L : 512L) + capacitors() * MachineModule.EXTRA_INPUT; }
    public float inPerTick() { return in.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public String selection() { return selection; }
    public List<ProcessRecipe> recipes() { return chiller ? ProcessRecipe.CHILLER : ProcessRecipe.REFINERY; }

    /** A choice cannot discard partial work or strand the contents of either inlet. */
    public boolean select(String id) {
        if (!ProcessRecipe.AUTO.equals(id)) {
            var recipe = find(id);
            if (recipe == null || !matches(recipe) || !batch.isEmpty() && !batch.equals(id)) {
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
        for (var recipe : recipes()) {
            if (matches(recipe)) {
                return recipe;
            }
        }
        return null;
    }

    public float progressShare() {
        var recipe = recipe();
        return recipe == null ? 0 : (float) (progress / recipe.seconds());
    }

    public float secondsLeft() {
        var recipe = recipe();
        return recipe == null ? 0 : (float) ((recipe.seconds() - progress) / speedFactor());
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
        @Override public int capacity() { return chiller ? 4_000 : 8_000; }
        @Override public boolean canExtract() { return false; }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }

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

    @Override @Nonnull
    public FluidPort fluidPort(@Nullable Direction side) {
        return !chiller && (side == Direction.DOWN || side == front) ? outlet(0) : inlet;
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
    long portableCapacity() { return chiller ? 50_000L + MachineModule.EXTRA_CAPACITY : 50_000L; }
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
        if (recipe == null || !Double.isFinite(progress) || progress <= 0) {
            batch = "";
            progress = 0;
        } else {
            progress = Math.min(progress, recipe.seconds());
        }
    }

    @Override
    public void copySettingsFrom(@Nonnull FluidProcessor template) {
        chiller = template.chiller;
        validate();
    }

    @Override
    public FluidProcessor clone() {
        var copy = new FluidProcessor();
        copy.chiller = chiller;
        copy.energy = energy;
        copy.selection = selection;
        copy.batch = batch;
        copy.progress = progress;
        copy.configure(front, chambers, module, cold);
        copy.status = status;
        copy.feed.set(feed.fluid(), feed.amount());
        for (int i = 0; i < products.length; i++) {
            copy.restore(i, products[i]);
        }
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        return copy;
    }

    void configure(Direction facing, int decks, @Nullable MachineModule.Kind upgrade, boolean coldArea) {
        front = facing;
        chambers = chiller ? 0 : decks;
        module = chiller ? upgrade : null;
        cold = chiller && coldArea;
    }

    /** Take the ingredients, make the products and pay the final tick together on the world thread. */
    private boolean finish(ProcessRecipe recipe, List<ProcessRecipe.Product> yields) {
        ItemStack held = input.getItemStack((short) 0);
        boolean needsItem = !recipe.inputItem().isEmpty();
        if (needsItem && !input.removeItemStackFromSlot((short) 0, 1).succeeded()) {
            return false;
        }
        if (recipe.outputCount() > 0) {
            ItemStack previous = output.getItemStack((short) 0);
            var added = output.addItemStack(new ItemStack(recipe.outputItem(), recipe.outputCount()), false, false, true);
            if (!added.succeeded() || !ItemStack.isEmpty(added.getRemainder())) {
                output.setItemStackForSlot((short) 0, previous, false);
                if (needsItem) {
                    input.setItemStackForSlot((short) 0, held, false);
                }
                return false;
            }
        }
        feed.extract(recipe.inputFluid(), recipe.inputAmount(), false);
        for (int i = 0; i < yields.size(); i++) {
            var result = yields.get(i);
            products[i].insert(result.fluid(), result.amount(), false);
        }
        return true;
    }

    private boolean room(ProcessRecipe recipe, List<ProcessRecipe.Product> yields) {
        for (int i = 0; i < yields.size(); i++) {
            var result = yields.get(i);
            if (products[i].insert(result.fluid(), result.amount(), true) != result.amount()) {
                return false;
            }
        }
        if (recipe.outputCount() == 0) {
            return true;
        }
        var held = output.getItemStack((short) 0);
        return ItemStack.isEmpty(held) || recipe.outputItem().equals(held.getItemId())
            && held.getQuantity() + recipe.outputCount() <= held.getItem().getMaxStack();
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
        if (recipe == null) {
            status = Status.IDLE;
        } else if (!recipe.inputFluid().equals(feed.fluid()) || feed.amount() < recipe.inputAmount()) {
            status = Status.NEED_FLUID;
        } else if (!recipe.inputItem().isEmpty() && (input.isEmpty() || !matches(recipe))) {
            status = Status.NEED_ITEM;
        } else if (energy < workCost()) {
            status = Status.NO_ENERGY;
        } else {
            var yields = recipe.products(chambers);
            double next = progress + seconds * speedFactor();
            boolean complete = next >= recipe.seconds() - 1e-6;
            if (!room(recipe, yields) || complete && !finish(recipe, yields)) {
                status = Status.FULL;
                return changed;
            }
            long cost = workCost();
            energy -= cost;
            used.add(ticks, cost);
            batch = complete ? "" : recipe.id();
            progress = complete ? 0 : next;
            status = Status.WORKING;
            changed = true;
        }
        return changed;
    }
}
