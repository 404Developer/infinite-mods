package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The trays, controller settings and paid work live on the machine, independently of any open page. */
public final class ArcaneMachine implements BlockConfigSync.Configurable<ArcaneMachine>, EnergyStorage, ItemPorts.Station {
    public enum Kind { RUNE, HATCH, VAULT }
    public enum State {
        IDLE, RUNNING, PAUSED, NEED_POWER, NEED_ITEM, NEED_CRYSTAL, COLLECT, INCOMPATIBLE,
        NO_PLAYER, DISABLED, OCCUPIED, TOO_MANY, COOLING, DONE
    }

    public static final String CRYSTAL = "Circuitry_Rune_Crystal";
    public static final int VAULT_SLOTS = 8;
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int ITEM_COST = 8;
    private static final long BASE = 100_000L;
    private static final long VAULT_LIMIT = 1_000_000L * 7 * 26;

    public static final BuilderCodec<ArcaneMachine> CODEC = BuilderCodec.builder(ArcaneMachine.class, ArcaneMachine::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, v) -> m.configure(Kind.valueOf(v)), m -> m.kind.name()).add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, ArcaneMachine::getAmount).add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), m -> m.input).add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), m -> m.output).add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (m, v) -> m.owner = v, m -> m.owner).add()
        .append(new KeyedCodec<>("Pipes", Codec.BOOLEAN), (m, v) -> m.pipes = v, m -> m.pipes).add()
        .append(new KeyedCodec<>("Repeat", Codec.BOOLEAN), (m, v) -> m.repeat = v, m -> m.repeat).add()
        .append(new KeyedCodec<>("Share", Codec.BOOLEAN), (m, v) -> m.shared = v, m -> m.shared).add()
        .append(new KeyedCodec<>("Pattern", Codec.STRING), (m, v) -> m.pattern = v, m -> m.pattern).add()
        .append(new KeyedCodec<>("Capture", Codec.STRING), (m, v) -> m.captured = v, m -> m.captured).add()
        .append(new KeyedCodec<>("Operation", Codec.STRING), (m, v) -> m.action = Runes.Action.of(v), m -> m.action.name()).add()
        .append(new KeyedCodec<>("Species", Codec.INTEGER), (m, v) -> m.species = v, m -> m.species).add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (m, v) -> m.remaining = v, m -> m.remaining).add()
        .append(new KeyedCodec<>("Work", Codec.INTEGER), (m, v) -> m.progress = v, m -> m.progress).add()
        .afterDecode(ArcaneMachine::validate).build();

    private Kind kind;
    private SimpleItemContainer input;
    private final SimpleItemContainer output = new SimpleItemContainer((short) 2);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate outgoing = new EnergyRate();
    private long ticks, energy, received, sent;
    private float quality = 1;
    private long limit = BASE;
    private UUID owner;
    private boolean pipes, shared, paused, repeat;
    private String pattern = "";
    private String captured = "";
    private Runes.Action action = Runes.Action.TEMPER;
    private int species, remaining, progress;
    private int pulse, retry;
    private State state = State.IDLE;
    private ItemStack previewItem;
    private Runes.Result preview;
    private Runes.Action previewAction;
    // Only an actual placement by the owner authorizes a capture. A reload cancels this short-lived permission.
    String offer = "";
    long expiry;

    public ArcaneMachine() { configure(Kind.RUNE); }

    private void configure(Kind value) {
        kind = value;
        short slots = (short) switch (kind) {
            case RUNE -> 2;
            case HATCH -> 1;
            case VAULT -> VAULT_SLOTS;
        };
        if (input != null && input.getCapacity() == slots) return;
        var next = new SimpleItemContainer(slots);
        if (input != null) Containers.copy(input, next);
        input = next;
        for (short slot = 0; slot < slots; slot++) {
            input.setSlotFilter(FilterActionType.ADD, slot, (op, items, i, stack) -> accepts(i, stack));
        }
    }

    private void validate() {
        setEnergy(energy);
        species = Math.clamp(species, 0, Habitat.SPECIES.size() - 1);
        remaining = owner == null || kind == Kind.VAULT ? 0 : Math.clamp(remaining, 0, kind == Kind.RUNE ? 1 : 3);
        progress = remaining == 0 ? 0 : Math.clamp(progress, 0, duration() - 1);
        if (owner == null) pipes = shared = false;
        if (kind != Kind.RUNE || remaining == 0) repeat = false;
        if (!ArcaneMachines.STONES.contains(captured)) captured = "";
    }

    public Kind kind() { return kind; }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public boolean owned() { return owner != null; }
    public boolean owner(UUID player) { return owner != null && owner.equals(player); }
    public boolean accessible(UUID player) { return owner(player) || kind == Kind.VAULT && shared; }
    public boolean pipes() { return pipes; }
    public boolean repeat() { return repeat; }
    public boolean shared() { return shared; }
    public String pattern() { return pattern; }
    public String captured() { return captured; }
    public float quality() { return quality; }
    public String species() { return Habitat.SPECIES.get(species); }
    public Runes.Action action() { return action; }
    public int remaining() { return remaining; }
    public int duration() { return kind == Kind.HATCH ? 120 : 60; }
    public float progress() { return (float) progress / duration(); }
    public State state() { return state; }
    public boolean working() { return !paused && (state == State.RUNNING || pulse > 0); }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float outPerTick() { return outgoing.perTick(ticks); }
    public long fittedCapacity() { return limit; }

    public boolean claim(UUID player) {
        if (owner == null && player != null) owner = player;
        return owner(player);
    }

    public boolean togglePipes(UUID player) {
        if (!owner(player)) return false;
        pipes = !pipes;
        return true;
    }

    public boolean toggleShare(UUID player) {
        if (kind != Kind.VAULT || !owner(player)) return false;
        shared = !shared;
        return true;
    }

    /** A filter learns an item ID, never an extra copy of the sample or its contents. */
    public boolean filter(UUID player) {
        if (kind != Kind.VAULT || !owner(player)) return false;
        if (!pattern.isEmpty()) {
            pattern = "";
            return true;
        }
        var first = input.getItemStack((short) 0);
        if (ItemStack.isEmpty(first)) return false;
        pattern = first.getItemId();
        return true;
    }

    public boolean accepts(int slot, @Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || slot < 0 || slot >= input.getCapacity()) return false;
        return switch (kind) {
            case VAULT -> pattern.isEmpty() || pattern.equals(stack.getItemId());
            case RUNE -> slot == 0 ? Runes.accepts(stack) : CRYSTAL.equals(stack.getItemId());
            case HATCH -> CRYSTAL.equals(stack.getItemId());
        };
    }

    public boolean select(UUID player, int option) {
        if (!owner(player) || remaining != 0 || option < 0) return false;
        if (kind == Kind.HATCH && option < Habitat.SPECIES.size()) {
            species = option;
        } else if (kind == Kind.RUNE && option < Runes.Action.values().length) {
            action = Runes.Action.values()[option];
        } else return false;
        state = State.IDLE;
        return true;
    }

    public boolean start(UUID player, int count) {
        if (!owner(player) || kind == Kind.VAULT || remaining != 0
                || count != 1 && (kind != Kind.HATCH || count != 3)) return false;
        remaining = count;
        progress = retry = 0;
        state = State.IDLE;
        return true;
    }

    public boolean stop(UUID player) {
        if (!owner(player) || remaining == 0) return false;
        repeat = false;
        remaining = progress = retry = 0;
        state = State.IDLE;
        return true;
    }

    public boolean startLoop(UUID player) {
        if (kind != Kind.RUNE || !start(player, 1)) return false;
        repeat = true;
        return true;
    }

    @Nullable
    public Runes.Result recipe() {
        if (kind != Kind.RUNE) return null;
        var item = input.getItemStack((short) 0);
        if (previewItem != item || previewAction != action) {
            preview = Runes.preview(action, item);
            previewAction = action;
            previewItem = item;
        }
        return preview;
    }

    public long cost() {
        if (kind == Kind.HATCH) return Habitat.COST;
        if (kind == Kind.VAULT) return ArcaneMachines.CAPTURE_COST;
        var result = recipe();
        return result == null ? 0 : result.cost();
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return Math.max(energy, limit); }
    @Override public boolean canExtract() { return kind == Kind.VAULT && !paused; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0, kind == Kind.VAULT ? VAULT_LIMIT : BASE); }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(Math.min(amount, limit - energy), (kind == Kind.VAULT ? 5000 : 1000) - received));
        if (!simulate && accepted > 0) {
            received += accepted;
            incoming.add(ticks, accepted);
            energy += accepted;
        }
        return accepted;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        if (!canExtract()) return 0;
        long paid = Math.max(0, Math.min(amount, Math.min(energy, 5000 - sent)));
        if (!simulate && paid > 0) {
            sent += paid;
            spend(paid);
        }
        return paid;
    }

    private void spend(long cost) {
        outgoing.add(ticks, cost);
        energy -= cost;
        pulse = 15;
    }

    void capture(String id) {
        captured = id;
        offer = "";
        spend(ArcaneMachines.CAPTURE_COST);
    }

    public boolean release(UUID player) {
        if (!owner(player) || kind != Kind.VAULT || captured.isEmpty() || !output.isEmpty()) return false;
        if (!output.setItemStackForSlot((short) 0, new ItemStack(captured), false).succeeded()) return false;
        captured = "";
        pulse = 15;
        return true;
    }

    /** Installed cores set the baseline. Average real imports add a quadratic boost while the block is held. */
    void begin(float grade, boolean signal) {
        quality = Math.clamp(grade, 1, 7);
        if (kind == Kind.VAULT) {
            // Sample the completed tick before rotating the rate window to the next empty slot.
            double rate = Math.min(5, inPerTick() / 1000.0);
            limit = captured.isEmpty() ? BASE : Math.round(1_000_000.0 * quality * (1 + rate * rate));
            if (received > 0 && !captured.isEmpty()) pulse = 15;
        }
        ticks++;
        received = sent = 0;
        if (pulse > 0) pulse--;
        paused = signal;
        if (signal) state = State.PAUSED;
        else if (state == State.PAUSED) state = State.IDLE;
    }

    /** Preparation is free. Settle the complete bill only when the item or validated animal actually exists. */
    boolean step(Supplier<State> hatch) {
        if (paused || remaining == 0) return false;
        if (retry > 0) {
            retry--;
            return false;
        }
        var result = recipe();
        if (kind == Kind.RUNE) {
            if (!output.isEmpty()) return waitFor(State.COLLECT);
            if (ItemStack.isEmpty(input.getItemStack((short) 0))) return waitFor(State.NEED_ITEM);
            if (result == null) return waitFor(State.INCOMPATIBLE);
        }
        short fuelSlot = (short) (kind == Kind.HATCH ? 0 : 1);
        var fuel = input.getItemStack(fuelSlot);
        int needed = result == null ? 1 : result.crystals();
        if (needed > 0 && (!accepts(fuelSlot, fuel) || fuel.getQuantity() < needed)) return waitFor(State.NEED_CRYSTAL);
        long price = cost();
        if (energy < price) return waitFor(State.NEED_POWER);
        state = State.RUNNING;
        if (++progress < duration()) return true;

        var original = input.getItemStack((short) 0);
        if (needed > 0 && !input.removeItemStackFromSlot(fuelSlot, needed).succeeded()) return waitFor(State.NEED_CRYSTAL);
        State outcome = State.OCCUPIED;
        try {
            outcome = result == null ? hatch.get() : deliver(result);
        } catch (RuntimeException failure) {
            // A provider failure must not cause a second uncontrolled attempt on every following tick.
            remaining = progress = 0;
            repeat = false;
            state = kind == Kind.HATCH ? State.DISABLED : State.INCOMPATIBLE;
            LOGGER.atWarning().withCause(failure).log("Stopped %s operation and restored its input", kind);
            return true;
        } finally {
            if (outcome != State.DONE) {
                if (needed > 0) input.setItemStackForSlot(fuelSlot, fuel, false);
                if (result != null) {
                    // The tray was empty at the start. Roll back either half of a failed recovery.
                    if (!output.isEmpty()) {
                        for (short i = 0; i < output.getCapacity(); i++) output.removeItemStackFromSlot(i);
                    }
                    input.setItemStackForSlot((short) 0, original, false);
                }
            }
        }
        if (outcome != State.DONE) {
            retry = 30;
            progress = duration() - 1;
            state = outcome;
            return true;
        }
        spend(price);
        if (!repeat) remaining--;
        progress = 0;
        state = State.DONE;
        return true;
    }

    private boolean waitFor(State next) {
        state = next;
        return false;
    }

    private State deliver(Runes.Result result) {
        if (!output.isEmpty() || !input.removeItemStackFromSlot((short) 0, 1).succeeded()) return State.COLLECT;
        if (!output.setItemStackForSlot((short) 0, result.item(), false).succeeded()) return State.COLLECT;
        if (result.recovered() > 0 && !output.setItemStackForSlot((short) 1,
                new ItemStack(CRYSTAL, result.recovered()), false).succeeded()) {
            return State.COLLECT;
        }
        return State.DONE;
    }

    @Override @Nullable
    public ItemPort handPort(Direction side, @Nullable ItemStack held) {
        return kind == Kind.VAULT ? null : port(side);
    }

    /** Previously issued handles also see a revoked permission, pause signal or changed pattern. */
    @Override
    public ItemPort port(@Nullable Direction side) {
        boolean archive = kind == Kind.VAULT;
        boolean feed = side != Direction.DOWN;
        boolean take = (side == null || side == Direction.DOWN) && kind != Kind.HATCH;
        var contents = new ContainerPort(List.of(input), List.of(archive ? input : output));
        return new ItemPort() {
            @Override public boolean canInsert() { return pipes && feed && !paused; }
            @Override public boolean canExtract() { return pipes && take && !paused; }

            private int allowance(int max) {
                return archive ? (int) Math.min(energy / ITEM_COST, max) : max;
            }

            @Override
            public int insert(@Nonnull ItemStack item, boolean simulate) {
                if (!canInsert() || ItemStack.isEmpty(item)) return 0;
                int max = allowance(item.getQuantity());
                if (max <= 0) return 0;
                int moved = contents.insert(item.withQuantity(max), simulate);
                if (archive && moved > 0 && !simulate) spend((long) moved * ITEM_COST);
                return moved;
            }

            @Override @Nullable
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                if (!canExtract() || allowance(max) <= 0) return null;
                var item = contents.extract(allowance(max), filter, simulate);
                if (archive && !simulate && !ItemStack.isEmpty(item)) spend((long) item.getQuantity() * ITEM_COST);
                return item;
            }
        };
    }

    List<ItemStack> contents() {
        var items = new ArrayList<>(Containers.stacks(input));
        items.addAll(Containers.stacks(output));
        if (!captured.isEmpty()) items.add(new ItemStack(captured));
        return items;
    }

    @Override
    public void copySettingsFrom(@Nonnull ArcaneMachine template) {
        configure(template.kind);
        validate();
    }

    @Override @Nonnull
    public ArcaneMachine clone() {
        var copy = new ArcaneMachine();
        copy.configure(kind);
        copy.owner = owner;
        copy.energy = energy;
        copy.pipes = pipes;
        copy.repeat = repeat;
        copy.shared = shared;
        copy.pattern = pattern;
        copy.captured = captured;
        copy.species = species;
        copy.action = action;
        copy.remaining = remaining;
        copy.progress = progress;
        copy.state = state;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        return copy;
    }
}
