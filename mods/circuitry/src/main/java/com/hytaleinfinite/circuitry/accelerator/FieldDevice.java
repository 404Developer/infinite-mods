package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.transport.ItemFaces;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/** Shared power buffer and trays. Inputs stay visible and recoverable up to the final paid tick. */
public abstract class FieldDevice implements Component<ChunkStore>, EnergyStorage, ItemFaces.Controller {
    public enum Status {
        OFF("Stopped · press Run"), SIGNAL("Turn off the controller signal"), BUILD("Complete the assembly"),
        PATH("Check the field path"), LOCKED("Research needed"), INPUT("Load the listed ingredients"),
        FULL("Empty the output tray"), POWER("Needs energy"), WORKING("Working"), READY("Batch complete");

        final String text;
        Status(String text) { this.text = text; }
    }

    record Process(String id, String title, String first, int count, String second, String output, int yield,
                   int cost, int duration, int tier) {
        String input(int slot) { return slot == 0 ? first : second; }
        int quantity(int slot) { return slot == 0 ? count : 1; }
    }

    static final String WAFER = "Circuitry_Prism_Wafer";
    static final String MATRIX = "Circuitry_Prism_Matrix";
    static final String EXOTIC = "Circuitry_Exotic_Matter";
    static final String PHASE = "Circuitry_Phase_Crystal";
    static final String ECHO = "Circuitry_Echo_Shard";
    static final String CORE = "Circuitry_Quantum_Core";

