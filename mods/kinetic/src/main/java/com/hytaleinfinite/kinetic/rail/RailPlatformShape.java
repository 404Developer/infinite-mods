package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/** Immutable geometry, in blocks from the centre of the rail at the height of its base. */
final class RailPlatformShape {
    private static final Box CART = new Box(-.25, .125, -9.0 / 32, .25, .75, 9.0 / 32);
    private static final Box EMPTY = new Box(-.25, .125, -10.0 / 32, .25, .5, 10.0 / 32);
    private static final Box LOADED = new Box(-.25, .125, -10.0 / 32, .25, .75, 10.0 / 32);
    private static final Frame STANDARD = new Frame(30.0 / 32);
    private static final Frame WIDE = new Frame(40.0 / 32);
    private static final Frame STANDARD_LONG = new Frame(28.0 / 32, 46.0 / 32);
    private static final Frame WIDE_LONG = new Frame(36.0 / 32, 46.0 / 32);
    private static final double FOOT_CLEARANCE = .25;
    // Bound each contact's reach from its tracking origin on the longest trains.
    private static final int SPAN = 16;
    private static final Map<WagonBody, RailPlatformShape> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Fitting, RailPlatformShape> FITTINGS = new ConcurrentHashMap<>();

    final List<Box> built;
    final List<Box> travel;
    final int deckCount;
    final List<Fixture> fixtures;
    final boolean hasControls;
    private final boolean hasSockets;
    private final boolean lowSeat;

    private record Frame(Box deck, Box recessed, Box loaded) {
        Frame(double half) {
            this(half, .5);
        }

        Frame(double half, double length) {
            this(box(half, .875, length), box(half, 1 - FOOT_CLEARANCE, length), box(half, 1.25, length));
        }

        private static Box box(double half, double top, double length) {
            return new Box(-half, .125, -length, half, top, length);
        }
    }

    private record Fitting(String id, boolean reversed) {}

    /** A dock changes shape without changing the contact slots of the rest of the carriage. */
    record Socket(List<Box> built, List<Box> travel) {}

    record Fixture(WagonBody.Part part, int first, int end, @Nullable Socket socket) {
        boolean controls() { return RailSeat.CAB.equals(part.id()); }
        boolean chair() { return RailRiders.isChair(part.id()); }

        boolean occupied(World world, Wagon wagon) {
            return chair() && RailRiders.seatTaken(world, wagon, wagon.fitting == null ? part : null);
        }

        boolean linked(World world, Wagon wagon) {
            if (socket == null || wagon.workshop == null) return false;
            if (TrainDoors.panel(part.id())) return TrainDoors.open(wagon, part);
            if (CoachFittings.handles(part.id())) return CoachFittings.active(wagon, part);
            var tool = wagon.workshop.tool(part);
            if (tool == null) return false;
            String action = tool.action(world.getTick());
            return "Extending".equals(action) || "Linked".equals(action);
        }
    }

    record Cell(int x, int y, int z) {
        static final Comparator<Cell> ORDER = Comparator.comparingInt(Cell::y)
            .thenComparingInt(Cell::z).thenComparingInt(Cell::x);
    }

