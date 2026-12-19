package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.UUID;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.freight.AddressPattern;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** An ordered, bounded itinerary carried by the leading car. Only stopped time counts. */
public final class RailSchedule {
    // The card is stored as an array of UTF-8 strings. Reserve space for the BSON type, row key,
    // terminators and string length. Even the smallest call ("LOAD:0:X") takes eight more bytes.
    private static final int ROUTE_BYTES = 128 * 1024;
    private static final int ROW_OVERHEAD = 12;
    public static final int LIMIT = ROUTE_BYTES / (ROW_OVERHEAD + 8);
    public static final int MAX_WAIT = 120 * 60;
    private static final int MAX_JOURNEY = 24 * 60 * 60;
    private static final String ITEM_KEY = "KineticTimetable";
    public static final int NAME_LIMIT = 25;
    private static final Pattern TRAIN = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ._'-]{0,34}");
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} ,._'-]{0," + (NAME_LIMIT - 1) + "}");

    public enum Action {
        VISIT("Visit"), LOAD("Load"), FILL("Load all"), UNLOAD("Unload"), SIGNAL("Pulse"),
        FETCH("Fetch"), DELIVER("Deliver");

        final String label;
        Action(String label) { this.label = label; }
    }

    /** Keep old second-based records readable. An explicit tick timer is independent of the world's tick rate. */
    public record Visit(String station, Action action, int seconds, int speed, List<RailWait> checks, int ticks, String mail) {
        public Visit(String station, Action action, int seconds, int speed, List<RailWait> checks, int ticks) {
            this(station, action, seconds, speed, checks, ticks, "*");
        }

        public Visit(String station, Action action, int seconds, int speed, List<RailWait> checks) {
            this(station, action, seconds, speed, checks, 0);
        }
        public Visit(String station, Action action, int seconds) { this(station, action, seconds, 100); }

        public Visit(String station, Action action, int seconds, int speed) { this(station, action, seconds, speed, List.of()); }

        public Visit {
            checks = List.copyOf(checks);
            if (checks.size() > RailWait.LIMIT) throw new IllegalArgumentException("Too many departure checks");
            station = destination(station);
            mail = action == Action.FETCH ? Parcel.clean(mail) : "*";
            if (mail.isEmpty()) throw new IllegalArgumentException("Invalid parcel address");
            if (station.isEmpty() || action == null || seconds < 0 || seconds > MAX_WAIT || speed < 5 || speed > 100
                    || ticks < 0 || ticks > 120 || ticks != 0 && seconds != 0) {
                throw new IllegalArgumentException("Invalid timetable entry");
            }
        }

        boolean hasTask() { return action != Action.VISIT && !postal(); }
        boolean timed() { return checks.stream().anyMatch(c -> c.kind().duration()); }
        boolean pulse() { return action == Action.SIGNAL || checks.stream().anyMatch(c -> c.kind() == RailWait.Kind.PULSE); }
        boolean postal() { return action == Action.DELIVER || action == Action.FETCH; }

        public boolean matches(String name) { return AddressPattern.fits(station, name); }

        public Visit address(String pattern) { return new Visit(station, action, seconds, speed, checks, ticks, pattern); }
        Visit to(String name) { return new Visit(name, action, seconds, speed, checks, ticks, mail); }
        Visit task(Action value) { return new Visit(station, value, seconds, speed, checks, ticks); }
        public int waitTicks(int rate) { return ticks > 0 ? ticks : seconds * rate; }
        public Visit delayTicks(int value) { return new Visit(station, action, 0, speed, checks, value, mail); }
        Visit delay(int value) { return new Visit(station, action, value, speed, checks, 0, mail); }
        Visit limit(int value) { return new Visit(station, action, seconds, value, checks, ticks, mail); }
        Visit conditions(List<RailWait> rules) { return new Visit(station, action, seconds, speed, rules, ticks, mail); }

        String encode() {
            var out = new StringBuilder(action.name()).append(':');
            if (ticks > 0) out.append(ticks).append('t');
            else out.append(seconds);
            out.append(':').append(station);
            // Neither station names nor parcel patterns contain a slash. Leave old calls byte-for-byte intact.
            if (!mail.equals("*")) out.append('/').append(mail);
            if (speed != 100 || !checks.isEmpty()) out.append(':').append(speed);
            for (var check : checks) out.append(':').append(check.encode());
            return out.toString();
        }
    }

    static final BuilderCodec<RailSchedule> CODEC = BuilderCodec.builder(RailSchedule.class, RailSchedule::new)
        .documentation("Named destinations, departure conditions and the progress of one train.")
        .append(new KeyedCodec<>("Calls", Codec.STRING_ARRAY), RailSchedule::read,
            s -> s.visits.stream().map(Visit::encode).toArray(String[]::new))
        .documentation("Action, delay in seconds or ticks, destination, speed and optional departure checks.").add()
        .append(new KeyedCodec<>("Dispatcher", Codec.UUID_STRING), (s, v) -> s.dispatcher = v, s -> s.dispatcher)
        .documentation("Online operator to notify about persistent faults. Omitted from portable timetables.").add()
        .append(new KeyedCodec<>("Title", Codec.STRING), (s, name) -> s.title = clean(name), s -> s.title)
        .documentation("Optional service name for the route.").add()
        .append(new KeyedCodec<>("Repeat", Codec.BOOLEAN), (s, b) -> s.repeat = b, s -> s.repeat)
        .documentation("Start a new circuit after the final call.").add()
        .append(new KeyedCodec<>("Crew", Codec.BOOLEAN), (s, b) -> s.crew = b, s -> s.crew ? true : null)
        .documentation("Require a conductor at the controls on this service.").add()
        .append(new KeyedCodec<>("Next", Codec.INTEGER), (s, i) -> s.index = Math.clamp(i, 0, LIMIT - 1), s -> s.index)
        .documentation("Next call in the timetable.").add()
        .append(new KeyedCodec<>("Pulsed", Codec.BOOLEAN), (s, b) -> s.pulsed = b, s -> s.pulsed)
        .documentation("A signal pulse arrived while another condition was still pending.").add()
        .append(new KeyedCodec<>("WaitedTicks", Codec.INTEGER), (s, n) -> s.waited = Math.max(0, n),
            s -> s.waited == 0 ? null : s.waited)
        .documentation("Elapsed platform ticks for departure steps, before the final dwell timer.").add()
        .append(new KeyedCodec<>("StepStarts", Codec.INT_ARRAY),
            (s, v) -> s.starts = v.length <= RailWait.LIMIT ? v : null, s -> s.starts)
        .documentation("Start tick for each active departure step. Pending and completed steps are marked separately.").add()
        .append(new KeyedCodec<>("JourneySeconds", Codec.INT_ARRAY), (s, v) -> s.learned(v), s -> s.journeys)
        .documentation("Recent running time to each call in seconds, excluding the wait at the platform.").add()
        .append(new KeyedCodec<>("PlannedGate", Codec.BSON_DOCUMENT), (s, v) -> s.gateway = GateTransit.address(v),
            s -> s.gateway == null ? null : GateTransit.address(s.gateway))
        .documentation("Receiving gate for an indirect trip committed to the final joint of the approach.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (s, n) -> s.remaining = Math.clamp(n, -1, MAX_WAIT * 120), s -> s.remaining)
        .documentation("Ticks until departure, or minus one while waiting for the condition.").add()
        .afterDecode(RailSchedule::restoreSteps)
        .build();

    private List<Visit> visits = List.of();
    private boolean repeat;
    private boolean crew;
    private String title = "";
    private UUID dispatcher;
    private String fault = "";
    private long since, nextNotice;
    private boolean reported;
    private int index;
    private int[] journeys;
    private long departed = -1;
    int remaining = -1;
    int waited;
    int[] starts;
    int retryChecks;
    boolean stepsChanged;
    boolean pulsed;
    RailWait.Freight freight;
    long dockWake;

    // Keep the immutable address across a reload at the gate, until the train arrives or is moved.
    RailGates.End gateway;

    // A short-lived path hint. Never serialize a world, cells or references to another car.
    TrackPath.Plan plan;
    long retry;

    private RailSchedule() {}

    private void restoreSteps() {
        if (starts != null && (next() == null || !RailWait.validProgress(next(), waited, starts))) starts = null;
    }

    boolean taskDone() {
        return starts != null && starts.length > 0 && !next().checks().getFirst().alternative()
            && starts[0] != RailWait.PENDING;
    }

    void elapse() {
        // Even a train left indefinitely at the same platform can start a fresh timer.
        if (waited == Integer.MAX_VALUE) {
            waited = MAX_WAIT * 120;
            if (starts != null) for (int i = 0; i < starts.length; i++) {
                if (starts[i] >= 0) starts[i] = Math.max(0, starts[i] - (Integer.MAX_VALUE - waited));
            }
        }
        waited++;
    }

    public RailSchedule(List<Visit> visits, boolean repeat) {
        this(visits, repeat, "");
    }

    public RailSchedule(List<Visit> visits, boolean repeat, String title) {
        this(visits, repeat, title, false);
    }

    public RailSchedule(List<Visit> visits, boolean repeat, String title, boolean crew) {
        if (visits.isEmpty() || !fits(visits)) throw new IllegalArgumentException("Invalid timetable length");
        this.title = clean(title);
        this.visits = List.copyOf(visits);
        this.repeat = repeat;
        this.crew = crew;
    }

    private static int size(String row) { return ROW_OVERHEAD + row.getBytes(StandardCharsets.UTF_8).length; }

    static boolean fits(List<Visit> visits) {
        if (visits.size() > LIMIT) return false;
        int budget = ROUTE_BYTES;
        for (var stop : visits) if ((budget -= size(stop.encode())) < 0) return false;
        return true;
    }

    public List<Visit> visits() { return visits; }
    public String title() { return title; }
    public boolean repeat() { return repeat; }
    public boolean crew() { return crew; }
    public boolean requiresConductor() { return crew || KineticSettings.current().requireTrainConductor(); }
    public int index() { return index; }
    public int remaining() { return remaining; }
    public Visit next() { return index >= visits.size() ? null : visits.get(index); }

    private void learned(int[] seconds) {
        if (seconds.length == 0 || seconds.length > LIMIT) return;
        for (int value : seconds) if (value < 0 || value > MAX_JOURNEY) return;
        journeys = seconds;
    }

    /** Zero means this train has not yet completed the leg from the preceding stop. */
    public int journeySeconds(int row) {
        return journeys == null || journeys.length != visits.size() || row < 0 || row >= journeys.length ? 0 : journeys[row];
    }

    void depart(long tick) { departed = tick; }

    int estimate(long tick, int rate) {
        int seconds = journeySeconds(index);
        if (seconds == 0 || departed < 0 || tick < departed) return -1;
        return Math.max(1, seconds - (int) Math.min(MAX_JOURNEY, (tick - departed) / rate));
    }

    void arrive(long tick, int rate) {
        if (departed < 0) return;
        long duration = tick - departed;
        departed = -1;
        if (duration < 0 || duration > (long) MAX_JOURNEY * rate || next() == null) return;
        int seconds = Math.max(1, (int) Math.ceilDiv(duration, rate));
        if (journeys == null || journeys.length != visits.size()) journeys = new int[visits.size()];
        int previous = journeys[index];
        journeys[index] = previous == 0 ? seconds : (previous * 3 + seconds + 2) / 4;
    }

    static String clean(String name) {
        return clean(name, NAME);
    }

    static String trainName(String name) {
        return clean(name, TRAIN);
    }

    static String destination(String name) {
        if (name == null || name.length() > 64) return "";
        String value = name.strip().replaceAll(" +", " ");
        return AddressPattern.station(value, NAME_LIMIT) ? value : "";
    }

    private static String clean(String name, Pattern pattern) {
        if (name == null || name.length() > 64) return "";
        String value = name.strip().replaceAll(" +", " ");
        return pattern.matcher(value).matches() ? value : "";
    }

    RailSchedule dispatchBy(UUID operator) {
        dispatcher = operator;
        return this;
    }

    void moving() {
        fault = "";
        reported = false;
    }

    /** Ordinary station dwell stays quiet. Send one notice for a sustained interruption, with a cooldown. */
    void status(Train train, String reason) {
        if (dispatcher == null || RailRiders.driven(train)) return;
        if (reason.isEmpty() || reason.startsWith("Waiting ") && !reason.equals(Train.UNLOADED)
                || reason.startsWith("Timetable complete")) {
            moving();
            return;
        }
        long now = train.world().getTick(), rate = train.world().getTps();
        if (!fault.equals(reason)) {
            fault = reason;
            since = now;
            reported = false;
        }
        if (reported || now < since + 3 * rate || now < nextNotice) return;
        var viewer = Universe.get().getPlayer(dispatcher);
        nextNotice = now + 30 * rate;
        if (viewer == null || !viewer.isValid()) return;
        String trainName = train.head().wagon().trainName;
        if (trainName.isEmpty()) trainName = title.isEmpty() ? "Line " + train.head().wagon().line : title;
        viewer.sendMessage(Message.translation("kinetic.rail.dispatchFault").param("train", trainName)
            .param("location", BlockPos.toString(train.head().pos())).param("reason", reason));
        reported = true;
    }

    /** A card carries the route, never a live train, its progress, cargo or reservations. */
    public ItemStack write(ItemStack item) {
        if (!RailDispatch.TIMETABLE.equals(item.getItemId()) || item.getQuantity() != 1) {
            throw new IllegalArgumentException("Expected one timetable");
        }
        return item.withMetadata(ITEM_KEY, CODEC, new RailSchedule(visits, repeat, title, crew));
    }

    @javax.annotation.Nullable
    public static RailSchedule readCard(ItemStack card) {
        if (ItemStack.isEmpty(card) || !RailDispatch.TIMETABLE.equals(card.getItemId()) || card.getQuantity() != 1) return null;
        try {
            var order = card.getFromMetadataOrNull(ITEM_KEY, CODEC);
            return order == null || order.visits.isEmpty() ? null : new RailSchedule(order.visits, order.repeat, order.title, order.crew);
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    RailSchedule startingAt(int row) {
        var order = new RailSchedule(visits, repeat, title, crew);
        order.dispatcher = dispatcher;
        order.index = Math.clamp(row, 0, visits.size() - 1);
        return order;
    }

    private void read(String[] rows) {
        if (rows == null || rows.length == 0 || rows.length > LIMIT) return;
        var stops = new ArrayList<Visit>();
        int budget = ROUTE_BYTES;
        for (String row : rows) {
            if (row == null || row.length() > ROUTE_BYTES || (budget -= size(row)) < 0) return;
            String[] fields = row.split(":", 5 + RailWait.LIMIT);
            if (fields.length < 3 || fields.length > 4 + RailWait.LIMIT) return;
            try {
                var checks = new ArrayList<RailWait>();
                for (int i = 4; i < fields.length; i++) checks.add(RailWait.decode(fields[i]));
                boolean ticks = fields[1].endsWith("t");
                int time = Integer.parseInt(ticks ? fields[1].substring(0, fields[1].length() - 1) : fields[1]);
                String[] destination = fields[2].split("/", 2);
                var action = Action.valueOf(fields[0]);
                if (destination.length == 2 && action != Action.FETCH) return;
                stops.add(new Visit(destination[0], action, ticks ? 0 : time,
                    fields.length == 3 ? 100 : Integer.parseInt(fields[3]), checks, ticks ? time : 0,
                    destination.length == 2 ? destination[1] : "*"));
            } catch (IllegalArgumentException invalid) {
                return;
            }
        }
        visits = List.copyOf(stops);
    }

    RailSchedule copy() {
        var copy = new RailSchedule();
        copy.visits = visits;
        copy.repeat = repeat;
        copy.crew = crew;
        copy.title = title;
        copy.dispatcher = dispatcher;
        copy.index = index;
        copy.journeys = journeys == null ? null : journeys.clone();
        copy.departed = departed;
        copy.remaining = remaining;
        copy.waited = waited;
        copy.starts = starts == null ? null : starts.clone();
        copy.pulsed = pulsed;
        copy.gateway = gateway;
        return copy;
    }

    void restart() {
        departed = -1;
        remaining = -1;
        waited = 0;
        starts = null;
        pulsed = false;
        dockWake = 0;
        freight = null;
        plan = null;
        gateway = null;
        retry = 0;
    }

    boolean advance() {
        restart();
        if (++index < visits.size()) return true;
        index = 0;
        return repeat;
    }
}
