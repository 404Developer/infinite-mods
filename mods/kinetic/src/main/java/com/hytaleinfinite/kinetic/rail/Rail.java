package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;

/** One piece of track. Exactly one block owns each car, including between stops. */
public final class Rail implements Component<ChunkStore> {
    /** Gauge indices also select the matching inventory in Railways.track. */
    public static final int COMPACT = 0;
    public static final int STANDARD = 1;
    public static final int WIDE = 2;

    public static final int STRAIGHT = 0;
    public static final int CURVE = 1;
    public static final int SWITCH = 2;
    public static final int POWERED = 3;
    public static final int DETECTOR = 4;
    public static final int STOP = 5;
    public static final int SIGNAL = 6;
    public static final int ASSEMBLER = 7;
    /** The block is at the low end. The local north joint is one block higher. */
    public static final int RAMP = 8;
    public static final int CROSSING = 9;
    public static final int CONTROLLER = 10;
    public static final int LINES = 16;
    static final int[] DELAYS = {15, 60, 150};
    static ComponentType<ChunkStore, Rail> type;

    public static final BuilderCodec<Rail> CODEC = BuilderCodec.builder(Rail.class, Rail::new)
        .documentation("A piece of freight track and its resident wagon.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (r, v) -> r.kind = Math.clamp(v, STRAIGHT, CONTROLLER), r -> r.kind)
        .documentation("Straight, bend, switch, powered, detector, stop, signal, cart assembler, ramp or crossing.").add()
        .append(new KeyedCodec<>("Post", Codec.LONG), (r, v) -> r.post = RailPost.check(v), r -> r.post == 0 ? null : r.post)
        .documentation("Optional link to a station, signal or detector beside this track.").add()
        .append(new KeyedCodec<>("Left", Codec.BOOLEAN), (r, v) -> r.left = v, r -> r.left() ? Boolean.TRUE : null)
        .documentation("The turnout branches left when viewed from the approach.").add()
        .append(new KeyedCodec<>("Junction", Codec.BOOLEAN), (r, v) -> r.junction = v, r -> r.junction() ? Boolean.TRUE : null)
        .documentation("A level crossing that accepts turns from all four approaches.").add()
        .append(new KeyedCodec<>("SignalMode", Codec.INTEGER), (r, v) -> r.signalMode = Math.clamp(v, 0, 3),
            r -> r.kind() == SIGNAL && r.signalMode != 0 ? r.signalMode : null)
        .documentation("Ordinary, chain, one-way or one-way chain post.").add()
        .append(new KeyedCodec<>("RedOutput", Codec.BOOLEAN), (r, v) -> r.redOutput = v,
            r -> r.reportsRed() ? Boolean.TRUE : null)
        .documentation("Drive the side to the right of the arrow while the signal shows red.").add()
        .append(new KeyedCodec<>("Wide", Codec.BOOLEAN), (r, v) -> r.readGauge(WIDE, v), r -> r.gauge == WIDE)
        .documentation("Wide track. Takes precedence if both gauge flags are set.").add()
        .append(new KeyedCodec<>("Standard", Codec.BOOLEAN), (r, v) -> r.readGauge(STANDARD, v), r -> r.gauge == STANDARD)
        .documentation("Standard track. Track without either gauge flag is compact.").add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (r, v) -> r.name = v == null ? "" : v, r -> r.name)
        .documentation("Station name shown on timetables.").add()
        .append(new KeyedCodec<>("DoorSide", Codec.INTEGER), (r, v) -> r.doorSide = Math.clamp(v, 0, 3),
            r -> r.kind() == STOP && r.doorSide != 0 ? r.doorSide : null)
        .documentation("Platform sides relative to the stop arrow. Both, left, right or neither.").add()
        .append(new KeyedCodec<>("StationRoute", RailSchedule.CODEC),
            (r, v) -> r.automatic = v == null || v.next() == null ? null : v.startingAt(0),
            r -> r.kind() == STOP ? r.automatic : null)
        .documentation("Route template assigned once to trains calling at this stop.").add()
        .append(new KeyedCodec<>("AssemblyProgram", Codec.INTEGER), (r, v) -> r.works = CartWorks.Program.read(v),
            r -> r.kind == ASSEMBLER && r.works != CartWorks.Program.CLAMP ? r.works.ordinal() : null)
        .documentation("How the clamp responds to cart arrivals and power.").add()
        .append(new KeyedCodec<>("Mode", Codec.BOOLEAN), (r, v) -> r.mode = v, r -> r.mode)
        .documentation("Manual diversion, power, laden detection or unloading.").add()
        .append(new KeyedCodec<>("Line", Codec.INTEGER), (r, v) -> r.line = Math.clamp(v, 0, LINES), r -> r.line)
        .documentation("Stop service or automatic switch line. Zero disables line switching.").add()
        .append(new KeyedCodec<>("Delay", Codec.INTEGER), (r, v) -> r.delay = Math.clamp(v, 0, DELAYS.length - 1), r -> r.delay)
        .documentation("Departure delay setting.").add()
        .append(new KeyedCodec<>("Detector", RailDetector.CODEC), (r, v) -> r.detector = v,
            r -> r.kind() == DETECTOR ? r.detector : null)
        .documentation("Optional freight selection for a detector rail.").add()
        .append(new KeyedCodec<>("Flex", Codec.DOUBLE_ARRAY), (r, v) -> r.flex = FlexSpan.decode(v),
            r -> r.flex == null ? null : r.flex.encode())
        .documentation("Optional cubic rail section with two horizontal routing sockets.").add()
        .append(new KeyedCodec<>("GateOwner", Codec.UUID_STRING), (r, v) -> r.gateOwner = v, r -> r.gateOwner)
        .documentation("Player who enabled this station as a connection to another world.").add()
        .append(new KeyedCodec<>("GateExit", Codec.INTEGER), (r, v) -> r.gateExit = Integer.signum(v),
            r -> r.gateOwner == null || r.gateExit == 0 ? null : r.gateExit)
        .documentation("Side with track at a terminal portal, relative to the stop arrow. Zero keeps a through station.").add()
        .append(new KeyedCodec<>("Wagon", Wagon.CODEC), (r, v) -> r.car = v, r -> r.car)
        .documentation("The rolling stock and its freight.").add()
        .append(new KeyedCodec<>("Wreck", Codec.BOOLEAN), (r, v) -> r.wreck = v, r -> r.wreck ? true : null)
        .documentation("A stranded frame in place of a broken rail.").add()
        .afterDecode(Rail::restoreFrame)
        .build();

