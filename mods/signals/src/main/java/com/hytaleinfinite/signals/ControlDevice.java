package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/** Each leaf, dispenser and pad keeps its own remaining time in seconds across a save. */
public final class ControlDevice implements Component<ChunkStore> {
    static ComponentType<ChunkStore, ControlDevice> type;
    public static final BuilderCodec<ControlDevice> CODEC = BuilderCodec
        .builder(ControlDevice.class, ControlDevice::new)
        .documentation("An automatic door, gate, utility dispenser or target pad.")
        .append(new KeyedCodec<>("Setting", Codec.INTEGER), (d, n) -> d.setting = Math.clamp(n, 0, 6), d -> d.setting)
        .documentation("Selected hold time, pulse length or dispenser program.").add()
        .append(new KeyedCodec<>("Remaining", Codec.DOUBLE), (d, t) -> d.remaining = bounded(t, 6.4), d -> d.remaining)
        .documentation("Seconds left on the current hold or pulse.").add()
        .append(new KeyedCodec<>("Leaf", Codec.INTEGER), (d, n) -> d.leaf = Integer.signum(n), d -> d.leaf)
        .documentation("Left or right leaf, zero for a single doorway.").add()
        .append(new KeyedCodec<>("Latched", Codec.BOOLEAN), (d, v) -> d.latched = v, d -> d.latched)
        .documentation("Held open manually.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE), (d, t) -> d.travel = bounded(t, 1), d -> d.travel)
        .documentation("Fraction of travel from closed to open.").add()
        .append(new KeyedCodec<>("Strength", Codec.INTEGER), (d, n) -> d.strength = Math.clamp(n, 0, 15), d -> d.strength)
        .documentation("Active target pulse.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (d, v) -> d.powered = v, d -> d.powered)
        .documentation("Last input, so a held high does not dispense again on reload.").add()
        .append(new KeyedCodec<>("Pending", Codec.INTEGER), (d, n) -> d.pending = Math.clamp(n, 0, 15), d -> d.pending)
        .documentation("Unprocessed input edges or strongest pending strike.").add()
        .append(new KeyedCodec<>("Supply", SimpleItemContainer.CODEC), (d, v) -> d.supply = v, d -> d.supply)
        .documentation("Dispenser feed slots.").add()
        .append(new KeyedCodec<>("Returns", SimpleItemContainer.CODEC), (d, v) -> d.returns = v, d -> d.returns)
        .documentation("Separate tray for converted canisters.").add()
        .build();

    int setting;
    double remaining;
    int leaf;
    boolean latched;
    double travel;
    int strength;
    boolean powered;
    int pending;
    private SimpleItemContainer supply;
    private SimpleItemContainer returns;
    private CombinedItemContainer carriage;

    // Live feedback and local drop tracks are reconstructed from the loaded scene.
    int motion;
    boolean obstructed;
    boolean waiting;
    boolean dispensing;
    String blocked;
    ControlTarget target;
    /** The stand-in that fires this dispenser's shots, and the way it faces. */
    Ref<EntityStore> shooter;
    Direction aimed;

    private static double bounded(double t, double limit) {
        return Double.isFinite(t) ? Math.clamp(t, 0, limit) : 0;
    }

    public int setting() { return setting; }
    public double remaining() { return remaining; }
    public int leaf() { return leaf; }
    public boolean latched() { return latched; }
    public double travel() { return travel; }
    public int strength() { return strength; }
    public boolean powered() { return powered; }
    public boolean blocked() { return blocked != null; }

    SimpleItemContainer supply() {
        if (supply == null) {
            supply = new SimpleItemContainer((short) 6);
        }
        return supply;
    }

    SimpleItemContainer returns() {
        if (returns == null) {
            returns = new SimpleItemContainer((short) 3);
        }
        return returns;
    }

    /** Keep one view per component so a transfer can verify ownership before lifting the slots. */
    CombinedItemContainer carriage() {
        if (carriage == null) carriage = new CombinedItemContainer(supply(), returns());
        return carriage;
    }

    public List<ItemStack> contents() {
        List<ItemStack> result = new ArrayList<>();
        if (returns != null) {
            result.addAll(Containers.stacks(returns));
        }
        if (supply != null) {
            result.addAll(Containers.stacks(supply));
        }
        return result;
    }

    @Nonnull
    @Override
    public ControlDevice clone() {
        var copy = new ControlDevice();
        copy.setting = setting;
        copy.remaining = remaining;
        copy.leaf = leaf;
        copy.latched = latched;
        copy.travel = travel;
        copy.strength = strength;
        copy.powered = powered;
        copy.pending = pending;
        if (supply != null) {
            Containers.copy(supply, copy.supply());
        }
        if (returns != null) {
            Containers.copy(returns, copy.returns());
        }
        return copy;
    }
}
