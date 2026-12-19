package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.freight.Freight;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Each paid chassis owns one manifest. Spacers only reserve the track between chassis. */
public final class Wagon {
    static final int HALF = 6;
    static final int BOOST = 36;
    static final int MAX_CHARGE = 8192 * 2 * HALF;

    static int charge() { return KineticSettings.current().railFuelDistance() * 2 * HALF; }

    private static final String TURN_MODE = "KineticCartRotation";
    static final int ROTATE = 0, PAUSE = 1, LOCK = 2;
    int turnMode;
    private static final String FUEL = "KineticRailFuel";
    static final int ARRIVING = -1;
    static final int SERVED = -2;
    static final int LIMIT = 64;

    static final BuilderCodec<Wagon> CODEC = BuilderCodec.builder(Wagon.class, Wagon::new)
        .documentation("One freight wagon in transit or at a stop.")
        .append(new KeyedCodec<>("Frame", ItemStack.CODEC), Wagon::installFrame, w -> w.spacer ? null : w.frameItem())
        .documentation("The original wagon item.").add()
        .append(new KeyedCodec<>("CartChest", MobileHold.CODEC), (w, v) -> w.chest = v, w -> w.chest)
        .documentation("Supplies in the integral chest, separate from platform freight.").add()
        .append(new KeyedCodec<>("Fitting", ItemStack.CODEC),
            (w, v) -> w.fitting = ItemStack.isEmpty(v) ? null : v, w -> w.fitting)
        .documentation("A paid passenger seat or driving stand on a bare chassis.").add()
        .append(new KeyedCodec<>("TrainName", Codec.STRING), (w, v) -> w.trainName = RailSchedule.trainName(v), w -> w.trainName)
        .documentation("Name of the train, independent of the timetable.").add()
        .append(new KeyedCodec<>("Schedule", RailSchedule.CODEC), (w, v) -> w.schedule = v, w -> w.schedule)
        .documentation("Timetable carried by the leading car.").add()
        .append(new KeyedCodec<>("Mail", new ArrayCodec<>(ItemStack.CODEC, n -> {
            if (n > Freight.MAIL_SLOTS) throw new IllegalArgumentException("Mailbag too large");
            return new ItemStack[n];
        })), (w, items) -> {
            for (var item : items) if (!ItemStack.isEmpty(item)) w.mail.add(item);
        }, w -> w.spacer || w.mail.isEmpty() ? null : w.mail.toArray(ItemStack[]::new))
        .documentation("Postbox mail held separately from the wagon's regular freight slot.").add()
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC), (w, v) -> w.cargo = ItemStack.isEmpty(v) ? null : v, w -> w.cargo)
        .documentation("A single stack, retaining all its metadata.").add()
        .append(new KeyedCodec<>("Body", WagonBody.Saved.CODEC),
            (w, v) -> w.body = v == null ? null : v.read(), w -> w.body == null ? null : new WagonBody.Saved(w.body))
        .documentation("Building blocks and glue carried by this chassis, independent of its freight.").add()
        .append(new KeyedCodec<>("Workshop", RailWorkshopCargo.CODEC),
            (w, v) -> w.workshop = v, w -> w.body == null || w.spacer ? null : w.workshop)
        .documentation("Tools and storage carried on the glued body.").add()
        .append(new KeyedCodec<>("Line", Codec.INTEGER), (w, v) -> w.line = Math.clamp(v, 1, Rail.LINES), w -> w.line)
        .documentation("Stops served on the repeating route.").add()
        .append(new KeyedCodec<>("Entry", Codec.INTEGER), (w, v) -> w.in = face(v, Direction.SOUTH), w -> w.in.ordinal())
        .documentation("Face the wagon arrived through.").add()
        .append(new KeyedCodec<>("Exit", Codec.INTEGER), (w, v) -> w.out = face(v, Direction.NORTH), w -> w.out.ordinal())
        .documentation("Locked route through the current track.").add()
        .append(new KeyedCodec<>("NextExit", Codec.INTEGER),
            (w, v) -> w.nextExit = face(v, null), w -> w.phase <= 0 || w.nextExit == null ? null : w.nextExit.ordinal())
        .documentation("Exit already selected on the next joint while approaching it.").add()
        .append(new KeyedCodec<>("PreviousEntry", Codec.INTEGER),
            (w, v) -> w.previousEntry = face(v, null),
            w -> !w.extended || w.previousEntry == null ? null : w.previousEntry.ordinal())
        .documentation("Entry face of the track still under a long bogie's trailing axle.").add()
        .append(new KeyedCodec<>("ReservedTrack", Codec.LONG_ARRAY),
            (w, v) -> w.reservation = v.length > 0 && v.length <= RailSections.LIMIT + 1 ? v : null,
            w -> w.parked || w.manual || w.index != 0 ? null : w.reservation)
        .documentation("Remaining path through a junction entered on a chain signal.").add()
        .append(new KeyedCodec<>("Grade", Codec.INTEGER), (w, v) -> w.grade = Integer.signum(v), w -> w.grade)
        .documentation("Vertical rise of the locked route in the direction of travel.").add()
        .append(new KeyedCodec<>("Reversed", Codec.BOOLEAN), (w, v) -> w.reversed = v, w -> w.reversed)
        .documentation("The rear of this chassis leads along the route.").add()
        .append(new KeyedCodec<>("Phase", Codec.INTEGER), (w, v) -> w.phase = Math.clamp(v, -HALF, HALF - 1), w -> w.phase)
        .documentation("Twelfths of a tile from the centre.").add()
        .append(new KeyedCodec<>("Wheel", Codec.DOUBLE),
            (w, v) -> w.wheel = Double.isFinite(v) ? v % (2 * Math.PI) : 0, w -> w.wheel)
        .documentation("Wheel angle relative to the chassis, in radians.").add()
        .append(new KeyedCodec<>("LongWheels", Codec.BOOLEAN),
            (w, v) -> w.extended = v, w -> w.extended && !w.spacer ? Boolean.TRUE : null)
        .documentation("Saved wheel size for identifying legacy bogies on first load.").add()
        .append(new KeyedCodec<>("Boost", Codec.INTEGER), (w, v) -> w.boost = Math.clamp(v, 0, BOOST), w -> w.boost)
        .documentation("Remaining fast ticks.").add()
        .append(new KeyedCodec<>("CartSpeed", Codec.DOUBLE),
            (w, v) -> w.cartSpeed = Double.isFinite(v) ? Math.clamp(v, 0, TrainSpeed.CART_LIMIT) : 0,
            w -> w.cartSpeed > 0 && !w.parked && !w.spacer ? w.cartSpeed : null)
        .documentation("Remaining coasting speed for a free cart in blocks per second.").add()
        .append(new KeyedCodec<>("FromGate", Codec.BOOLEAN), (w, v) -> w.fromGate = v, w -> w.fromGate ? true : null)
        .documentation("Already crossed at this station. Reset on entry to the next track.").add()
        .append(new KeyedCodec<>("Parked", Codec.BOOLEAN), (w, v) -> w.parked = v, w -> w.parked || w.manual)
        .documentation("The manual brake.").add()
        .append(new KeyedCodec<>("Derailed", Codec.BOOLEAN), (w, v) -> w.derailed = v, w -> w.derailed ? true : null)
        .documentation("Brake locked until this train is put back on track.").add()
        .append(new KeyedCodec<>("RouteIssued", Codec.BOOLEAN), (w, v) -> w.issued = v, w -> w.issued ? true : null)
        .documentation("The platform or dispatcher already issued orders during this visit.").add()
        .append(new KeyedCodec<>("Dwell", Codec.INTEGER), (w, v) -> w.dwell = Math.clamp(v, SERVED, 150), w -> w.dwell)
        .documentation("Arrival, service, or ticks before departure.").add()
        .append(new KeyedCodec<>("Coupling", Codec.LONG), Wagon::readLink, w -> w.link)
        .documentation("Shared train identifier. The positive end leads.").add()
        .append(new KeyedCodec<>("TrainLength", Codec.INTEGER),
            (w, v) -> w.length = Math.clamp(v, 1, Train.MAX_LENGTH), w -> w.length)
        .documentation("Rail cells occupied by the train, including spacers.").add()
        .append(new KeyedCodec<>("TrainIndex", Codec.INTEGER),
            (w, v) -> w.index = Math.clamp(v, 0, Train.MAX_LENGTH - 1), w -> w.index)
        .documentation("Zero-based position from the leading end.").add()
        .append(new KeyedCodec<>("Spacer", Codec.BOOLEAN), (w, v) -> w.spacer = v, w -> w.spacer)
        .documentation("Empty space reserved by a coupling.").add()
        .append(new KeyedCodec<>("Buddy", Codec.INTEGER),
            (w, v) -> w.buddy = v > -Train.MAX_LENGTH && v < Train.MAX_LENGTH ? v : 0, w -> w.buddy)
        .documentation("Signed distance to the second bogie of this carriage, positive toward the tail.").add()
        .append(new KeyedCodec<>("BodyCoupled", Codec.BOOLEAN),
            (w, v) -> w.bodyCoupled = v, w -> w.bodyCoupled && w.buddy != 0 ? Boolean.TRUE : null)
        .documentation("The shared bogies also have a drawbar that stays after the deck is set down.").add()
        .build();

    ItemStack frame = ItemStack.EMPTY;
    final List<ItemStack> mail = new ArrayList<>();
    @Nullable ItemStack cargo;
    @Nullable ItemStack fitting;
    @Nullable MobileHold chest;
    String trainName = "";
    @Nullable RailSchedule schedule;
    @Nullable WagonBody body;
    @Nullable RailWorkshopCargo workshop;
    int line = 1;
    Direction in = Direction.SOUTH, out = Direction.NORTH;
    @Nullable Direction nextExit, previousEntry;
    @Nullable long[] reservation;
    @Nullable long[] pendingRoute;
    boolean reversed;
    double wheel;
    boolean extended;
    int phase, boost, fuel;
    double cartSpeed;
    private boolean frameCharged;
    int dwell = ARRIVING;
    boolean issued;
    boolean parked, derailed, fromGate;
    long link;
    int length = 1, index, buddy, grade;
    boolean spacer;
    boolean bodyCoupled;

    // World-local display and scheduling data. No clocks elapse while unloaded.
    final TrainSpeed drive = new TrainSpeed();
    boolean manual;
    @Nullable TrainDoors doors;
    long mapId;
    long display;
    final RailEffects effects = new RailEffects();
    long displayPos;
    long lastTick = Long.MIN_VALUE;
    int retry;
    String status = "";
    String assembly = "";

    /** Fuel belongs to the paid frame even when the train splits, reverses or is collected. */
    void installFrame(ItemStack item) {
        frame = item;
        if (!ItemStack.isEmpty(item) && CartWorks.CHEST.equals(item.getItemId()) && chest == null) chest = new MobileHold();
        fuel = 0;
        frameCharged = false;
        turnMode = ROTATE;
        if (!ItemStack.isEmpty(item) && CartWorks.cart(this)) {
            try {
                Integer value = item.getFromMetadataOrNull(TURN_MODE, Codec.INTEGER);
                if (value != null && (value == PAUSE || value == LOCK)) turnMode = value;
            } catch (RuntimeException ignored) {
                // Older and damaged frames turn normally.
            }
        }
        if (ItemStack.isEmpty(item)) return;
        try {
            Integer charge = item.getFromMetadataOrNull(FUEL, Codec.INTEGER);
            if (charge != null) {
                frameCharged = true;
                fuel = Math.clamp(charge, 0, MAX_CHARGE);
            }
        } catch (RuntimeException malformed) {
            // A damaged optional fuel counter must never make the whole wagon unreadable.
        }
    }

    List<MobileHold> holds() { return withChest(workshop == null ? List.of() : workshop.holds()); }

    /** Exclude drawers with filters, processing slots and liquid tanks from automatic mail. */
    List<MobileHold> mailHolds() { return withChest(workshop == null ? List.of() : workshop.mailHolds()); }

    private List<MobileHold> withChest(List<MobileHold> onboard) {
        if (chest == null) return onboard;
        if (onboard.isEmpty()) return List.of(chest);
        var all = new ArrayList<MobileHold>(onboard.size() + 1);
        all.add(chest);
        all.addAll(onboard);
        return all;
    }

    void cycleTurnMode() {
        turnMode = (turnMode + 1) % 3;
        frame = frame.withMetadata(TURN_MODE, Codec.INTEGER, turnMode);
    }

    /** Reversing the route flips both the body reference and the locked heading together. */
    Direction bodyFacing() {
        return turnMode == LOCK && body != null ? body.forward() : out;
    }

    ItemStack frameItem() {
        if (ItemStack.isEmpty(frame)) return frame;
        if (fuel == 0 && !frameCharged) return frame;
        return frame.withMetadata(FUEL, Codec.INTEGER, fuel);
    }

    private static Direction face(int ordinal, Direction fallback) {
        return ordinal >= 0 && ordinal < Direction.ALL.length && Direction.ALL[ordinal].dy == 0
            ? Direction.ALL[ordinal] : fallback;
    }

    private void readLink(long value) {
        link = value;
        // Older paired cars only stored a signed coupling. The new fields override this default.
        if (value != 0 && length == 1) {
            length = 2;
            if (value < 0 && index == 0) index = 1;
        }
    }

    void order(long key, int position, int size) {
        index = position;
        length = size;
        link = size == 1 ? 0 : position == 0 ? key : -key;
    }

    void clearBuddy() {
        buddy = 0;
        bodyCoupled = false;
    }

    Wagon copy() {
        var copy = new Wagon();
        copy.frame = frame;
        copy.fuel = fuel;
        copy.turnMode = turnMode;
        copy.frameCharged = frameCharged;
        copy.fitting = fitting;
        copy.trainName = trainName;
        copy.schedule = schedule == null ? null : schedule.copy();
        copy.mail.addAll(mail);
        copy.cargo = cargo;
        copy.chest = chest == null ? null : chest.clone();
        copy.body = body;
        copy.workshop = workshop == null ? null : workshop.copy();
        copy.line = line;
        copy.in = in;
        copy.out = out;
        copy.nextExit = nextExit;
        copy.previousEntry = previousEntry;
        copy.reservation = reservation == null ? null : reservation.clone();
        copy.reversed = reversed;
        copy.wheel = wheel;
        copy.extended = extended;
        copy.phase = phase;
        copy.boost = boost;
        copy.cartSpeed = cartSpeed;
        copy.fromGate = fromGate;
        copy.parked = parked || manual;
        copy.derailed = derailed;
        copy.dwell = dwell;
        copy.issued = issued;
        copy.link = link;
        copy.length = length;
        copy.index = index;
        copy.spacer = spacer;
        copy.buddy = buddy;
        copy.bodyCoupled = bodyCoupled;
        copy.grade = grade;
        return copy;
    }

    int physicalSign() { return reversed ? -1 : 1; }

    /** Sample both ends of each twelfth so fast and slow trains turn their wheels equally far. */
    void advance(@Nullable World world, long pos, int amount, int gauge) {
        if (!spacer && amount > 0) {
            var previous = WagonPose.at(world, pos, this);
            for (int step = 1; step <= amount; step++) {
                var next = WagonPose.at(world, pos, in, out, phase + step, grade);
                wheel = (wheel - physicalSign() * previous.rollTo(next, gauge, extended)) % Math.TAU;
                previous = next;
            }
        }
        moved(amount);
    }

    void advance(int amount) {
        advance(amount, false, false);
    }

    void advance(int amount, boolean wide, boolean curved) {
        int gauge = wide ? Rail.WIDE : Rail.COMPACT;
        if (!curved || grade != 0) {
            advance(null, 0, amount, gauge);
            return;
        }
        // Without the surrounding rails only a sweep's mean distance per cell is known.
        double radius = extended && wide ? LongBogies.RADIUS : WagonPose.radius(gauge);
        if (!spacer) wheel = (wheel - physicalSign() * Math.PI / 4 * amount / (radius * 2 * HALF)) % Math.TAU;
        moved(amount);
    }

    private void moved(int amount) {
        phase += amount;
        if (boost > 0) boost--;
    }

    void arrive(long pos) {
        if (reservation == null) return;
        reservation = reservation[0] == pos && reservation.length > 1
            ? java.util.Arrays.copyOfRange(reservation, 1, reservation.length) : null;
    }

    void enter(Direction from, Direction to) {
        enter(from, to, 0);
    }

    void enter(Direction from, Direction to, int rise) {
        fromGate = false;
        previousEntry = extended ? in : null;
        in = from;
        out = to;
        grade = rise;
        phase = -HALF;
        nextExit = null;
        dwell = ARRIVING;
        issued = false;
        retry = 0;
        status = "";
    }

    /** At a rail centre change the route, keeping the chassis, wheels and attached blocks in place. */
    void reverse() {
        Direction previous = in;
        in = out;
        out = previous;
        reversed = !reversed;
        grade = -grade;
        buddy = -buddy;
        if (body != null) body = body.reversed();
        order(Math.abs(link), length - index - 1, length);
        retry = boost = 0;
        cartSpeed = 0;
        drive.stop();
        nextExit = previousEntry = null;
        reservation = pendingRoute = null;
        dwell = SERVED;
        status = "";
    }
}
