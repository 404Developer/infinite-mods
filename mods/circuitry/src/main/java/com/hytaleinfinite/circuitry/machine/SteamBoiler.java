package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A jacket on a burner. Ten units of fuel heat convert one mB of water into steam. */
public final class SteamBoiler implements Component<ChunkStore>, FluidPorts {
    public static final String ID = "CircuitrySteamBoiler";
    private static final int COST = 10;
    private static final int TANK = 8_000;
    public static final BuilderCodec<SteamBoiler> CODEC = BuilderCodec.builder(SteamBoiler.class, SteamBoiler::new)
        .documentation("Uses generator heat to boil water.")
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (b, n) -> b.feed.set("Water", n), b -> b.feed.amount())
        .documentation("Unheated water in mB.").add()
        .append(new KeyedCodec<>("Steam", Codec.INTEGER), (b, n) -> b.product.set("Steam", n), b -> b.product.amount())
        .documentation("Steam available to pipes in mB.").add()
        .append(new KeyedCodec<>("Heat", Codec.INTEGER), (b, n) -> b.heat = Math.clamp(n, 0, COST - 1), b -> b.heat)
        .documentation("Fuel heat left toward the next mB.").add()
        .build();

    private final FluidStore feed = new FluidStore(TANK);
    private final FluidStore product = new FluidStore(TANK);
    private final FluidPort outlet = product.output();
    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return feed.fluid(); }
        @Override public int amount() { return feed.amount(); }
        @Override public int capacity() { return TANK; }
        @Override public boolean canExtract() { return false; }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return "Water".equals(id) ? feed.insert(id, amount, simulate) : 0;
        }
    };
    private int heat;
    private int pending;
    private int produced;
    private boolean changed;
    private boolean paused;
    private Direction support;

    public FluidPort water() { return inlet; }
    public FluidPort steam() { return outlet; }
    public int madePerTick() { return produced; }
    public boolean working() { return produced > 0; }
    public boolean attached() { return support != null; }
    public boolean paused() { return paused; }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        if (!attached() || side == support) {
            return null;
        }
        // The outward tap stays accessible when another boiler sits directly above this one.
        return side == Direction.UP || side == support.opposite() ? outlet : inlet;
    }

    void connect(@Nullable Direction support, boolean paused) {
        this.support = support;
        this.paused = paused;
    }

    boolean update() {
        produced = attached() && !paused ? pending : 0;
        pending = 0;
        boolean dirty = changed;
        changed = false;
        return dirty;
    }

    private int room() {
        if (!attached() || paused) {
            return 0;
        }
        return Math.max(0, COST * Math.min(feed.amount(), TANK - product.amount()) - heat);
    }

    private void accept(int amount) {
        if (amount == 0) {
            return;
        }
        changed = true;
        int made = (amount + heat) / COST;
        heat = (amount + heat) % COST;
        feed.extract("Water", made, false);
        product.insert("Steam", made, false);
        pending += made;
    }

    /** The two sockets share one fuel budget. Either can take over if the other one is blocked. */
    record Jackets(SteamBoiler first, @Nullable SteamBoiler second) {
        int room() {
            return first.room() + (second == null ? 0 : second.room());
        }

        void boil(long amount) {
            int total = Math.toIntExact(amount);
            int share = second == null ? 0 : Math.min(second.room(), Math.max(total / 2, total - first.room()));
            first.accept(total - share);
            if (second != null) {
                second.accept(share);
            }
        }
    }

    @Override
    public SteamBoiler clone() {
        var copy = new SteamBoiler();
        copy.feed.set("Water", feed.amount());
        copy.product.set("Steam", product.amount());
        copy.heat = heat;
        return copy;
    }
}
