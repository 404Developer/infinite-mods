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
import java.util.List;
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
    boolean checking;
    private boolean paused;
    BoilerRack rack;
    private Direction support;
    private long linked;
    private FluidPort intake, discharge;

    public FluidPort water() { return inlet; }
    FluidPort waterReturn() { return new FeedReturn(feed.output(), () -> heat > 0 ? 1 : 0); }
    public FluidPort steam() { return outlet; }
    FluidPort steamFill() {
        // Heat already paid toward the next mB still owns one space in the jacket.
        return new ProductFill(product, id -> !"Steam".equals(id) ? -1 : heat > 0 ? 1 : 0);
    }
    public int madePerTick() { return produced; }
    public boolean working() { return produced > 0; }
    public boolean attached() { return rack != null; }
    public boolean paused() { return paused; }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        if (!attached() || side == support) {
            return null;
        }
        return side == Direction.UP || side == support.opposite() ? discharge : intake;
    }

    @Override public List<FluidPort> fluidPorts(@Nullable Direction side) {
        if (!attached() || side == support) return List.of();
        return side == Direction.UP || side == support.opposite()
            ? List.of(discharge, intake) : List.of(intake, discharge);
    }

    void connect(BoilerRack current, BoilerRack.Seat seat) {
        linked = current.world().getTick();
        paused = current.paused(seat);
        if (rack == current) return;
        rack = current;
        support = seat.support();
        intake = current.port(seat, false);
        discharge = current.port(seat, true);
    }

    void verify(long tick) {
        // Both generator families run before the boiler phase, including immediately after a load.
        if (rack == null || linked == tick) return;
        rack = null;
        support = null;
        intake = discharge = null;
        paused = false;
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

    /** Divide one burn fairly. A dry or full jacket gives its unused part to another jacket. */
    record Jackets(int count, List<BoilerRack.Seat> active) {
        int room() {
            int sum = 0;
            for (var seat : active) sum += seat.jacket().room();
            return sum;
        }

        void boil(long amount) {
            int left = Math.toIntExact(amount), capacity = room(), count = active.size();
            for (var seat : active) {
                var jacket = seat.jacket();
                int room = jacket.room();
                capacity -= room;
                int share = Math.min(room, Math.max(Math.ceilDiv(left, count--), left - capacity));
                jacket.accept(share);
                left -= share;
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