    /** Old saves had just one bogie item. Preserve the last fitted size and the paid stack metadata. */
    @SuppressWarnings("deprecation") // Legacy item metadata may include keys owned by other mods.
    private void restoreFrame() {
        if (car == null || car.spacer || ItemStack.isEmpty(car.frame)) return;
        ItemStack frame = car.frame;
        if (broad() && CartWorks.BOGIE.equals(frame.getItemId())) {
            car.frame = new ItemStack(CartWorks.bogie(gauge(), car.extended), frame.getQuantity(),
                frame.getDurability(), frame.getMaxDurability(), frame.getQualityIndex(), frame.getMetadata());
        }
        car.extended = CartWorks.longBogie(car.frame.getItemId());
    }

    long post;
    private boolean wreck;
    private int kind;
    private int gauge = COMPACT;
    String name = "";
    @Nullable java.util.UUID gateOwner;
    int gateExit;
    @Nullable RailSchedule automatic;
    CartWorks.Program works = CartWorks.Program.CLAMP;
    boolean mode, left, junction, redOutput;
    int signalMode;
    int doorSide;
    int line;
    int delay;
    // Display state belongs to the loaded track. It is deliberately not persistent.
    String passingName = "";
    long passingUntil;
    @Nullable RailDetector detector;
    @Nullable FlexSpan flex;
    @Nullable Wagon car;

    @Nullable
    public static Rail at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Keep the original Wide flag authoritative and write at most one active flag back. */
    private void readGauge(int value, boolean active) {
        if (active) gauge = Math.max(gauge, value);
    }

    public boolean wreck() { return wreck; }