    private RailPlatformShape(List<WagonBody.Part> parts, int turns) {
        var boxes = new ArrayList<Box>();
        var feet = new HashSet<Cell>();
        boolean low = false;
        var fittings = new ArrayList<WagonBody.Part>();
        for (var part : parts) {
            if (!fixture(part) || !WagonBody.inside(part.dx(), part.dy(), part.dz())) continue;
            fittings.add(part);
            // The operator walks right up to the panel. Only a mounted chair needs a footwell.
            if (!RailRiders.isChair(part.id())) continue;
            feet.add(new Cell(part.dx(), part.dy() - 1, part.dz()));
            if (part.dy() == 1 && Math.abs(part.dx()) <= 1 && Math.abs(part.dz()) <= 1) low = true;
        }
        lowSeat = low;
        var cubes = new TreeSet<>(Cell.ORDER);
        for (var part : parts) {
            if (fixture(part) || !WagonBody.inside(part.dx(), part.dy(), part.dz())) continue;
            BlockType block = BlockType.getAssetMap().getAsset(part.id());
            if (block == null || block.isUnknown() || block.getMaterial() == BlockMaterial.Empty) continue;
            var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            var variant = hit == null ? null : hit.get(part.rotation());
            var cell = new Cell(part.dx(), part.dy(), part.dz());
            boolean underSeat = feet.contains(cell);
            var details = variant != null && variant.hasDetailBoxes() ? variant.getDetailBoxes() : null;
            // Cap the cost of intricate decorative blocks at their enclosing collider.
            if (details != null && details.length > 1 && details.length <= 8) {
                for (var piece : details) add(boxes, part, piece, underSeat);
                continue;
            }
            var outer = variant == null ? Box.UNIT : variant.getBoundingBox();
            if (details != null && details.length == 1) outer = details[0];
            if (!underSeat && outer.min.equals(Box.UNIT.min) && outer.max.equals(Box.UNIT.max)) {
                cubes.add(cell);
            } else {
                add(boxes, part, outer, underSeat);
            }
        }
        rectangles(boxes, cubes);
        deckCount = boxes.size();
        var groups = new ArrayList<Fixture>(fittings.size());
        for (var part : fittings) {
            int first = boxes.size();
            // Preserve the openings between the arms, around the switch pedestal and
            // between tool parts. Each moving attachment uses its placed rotation.
            var block = BlockType.getAssetMap().getAsset(part.id());
            if (block == null || block.isUnknown() || block.getMaterial() == BlockMaterial.Empty) continue;
            boolean clipped = feet.contains(new Cell(part.dx(), part.dy(), part.dz()));
            details(boxes, block, part, clipped);
            if (boxes.size() == first) continue;
            Socket socket = null;
            boolean door = TrainDoors.panel(part.id());
            boolean fitting = CoachFittings.handles(part.id());
            if (door || fitting || MobileWorkshop.socket(part.id())) {
                var linked = block.getBlockForState(door ? "Open" : fitting ? CoachFittings.state(part.id()) : "Linked");
                if (linked != null) {
                    var sleeve = new ArrayList<Box>();
                    details(sleeve, linked, part, clipped);
                    if (!sleeve.isEmpty()) socket = new Socket(List.copyOf(sleeve), travel(sleeve, turns));
                }
            }
            groups.add(new Fixture(part, first, boxes.size(), socket));
        }
        fixtures = List.copyOf(groups);
        hasSockets = groups.stream().anyMatch(group -> group.socket() != null);
        // Missing geometry must keep the conservative cell check for approaching players.
        hasControls = groups.size() == fittings.size() && groups.stream().anyMatch(Fixture::controls);
        built = List.copyOf(boxes);
        travel = travel(built, turns);
    }

    private static boolean fixture(WagonBody.Part part) {
        return RailRiders.coachSeat(part.id()) || MobileWorkshop.attachment(part.id())
            || RailWorkshopCargo.BURNER.equals(part.id()) || CoachFittings.handles(part.id()) || TrainDoors.panel(part.id());
    }

    private static void details(List<Box> out, BlockType block, WagonBody.Part part, boolean clipped) {
        var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        var variant = hit == null ? null : hit.get(part.rotation());
        if (variant == null) return;
        if (variant.hasDetailBoxes()) {
            for (var detail : variant.getDetailBoxes()) add(out, part, detail, clipped);
        } else {
            add(out, part, variant.getBoundingBox(), clipped);
        }
    }

    private static List<Box> travel(List<Box> boxes, int turns) {
        return turns == 0 ? List.copyOf(boxes) : boxes.stream().map(box -> turn(box, turns)).toList();
    }

    /** Wrench targeting needs even an occupied chair. Walkers need only solid surfaces. */
    List<Box> standing(World world, Wagon wagon) {
        if (fixtures.isEmpty() || !hasSockets && !RailRiders.occupied(world, wagon)) return travel;
        ArrayList<Box> visible = null;
        int start = 0;
        for (var group : fixtures) {
            boolean linked = group.linked(world, wagon);
            if (!linked && !group.occupied(world, wagon)) continue;
            if (visible == null) visible = new ArrayList<>(travel.size());
            visible.addAll(travel.subList(start, group.first));
            if (linked) visible.addAll(group.socket.travel);
            start = group.end;
        }
        if (visible == null) return travel;
        visible.addAll(travel.subList(start, travel.size()));
        return visible;
    }

