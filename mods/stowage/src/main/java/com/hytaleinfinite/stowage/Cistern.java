package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.api.item.Containers;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Each section owns its own liquid even when several tanks share one port. */
public final class Cistern implements Component<ChunkStore>, FluidPorts {
    record Spec(int cells, int capacity, boolean drawer, int tier, int sockets) {}
    static final Map<String, Spec> TYPES = new LinkedHashMap<>();
    static {
        int[] sizes = {8_000, 12_000, 16_000, 32_000, 64_000, 128_000};
        for (int i = 0; i < sizes.length; i++) {
            String prefix = "Stowage_" + StoreKind.TIERS.get(i) + "_";
            TYPES.put(prefix + "Cistern", new Spec(1, sizes[i], false, i, StoreKind.of(prefix + "Chest").sockets()));
        }
        for (int n : new int[]{1, 2, 4}) {
            TYPES.put("Stowage_Fluid_Drawer" + (n == 1 ? "" : "_" + n), new Spec(n, 32_000 / n, true, -1, 0));
        }
    }

    private static final class Cell {
        static final BuilderCodec<Cell> CODEC = BuilderCodec.builder(Cell.class, Cell::new)
            .append(new KeyedCodec<>("Liquid", Codec.STRING), (c, v) -> c.id = v, c -> c.id).add()
            .append(new KeyedCodec<>("Volume", Codec.INTEGER), (c, v) -> c.amount = v, c -> c.amount).add()
            .append(new KeyedCodec<>("ExpandedVolume", Codec.INTEGER), (c,v) -> c.expanded=v,
                c -> c.expanded == 0 ? null : c.expanded).add()
            .append(new KeyedCodec<>("Locked", Codec.BOOLEAN), (c, v) -> c.locked = v, c -> c.locked).add()
            .build();

        String id = "";
        int amount;
        // A section can be detached from the paid rack that originally held this balance.
        int expanded;
        boolean locked;

        Cell copy() {
            var copy = new Cell();
            copy.id = id;
            copy.amount = amount;
            copy.expanded = expanded;
            copy.locked = locked;
            return copy;
        }
    }