    static <T extends FieldDevice> BuilderCodec.Builder<T> codec(Class<T> type, Supplier<T> factory) {
        return BuilderCodec.builder(type, factory)
            .append(new KeyedCodec<>("AllFacesBy", Codec.UUID_STRING),
                (m, v) -> m.faces = new ItemFaces(v), m -> m.faces.operator()).add()
            .append(new KeyedCodec<>("Energy", Codec.LONG), FieldDevice::setEnergy, FieldDevice::getAmount).add()
            .append(new KeyedCodec<>("RemainderE", Codec.DOUBLE), (m, n) -> m.remainderE = PowerClock.remainder(n),
                m -> m.remainderE).add()
            .append(new KeyedCodec<>("Enabled", Codec.BOOLEAN), (m, v) -> m.enabled = v, FieldDevice::enabled).add()
            .append(new KeyedCodec<>("Process", Codec.STRING), FieldDevice::restore, m -> m.process().id).add()
            .append(new KeyedCodec<>("Work", Codec.DOUBLE), (m, v) -> m.work = v, m -> m.work).add()
            .append(new KeyedCodec<>("Batches", Codec.INTEGER), (m, v) -> m.batches = Math.max(0, v), m -> m.batches).add()
            .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input()), FieldDevice::input).add()
            .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output()), FieldDevice::output).add();
    }

    ItemFaces faces = new ItemFaces(null);
    private final List<Process> processes;
    private final SimpleItemContainer input;
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private final ItemPort room = ContainerPort.of(output);
    private final ItemPort feed;
    private final ItemPort collect = new ContainerPort(List.of(), List.of(output));
    private final ItemPort whole;
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private int selected;
    private ItemStack result;
    private long energy;
    double remainderE;
    private int received;
    long ticks;
    int batches;
    boolean enabled = true;
    boolean edited;
    double work;
    Status status = Status.INPUT;

    FieldDevice(List<Process> processes, int slots) {
        this.processes = processes;
        input = new SimpleItemContainer((short) slots);
        for (short i = 0; i < slots; i++) {
            input.setSlotFilter(FilterActionType.ADD, i, (action, inventory, slot, stack) -> takes(slot, stack));
        }
        feed = new ContainerPort(List.of(input), List.of());
        whole = new ContainerPort(List.of(input), List.of(output));
    }

    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public boolean enabled() { return enabled; }
    public boolean working() { return status == Status.WORKING; }
    public Status status() { return status; }
    public String statusText() {
        if (status == Status.INPUT || status == Status.FULL) {
            String hint = loadingHint();
            if (!hint.isEmpty()) return hint;
        }
        return status.text;
    }
    public int recipe() { return selected; }
    public int recipeCount() { return processes.size(); }
    public String recipeName() { return process().title; }
    public int cost() { return process().cost; }
    public double costPerTick(int tps) { return PowerClock.units(cost(), 1.0 / Math.max(1, tps)); }
    double due(int tps) { return remainderE + costPerTick(tps); }
    public int batches() { return batches; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public abstract float progressShare();
    public boolean locked() { return false; }
    Process process() { return processes.get(selected); }

    private static String name(String id) {
        return switch (id) {
            case "Circuitry_Core_Carbon" -> "Carbon Machine Core";
            case "Circuitry_Core_Prism" -> "Prism Machine Core";
            default -> (id.startsWith("Circuitry_") ? id.substring("Circuitry_".length()) : id).replace('_', ' ');
        };
    }

    private static String label(int quantity, String id) {
        return quantity + " " + name(id);
    }

    static String ingredients(Process p) {
        return label(p.count, p.first) + (p.second.isEmpty() ? "" : " + " + label(1, p.second));
    }

    public String ingredients() { return ingredients(process()); }
    public String product() { return label(process().yield, process().output); }

    /** Changing programs keeps all stacks. Explain any leftovers before asking for fresh ingredients. */
    public String loadingHint() {
        if (locked()) return "";
        Process p = process();
        String missing = "";
        for (short i = 0; i < input.getCapacity(); i++) {
            var held = input.getItemStack(i);
            if (!ItemStack.isEmpty(held) && !p.input(i).equals(held.getItemId())) {
                return "Remove " + name(held.getItemId()) + " from input " + (i + 1);
            }
            int need = p.quantity(i) - (ItemStack.isEmpty(held) ? 0 : held.getQuantity());
            if (need > 0) {
                missing += (missing.isEmpty() ? "" : " + ") + label(need, p.input(i));
            }
        }
        var tray = output.getItemStack((short) 0);
        if (!ItemStack.isEmpty(tray) && (!p.output.equals(tray.getItemId())
                || tray.getItem().getMaxStack() - tray.getQuantity() < p.yield)) {
            return "Collect " + name(tray.getItemId()) + " from the output";
        }
        return missing.isEmpty() ? "" : "Add " + missing;
    }

    public boolean takes(int slot, @Nullable ItemStack stack) {
        return slot >= 0 && slot < input.getCapacity() && !locked() && !ItemStack.isEmpty(stack)
            && process().input(slot).equals(stack.getItemId());
    }

    public boolean takes(@Nullable ItemStack stack) {
        return takes(0, stack) || takes(1, stack);
    }

    public void toggle() {
        enabled = !enabled;
        edited = true;
    }

    public void cycleRecipe() {
        selectRecipe((selected + 1) % recipeCount());
    }

    public boolean selectRecipe(int index) {
        if (index < 0 || index >= processes.size()) {
            return false;
        }
        if (index != selected) {
            selected = index;
            result = null;
            work = 0;
            status = !enabled ? Status.OFF : locked() ? Status.LOCKED : Status.INPUT;
            edited = true;
        }
        return true;
    }

    void restore(String id) {
        selected = -1;
        for (int i = 0; i < recipeCount(); i++) {
            if (processes.get(i).id.equals(id)) {
                selected = i;
                break;
            }
        }
    }

    void validate(double limit) {
        if (selected < 0 || !Double.isFinite(work) || work < 0 || work >= limit) {
            selected = Math.max(0, selected);
            work = 0;
        }
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 524_288; }
    public void setEnergy(long value) { energy = Math.clamp(value, 0, getCapacity()); }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }

    @Override public long insert(long amount, boolean simulate) {
        long accepted = Math.clamp(amount, 0, Math.min(8192 - received, getCapacity() - energy));
        if (!simulate && accepted > 0) {
            energy += accepted;
            received += (int) accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    @Override public ItemFaces itemFaces() { return faces; }
    @Override public boolean changeFaces(ItemFaces shown, UUID user) {
        if (shown != faces || user == null) return false;
        faces = faces.next(user);
        return true;
    }
    @Override public boolean installed(World world, int x, int y, int z) {
        return this instanceof QuantumResearch ? Accelerators.research(world, x, y, z) == this
            : Accelerators.at(world, x, y, z) == this;
    }

    @Override @Nullable public ItemPort port(@Nullable Direction side) {
        var tray = faces.all() || side == null ? whole : side == Direction.UP ? feed : side == Direction.DOWN ? collect : null;
        return tray == null ? null : faces.bind(this, tray);
    }

    List<ItemStack> contents() {
        var items = Containers.stacks(input);
        items.addAll(Containers.stacks(output));
        return items;
    }

    boolean begin() {
        ticks++;
        received = 0;
        boolean changed = edited;
        edited = false;
        return changed;
    }

    Status check(boolean signal, double due) {
        if (!enabled) {
            return Status.OFF;
        }
        if (signal) {
            return Status.SIGNAL;
        }
        if (locked()) {
            return Status.LOCKED;
        }
        for (short slot = 0; slot < input.getCapacity(); slot++) {
            var stack = input.getItemStack(slot);
            if (!takes(slot, stack) || stack.getQuantity() < process().quantity(slot)) {
                var tray = output.getItemStack((short) 0);
                return work == 0 && input.isEmpty() && !ItemStack.isEmpty(tray)
                    && process().output.equals(tray.getItemId()) ? Status.READY : Status.INPUT;
            }
        }
        if (result == null) {
            result = new ItemStack(process().output, process().yield);
        }
        if (room.insert(result, true) != result.getQuantity()) {
            return Status.FULL;
        }
        return energy < PowerClock.whole(due) ? Status.POWER : Status.WORKING;
    }

    /** Work advances only after all checks. A failed final transfer keeps the last paid position. */
    boolean advance(double increment, double target, double due) {
        boolean done = work + increment >= target - 1e-8;
        if (done && !exchange()) {
            status = Status.FULL;
            return false;
        }
        long debit = PowerClock.whole(due);
        remainderE = PowerClock.remainder(due);
        energy -= debit;
        used.add(ticks, debit);
        work = done ? 0 : work + increment;
        if (done && batches < Integer.MAX_VALUE) {
            batches++;
        }
        return done;
    }

    private boolean exchange() {
        ItemStack[] before = new ItemStack[input.getCapacity()];
        var old = output.getItemStack((short) 0);
        for (short i = 0; i < input.getCapacity(); i++) {
            before[i] = input.getItemStack(i);
        }
        boolean complete = false;
        try {
            for (short i = 0; i < input.getCapacity(); i++) {
                if (!input.removeItemStackFromSlot(i, process().quantity(i)).succeeded()) {
                    return false;
                }
            }
            var transaction = output.addItemStackToSlot((short) 0, result, false, true);
            complete = transaction.succeeded() && ItemStack.isEmpty(transaction.getRemainder());
            return complete;
        } finally {
            if (!complete) {
                for (short i = 0; i < input.getCapacity(); i++) {
                    input.setItemStackForSlot(i, before[i], false);
                }
                if (ItemStack.isEmpty(old)) {
                    output.removeItemStackFromSlot((short) 0);
                } else {
                    output.setItemStackForSlot((short) 0, old, false);
                }
            }
        }
    }

    void copyTo(FieldDevice copy) {
        copy.faces = new ItemFaces(faces.operator());
        copy.energy = energy;
        copy.remainderE = remainderE;
        copy.selected = selected;
        copy.enabled = enabled;
        copy.work = work;
        copy.batches = batches;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
    }

    @Override public abstract FieldDevice clone();
}
