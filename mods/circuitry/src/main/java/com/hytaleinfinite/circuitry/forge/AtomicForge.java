package com.hytaleinfinite.circuitry.forge;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.InputMode;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** One controller owns all resources. Commit a paid laser charge or finish a water quench atomically. */
public final class AtomicForge implements Component<ChunkStore>, EnergyStorage, ItemPorts.Station, FluidPorts {
    public static final String ID = "CircuitryAtomicForge";
    private static final long BUFFER = 262_144;
    static final long MAX_STORED = BUFFER + ForgeRecipe.ALL.stream().mapToLong(ForgeRecipe::energy).max().orElseThrow();

    public enum Status { IDLE, NEED_ITEMS, NEED_WATER, FOCUSING, NO_ENERGY, FULL, PAUSED, HEATING, COOLING, READY }

    public static final BuilderCodec<AtomicForge> CODEC = BuilderCodec.builder(AtomicForge.class, AtomicForge::new)
        .documentation("Laser forge and induction bath.")
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, AtomicForge::getAmount)
        .documentation("Buffered energy.").add()
        .append(new KeyedCodec<>("LaserEnergy", Codec.LONG), (m, v) -> m.laserEnergy = v, AtomicForge::laserEnergy)
        .documentation("Portion of the buffer supplied by a laser.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (m, v) -> m.water = Math.clamp(v, 0, m.waterCapacity()), AtomicForge::water)
        .documentation("Water available for quenching in millibuckets.").add()
        .append(new KeyedCodec<>("Recipe", Codec.STRING), AtomicForge::restoreRecipe, m -> m.recipe().id())
        .documentation("Selected recipe by stable name.").add()
        .append(new KeyedCodec<>("Picked", Codec.BOOLEAN), (m, v) -> m.picked = v, m -> m.picked)
        .documentation("Prefer the manually chosen charge while deliveries remain compatible.").add()
        .append(new KeyedCodec<>("InputMode", Codec.STRING),
            (m, v) -> m.inputMode = InputMode.read(v, InputMode.AUTO), m -> m.inputMode.name())
        .documentation("Automatic charge sorting or a chosen tray routing mode.").add()
        .append(new KeyedCodec<>("Steps", Codec.INTEGER), (m, v) -> m.steps = v, m -> m.steps)
        .documentation("Heating and cooling steps already completed.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), AtomicForge::input)
        .documentation("Ingredients in recipe order.").add()
        .append(new KeyedCodec<>("ReviewedTrays", Codec.BOOLEAN), (m, v) -> m.restoreOrder = v, AtomicForge::reviewedTrays)
        .documentation("The current contents have been sorted, including any leftovers.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), AtomicForge::output)
        .documentation("Finished products.").add()
        .afterDecode(AtomicForge::validate)
        .build();

    private long optical, laserEnergy;
    private boolean beamActive;

    /** The lens accepts additional power from each unobstructed beam, independently of cable limits. */
    public long laser(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0, getCapacity() - energy);
        if (!simulate && accepted > 0) {
            energy += accepted;
            laserEnergy += accepted;
            optical += accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    private final SimpleItemContainer input = new SimpleItemContainer((short) 3);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final ItemPort products = new ContainerPort(List.of(), List.of(output));
    private InputMode inputMode = InputMode.AUTO;
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long energy;
    private int water;
    private int selected;
    private boolean picked;
    private int steps;
    private int fraction;
    private int lastLeft;
    private int lastRight;
    private boolean restoreOrder;
    private final ItemStack[] reviewed = new ItemStack[3];
    private int received;
    private long ticks;
    private float speedFactor = 1;
    private Status status = Status.IDLE;
    private ItemStack result;

    public AtomicForge() {
        for (short i = 0; i < 3; i++) {
            input.setSlotFilter(FilterActionType.ADD, i, (action, container, slot, stack) -> takes(slot, stack));
        }
    }

    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public InputMode inputMode() { return inputMode; }

    /** Applies to new deliveries only. A change of routing never moves stock or resets paid heat. */
    public void cycleInputMode() {
        inputMode = inputMode.next(true);
        delivered();
    }

    /** Pipe deliveries already chose their slots. Only a fresh menu deposit needs balancing. */
    void delivered() {
        rememberInputs();
        lastLeft = held(1);
        lastRight = held(2);
    }
    public Status status() { return status; }
    public boolean working() { return beamActive || status == Status.HEATING || status == Status.COOLING; }
    public boolean busy() { return steps > 0; }
    public int selected() { return selected; }
    public ForgeRecipe recipe() { return ForgeRecipe.ALL.get(selected); }
    public int cost() { return recipe().energy(); }
    public int opticalCost() { return recipe().opticalCost(); }
    boolean picked() { return picked; }
    public int requiredWater() { return recipe().water(); }
    public int water() { return water; }
    public int waterCapacity() { return 4000; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public float speedFactor() { return speedFactor; }
    public float progressShare() {
        return status == Status.FOCUSING ? Math.min(1f, (float) laserEnergy / opticalCost()) : (float) steps / recipe().steps();
    }

    public float heatShare() {
        ForgeRecipe r = recipe();
        return steps < r.heatingSteps() ? (float) steps / r.heatingSteps() : (float) (r.steps() - steps) / r.coolingSteps();
    }

    public boolean takes(int slot, @Nullable ItemStack stack) {
        if (slot < 0 || slot >= 3 || ItemStack.isEmpty(stack)) return false;
        if (ForgePort.slot(recipe(), stack) >= 0 && compatible(recipe())) {
            return recipe().ingredient(slot).equals(stack.getItemId());
        }
        if (busy()) return false;
        boolean ordered = false;
        for (var candidate : ForgeRecipe.ALL) {
            if (ForgePort.slot(candidate, stack) < 0 || !compatible(candidate)) continue;
            if (candidate.ingredient(slot).equals(stack.getItemId())) return true;
            ordered = true;
        }
        // A manual deposit can use a spare tray until the next tick resolves ambiguous earlier stock.
        return inputMode == InputMode.AUTO && !ordered && ItemStack.isEmpty(input.getItemStack((short) slot))
            && ForgePort.acceptsUnordered(this, stack);
    }

    private boolean compatible(ForgeRecipe candidate) {
        for (short slot = 0; slot < 3; slot++) {
            var held = input.getItemStack(slot);
            if (!ItemStack.isEmpty(held) && !candidate.ingredient(slot).equals(held.getItemId())) return false;
        }
        return true;
    }

    // Only a fresh manual deposit needs a search. A withdrawal or finishing a bulk
    // job must not silently spend surplus ingredients on a different product.
    private boolean rememberInputs() {
        boolean added = false;
        for (short i = 0; i < reviewed.length; i++) {
            var old = reviewed[i];
            var now = reviewed[i] = input.getItemStack(i);
            if (!ItemStack.isEmpty(now) && (ItemStack.isEmpty(old) || now.getQuantity() > old.getQuantity()
                    || !now.getItemId().equals(old.getItemId()))) added = true;
        }
        return added;
    }

    private boolean reviewedTrays() {
        for (short i = 0; i < reviewed.length; i++) {
            if (!java.util.Objects.equals(reviewed[i], input.getItemStack(i))) return false;
        }
        return true;
    }

    private boolean detect() {
        if (!rememberInputs() || busy()) return false;
        int ordered = -1;
        if (compatible(recipe())) {
            if (picked || inputMode != InputMode.AUTO || stocked()) return false;
            ordered = selected;
        } else {
            for (int i = 0; i < ForgeRecipe.ALL.size(); i++) {
                if (compatible(ForgeRecipe.ALL.get(i))) {
                    ordered = i;
                    break;
                }
            }
        }
        if (inputMode == InputMode.AUTO) return ForgePort.arrange(this, ordered);
        return ordered >= 0 && select(ordered, false);
    }

    /** Selection cannot transfer paid heat or strand an ingredient in an incompatible slot. */
    public boolean select(int index) { return select(index, true); }

    boolean select(int index, boolean manual) {
        if (busy() || index < 0 || index >= ForgeRecipe.ALL.size()) {
            return false;
        }
        var next = ForgeRecipe.ALL.get(index);
        for (short slot = 0; slot < 3; slot++) {
            var held = input.getItemStack(slot);
            if (!ItemStack.isEmpty(held) && !next.ingredient(slot).equals(held.getItemId())) {
                return false;
            }
        }
        selected = index;
        picked = manual;
        result = null;
        fraction = 0;
        lastLeft = lastRight = 0;
        return true;
    }

    /** A menu click deposits its entire stack in one tray. Split new stock, but leave withdrawals alone. */
    public boolean balance() {
        if (inputMode == InputMode.ORDERED || inputMode == InputMode.SIDED
                || !recipe().ingredient(1).equals(recipe().ingredient(2))) {
            return false;
        }
        int left = held(1), right = held(2);
        int transfer = (left - right) / 2;
        boolean moved = false;
        if ((left > lastLeft || right > lastRight) && transfer != 0) {
            short from = (short) (transfer > 0 ? 1 : 2);
            moved = Containers.move(input, from, input, (short) (3 - from), Math.abs(transfer)) > 0;
        }
        if (moved) rememberInputs();
        lastLeft = moved ? held(1) : left;
        lastRight = moved ? held(2) : right;
        return moved;
    }

    private int held(int slot) {
        var stack = input.getItemStack((short) slot);
        return takes(slot, stack) ? stack.getQuantity() : 0;
    }

    public boolean canCancel() { return busy() && (status == Status.PAUSED || !stocked()); }

    /** Vent the paid heat after removing stock or pausing. A powered, loaded batch would immediately restart. */
    public boolean cancel() {
        if (!canCancel()) {
            return false;
        }
        steps = 0;
        fraction = 0;
        status = Status.IDLE;
        return true;
    }

    @Override public long getAmount() { return energy; }
    public long laserEnergy() { return laserEnergy; }

    @Override
    public long getCapacity() {
        long available = Math.max(BUFFER, energy);
        // Reserve room for one dry charge even when a cable has filled the ordinary buffer.
        long needed = energy - laserEnergy + opticalCost();
        return needed > available && !busy() && water < requiredWater() && stocked() ? needed : available;
    }

    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    public void setEnergy(long amount) {
        energy = Math.clamp(amount, 0, BUFFER);
        laserEnergy = 0;
    }

    /** Only charge added from this particular item may increase its optical share. */
    void restoreEnergy(long total, long credit) {
        laserEnergy += Math.clamp(credit, 0, total - energy);
        energy = Math.min(total, BUFFER + laserEnergy);
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(amount, Math.min(4096 - received, BUFFER - energy)));
        if (!simulate && accepted > 0) {
            energy += accepted;
            received += (int) accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction side) {
        return inputMode.canInsert(side) || inputMode.canExtract(side) ? new ForgePort(this, side, products) : null;
    }

    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return water == 0 ? "" : "Water"; }
        @Override public int capacity() { return waterCapacity(); }
        @Override public int amount() { return water; }
        @Override public boolean canExtract() { return false; }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            int accepted = "Water".equals(id) ? Math.clamp(amount, 0, capacity() - water) : 0;
            if (!simulate) {
                water += accepted;
            }
            return accepted;
        }
    };

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return side == null || side.dy == 0 ? inlet : null;
    }

    List<ItemStack> contents() {
        var items = Containers.stacks(input);
        items.addAll(Containers.stacks(output));
        return items;
    }

    private boolean stocked() {
        for (short slot = 0; slot < 3; slot++) {
            var held = input.getItemStack(slot);
            if (ItemStack.isEmpty(held) || !recipe().ingredient(slot).equals(held.getItemId()) || held.getQuantity() < recipe().quantity(slot)) {
                return false;
            }
        }
        return true;
    }

    private boolean fits() {
        if (result == null) {
            result = new ItemStack(recipe().product(), recipe().count());
        }
        var there = output.getItemStack((short) 0);
        int limit = result.getItem().getMaxStack();
        return ItemStack.isEmpty(there) ? result.getQuantity() <= limit
            : result.isStackableWith(there) && result.getQuantity() <= limit - there.getQuantity();
    }

    private Status check() {
        if (!busy() && input.isEmpty()) {
            return output.isEmpty() ? Status.IDLE : Status.READY;
        }
        if (!stocked()) {
            return Status.NEED_ITEMS;
        }
        if (!fits()) {
            return Status.FULL;
        }
        if (water < requiredWater()) {
            return !busy() && laserEnergy > 0 ? Status.FOCUSING : Status.NEED_WATER;
        }
        if (steps >= recipe().heatingSteps()) {
            return Status.COOLING;
        }
        return energy < ForgeRecipe.STEP_COST ? Status.NO_ENERGY : Status.HEATING;
    }

    /** Four clock units per step let each of eight cores add a quarter step per second per extra tier. */
    boolean tick(int rate, float quality, boolean paused) {
        received = 0;
        ticks++;
        int units = 80 + Math.round(8 * (Math.clamp(quality, 1, 7) - 1));
        // Optical power drives extra clock steps. Every heating step still pays the full cost.
        units += (int) Math.min(80L * 127, optical * Math.max(rate, 1) * 4 / ForgeRecipe.STEP_COST);
        boolean receivedBeam = optical > 0;
        optical = 0;
        beamActive = false;
        speedFactor = units / 80f;
        boolean changed = quality > 0 && (detect() | balance());
        status = paused || quality <= 0 ? Status.PAUSED : check();
        if (status == Status.FOCUSING) {
            fraction = 0;
            beamActive = receivedBeam;
            if (laserEnergy < opticalCost()) return changed;
            if (!finish()) {
                status = Status.FULL;
                beamActive = false;
                return changed;
            }
            energy -= opticalCost();
            laserEnergy -= opticalCost();
            used.add(ticks, opticalCost());
            lastLeft = held(1);
            lastRight = held(2);
            beamActive = true;
            status = check();
            return true;
        }
        if (!working()) {
            fraction = 0;
            return changed;
        }
        int threshold = 4 * Math.max(1, rate);
        fraction += units;
        while (fraction >= threshold) {
            fraction -= threshold;
            if (status == Status.HEATING) {
                energy -= ForgeRecipe.STEP_COST;
                // Use cable power first. Optical energy spent here cannot also pay for a dry batch.
                laserEnergy = Math.min(laserEnergy, energy);
                used.add(ticks, ForgeRecipe.STEP_COST);
            } else if (steps + 1 == recipe().steps()) {
                if (!finish()) {
                    status = Status.FULL;
                    fraction = 0;
                    break;
                }
                water -= requiredWater();
                steps = 0;
                lastLeft = held(1);
                lastRight = held(2);
                // Avoid dropping the activity signal between consecutive, fully supplied batches.
                status = check();
                return true;
            }
            changed = true;
            steps++;
            if (fraction >= threshold) {
                status = check();
                if (!working()) {
                    fraction = 0;
                    break;
                }
            }
        }
        return changed;
    }

    /** All four slots are private to this controller. Roll back a rejected or partial transaction. */
    private boolean finish() {
        var previous = output.getItemStack((short) 0);
        ItemStack[] saved = new ItemStack[3];
        short removed = 0;
        for (; removed < 3; removed++) {
            saved[removed] = input.getItemStack(removed);
            if (!input.removeItemStackFromSlot(removed, recipe().quantity(removed)).succeeded()) {
                break;
            }
        }
        if (removed == 3) {
            var added = output.addItemStackToSlot((short) 0, result, false, true);
            if (added.succeeded() && ItemStack.isEmpty(added.getRemainder())) {
                rememberInputs();
                return true;
            }
            if (ItemStack.isEmpty(previous)) {
                output.removeItemStackFromSlot((short) 0);
            } else {
                output.setItemStackForSlot((short) 0, previous, false);
            }
        }
        for (short i = 0; i < removed; i++) {
            input.setItemStackForSlot(i, saved[i], false);
        }
        return false;
    }

    private void restoreRecipe(String id) {
        selected = -1;
        for (int i = 0; i < ForgeRecipe.ALL.size(); i++) {
            if (ForgeRecipe.ALL.get(i).id().equals(id)) {
                selected = i;
                break;
            }
        }
    }

    private void validate() {
        energy = Math.clamp(energy, 0, MAX_STORED);
        laserEnergy = Math.clamp(laserEnergy, 0, energy);
        energy = Math.min(energy, BUFFER + laserEnergy);
        if (selected < 0 || steps < 0 || steps >= recipe().steps()) {
            selected = Math.max(0, selected);
            steps = 0;
        }
        if (inputMode == InputMode.EVEN || restoreOrder) delivered();
    }

    @Override
    public AtomicForge clone() {
        AtomicForge copy = new AtomicForge();
        copy.energy = energy;
        copy.laserEnergy = laserEnergy;
        copy.beamActive = beamActive;
        copy.water = water;
        copy.selected = selected;
        copy.picked = picked;
        copy.inputMode = inputMode;
        copy.steps = steps;
        copy.lastLeft = lastLeft;
        copy.lastRight = lastRight;
        copy.status = status;
        copy.speedFactor = speedFactor;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        System.arraycopy(reviewed, 0, copy.reviewed, 0, reviewed.length);
        return copy;
    }
}