    /** Only the geometry needed to reconnect a saved train survives track removal. */
    void receive(Rail source, Wagon wagon) {
        kind = switch (source.kind) {
            case RAMP, CURVE, SWITCH, CROSSING -> source.kind;
            default -> STRAIGHT;
        };
        gauge = source.gauge;
        left = source.left;
        junction = source.junction;
        flex = source.flex;
        car = wagon;
    }

    /** The role on the line and the physical sockets can differ when a post is linked. */
    public int kind() { return post == 0 ? shape() : RailPost.role(post); }
    public int shape() { return layered() ? CROSSING : kind; }
    public boolean layered() { return flex != null && flex.layered(); }
    int bedGauge() { return gauge; }
    int secondGauge() { return flex == null ? gauge : flex.otherGauge(gauge); }
    /** The frame, its clearance and the displays follow the bed actually carrying the wagon. */
    public int gauge() { return car == null || car.in == null ? gauge : gauge(car.in); }
    public int gauge(Direction side) { return flex == null ? gauge : flex.gauge(side, gauge); }
    @Nullable public FlexSpan flex() { return flex; }

    /** Install only on the loaded rail the builder just checked. Keep its routing sockets intact. */
    public boolean setFlex(World world, long pos, @Nullable FlexSpan span) {
        if (!world.isInThread() || Railways.at(world, pos) != this) return false;
        if (span != null && !accepts(world, pos, span)) return false;
        if (Objects.equals(flex, span)) return true;
        if (occupied() || layered()) return false;
        return changeFlex(world, pos, span);
    }

    boolean undoLayer(World world, long pos, FlexSpan installed, @Nullable FlexSpan before) {
        if (Railways.at(world, pos) != this || flex != installed || !layered() || occupied()) return false;
        return changeFlex(world, pos, before);
    }

    private boolean changeFlex(World world, long pos, @Nullable FlexSpan span) {
        boolean changedShape = layered() || span != null && span.layered();
        flex = span;
        if (changedShape) Railways.reindex(world, pos, this);
        else Railways.changed(world, pos, this);
        RailBends.changed(world, pos);
        return true;
    }

    boolean accepts(World world, long pos, FlexSpan span) {
        if (span.layered()) {
            var path = TrackPath.at(world, pos);
            Direction a = path.front();
            if (a == null || a.dy != 0) return false;
            Direction b = kind == STRAIGHT ? a.opposite() : path.right();
            return (kind == STRAIGHT || kind == CURVE) && post == 0 && span.near(pos)
                && (span.in() == a && span.out() == b || span.in() == b && span.out() == a);
        }
        return (span.crossing() ? kind == CROSSING : kind == STRAIGHT || kind == CURVE || kind == RAMP && !span.angled())
            && span.near(pos)
            && TrackPath.at(world, pos).physicalExit(this, span.in(), false) == span.out();
    }