    static RailPlatformShape of(WagonBody body) {
        return CACHE.computeIfAbsent(body, key -> new RailPlatformShape(key.parts(), key.turns(Direction.SOUTH)));
    }

    @Nullable
    static RailPlatformShape of(Wagon wagon) {
        if (wagon.fitting == null) return wagon.body == null ? null : of(wagon.body);
        String id = wagon.fitting.getItemId();
        return RailRiders.isSeat(id) ? fitting(id, wagon.reversed) : null;
    }

    /** Direct fittings stay with the physical nose even when travel reverses. */
    static RailPlatformShape fitting(String id, boolean reversed) {
        return FITTINGS.computeIfAbsent(new Fitting(id, reversed), key ->
            new RailPlatformShape(List.of(RailSeat.fitting(new ItemStack(key.id, 1))), key.reversed ? 2 : 0));
    }

    static Box chassis(Wagon wagon, boolean wide) {
        return chassis(wagon, wide ? Rail.WIDE : Rail.COMPACT);
    }

    static Box chassis(Wagon wagon, int gauge) {
        boolean loaded = wagon.body == null && wagon.fitting == null && wagon.buddy == 0 && wagon.cargo != null;
        if (gauge == Rail.COMPACT) {
            if (CartWorks.rolling(wagon)) return CART;
            return loaded ? LOADED : EMPTY;
        }
        Frame frame = gauge == Rail.WIDE ? WIDE : STANDARD;
        if (wagon.extended) frame = gauge == Rail.WIDE ? WIDE_LONG : STANDARD_LONG;
        if (loaded && !CartWorks.rolling(wagon)) return frame.loaded;
        // The far bogie can also be directly under a chair on its partner's body.
        boolean seat = wagon.fitting != null ? RailRiders.isChair(wagon.fitting.getItemId())
            : wagon.body == null ? wagon.buddy != 0 : of(wagon.body).lowSeat;
        return seat ? frame.recessed : frame.deck;
    }

    private static void add(List<Box> out, WagonBody.Part part, Box box, boolean underSeat) {
        double top = underSeat ? Math.min(box.max.y, 1 - FOOT_CLEARANCE) : box.max.y;
        if (box.min.x < box.max.x && box.min.y < top && box.min.z < box.max.z) {
            var clipped = new Box(box);
            clipped.max.y = top;
            out.add(clipped.offset(part.dx() - .5, part.dy(), part.dz() - .5));
        }
    }

    /** Sweep only occupied cells. A long sparse body never allocates its entire enclosing volume. */
    static void rectangles(List<Box> out, TreeSet<Cell> cubes) {
        while (!cubes.isEmpty()) {
            var first = cubes.pollFirst();
            int x = first.x, y = first.y, z = first.z;
            int width = 1;
            while (width < SPAN && cubes.remove(new Cell(x + width, y, z))) width++;
            int depth = 1;
            while (depth < SPAN && fullRow(cubes, x, y, z + depth, width)) {
                for (int i = 0; i < width; i++) cubes.remove(new Cell(x + i, y, z + depth));
                depth++;
            }
            out.add(new Box(x - .5, y, z - .5, x - .5 + width, y + 1, z - .5 + depth));
        }
    }

    private static boolean fullRow(Set<Cell> cells, int x, int y, int z, int width) {
        for (int i = 0; i < width; i++) if (!cells.contains(new Cell(x + i, y, z))) return false;
        return true;
    }

    static Box turn(Box box, int turns) {
        var a = box.min;
        var b = box.max;
        return switch (Math.floorMod(turns, 4)) {
            case 1 -> new Box(a.z, a.y, -b.x, b.z, b.y, -a.x);
            case 2 -> new Box(-b.x, a.y, -b.z, -a.x, b.y, -a.z);
            case 3 -> new Box(-b.z, a.y, a.x, -a.z, b.y, b.x);
            default -> new Box(box);
        };
    }
}
