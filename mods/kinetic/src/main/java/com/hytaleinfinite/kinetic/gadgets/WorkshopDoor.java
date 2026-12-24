package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** A sliding door. Side-by-side panels share one opening, keeping their original placement rotations. */
public final class WorkshopDoor implements Component<ChunkStore> {
    private static final int MAX_WIDTH = 8;
    private static final String OPENING = "Opening", OPEN = "Open", CLOSING = "Closing";
    private static final String[] MODES = {"Handle and signal", "Auto-close after 3 seconds", "Signal only"};
    public static final BuilderCodec<WorkshopDoor> CODEC = BuilderCodec.builder(WorkshopDoor.class, WorkshopDoor::new)
        .documentation("Saved handle and return spring of a sliding workshop door.")
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (d, v) -> d.mode = Math.clamp(v, 0, 2), d -> d.mode)
        .documentation("0 manual or signal, 1 timed, 2 signal only.").add()
        .append(new KeyedCodec<>("Latched", Codec.BOOLEAN), (d, v) -> d.latched = v, d -> d.latched)
        .documentation("An unpowered handle holds this panel open.").add()
        .append(new KeyedCodec<>("Hold", Codec.INTEGER), (d, v) -> d.hold = Math.clamp(v, 0, 600), d -> d.hold)
        .documentation("Ticks remaining on the return spring.").add().build();

    private static ComponentType<ChunkStore, WorkshopDoor> type;
    private int mode;
    private boolean latched;
    private int hold;
    private int travel;
    private boolean obstructed;
    private long platformUntil = Long.MIN_VALUE;

    /** A stopping train renews this short request while the carriage doors are open. */
    public static void platform(World world, long pos) {
        var gate = root(world, pos);
        if (gate != null) gate.platformUntil = world.getTick() + 2;
    }

    public static void slide(World world, long pos, boolean open) {
        Gadgets.sound(world, pos, open ? "Workshop_Door_Open" : "Workshop_Door_Close");
    }

    /** In the panel's own coordinates the outer post is at one of the four edges. */
    enum Frame {
        SINGLE("", 0, 0), LEFT("Left", -1, 0), RIGHT("Right", 1, 0),
        CROSS_LEFT("CrossLeft", 0, -1), CROSS_RIGHT("CrossRight", 0, 1);

        final String closed, opening, open, closing;
        private final int dx, dz;

        Frame(String prefix, int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
            closed = prefix.isEmpty() ? Blocks.DEFAULT_STATE : prefix + "Closed";
            opening = prefix + OPENING;
            open = prefix + OPEN;
            closing = prefix + CLOSING;
        }

        String state(String phase) {
            return switch (phase) {
                case OPENING -> opening;
                case OPEN -> open;
                case CLOSING -> closing;
                default -> closed;
            };
        }

        static Frame of(String state) {
            if (state.startsWith("Left")) return LEFT;
            if (state.startsWith("Right")) return RIGHT;
            if (state.startsWith("CrossLeft")) return CROSS_LEFT;
            if (state.startsWith("CrossRight")) return CROSS_RIGHT;
            return SINGLE;
        }

        static Frame facing(RotationTuple rotation, Direction outer) {
            var localX = Direction.of(Blocks.rotate(rotation, 1, 0, 0));
            if (localX == outer) return RIGHT;
            if (localX == outer.opposite()) return LEFT;
            var localZ = Direction.of(Blocks.rotate(rotation, 0, 0, 1));
            if (localZ == outer) return CROSS_RIGHT;
            if (localZ == outer.opposite()) return CROSS_LEFT;
            return SINGLE;
        }
    }

    static String phase(String state) {
        if (state.endsWith(OPEN)) return OPEN;
        if (state.endsWith(OPENING)) return OPENING;
        if (state.endsWith(CLOSING)) return CLOSING;
        return Blocks.DEFAULT_STATE;
    }

    /** State with its post on a specified world edge, including panels placed across the doorway. */
    public static String pairedState(World world, int x, int y, int z, Direction outer, String phase) {
        return Frame.facing(Blocks.rotation(world, x, y, z), outer).state(phase);
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(WorkshopDoor.class, "KineticWorkshopDoor", CODEC);
        SignalInputs.register(Gadgets.DOOR);
        SignalReadings.register(Gadgets.DOOR, (world, x, y, z, kind) -> kind == SignalReadings.Kind.ACTIVITY
            ? new SignalReadings.Reading(kind, OPEN.equals(phase(Blocks.state(world, x, y, z))) ? 1 : 0, 1) : null);
        Inspector.register(WorkshopDoor::inspect);
        new IdleStock<>(type) {
            @Override public boolean clear(World world, long pos) {
                long top = BlockPos.offset(pos, Direction.UP);
                // The upper half is a filler. It cannot itself be the owner of a bond.
                return !ToolSafety.moving(world, pos) && !ToolSafety.moving(world, top)
                    && !ToolSafety.moving(world, BlockPos.offset(pos, Direction.DOWN))
                    && Bonds.group(world, top).length == 1;
            }

            @Override protected boolean idle(World world, long pos, WorkshopDoor door) {
                return door.mode == 0 && door.hold == 0 && !door.latched && !door.obstructed
                    && door.travel == 0 && row(world, pos).size() == 1 && canCollect(world, pos);
            }
        }.register(Gadgets.DOOR);
    }

    static void start(JavaPlugin plugin) {
        var tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            long[] panels = tracker.positions(world);
            if (panels.length == 0) return;
            var seen = new LongOpenHashSet();
            for (long pos : panels) {
                if (seen.contains(pos)) continue;
                var row = row(world, pos);
                if (row.isEmpty()) continue;
                for (Panel panel : row) seen.add(panel.pos);
                update(world, row);
            }
        });
    }

    private record Panel(long pos, WorkshopDoor door) {
        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }
        void save(World world) { BlockEntities.markChanged(world, x(), y(), z()); }
        String state(World world) { return Blocks.state(world, x(), y(), z()); }
        boolean occupied(World world) {
            return BlockMotion.occupied(world, pos) || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP));
        }
    }

    @Nullable
    public static WorkshopDoor at(World world, int x, int y, int z) {
        long pos = Blocks.origin(world, x, y, z);
        return root(world, pos);
    }

    /** Only a loaded lower cell is a panel. Never link to the upper filler of a lower storey. */
    @Nullable
    private static WorkshopDoor root(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null || !Gadgets.DOOR.equals(block.getId()) || Blocks.origin(world, x, y, z) != pos) return null;
        return BlockEntities.get(type, world, x, y, z);
    }

    /** Resolve corners by the centre panel's own track so both handles always discover the same row. */
    @Nullable
    private static Direction axis(World world, long pos) {
        boolean acrossX = root(world, BlockPos.offset(pos, Direction.WEST)) != null
            || root(world, BlockPos.offset(pos, Direction.EAST)) != null;
        boolean acrossZ = root(world, BlockPos.offset(pos, Direction.NORTH)) != null
            || root(world, BlockPos.offset(pos, Direction.SOUTH)) != null;
        if (!acrossX) return acrossZ ? Direction.SOUTH : null;
        if (!acrossZ) return Direction.EAST;
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Blocks.rotate(rotation, 1, 0, 0).x != 0 ? Direction.EAST : Direction.SOUTH;
    }

    private static List<Panel> row(World world, long pos) {
        WorkshopDoor center = root(world, pos);
        if (center == null) return List.of();
        var side = axis(world, pos);
        Panel first = new Panel(pos, center);
        if (side == null) return List.of(first);
        var panels = new ArrayList<Panel>();
        panels.add(first);
        for (int sign = -1; sign <= 1; sign += 2) {
            long next = pos;
            while (true) {
                next = BlockPos.offset(next, sign * side.dx, 0, sign * side.dz);
                var door = root(world, next);
                if (door == null || axis(world, next) != side) break;
                if (panels.size() == MAX_WIDTH) return List.of(first);
                panels.add(sign < 0 ? 0 : panels.size(), new Panel(next, door));
            }
        }
        return panels;
    }

    /** Pair in world order, independent of tracker order and which handle was used. */
    private static Frame frame(World world, List<Panel> row, int index, Frame previous) {
        Panel panel = row.get(index);
        int other = index ^ 1;
        if (other >= row.size() && previous == Frame.SINGLE) return Frame.SINGLE;
        var rotation = Blocks.rotation(world, panel.x(), panel.y(), panel.z());
        if (other < row.size()) {
            Panel mate = row.get(other);
            Direction outer = Direction.of(panel.x() - mate.x(), 0, panel.z() - mate.z());
            return Frame.facing(rotation, outer);
        }
        // Chunk sections and their block entities can resume on different ticks. Wait for a known neighbour.
        var edge = Blocks.rotate(rotation, previous.dx, 0, previous.dz);
        int x = panel.x() - edge.x, y = panel.y(), z = panel.z() - edge.z;
        var neighbour = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (neighbour == null || neighbour.isUnknown()) return previous;
        if (Gadgets.DOOR.equals(neighbour.getId()) && Blocks.origin(world, x, y, z) == BlockPos.pack(x, y, z)
                && BlockEntities.get(type, world, x, y, z) == null) return previous;
        return Frame.SINGLE;
    }

    public int mode() { return mode; }
    public boolean latched() { return latched; }

    public static int travelMode(World world, long pos) {
        var d = root(world, pos);
        if (d == null || d.latched || d.obstructed || d.travel > 0) return -1;
        var state = Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Blocks.DEFAULT_STATE.equals(phase(state)) ? d.mode : -1;
    }

    /** Check the whole linked row, including train requests that have not yet opened the panels. */
    static boolean canCollect(World world, long pos) {
        var panels = row(world, pos);
        if (panels.isEmpty() || powered(world, panels)) return false;
        for (var panel : panels) {
            if (travelMode(world, panel.pos) < 0 || panel.occupied(world)) return false;
        }
        return true;
    }

    public static boolean lower(World world, long pos, int mode) {
        var d = root(world, pos);
        if (d == null || mode < 0 || mode >= MODES.length) return false;
        d.mode = mode;
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return true;
    }
    public boolean obstructed() { return obstructed; }

    /** A newly joined panel must not defeat a neighbouring signal lock or return spring. */
    private static int rowMode(List<Panel> row) {
        int mode = 0;
        for (var panel : row) mode = Math.max(mode, panel.door.mode);
        return mode;
    }

    private static boolean powered(World world, List<Panel> row) {
        for (Panel panel : row) {
            if (panel.door.platformUntil >= world.getTick()
                    || SignalInputs.level(world, panel.x(), panel.y(), panel.z()) > 0
                    || SignalInputs.level(world, panel.x(), panel.y() + 1, panel.z()) > 0) return true;
        }
        return false;
    }

    /** A rising signal takes over the handle. Removing it then closes the whole row. */
    public static boolean toggle(World world, int x, int y, int z) {
        var row = row(world, Blocks.origin(world, x, y, z));
        int mode = rowMode(row);
        if (row.isEmpty() || powered(world, row) || mode == 2) return false;
        boolean open = row.stream().noneMatch(p -> p.door.latched);
        for (var panel : row) {
            panel.door.latched = open;
            panel.door.hold = open && mode == 1 ? Math.clamp(world.getTps() * 3, 1, 600) : 0;
            panel.save(world);
        }
        return true;
    }

    @Nullable
    public static String cycle(World world, int x, int y, int z) {
        var row = row(world, Blocks.origin(world, x, y, z));
        if (row.isEmpty()) return null;
        int next = (rowMode(row) + 1) % MODES.length;
        for (var panel : row) {
            panel.door.mode = next;
            panel.door.latched = false;
            panel.door.hold = 0;
            panel.save(world);
        }
        return MODES[next];
    }

    private static void update(World world, List<Panel> row) {
        int mode = rowMode(row);
        boolean signal = powered(world, row);
        boolean open = signal;
        boolean closing = false;
        for (Panel panel : row) {
            var d = panel.door;
            if (d.latched) {
                if (signal || mode == 2 || (mode == 1 || d.hold > 0) && --d.hold <= 0) {
                    d.latched = false;
                    d.hold = 0;
                }
                if (!d.latched || d.hold > 0) panel.save(world);
            }
            open |= d.latched;
            String state = phase(panel.state(world));
            closing |= OPEN.equals(state) || CLOSING.equals(state);
        }
        // Leave the doorway clear through the closing animation and check again before solidifying.
        boolean blocked = false;
        if (closing && !open) {
            for (Panel panel : row) {
                if (panel.occupied(world)) {
                    blocked = true;
                    break;
                }
            }
        }
        boolean sounded = false;
        for (int i = 0; i < row.size(); i++) {
            Panel panel = row.get(i);
            var d = panel.door;
            d.obstructed = blocked;
            String current = panel.state(world);
            Frame previous = Frame.of(current);
            Frame frame = frame(world, row, i, previous);
            // Re-pairing or losing the other half can bring a post into a previously clear cell.
            if (frame != previous && panel.occupied(world)) frame = previous;
            String state = phase(current);
            String next = state;
            if (OPENING.equals(state)) {
                if (--d.travel <= 0) next = OPEN;
            } else if (CLOSING.equals(state)) {
                if (blocked || open) next = OPEN;
                else if (--d.travel <= 0) next = Blocks.DEFAULT_STATE;
            } else if (OPEN.equals(state)) {
                if (!open && !blocked) next = CLOSING;
            } else if (open) {
                next = OPENING;
            }
            String target = frame.state(next);
            if (!target.equals(current) && Blocks.setState(world, panel.x(), panel.y(), panel.z(), target)) {
                if (OPENING.equals(next) || CLOSING.equals(next)) {
                    d.travel = Math.max(1, (world.getTps() * 2 + 4) / 5);
                    if (!sounded && !next.equals(state)) {
                        Gadgets.sound(world, panel.pos, OPENING.equals(next) ? "Workshop_Door_Open" : "Workshop_Door_Close");
                        sounded = true;
                    }
                }
                panel.save(world);
            }
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var panel = at(world, x, y, z);
        if (panel == null) return;
        var row = row(world, Blocks.origin(world, x, y, z));
        int mode = rowMode(row);
        lines.add((row.size() == 2 ? "Double sliding door" : "Sliding door") + " · " + row.size() + " wide · " + MODES[mode]);
        lines.add(panel.obstructed ? "Waiting for a clear doorway"
            : powered(world, row) ? "Held open by signal" : mode == 2 ? "Apply a signal to open" : "F to open or close");
        lines.add("Wrench to change the return spring or require a signal");
    }

    @Override
    public WorkshopDoor clone() {
        var copy = new WorkshopDoor();
        copy.mode = mode;
        copy.latched = latched;
        copy.hold = hold;
        copy.travel = travel;
        copy.obstructed = obstructed;
        return copy;
    }
}