    public boolean wide() { return gauge() == WIDE; }
    /** Standard and wide share large running gear. Track joints require exactly matching gauges. */
    public boolean broad() { return gauge() != COMPACT; }
    public String name() { return name; }
    public boolean gate() { return kind() == STOP && gateOwner != null; }
    public boolean portal() { return gate() && gateExit != 0; }
    public int doorSide() { return doorSide; }
    public int openDoors() { return car == null || car.doors == null ? 0 : car.doors.openCount(); }
    @Nullable public RailSchedule stationRoute() { return automatic == null ? null : automatic.startingAt(0); }
    public boolean mode() { return mode; }
    public CartWorks.Program program() { return works; }
    boolean controller() {
        return kind == CONTROLLER || kind == ASSEMBLER && !mode && works == CartWorks.Program.SPEED;
    }
    public boolean left() { return kind == SWITCH && left; }
    public boolean junction() { return kind == CROSSING && junction; }
    public boolean chain() { return kind() == SIGNAL && (signalMode & 1) != 0; }
    public boolean oneWay() { return kind() == SIGNAL && (signalMode & 2) != 0; }
    public boolean reportsRed() { return kind() == SIGNAL && redOutput; }
    public int line() { return kind() == STOP ? Math.max(1, line) : line; }
    public int dwell() { return DELAYS[delay]; }
    /** A gap between bogies still reserves its track, including on a detector. */
    public boolean occupied() { return car != null; }
    public boolean spacer() { return car != null && car.spacer; }
    public int index() { return car == null ? -1 : car.index; }
    public int length() { return car == null ? 0 : car.length; }
    /** Signed distance in cells to the other pivot, positive toward the tail. */
    public int buddy() { return car == null ? 0 : car.buddy; }
    /** Vertical rise across this cell in the wagon's current direction of travel. */
    public int grade() { return car == null ? 0 : car.grade; }
    public boolean coupled() { return car != null && car.link != 0; }
    public boolean derailed() { return car != null && car.derailed; }
    public boolean parked() { return car != null && car.parked; }
    public double fuelDistance() { return car == null || car.spacer ? 0 : car.fuel / (double) (2 * Wagon.HALF); }
    @Nullable public ItemStack frame() { return car == null || car.spacer ? null : car.frameItem(); }
    @Nullable public ItemStack fitting() { return car == null || car.spacer ? null : car.fitting; }
    public String trainName() { return car == null ? "" : car.trainName; }
    public int wagonLine() { return car == null ? 0 : car.line; }
    /** Current travel rate in blocks per second, measured at the leading pivot. */
    public double speed() { return car == null ? 0 : car.drive.speed(); }
    public int phase() { return car == null ? 0 : car.phase; }
    /** Route exit. A reversing chassis faces back along this route. */
    @Nullable public Direction heading() { return car == null ? null : car.out; }
    public boolean reversed() { return car != null && car.reversed; }
    public List<ItemStack> mail() { return car == null || car.spacer ? List.of() : List.copyOf(car.mail); }
    public List<ItemStack> cartSupplies() {
        return car == null || car.chest == null ? List.of() : List.copyOf(car.chest.contents());
    }

    @Nullable public ItemStack cargo() { return car == null || car.spacer ? null : car.cargo; }
    /** 0 follows the track, 1 pauses equipment on turns, 2 holds the direction at assembly. */
    public int cartRotation() { return car == null ? 0 : car.turnMode; }

    @Nullable public WagonBody body() { return car == null || car.spacer ? null : car.body; }
    public String bodyStatus() { return car == null ? "" : car.assembly; }

    public boolean detects(World world, long pos) {
        if (kind() != DETECTOR || !occupied()) return false;
        // Keep the original per-car load sensor. It can be adjacent to a stop and must
        // drop power when the empty trailer arrives, so the lead car can unload.
        if (detector == null) return !mode || cargo() != null || !mail().isEmpty();
        Train train = Train.find(world, pos, this);
        return train != null && RailWait.Freight.aboard(train).matches(detector);
    }

    String detectorSetting() {
        return detector != null ? detector.label() : mode ? "Laden only" : "All trains";
    }

    public List<ItemStack> contents() {
        // Only the real frame at this cell owns a manifest. A second pivot never owns the body twice.
        if (!layered() && (car == null || car.spacer)) return List.of();
        var result = new ArrayList<ItemStack>();
        if (layered() && !wreck) result.add(new ItemStack(Railways.track(flex.otherGauge(gauge)).get(STRAIGHT)));
        if (car == null || car.spacer) return List.copyOf(result);
        result.add(car.frameItem());
        if (car.fitting != null) result.add(car.fitting);
        if (car.cargo != null) result.add(car.cargo);
        if (car.chest != null) result.addAll(car.chest.contents());
        result.addAll(car.mail);
        if (car.body != null) result.addAll(RailWorkshopCargo.drops(car));
        return List.copyOf(result);
    }

    @Override
    public Rail clone() {
        Rail copy = new Rail();
        copy.kind = kind;
        copy.wreck = wreck;
        copy.post = post;
        copy.gauge = gauge;
        copy.name = name;
        copy.gateOwner = gateOwner;
        copy.gateExit = gateExit;
        copy.automatic = stationRoute();
        copy.mode = mode;
        copy.works = works;
        copy.detector = detector;
        copy.left = left;
        copy.junction = junction;
        copy.signalMode = signalMode;
        copy.doorSide = doorSide;
        copy.redOutput = redOutput;
        copy.line = line;
        copy.delay = delay;
        copy.flex = flex;
        copy.car = car == null ? null : car.copy();
        return copy;
    }
}
