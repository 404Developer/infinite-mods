package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Wheels own departing loads. Stations share one capacity between incoming and outgoing mail. */
public final class ChainNode implements Component<ChunkStore> {
    private static final int SAVED_HOOK_LIMIT = 64;
    public static final int MAIL_CAPACITY = 18;
    private static final ArrayCodec<ItemStack> MAIL = new ArrayCodec<>(ItemStack.CODEC, count -> {
        if (count > MAIL_CAPACITY) throw new IllegalArgumentException("Station queue too long");
        return new ItemStack[count];
    });
    public record Load(ItemStack cargo, String destination, @Nullable Direction exit, double distance) {}

    static final String ID = "KineticChainConveyor";
    static final int WHEEL = 0, JUNCTION = 1, STATION = 2;
    static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    static ComponentType<ChunkStore, ChainNode> type;
    public static final BuilderCodec<ChainNode> CODEC = BuilderCodec.builder(ChainNode.class, ChainNode::new)
        .documentation("Overhead routing wheel or hanging freight station.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (c, v) -> c.kind = Math.clamp(v, 0, STATION), c -> c.kind)
        .documentation("Wheel, junction or station.").add()
        .append(new KeyedCodec<>("North", Codec.LONG), (c, v) -> c.setLink(0, v), c -> c.links[0])
        .documentation("Signed span identity for the north socket.").add()
        .append(new KeyedCodec<>("East", Codec.LONG), (c, v) -> c.setLink(1, v), c -> c.links[1])
        .documentation("Signed span identity for the east socket.").add()
        .append(new KeyedCodec<>("South", Codec.LONG), (c, v) -> c.setLink(2, v), c -> c.links[2])
        .documentation("Signed span identity for the south socket.").add()
        .append(new KeyedCodec<>("West", Codec.LONG), (c, v) -> c.setLink(3, v), c -> c.links[3])
        .documentation("Signed span identity for the west socket.").add()
        .append(new KeyedCodec<>("Branch", Codec.INTEGER), (c, v) -> c.branch = Math.clamp(v, -1, 3), c -> c.branch)
        .documentation("Chosen exit from a junction, or -1 for automatic routing.").add()
        .append(new KeyedCodec<>("Anchor", Codec.LONG), (c, v) -> c.mount = v, c -> c.mount)
        .documentation("A chosen wheel or train platform. Absent means the wheel directly above.").add()
        .append(new KeyedCodec<>("TrainStop", Codec.BOOLEAN), (c, v) -> c.train = v, c -> c.train)
        .documentation("Exchange sealed parcels with trains at the selected stop.").add()
        .append(new KeyedCodec<>("AnchorLink", Codec.LONG), (c, v) -> c.mountToken = v, c -> c.mountToken)
        .documentation("Paired token when the station connects along a run.").add()
        .append(new KeyedCodec<>("Sending", Codec.BOOLEAN), (c, v) -> c.sending = v, c -> c.sending)
        .documentation("Whether the tray loads hooks.").add()
        .append(new KeyedCodec<>("Both", Codec.BOOLEAN), (c, v) -> c.both = v, c -> c.both)
        .documentation("Accept mail addressed here and forward other mail.").add()
        .append(new KeyedCodec<>("Inbox", MAIL), (c, v) -> c.inbox.addAll(List.of(v)), c -> c.inbox.toArray(ItemStack[]::new))
        .documentation("Mail waiting for the inventory below.").add()
        .append(new KeyedCodec<>("Outbox", MAIL), (c, v) -> c.outbox.addAll(List.of(v)), c -> c.outbox.toArray(ItemStack[]::new))
        .documentation("Mail supplied for dispatch.").add()
        .append(new KeyedCodec<>("Loose", Codec.BOOLEAN), (c, v) -> c.loose = v, c -> c.loose)
        .documentation("Use ordinary items instead of sealed parcels.").add()
        .append(new KeyedCodec<>("Address", Codec.INTEGER), (c, v) -> c.address = Math.clamp(v, 1, 16), c -> c.address)
        .documentation("Station address or destination of cargo on a wheel.").add()
        .append(new KeyedCodec<>("MailName", Codec.STRING), (c, value) -> c.mailName = Parcel.clean(value), c -> c.mailName)
        .documentation("Optional text address. Empty preserves the numbered route.").add()
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC),
            (c, v) -> c.cargo = ItemStack.isEmpty(v) ? null : v, c -> c.cargo)
        .documentation("The complete stack including its label, inventory, metadata and wear.").add()
        .append(new KeyedCodec<>("Exit", Codec.INTEGER), (c, v) -> c.exit = Math.clamp(v, -1, 3), c -> c.exit)
        .documentation("Span in use, or -1 on a wheel.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE),
            (c, v) -> c.distance = Double.isFinite(v) ? Math.clamp(v, 0, ChainConveyors.RANGE) : 0, c -> c.distance)
        .documentation("Blocks already travelled from the owning wheel.").add()
        .append(new KeyedCodec<>("Hooks", new ArrayCodec<>(ChainHook.CODEC, size -> {
            if (size > SAVED_HOOK_LIMIT) throw new IllegalArgumentException("Too many chain loads");
            return new ChainHook[size];
        })), (c, v) -> c.hooks.addAll(List.of(v)), c -> c.hooks.toArray(ChainHook[]::new))
        .documentation("Independent hook positions in dispatch order.").add()
        .append(new KeyedCodec<>("Goggles", Codec.BOOLEAN), (c, v) -> c.goggles = v, c -> c.goggles)
        .documentation("Decorative station lenses.").add()
        .append(new KeyedCodec<>("SendingStroke", Codec.INTEGER),
            (c, v) -> c.sendStroke = Math.clamp(v, 0, ChainLine.STROKE), c -> c.sendStroke)
        .documentation("Ticks left before sending again.").add()
        .append(new KeyedCodec<>("Stroke", Codec.INTEGER), (c, v) -> c.stroke = Math.clamp(v, 0, ChainLine.STROKE), c -> c.stroke)
        .documentation("Ticks remaining before the tray can make another transfer.").add()
        .append(new KeyedCodec<>("Transfers", Codec.LONG), (c, v) -> c.transfers = Math.max(0, v), c -> c.transfers)
        .documentation("Loads handed over at this point.").add()
        .afterDecode(ChainNode::restore)
        .build();

    int kind;
    final long[] links = new long[4];
    final ChainSpan[] spans = new ChainSpan[4];
    int branch = -1;
    Long mount;
    boolean train;
    long mountToken;
    boolean goggles;
    boolean preparing;
    boolean sending;
    boolean both;
    final ArrayList<ItemStack> inbox = new ArrayList<>();
    final ArrayList<ItemStack> outbox = new ArrayList<>();
    boolean loose;
    int address = 1;
    String mailName = "";
    final ArrayList<ChainHook> hooks = new ArrayList<>();
    private ItemStack cargo; // Pre-queue saves for both stations and wheels.
    private int exit = -1;
    private double distance;
    long transfers;
    int stroke, sendStroke;

    // The rest is rebuilt from the loaded world. None of the displays can produce an item.
    LongList driveLinks = LongList.of();
    float rpm;
    String status = "Idle";
    boolean missingStop;
    final ChainDisplays visuals = new ChainDisplays();

    @Nullable
    public static ChainNode at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public boolean station() { return kind == STATION; }
    public boolean goggles() { return station() && goggles; }
    public boolean preparing() { return preparing; }
    public boolean anchored() { return mount != null; }
    public boolean atTrain() { return station() && train && mount != null && !loose; }
    public boolean onSpan() { return mount != null && mountToken != 0; }
    public boolean sending() { return sending || both; }
    public boolean receiving() { return !sending; }
    public List<ItemStack> received() { return List.copyOf(inbox); }
    public List<ItemStack> pending() { return List.copyOf(outbox); }
    boolean canForward(ItemStack item) {
        return sending() && accepts(item, loose) && (!both || !Parcel.matches(destination(), Parcel.destination(item)));
    }
    boolean readyToReceive() { return receiving() && room() && (!loose || stroke == 0); }
    boolean readyToExtract() { return receiving() && (!loose || stroke == 0); }
    public boolean loose() { return loose; }
    private void restore() {
        for (var hook : hooks) if (ItemStack.isEmpty(hook.cargo)) throw new IllegalArgumentException("Missing hook cargo");
        if (station()) {
            if (!hooks.isEmpty()) throw new IllegalArgumentException("Unexpected hooks under a wheel");
            if (loose || sending) both = false;
            if (cargo != null) {
                (sending ? outbox : inbox).addFirst(cargo);
                cargo = null;
                if (sending) {
                    sendStroke = stroke;
                    stroke = 0;
                }
            }
            if (loadCount() > capacity() || inbox.stream().anyMatch(item -> ItemStack.isEmpty(item))
                    || outbox.stream().anyMatch(item -> ItemStack.isEmpty(item))) throw new IllegalArgumentException("Invalid station contents");
            return;
        }
        if (!inbox.isEmpty() || !outbox.isEmpty()) throw new IllegalArgumentException("Unexpected station mail on a wheel");
        if (cargo != null) {
            if (hooks.size() == SAVED_HOOK_LIMIT) throw new IllegalArgumentException("Extra legacy load");
            var old = new ChainHook(cargo, destination(cargo));
            old.exit = exit;
            old.distance = exit < 0 ? 0 : distance;
            hooks.addFirst(old);
            cargo = null;
            exit = -1;
            distance = 0;
        }
        for (var hook : hooks) {
            if (hook.exit < 0 || links[hook.exit] == 0) hook.dock();
            else if (hook.strand == 0) hook.strand = Long.signum(links[hook.exit]);
        }
    }

    public int address() { return Parcel.number(destination()); }
    public String destination() {
        if (!hooks.isEmpty()) return hooks.getFirst().destination;
        return mailName.isEmpty() ? Integer.toString(address) : mailName;
    }

    public void address(String name) {
        name = Parcel.clean(name);
        if (name.isEmpty()) return;
        int n = Parcel.number(name);
        address = Math.max(1, n);
        mailName = n == 0 ? name : "";
    }
    @Nullable public ItemStack cargo() {
        if (!hooks.isEmpty()) return hooks.getFirst().cargo;
        if (!inbox.isEmpty()) return inbox.getFirst();
        return outbox.isEmpty() ? null : outbox.getFirst();
    }
    public double distance() { return hooks.isEmpty() ? 0 : hooks.getFirst().distance; }
    public int capacity() { return !station() ? com.hytaleinfinite.kinetic.KineticSettings.current().chainCapacity() : loose ? 1 : MAIL_CAPACITY; }
    public int loadCount() { return station() ? inbox.size() + outbox.size() : hooks.size(); }
    public List<Load> loads() {
        return hooks.stream().map(h -> new Load(h.cargo, h.destination, h.direction(), h.distance)).toList();
    }

    boolean room() { return loadCount() < capacity(); }
    public long transfers() { return transfers; }
    public float rpm() { return rpm; }
    public String status() { return status; }
    @Nullable public String warning() {
        if (!station()) return null;
        if (missingStop && train) return "Check the selected train stop";
        if (missingStop) return anchored() ? "Check the selected chain" : "Fit a wheel above or use a spool";
        return room() ? null : "Tray full · collect a parcel";
    }
    @Nullable public Direction branch() { return branch < 0 ? null : SIDES[branch]; }
    @Nullable public Direction exit() { return hooks.isEmpty() ? null : hooks.getFirst().direction(); }

    public int connections() {
        int count = 0;
        for (long link : links) {
            if (link != 0) count++;
        }
        return count;
    }

    boolean full() { return connections() >= links.length; }

    void setLink(int side, long token) {
        var span = ChainSpan.decode(token, SIDES[side]);
        links[side] = span == null ? 0 : token;
        spans[side] = span;
    }

    double length(int side) { return spans[side] == null ? 0 : spans[side].length(); }

    long other(long pos, int side) { return spans[side].other(pos); }

    int socket(int dx, int dz) {
        int best = -1, score = Integer.MIN_VALUE;
        for (int i = 0; i < SIDES.length; i++) {
            int toward = SIDES[i].dx * dx + SIDES[i].dz * dz;
            if (links[i] == 0 && toward > score) {
                score = toward;
                best = i;
            }
        }
        return best;
    }

    int paired(long token) {
        for (int i = 0; i < links.length; i++) if (links[i] == -token) return i;
        return -1;
    }

    boolean linkedTo(long here, long there) {
        for (var span : spans) if (span != null && span.other(here) == there) return true;
        return false;
    }

    int closest(double x, double y, double z) {
        int side = -1;
        double score = -Double.MAX_VALUE;
        for (int i = 0; i < spans.length; i++) {
            if (spans[i] == null) continue;
            double dot = spans[i].toward(x, y, z);
            if (dot > score) {
                score = dot;
                side = i;
            }
        }
        return side;
    }

    public int spoolsOwned() {
        int total = 0;
        for (int i = 0; i < links.length; i++) if (links[i] > 0) total += spans[i].cost();
        return total;
    }

    void detach(int side) {
        links[side] = 0;
        spans[side] = null;
        for (var hook : hooks) if (hook.exit == side) hook.dock();
        if (branch == side) branch = -1;
    }

    @Nullable
    ItemStack take() {
        if (!hooks.isEmpty()) return hooks.removeFirst().cargo;
        if (!inbox.isEmpty()) return inbox.removeFirst();
        return outbox.isEmpty() ? null : outbox.removeFirst();
    }

    /** A sealed box keeps its own destination. The station setting addresses ordinary loads. */
    String destination(ItemStack item) {
        return Parcel.box(item) ? Parcel.destination(item) : destination();
    }

    static boolean accepts(ItemStack item, boolean loose) {
        if (ItemStack.isEmpty(item) || !item.isValid() || item.getItem() == null) return false;
        return loose ? !Parcel.box(item) && item.getQuantity() > 0
            && item.getQuantity() <= item.getItem().getMaxStack() : !Parcel.contents(item).isEmpty();
    }

    List<ItemStack> contents() {
        List<ItemStack> out = new ArrayList<>();
        out.addAll(inbox);
        out.addAll(outbox);
        for (var hook : hooks) out.add(hook.cargo);
        // One stack per paid connection keeps refunds below the spool stack limit.
        for (int i = 0; i < links.length; i++) {
            if (links[i] > 0) out.add(new ItemStack(ChainConveyors.SPOOL, spans[i].cost()));
        }
        return out;
    }

    @Override
    public ChainNode clone() {
        ChainNode copy = new ChainNode();
        copy.kind = kind;
        System.arraycopy(links, 0, copy.links, 0, links.length);
        System.arraycopy(spans, 0, copy.spans, 0, spans.length);
        copy.branch = branch;
        copy.mount = mount;
        copy.train = train;
        copy.mountToken = mountToken;
        copy.sending = sending;
        copy.both = both;
        copy.inbox.addAll(inbox);
        copy.outbox.addAll(outbox);
        copy.goggles = goggles;
        copy.sendStroke = sendStroke;
        copy.loose = loose;
        copy.address = address;
        copy.mailName = mailName;
        copy.cargo = cargo;
        for (var hook : hooks) copy.hooks.add(hook.copy());
        copy.exit = exit;
        copy.distance = distance;
        copy.transfers = transfers;
        copy.stroke = stroke;
        return copy;
    }
}