    static ComponentType<ChunkStore, Cistern> type;
    static final BuilderCodec<Cistern> CODEC = new SavedComponentCodec<>(BuilderCodec.builder(Cistern.class, Cistern::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (c, v) -> c.kind = v, c -> c.kind).add()
        .append(new KeyedCodec<>("Identity", Codec.UUID_STRING), (c, v) -> c.identity = v, c -> c.identity).add()
        .append(new KeyedCodec<>("Network", StoreLinks.CODEC), (c, v) -> c.links = v,
            c -> c.links == StoreLinks.EMPTY ? null : c.links).add()
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (c, v) -> c.version = v, c -> c.version).add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (c,v) -> c.name = v, c -> c.name.isEmpty() ? null : c.name).add()
        .append(new KeyedCodec<>("Sides", Codec.INTEGER), (c,v) -> c.shut = v, c -> c.shut == 0 ? null : c.shut).add()
        .append(new KeyedCodec<>("PausedPorts", Codec.BOOLEAN), (c,v) -> c.paused = v, c -> c.paused ? true : null).add()
        .append(new KeyedCodec<>("FaceCells", Codec.INTEGER), (c,v) -> c.faceCells = v, c -> c.faceCells == 0 ? null : c.faceCells).add()
        .append(new KeyedCodec<>("Finish", Codec.STRING), (c, v) -> c.finish = v,
            c -> c.finish.isEmpty() ? null : c.finish).add()
        .append(new KeyedCodec<>("Rack", DrawerFittings.CODEC), (c, v) -> c.rack = v,
            c -> c.rack.vacant() ? null : c.rack).add()
        .append(new KeyedCodec<>("TankGear", TankGear.CODEC), (c,v) -> c.gear=v, c -> c.gear).add()
        .append(new KeyedCodec<>("Cells", new ArrayCodec<>(Cell.CODEC, n -> {
            if (n > 4) throw new IllegalArgumentException("Too many fluid compartments");
            return new Cell[n];
        })), (c, v) -> c.cells = v, c -> c.cells).add()
        .afterDecode(Cistern::initialise), c -> c.original, Cistern::freeze);

    private org.bson.BsonDocument original;
    private void freeze(org.bson.BsonDocument raw) {
        original = raw;
        kind = raw.isString("Kind") ? raw.getString("Kind").getValue() : null;
        links = StoreLinks.EMPTY;
    }
    static final String KEY = "StowageLiquid";
    static final KeyedCodec<Cistern> DATA = new KeyedCodec<>(KEY, CODEC);

    private String kind;
    private UUID identity;
    private StoreLinks links = StoreLinks.EMPTY;
    UUID identity() { return identity; }
    boolean identify(boolean placed) {
        if (placed || identity == null) { identity = UUID.randomUUID(); return true; }
        return false;
    }
    StoreLinks links() { return links; }
    void links(StoreLinks value) { links = value; changed(); }
    private int version;
    private Cell[] cells;
    private String name = "";
    private int shut;
    private boolean paused;
    private int faceCells;
    private long portVersion;
    private final long[] faceVersions = new long[Direction.ALL.length];
    private String finish = "";
    private long revision;
    boolean busy;
    String finish() { return finish; }
    long revision() { return revision; }
    long position() { return pos; }
    String name() { return name; }
    boolean rename(String value) {
        if (!live() || !validName(value)) return false;
        name = value;
        changed();
        return true;
    }
    private static boolean validName(String value) {
        return value != null && value.length() <= 30 && value.chars().noneMatch(Character::isISOControl);
    }
    long volume() {
        long total = 0;
        for (var cell : cells) total += cell.amount;
        return total;
    }
    int closed(Direction face) {
        if (face != null) return (shut >> (face.ordinal() * 2)) & 3;
        int result = 0;
        for (var side : Direction.ALL) result |= closed(side);
        return result;
    }
    /** Three bits per world face. Zero leaves all cells available in the usual face order. */
    int selector(Direction side) {
        if (side != null) return faceCells >>> (3 * side.ordinal()) & 7;
        // Unsided contacts only see cells admitted on every face. Conflicting choices close the port.
        int shared = 0;
        if (faceCells != 0) for (var face : Direction.ALL) {
            int selected = selector(face);
            if (selected == 0) continue;
            if (shared != 0 && selected != shared) return -1;
            shared = selected;
        }
        return shared;
    }

    boolean select(Direction side, int cell) {
        if (!live() || !spec().drawer() || side == null || cell < 0 || cell > cells.length) return false;
        int shift = 3 * side.ordinal();
        faceCells = (faceCells & ~(7 << shift)) | cell << shift;
        faceVersions[side.ordinal()]++;
        changed();
        return true;
    }

    void cycle(Direction side) {
        faceVersions[side.ordinal()]++;
        int shift = side.ordinal() * 2;
        shut ^= (closed(side) ^ ((closed(side) + 1) & 3)) << shift;
        changed();
    }
    void finish(Finish choice) { finish = choice.code(); changed(); }
    private DrawerFittings rack = DrawerFittings.empty();
    private TankGear gear;
    private final Body[] cache = new Body[4];
    private World world;
    private long pos;

    private void initialise() {
        if (version == 0 && cells == null && spec() != null) {
            version = 1;
            cells = new Cell[spec().cells];
            Arrays.setAll(cells, i -> new Cell());
        }
    }

    @Override public Cistern clone() {
        var copy = new Cistern();
        if (original != null) {
            copy.freeze(original);
            return copy;
        }
        copy.kind = kind;
        copy.identity = identity;
        copy.links = links;
        copy.version = version;
        copy.rack = rack.copy();
        copy.gear = gear;
        copy.finish = finish;
        copy.name = name;
        copy.shut = shut;
        copy.paused = paused;
        copy.faceCells = faceCells;
        copy.revision = revision;
        if (cells != null) copy.cells = Arrays.stream(cells).map(c -> c == null ? null : c.copy()).toArray(Cell[]::new);
        return copy;
    }

    Spec spec() { return TYPES.get(kind); }
    TankGear gear() { return gear; }
    void gear(TankGear next) {
        gear = next.empty() ? null : next;
        invalidate();
    }
    private void invalidate() {
        Arrays.fill(cache, null);
        portVersion++;
        changed();
    }
    void upgrade(String target, TankGear resized) {
        kind = target;
        gear = resized;
        invalidate();
    }
    DrawerFittings fittings() { return rack; }
    private int capacity() { return rack.fluidCapacity(spec().capacity); }
    boolean canFit(DrawerFittings next) {
        if (!live() || !spec().drawer || next == null || !next.valid(4) || !next.supports(cells.length, true, false)) return false;
        if (rack.sameCapacity(next)) return true;
        int limit = next.fluidCapacity(spec().capacity);
        for (var cell : cells) if (cell.amount > limit) return false;
        return true;
    }
    boolean fit(DrawerFittings next) {
        if (!canFit(next)) return false;
        rack = next;
        portVersion++;
        changed();
        return true;
    }
    String id() { return kind; }
    String sample(int index) { return cells[index].id; }
    boolean locked(int index) { return cells[index].locked; }
    void attach(World world, long pos) { this.world = world; this.pos = pos; }

    boolean intact() {
        var size = spec();
        if (original != null || version != 1 || size == null || cells == null || cells.length != size.cells || rack == null
                || links == null || !links.valid(false)
                || !validName(name) || (shut & ~4095) != 0 || Finish.parse(finish) == null || Finish.parse(finish).regional()
                || Finish.parse(finish).panels() != null && !size.drawer
                || !rack.valid(size.drawer ? 4 : 0) || !rack.supports(cells.length, true, false)
                || !size.drawer && !rack.vacant() || gear != null && (size.drawer || !gear.valid(size.sockets))) return false;
        if ((faceCells >>> 18) != 0 || faceCells != 0 && !size.drawer) return false;
        for (var side : Direction.ALL) if (selector(side) > cells.length) return false;
        for (var cell : cells) {
            if (cell == null || cell.amount < 0 || cell.id == null
                    || (cell.expanded != 0 ? size.drawer || cell.expanded != cell.amount
                        : cell.amount > rack.savedFluidBound(size.capacity))
                    || cell.locked && !size.drawer || (cell.amount > 0 || cell.locked ? !valid(cell.id) : !cell.id.isEmpty())) return false;
        }
        return true;
    }

    private static boolean valid(String id) { return id != null && !id.isBlank() && id.length() <= 256; }

    boolean toggle(int index) {
        if (!live() || !spec().drawer || index < 0 || index >= cells.length) return false;
        var cell = cells[index];
        if (cell.id.isEmpty()) return false;
        cell.locked = !cell.locked;
        if (!cell.locked) {
            if (rack.provider(index) != null) portVersion++;
            rack = rack.disarm(index);
        }
        if (cell.amount == 0) cell.id = "";
        changed();
        return true;
    }

    static Cistern at(World world, long pos) {
        return BlockEntities.get(type, world, x(pos), y(pos), z(pos));
    }

    private boolean live() {
        return !busy && intact() && (world == null || world.isInThread() && at(world, pos) == this
            && !com.hytaleinfinite.api.world.StorageTransfer.moving(world, pos));
    }

    private void changed() {
        revision++;
        if (world != null) BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
    }

    private Cistern neighbour(Direction direction) {
        return neighbour(direction,kind);
    }

    private Cistern neighbour(Direction direction, String target) {
        long p = offset(pos, direction);
        if (world == null || y(p) != y(pos) + direction.dy) return null;
        var next = at(world, p);
        return next != null && next.world == world && next.pos == p && target.equals(next.kind) && next.intact() ? next : null;
    }

    /** Joining the same-tier run after a kit can split a neighbour's former bank.
     * Use the very same boundaries for the preview as for the live fluid port. */
    private static final class Group {
        final ArrayList<Cistern> members = new ArrayList<>(5);
        private String liquid = "";
        private boolean equipped;
        private long total;

        boolean add(Cistern c) {
            String next=c.sample(0);
            if (members.size()==5 || equipped && c.gear!=null || total+c.volume()>Integer.MAX_VALUE
                    || !next.isEmpty() && !liquid.isEmpty() && !liquid.equals(next)) return false;
            members.add(c);
            total+=c.volume();
            equipped |= c.gear!=null;
            if (!next.isEmpty()) liquid=next;
            return true;
        }
    }

    /** Scan only this vertical run. Empty sections join the lower liquid at a boundary. */
    private List<Cistern> sections() {
        if (world == null || spec().drawer) return List.of(this);
        var bottom = this;
        while (true) {
            var lower = bottom.neighbour(Direction.DOWN);
            if (lower == null) break;
            bottom = lower;
        }
        var group = new Group();
        boolean found = false;
        for (var c = bottom; c != null; c = c.neighbour(Direction.UP)) {
            if (!group.add(c)) {
                if (found) break;
                group = new Group();
                group.add(c);
            }
            if (c == this) found = true;
        }
        return List.copyOf(group.members);
    }

    record Neighbour(Cistern section,long revision) {}
    record Impact(List<Neighbour> changed, int banks) {
        boolean permitted(Carry carry) {
            for (var peer : changed) {
                var part=peer.section;
                if (!part.live() || part.world!=carry.world() || part.revision!=peer.revision
                        || !Linking.allowed(carry,part.pos)) return false;
            }
            return true;
        }
    }

    static Impact impact(Body from, String target) {
        var members=from.members;
        var low=members.getFirst().neighbour(Direction.DOWN,target);
        var high=members.getLast().neighbour(Direction.UP,target);
        if (low==null && high==null) return new Impact(List.of(),1);
        var run=new ArrayList<Cistern>();
        for (var part=low; part!=null; part=part.neighbour(Direction.DOWN)) run.add(part);
        java.util.Collections.reverse(run);
        run.addAll(members);
        for (var part=high; part!=null; part=part.neighbour(Direction.UP)) run.add(part);
        var changed=new ArrayList<Neighbour>();
        int banks=0;
        for (int index=0;index<run.size();) {
            var group=new Group();
            while (index<run.size() && group.add(run.get(index))) index++;
            if (group.members.isEmpty()) return null;
            boolean upgraded=false;
            for (var section:group.members) {
                if (members.contains(section)) { upgraded=true; continue; }
                var current=section.body(0);
                if (current==null || !current.endsLoaded()) return null;
                if (!current.members.equals(group.members)) changed.add(new Neighbour(section,section.revision));
            }
            if (upgraded) banks++;
        }
        return new Impact(List.copyOf(changed),banks);
    }

    Body body(int index) {
        if (index < 0 || !live() || index >= cells.length) return null;
        var group = sections();
        var first = group.getFirst();
        var old = first.cache[index];
        if (old == null || !old.members.equals(group)) first.cache[index] = new Body(group, index);
        return first.cache[index];
    }

    /** Use findAll for named liquid routing. A single-port pipe can select a drawer by side. */
    @Override public FluidPort fluidPort(Direction side) {
        if (!live() || selector(side) < 0) return null;
        return port(first(side), side);
    }

    private int first(Direction side) {
        int selected = selector(side);
        if (selected != 0) return selected - 1;
        return (side == null ? 0 : switch (side) {
            case EAST -> 1;
            case NORTH -> 2;
            case WEST -> 3;
            default -> 0;
        }) % cells.length;
    }

    private FluidPort port(int index, Direction side) {
        var body = body(index);
        return body == null ? null : body.port(side, 0, () -> true);
    }

    @Override public List<FluidPort> fluidPorts(Direction side) {
        if (!live()) return List.of();
        if (selector(side) != 0) {
            var selected = fluidPort(side);
            return selected == null ? List.of() : List.of(selected);
        }
        var ports = new ArrayList<FluidPort>();
        for (int n = 0; n < cells.length; n++) {
            int index = (first(side) + n) % cells.length;
            var port = port(index, side);
            if (port == null) continue;
            // A named pipe can retain just the first handle. Protect every other cell
            // available through this coupling, even if it gains room after discovery.
            if (cells.length > 1 && rack.discards(index, sample(index))) {
                port = FluidStore.limitedInput(port, id -> exhausted(index, side, id));
            }
            ports.add(port);
        }
        return List.copyOf(ports);
    }

    private boolean exhausted(int selected, Direction side, String id) {
        for (int i = 0; i < cells.length; i++) {
            if (i == selected || cells[i].amount >= capacity()) continue;
            var other = port(i, side);
            if (other != null && other.insert(id, 1, true) == 1) return false;
        }
        return true;
    }

    record Body(List<Cistern> members, int index) implements FluidPort {
        Cistern owner() {
            for (var member : members) if (member.gear != null) return member;
            return members.getFirst();
        }
        int sectionLimit(TankGear next) {
            int base = members.getFirst().capacity();
            return next == null ? base : next.limit(base);
        }
        boolean canFit(TankGear next) {
            if (next == null || !next.valid(members.getFirst().spec().sockets())) return false;
            int limit = sectionLimit(next);
            // Joining a previously expanded section can make a bank withdrawal-only.
            // The owner must still be able to disarm or remove a disposal fitting.
            if (limit == sectionLimit(owner().gear)) return true;
            for (var member : members) if (member.cells[index].amount > limit) return false;
            return true;
        }

        boolean excess() {
            int allowance = sectionLimit(owner().gear);
            for (var member : members) if (member.cells[index].amount > allowance) return true;
            return false;
        }
        @Override public Object storageKey(long adjacentBase) { return members; }

        boolean paused() {
            for (var c : members) if (c.paused) return true;
            return false;
        }

        /** The whole bank stops together, without erasing a valve, lock or timed fitting. */
        boolean pause(Carry carry, boolean pause) {
            if (paused() == pause || !endsLoaded()) return false;
            for (var c : members) if (!Linking.allowed(carry, c.pos)) return false;
            if (!permitted(carry.player().getUuid(), null) || !endsLoaded() || paused() == pause) return false;
            for (var c : members) {
                c.paused = pause;
                c.portVersion++;
                c.changed();
            }
            return true;
        }

        // Side edits retire only that face. An unsided view depends on every face.
        private long version(Direction side) {
            long generation = 0;
            for (var c : members) {
                generation += c.portVersion;
                if (side != null) generation += c.faceVersions[side.ordinal()];
                else for (long v : c.faceVersions) generation += v;
            }
            return generation;
        }

        private int closed(Direction face) {
            int mask = 0;
            for (var c : members) {
                int selected = c.selector(face);
                if (c.paused || selected != 0 && selected != index + 1) return 3;
                mask |= c.closed(face);
            }
            return mask;
        }

        FluidPort port(Direction face, int inherited, java.util.function.BooleanSupplier route) {
            int mask = inherited | closed(face);
            if (mask == 3 || !permitted(null, face)) return null;
            long version = version(face);
            return FluidStore.gated(this, () -> route.getAsBoolean() && (inherited | closed(face)) == mask
                && permitted(null, face) && version == version(face), (mask & 1) == 0, (mask & 2) == 0);
        }
        boolean endsLoaded() {
            var first = members.getFirst();
            if (first.world == null || first.spec().drawer) return true;
            long a = first.pos, b = members.getLast().pos;
            return com.hytaleinfinite.api.world.Blocks.sectionRef(first.world, x(a), y(a)-1, z(a)) != null
                && com.hytaleinfinite.api.world.Blocks.sectionRef(first.world, x(b), y(b)+1, z(b)) != null;
        }

        boolean permitted(UUID actor, Direction face) {
            for (var c : members) {
                if (!c.live() || c.world != null && !Wall.permitted(c.world, c.pos, face, actor)) return false;
            }
            return members.getFirst().world == null || members.equals(members.getFirst().sections());
        }

        // A machine may copy this sample under a live Creative grant. A counted
        // stock view cannot use the same sample as a source or as paid capacity.
        private boolean reserved() {
            return Disposal.preserving() && members.getFirst().rack.provider(index) != null;
        }

        @Override public String fluid() {
            if (reserved()) return "";
            for (var c : members) if (c.cells[index].amount > 0) return c.sample(index);
            return "";
        }

        @Override public int amount() {
            if (reserved()) return 0;
            int total = 0;
            for (var c : members) total += c.cells[index].amount;
            return total;
        }

        @Override public int capacity() {
            if (reserved()) return 0;
            return (int)Math.min(Integer.MAX_VALUE, (long)members.size() * sectionLimit(owner().gear));
        }

        @Override public Balance balance(UUID actor) {
            if (actor == null || !permitted(actor, null) || !endsLoaded() || owner().rack.provider(index) != null) return null;
            var key = new StringBuilder("Stowage:").append(index);
            for (var member : members) {
                if (member.identity == null || !member.live()) return null;
                key.append('/').append(member.identity);
            }
            // Balance requires a non-negative headroom. An old overfull tank
            // can only shrink until it is back within its current allowance.
            int volume = amount();
            return key.length() > 4096 ? null : new Balance(key.toString(), fluid(), volume, excess() ? volume : capacity());
        }

        @Override public boolean exchange(UUID actor, Balance expected, String id, int after) {
            if (!expected.accepts(id, after) || !expected.equals(balance(actor))) return false;
            int delta = after - expected.amount();
            // No external callbacks between checking all locks and changing the cells.
            if (delta > 0 && insert(id, delta, true) != delta
                    || delta < 0 && drain(id, -delta, true) != -delta) return false;
            move(id, Math.abs(delta), delta > 0);
            return true;
        }

        @Override public int insert(String id, int requested, boolean simulate) {
            if (!valid(id) || requested <= 0 || reserved()) return 0;
            for (var c : members) if (!c.sample(index).isEmpty() && !id.equals(c.sample(index))) return 0;
            int space = capacity() - amount();
            if (space < 0 || excess()) return 0;
            int n = Math.min(requested, space);
            var first = members.getFirst();
            var gear = owner().gear;
            boolean discard = requested > n && !Disposal.preserving() && (members.size() == 1 && first.locked(index)
                && first.rack.discards(index, id) || gear != null && gear.discards(id));
            if (!simulate && n > 0) move(id, n, true);
            return discard ? requested : n;
        }

        @Override public int extract(String id, int requested, boolean simulate) {
            var drawer = members.getFirst();
            var tool = drawer.rack.provider(index);
            if (tool == null) return drain(id, requested, simulate);
            if (Disposal.preserving()) return 0;
            // Physical amount, identity and capacity stay truthful. Each pipe stroke
            // can copy at most the displayed measure and cannot spend it on revocation.
            if (requested <= 0 || !valid(id) || !id.equals(fluid()) || !drawer.live()
                    || !DrawerVending.liquid(drawer.world, drawer, tool, id)) return 0;
            return Math.min(requested, amount());
        }

        /** Keep every section reserved through delivery. A vending copy never spends paid liquid. */
        @Override public int sendFluid(String id, int requested, java.util.function.IntUnaryOperator receive) {
            int offered = extract(id, requested, true);
            if (offered <= 0 || offered > requested) return 0;
            for (var section : members) if (!section.live()) return 0;
            boolean vending = members.getFirst().rack.provider(index) != null;
            for (var section : members) section.busy = true;
            try {
                int paid = receive.applyAsInt(offered);
                if (paid < 0 || paid > offered) return 0;
                if (!vending && paid > 0) move(id, paid, false);
                return paid;
            } finally {
                for (var section : members) section.busy = false;
            }
        }

        int drain(String id, int requested, boolean simulate) {
            if (requested <= 0 || !valid(id) || !id.equals(fluid())) return 0;
            int n = Math.min(requested, amount());
            if (!simulate && n > 0) move(id, n, false);
            return n;
        }

        private void move(String id, int remaining, boolean fill) {
            int limit = sectionLimit(owner().gear);
            for (var section : fill ? members : members.reversed()) {
                var cell = section.cells[index];
                int n = Math.min(remaining, fill ? Math.max(0, limit - cell.amount) : cell.amount);
                if (n == 0) continue;
                cell.amount += fill ? n : -n;
                cell.expanded = !section.spec().drawer && cell.amount > section.spec().capacity ? cell.amount : 0;
                cell.id = cell.amount > 0 || cell.locked ? id : "";
                section.changed();
                remaining -= n;
                if (remaining == 0) break;
            }
        }
    }

    @SuppressWarnings("deprecation")
    static boolean sealed(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.getMetadata() != null && stack.getMetadata().containsKey(KEY);
    }

    @SuppressWarnings("deprecation")
    static Cistern read(ItemStack shell) {
        if (!sealed(shell) || shell.getQuantity() != 1 || !TYPES.containsKey(shell.getItemId())
                || Containers.hasAttachedInventory(shell)) return null;
        try {
            var data = RecoveryShell.read(shell, KEY);
            if (data == null) return null;
            var saved = CODEC.decode(data, new ExtraInfo());
            return saved != null && saved.intact() && shell.getItemId().equals(saved.kind)
                && data.equals(CODEC.encode(saved)) ? saved : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    void restore(Cistern saved) {
        cells = saved.cells;
        rack = saved.rack;
        gear = saved.gear;
        finish = saved.finish;
        name = saved.name;
        shut = saved.shut;
        paused = saved.paused;
        faceCells = saved.faceCells;
        portVersion++;
        links = saved.links.parent() == null ? saved.links : saved.links.bind(null);
        Arrays.fill(cache, null);
        revision++;
    }

    @SuppressWarnings("deprecation")
    List<ItemStack> drops() {
        if (world != null && com.hytaleinfinite.api.world.StorageTransfer.moving(world, pos)) return List.of();
        if (intact()) {
            var shell = new ItemStack(kind);
            if (gear == null && rack.vacant() && finish.isEmpty() && name.isEmpty() && shut == 0 && !paused && faceCells == 0
                    && links == StoreLinks.EMPTY && Arrays.stream(cells).allMatch(c -> c.id.isEmpty())) return List.of(shell);
            try {
                var result = shell.withMetadata(DATA, this);
                if (RecoveryShell.fits(result) && read(result) != null) return List.of(result);
            } catch (RuntimeException invalid) {
                // The component has already been removed. Preserve every cell below.
            }
        }
        String shell = spec() == null ? "Stowage_Field_Cistern" : kind;
        return List.of(RecoveryShell.keep(KEY, shell, CODEC.encode(this).asDocument()));
    }
}
