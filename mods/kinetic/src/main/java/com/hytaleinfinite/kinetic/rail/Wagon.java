package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** A pair keeps separate manifests. Each half can be saved, broken or recovered independently. */
public final class Wagon {
    static final int HALF = 6;
    static final int BOOST = 36;
    static final int ARRIVING = -1;
    static final int SERVED = -2;
    static final int LIMIT = 64;

    static final BuilderCodec<Wagon> CODEC = BuilderCodec.builder(Wagon.class, Wagon::new)
        .documentation("One freight wagon in transit or at a stop.")
        .append(new KeyedCodec<>("Frame", ItemStack.CODEC), (w, v) -> w.frame = v, w -> w.frame)
        .documentation("The original wagon item.").add()
        .append(new KeyedCodec<>("Fitting", ItemStack.CODEC),
            (w, v) -> w.fitting = ItemStack.isEmpty(v) ? null : v, w -> w.fitting)
        .documentation("A paid passenger seat or driving stand on a bare chassis.").add()
        .append(new KeyedCodec<>("Schedule", RailSchedule.CODEC), (w, v) -> w.schedule = v, w -> w.schedule)
        .documentation("Timetable carried by the leading car.").add()
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC), (w, v) -> w.cargo = ItemStack.isEmpty(v) ? null : v, w -> w.cargo)
        .documentation("A single stack, retaining all its metadata.").add()
        .append(new KeyedCodec<>("Body", WagonBody.Saved.CODEC),
            (w, v) -> w.body = v == null ? null : v.read(), w -> w.body == null ? null : new WagonBody.Saved(w.body))
        .documentation("Building blocks and glue carried by this chassis, independent of its freight.").add()
        .append(new KeyedCodec<>("Line", Codec.INTEGER), (w, v) -> w.line = Math.clamp(v, 1, Rail.LINES), w -> w.line)
        .documentation("Stops served on the repeating route.").add()
        .append(new KeyedCodec<>("Entry", Codec.INTEGER), (w, v) -> w.in = face(v, Direction.SOUTH), w -> w.in.ordinal())
        .documentation("Face the wagon arrived through.").add()
        .append(new KeyedCodec<>("Exit", Codec.INTEGER), (w, v) -> w.out = face(v, Direction.NORTH), w -> w.out.ordinal())
        .documentation("Locked route through the current track.").add()
        .append(new KeyedCodec<>("Reversed", Codec.BOOLEAN), (w, v) -> w.reversed = v, w -> w.reversed)
        .documentation("The rear of this chassis leads along the route.").add()
        .append(new KeyedCodec<>("Phase", Codec.INTEGER), (w, v) -> w.phase = Math.clamp(v, -HALF, HALF - 1), w -> w.phase)
        .documentation("Twelfths of a tile from the centre.").add()
        .append(new KeyedCodec<>("Wheel", Codec.DOUBLE),
            (w, v) -> w.wheel = Double.isFinite(v) ? v % (2 * Math.PI) : 0, w -> w.wheel)
        .documentation("Wheel angle relative to the chassis, in radians.").add()
        .append(new KeyedCodec<>("Boost", Codec.INTEGER), (w, v) -> w.boost = Math.clamp(v, 0, BOOST), w -> w.boost)
        .documentation("Remaining fast ticks.").add()
        .append(new KeyedCodec<>("Parked", Codec.BOOLEAN), (w, v) -> w.parked = v, w -> w.parked || w.manual)
        .documentation("The manual brake.").add()
        .append(new KeyedCodec<>("Dwell", Codec.INTEGER), (w, v) -> w.dwell = Math.clamp(v, SERVED, 150), w -> w.dwell)
        .documentation("Arrival, service, or ticks before departure.").add()
        .append(new KeyedCodec<>("Coupling", Codec.LONG), (w, v) -> w.link = v, w -> w.link)
        .documentation("Opposite numbers on adjacent cars. The positive end leads.").add()
        .build();

    ItemStack frame = ItemStack.EMPTY;
    @Nullable ItemStack cargo;
    @Nullable ItemStack fitting;
    @Nullable RailSchedule schedule;
    @Nullable WagonBody body;
    int line = 1;
    Direction in = Direction.SOUTH, out = Direction.NORTH;
    boolean reversed;
    double wheel;
    int phase, boost;
    int dwell = ARRIVING;
    boolean parked;
    long link;

    // World-local display and scheduling data. No clocks elapse while unloaded.
    boolean manual;
    long display;
    long displayPos;
    long lastTick = Long.MIN_VALUE;
    int retry;
    String status = "";
    String assembly = "";

    private static Direction face(int ordinal, Direction fallback) {
        return ordinal >= 0 && ordinal < Direction.ALL.length && Direction.ALL[ordinal].dy == 0
            ? Direction.ALL[ordinal] : fallback;
    }

    Wagon copy() {
        var copy = new Wagon();
        copy.frame = frame;
        copy.fitting = fitting;
        copy.schedule = schedule == null ? null : schedule.copy();
        copy.cargo = cargo;
        copy.body = body;
        copy.line = line;
        copy.in = in;
        copy.out = out;
        copy.reversed = reversed;
        copy.wheel = wheel;
        copy.phase = phase;
        copy.boost = boost;
        copy.parked = parked || manual;
        copy.dwell = dwell;
        copy.link = link;
        return copy;
    }

    int physicalSign() { return reversed ? -1 : 1; }

    void advance(int amount) {
        double arc = in.axis() == out.axis() ? 1 : Math.PI / 4;
        wheel = (wheel - physicalSign() * 8 * arc * amount / (2 * HALF)) % (2 * Math.PI);
        phase += amount;
        if (boost > 0) boost--;
    }

    void enter(Direction from, Direction to) {
        in = from;
        out = to;
        phase = -HALF;
        dwell = ARRIVING;
        retry = 0;
        status = "";
    }

    /** At a rail centre change the route, keeping the chassis, wheels and attached blocks in place. */
    void reverse() {
        Direction previous = in;
        in = out;
        out = previous;
        reversed = !reversed;
        if (body != null) body = body.reversed();
        link = -link;
        retry = boost = 0;
        dwell = SERVED;
        status = "";
    }
}
