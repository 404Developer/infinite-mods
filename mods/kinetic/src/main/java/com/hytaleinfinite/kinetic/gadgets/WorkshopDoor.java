package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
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
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** A two-cell sliding panel. Up to eight adjacent panels in one plane share a handle and signal. */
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

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(WorkshopDoor.class, "KineticWorkshopDoor", CODEC);
        SignalInputs.register(Gadgets.DOOR);
        SignalReadings.register(Gadgets.DOOR, (world, x, y, z, kind) -> kind == SignalReadings.Kind.ACTIVITY
            ? new SignalReadings.Reading(kind, OPEN.equals(Blocks.state(world, x, y, z)) ? 1 : 0, 1) : null);
        Inspector.register(WorkshopDoor::inspect);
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
        return BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static List<Panel> row(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        WorkshopDoor center = BlockEntities.get(type, world, x, y, z);
        if (center == null) return List.of();
        var rotation = Blocks.rotation(world, x, y, z);
        var side = Direction.of(Blocks.rotate(rotation, 1, 0, 0));
        Panel first = new Panel(pos, center);
        if (side == null || side.dy != 0) return List.of(first);
        var panels = new ArrayList<Panel>();
        panels.add(first);
        for (int sign : new int[]{-1, 1}) {
            for (int distance = 1; distance <= MAX_WIDTH; distance++) {
                int nx = x + sign * distance * side.dx, nz = z + sign * distance * side.dz;
                var door = BlockEntities.get(type, world, nx, y, nz);
                if (door == null || !rotation.equals(Blocks.rotation(world, nx, y, nz))) break;
                if (panels.size() == MAX_WIDTH) return List.of(first);
                panels.add(new Panel(BlockPos.pack(nx, y, nz), door));
            }
        }
        return panels;
    }

    public int mode() { return mode; }
    public boolean latched() { return latched; }
    public boolean obstructed() { return obstructed; }

    /** A newly joined panel must not defeat a neighbouring signal lock or return spring. */
    private static int rowMode(List<Panel> row) {
        int mode = 0;
        for (var panel : row) mode = Math.max(mode, panel.door.mode);
        return mode;
    }

    private static boolean powered(World world, List<Panel> row) {
        for (Panel panel : row) {
            if (SignalInputs.level(world, panel.x(), panel.y(), panel.z()) > 0) return true;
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
            String state = panel.state(world);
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
        for (Panel panel : row) {
            var d = panel.door;
            d.obstructed = blocked;
            String state = panel.state(world);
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
            if (!next.equals(state) && Blocks.setState(world, panel.x(), panel.y(), panel.z(), next)) {
                if (OPENING.equals(next) || CLOSING.equals(next)) {
                    d.travel = Math.max(1, (world.getTps() * 2 + 4) / 5);
                    if (!sounded) {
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
        lines.add("Sliding door · " + row.size() + " wide · " + MODES[mode]);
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
