package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.Treated;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import javax.annotation.Nullable;

/** Owns each stack exactly once. Display entities are disposable views. */
public final class HandlingUnit implements Component<ChunkStore> {
    public enum Stage { IDLE, PICKUP, DELIVERY, CHARGING, FLIGHT }

    public enum Order {
        ROUND_ROBIN("Round robin"), PRIORITY("First available"), STRICT("Strict rotation");
        final String label;
        Order(String label) { this.label = label; }
        public String label() { return label; }
    }

    static final String ID = "KineticHandling";
    static ComponentType<ChunkStore, HandlingUnit> type;
    static final int RANGE = 32;
    static final int RISE = 32;
    static final int MAX_LOAD = 99;
    static final int[] BATCHES = {1, 4, 8, 16, 32, 64, Integer.MAX_VALUE};

    public static final BuilderCodec<HandlingUnit> CODEC = BuilderCodec.builder(HandlingUnit.class, HandlingUnit::new)
        .documentation("Saved cargo, arm ports, landing spot and filter on a handling station.")
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC), (h, v) -> h.cargo = ItemStack.isEmpty(v) ? null : v, h -> h.cargo)
        .documentation("Actual items on the spring or in the claw.").add()
        .append(new KeyedCodec<>("Finished", Codec.BOOLEAN), (h, v) -> h.finished = v, h -> h.finished)
        .documentation("The spring holds a completed product.").add()
        .append(new KeyedCodec<>("Made", SimpleItemContainer.CODEC), (h, v) -> Containers.copy(v, h.made),
            h -> h.made.isEmpty() ? null : h.made)
        .documentation("Products waiting beside the input on a weighted ejector.").add()
        .append(new KeyedCodec<>("Treated", Treated.CODEC), (h, v) -> h.treated = v, h -> h.treated)
        .documentation("Air processing progress on the spring.").add()
        .append(new KeyedCodec<>("Flights", new ArrayCodec<>(EjectorFlight.CODEC, EjectorFlight[]::new)),
            (h, flights) -> {
                for (var f : flights) if (f != null && !ItemStack.isEmpty(f.cargo)) h.flights.add(f);
            }, h -> h.flights.isEmpty() ? null : h.flights.toArray(EjectorFlight[]::new))
        .documentation("Launched loads in order, oldest first.").add()
        .append(new KeyedCodec<>("Filter", HandlingFilter.CODEC), (h, v) -> h.filter = v, h -> h.filter)
        .documentation("A copy of the applied card.").add()
        .append(new KeyedCodec<>("Goggles", Codec.BOOLEAN), (h, v) -> h.goggles = v, h -> h.goggles)
        .documentation("Decorative spectacles fitted to the arm.").add()
        .append(new KeyedCodec<>("Batch", Codec.INTEGER), (h, v) -> {
            h.batch = Math.clamp(v, 0, BATCHES.length - 1);
            // Older ejectors shared the arm's presets. Keep an explicitly saved load.
            if (h.launchSize < 0) h.launchSize = Math.min(MAX_LOAD, h.batchSize());
        }, h -> h.batch)
        .documentation("Index of the arm load size.").add()
        .append(new KeyedCodec<>("LaunchSize", Codec.INTEGER),
            (h, v) -> h.launchSize = Math.clamp(v, 0, MAX_LOAD), HandlingUnit::launchSize)
        .documentation("Items to wait for on the spring. Zero throws any amount.").add()
        .append(new KeyedCodec<>("Single", Codec.BOOLEAN), (h, v) -> h.single = v, h -> h.single)
        .documentation("Deposit one item per slot instead of a stack.").add()
        .append(new KeyedCodec<>("Pickups", Codec.INTEGER), (h, v) -> mask(h.inputs, v), HandlingUnit::inputs)
        .documentation("Selected arm inputs in local directions.").add()
        .append(new KeyedCodec<>("Deliveries", Codec.INTEGER), (h, v) -> mask(h.outputs, v), HandlingUnit::outputs)
        .documentation("Selected arm outputs in local directions.").add()
        .append(new KeyedCodec<>("MorePickups", Codec.INT_ARRAY), (h, v) -> restore(h.inputs, v), h -> extra(h.inputs))
        .documentation("Pickup positions outside the original eight.").add()
        .append(new KeyedCodec<>("MoreDeliveries", Codec.INT_ARRAY), (h, v) -> restore(h.outputs, v), h -> extra(h.outputs))
        .documentation("Delivery positions outside the original eight.").add()
        .append(new KeyedCodec<>("Order", new EnumCodec<>(Order.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (h, v) -> h.order = v, h -> h.order).documentation("How to choose a port.").add()
        .append(new KeyedCodec<>("LastPickup", Codec.INTEGER), (h, v) -> h.lastInput = Math.clamp(v, -1, ArmReach.COUNT - 1), h -> h.lastInput)
        .documentation("Most recent successful pickup.").add()
        .append(new KeyedCodec<>("LastDelivery", Codec.INTEGER), (h, v) -> h.lastOutput = Math.clamp(v, -1, ArmReach.COUNT - 1), h -> h.lastOutput)
        .documentation("Most recent successful delivery.").add()
        .append(new KeyedCodec<>("Port", Codec.INTEGER), (h, v) -> h.port = Math.clamp(v, 0, ArmReach.COUNT - 1), h -> h.port)
        .documentation("Port currently being visited.").add()
        .append(new KeyedCodec<>("Distance", Codec.INTEGER), (h, v) -> h.distance = Math.clamp(v, 1, RANGE), h -> h.distance)
        .documentation("Blocks forward to the receiving port.").add()
        .append(new KeyedCodec<>("Rise", Codec.INTEGER), (h, v) -> h.rise = Math.clamp(v, -RISE, RISE), h -> h.rise)
        .documentation("Landing height relative to the pad.").add()
        .append(new KeyedCodec<>("Stage", new EnumCodec<>(Stage.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (h, v) -> h.stage = v, h -> h.stage).documentation("Motion to resume on load.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE),
            (h, v) -> h.progress = Double.isFinite(v) ? Math.clamp(v, 0, 1) : 0, h -> h.progress)
        .documentation("Fraction of the current motion completed.").add()
        .append(new KeyedCodec<>("Delivered", Codec.LONG), (h, v) -> h.delivered = Math.max(0, v), h -> h.delivered)
        .documentation("Items actually handed over.").add()
        .afterDecode(h -> {
            h.outputs.andNot(h.inputs);
            if (h.stage == Stage.FLIGHT) {
                // A legacy spring stored its only launched stack in Cargo.
                if (h.cargo != null) h.flights.add(new EjectorFlight(h.cargo, h.distance, h.rise, h.progress));
                h.cargo = null;
                h.begin(Stage.IDLE);
            }
            if (h.stage == Stage.PICKUP && !h.inputs.get(h.port) || h.stage == Stage.DELIVERY && !h.outputs.get(h.port)) {
                h.begin(Stage.IDLE);
            }
        })
        .build();

    private static void mask(BitSet ports, int mask) {
        for (int i = 0; i < 8; i++) ports.set(i, (mask & 1 << i) != 0);
    }

    private static int mask(BitSet ports) {
        int bits = 0;
        for (int i = 0; i < 8; i++) if (ports.get(i)) bits |= 1 << i;
        return bits;
    }

    private static int[] extra(BitSet ports) {
        return ports.length() <= 8 ? null : ports.stream().filter(i -> i >= 8).toArray();
    }

    private static void restore(BitSet ports, int[] saved) {
        if (saved == null) return;
        for (int index : saved) if (index >= 8 && index < ArmReach.COUNT) ports.set(index);
    }

    ItemStack cargo;
    final SimpleItemContainer made = new SimpleItemContainer((short) 4);
    Treated treated = new Treated();
    boolean finished;
    long claimUntil, airUntil;
    final List<EjectorFlight> flights = new ArrayList<>();
    HandlingFilter filter;
    int batch;
    int launchSize = -1;
    boolean single;
    final BitSet inputs = new BitSet();
    final BitSet outputs = new BitSet();
    Order order = Order.ROUND_ROBIN;
    int lastInput = -1, lastOutput = -1;
    int port;
    int distance = 3, rise;
    Stage stage = Stage.IDLE;
    double progress;
    long delivered;

    // Cosmetic delays and live diagnostics never decide when a stack changes hands.
    int openTicks;
    EjectorRiders riders;
    boolean goggles;
    boolean watchingBelt;
    boolean dancing;
    String status = "Idle";

    @Nullable
    public static HandlingUnit at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    private boolean airborne() { return cargo == null && !flights.isEmpty(); }
    public int inFlight() { return flights.size(); }

    public boolean idleStock(long tick) {
        return stage == Stage.IDLE && cargo == null && flights.isEmpty() && made.isEmpty()
            && tick >= claimUntil && tick >= airUntil && openTicks == 0 && (riders == null || riders.idle());
    }
    @Nullable public ItemStack cargo() { return airborne() ? flights.getFirst().cargo : cargo; }
    @Nullable public HandlingFilter filter() { return filter; }

    /** A clipboard can change a supply rule without replacing routes or cargo. */
    public boolean configureFilter(@Nullable HandlingFilter rule) {
        if (rule != null && !rule.ready()) return false;
        filter = rule;
        return true;
    }
    public Stage stage() { return airborne() ? Stage.FLIGHT : stage; }
    public int batchSize() { return BATCHES[batch]; }
    public int launchSize() { return Math.max(0, launchSize); }
    String loadLabel() { return launchSize() == 0 ? "*" : Integer.toString(launchSize); }
    int capacity(ItemStack stack) {
        int max = stack.getItem().getMaxStack();
        return launchSize() == 0 ? max : Math.min(max, launchSize);
    }
    public double progress() { return airborne() ? flights.getFirst().progress : progress; }
    public boolean wholeStack() { return batch == BATCHES.length - 1; }
    public int inputs() { return mask(inputs); }
    public int outputs() { return mask(outputs); }
    public int pickupCount() { return inputs.cardinality(); }
    public int deliveryCount() { return outputs.cardinality(); }
    public boolean goggles() { return goggles; }
    public Order order() { return order; }
    public void order(Order selection) { order = java.util.Objects.requireNonNull(selection); }
    public int distance() { return distance; }
    public int rise() { return rise; }
    public long delivered() { return delivered; }
    public boolean single() { return single; }
    public String status() { return status; }
    public List<ItemStack> contents() {
        if (flights.isEmpty() && made.isEmpty()) return cargo == null ? List.of() : List.of(cargo);
        var items = new ArrayList<ItemStack>(flights.size() + 1);
        for (var flight : flights) items.add(flight.cargo);
        if (cargo != null) items.add(cargo);
        items.addAll(Containers.stacks(made));
        return List.copyOf(items);
    }

    boolean accepts(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (filter == null || filter.accepts(stack));
    }

    void record(int amount) {
        delivered += Math.min(amount, Long.MAX_VALUE - delivered);
    }

    void give(int amount) {
        record(amount);
        int left = cargo.getQuantity() - amount;
        cargo = left > 0 ? cargo.withQuantity(left) : null;
    }

    void begin(Stage next) {
        stage = next;
        progress = 0;
    }

    @Override
    public HandlingUnit clone() {
        var copy = new HandlingUnit();
        copy.cargo = cargo;
        Containers.copy(made, copy.made);
        copy.finished = finished;
        copy.treated = new Treated(treated);
        for (var flight : flights) copy.flights.add(flight.copy());
        copy.filter = filter;
        copy.goggles = goggles;
        copy.batch = batch;
        copy.launchSize = launchSize;
        copy.single = single;
        copy.inputs.or(inputs);
        copy.outputs.or(outputs);
        copy.order = order;
        copy.lastInput = lastInput;
        copy.lastOutput = lastOutput;
        copy.port = port;
        copy.distance = distance;
        copy.rise = rise;
        copy.stage = stage;
        copy.progress = progress;
        copy.delivered = delivered;
        copy.openTicks = openTicks;
        copy.status = status;
        return copy;
    }
}
