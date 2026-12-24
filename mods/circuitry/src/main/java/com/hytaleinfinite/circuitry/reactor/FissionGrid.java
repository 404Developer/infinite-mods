package com.hytaleinfinite.circuitry.reactor;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** One entry per vertical column. The simulation runs at 20 steps per second on any server tick rate. */
public final class FissionGrid {
    public static final int LIMIT = 66;
    public static final int MAX_HEAT = 2_000;
    public static final int FAILURE_STEPS = 600;
    public static final int COOL_DOWN = 2_400;
    public static final int PER_PULSE = 128;

    public enum Part {
        EMPTY("", "Empty"), OTHER("", "Obstruction"),
        WALL("Reactor_Wall", "Wall"), WINDOW("Reactor_Window", "Window"),
        PANEL("Fission_Reactor", "Controller"), OUTLET("Reactor_Outlet", "Power outlet"),
        SENSOR("Reactor_Monitor", "Signal monitor"), FUEL("Reactor_Fuel_Port", "Fuel port"),
        COOLANT("Reactor_Coolant_Port", "Coolant port"),
        SINGLE("Reactor_Rod", "Single rod", 1, 1), DOUBLE("Reactor_Double_Rod", "Double rod", 2, 4),
        QUAD("Reactor_Quad_Rod", "Quad rod", 4, 12),
        MIRROR("Neutron_Reflector", "Reflector"), VENT("Reactor_Vent", "Vent"),
        PIPE("Reactor_Heat_Pipe", "Heat pipe"), SINK("Reactor_Absorber", "Absorber");

        public final String id;
        public final String label;
        public final int rods;
        private final int pulses;

        Part(String suffix, String label) {
            this(suffix, label, 0, 0);
        }

        Part(String suffix, String label, int rods, int pulses) {
            id = suffix.isEmpty() ? "" : "Circuitry_" + suffix;
            this.label = label;
            this.rods = rods;
            this.pulses = pulses;
        }

        boolean edge() { return this == WALL || this == WINDOW; }
        boolean shell() { return edge() || this == PANEL || this == OUTLET || this == SENSOR || this == FUEL || this == COOLANT; }
        boolean internal() { return this == EMPTY || rods > 0 || this == MIRROR || this == VENT || this == PIPE || this == SINK; }

        private static final Map<String, Part> INDEX = new HashMap<>();
        static {
            for (Part p : values()) if (!p.id.isEmpty()) INDEX.put(p.id, p);
        }

        @Nullable
        static Part identify(@Nullable String id) {
            return id == null ? null : id.isEmpty() ? EMPTY : INDEX.getOrDefault(id, OTHER);
        }
    }

    /** A null result means the section is unavailable. It must never be treated as air. */
    public interface Reader {
        @Nullable Part get(int x, int y, int z);
    }

    public interface Feed {
        boolean spend(int index, int amount, boolean reload);
    }

    public record Terminal(long pos, Part kind, Direction outward, int index) {}
    public record Inspection(@Nullable FissionGrid grid, String message) {}
    private final long origin;
    private final int width, depth, height;
    private final Part[] parts;
    private final int[][] links;
    private final int[] pulses;
    private final int[] delta;
    private final boolean[] lit;
    private final List<Terminal> terminals;
    private int[] heat;
    private int peak;
    private int active;
    private int heatProduction;
    private int rods;

    private FissionGrid(long floor, int width, int depth, int height) {
        this.width = width;
        this.depth = depth;
        this.height = height;
        origin = floor;
        int size = width * depth;
        parts = new Part[size];
        links = new int[size][];
        pulses = new int[size];
        delta = new int[size];
        heat = new int[size];
        lit = new boolean[size];
        terminals = new ArrayList<>();
    }

    public long origin() { return origin; }
    public int width() { return width; }
    public int depth() { return depth; }
    public int height() { return height; }
    public int size() { return parts.length; }
    public int active() { return active; }
    public int rods() { return rods; }
    public int peak() { return peak; }
    /** Gross heat added by burning rods in the last step, before cooling. */
    public int heatProduction() { return heatProduction; }
    public String thermalState() {
        if (heatProduction == 0) return "Idle";
        if (peak < 100) return "Stable";
        if (peak < 1_200) return "Heating up";
        return peak < 1_700 ? "Unstable" : "Critical heat";
    }
    public Part part(int index) { return parts[index]; }
    public int heat(int index) { return heat[index]; }
    public int delta(int index) { return delta[index]; }
    public int pulses(int index) { return pulses[index]; }
    public int internalPulses(int index) { return lit[index] ? parts[index].pulses : 0; }
    public int receivedPulses(int index) { return lit[index] ? pulses[index] - parts[index].pulses : 0; }
    public int columnPower(int index) { return lit[index] && active > 0 ? PER_PULSE * pulses[index] * height : 0; }
    public boolean lit(int index) { return lit[index]; }
    public List<Terminal> terminals() { return List.copyOf(terminals); }
    public long cell(int index) { return BlockPos.offset(origin, 1 + index % width, 1, 1 + index / width); }
    public String dimensions() { return (width + 2) + " × " + (depth + 2) + " × " + (height + 2); }

    /** Feed columns scale with height. Never infer an extra shell from a pipe, cable or neighbouring machine. */
    public static Inspection inspect(Reader blocks, long panel) {
        int px = BlockPos.x(panel), py = BlockPos.y(panel), pz = BlockPos.z(panel);
        if (blocks.get(px, py, pz) != Part.PANEL) return new Inspection(null, "Controller unavailable");
        int minY = edge(blocks, px, py, pz, Direction.DOWN);
        int minZ = edge(blocks, px, minY, pz, Direction.NORTH);
        int minX = edge(blocks, px, minY, minZ, Direction.WEST);
        minZ = edge(blocks, minX, minY, minZ, Direction.NORTH);
        // A panel on the roof may have air or a heat vent underneath. Follow the corner to the floor.
        minY = edge(blocks, minX, minY, minZ, Direction.DOWN);
        int maxX = edge(blocks, minX, minY, minZ, Direction.EAST);
        int maxY = edge(blocks, minX, minY, minZ, Direction.UP);
        int maxZ = edge(blocks, minX, minY, minZ, Direction.SOUTH);
        if (maxX - minX >= LIMIT || maxY - minY >= LIMIT || maxZ - minZ >= LIMIT) {
            return new Inspection(null, "The largest outer edge is 66 blocks");
        }
        if (maxX - minX < 2 || maxY - minY < 2 || maxZ - minZ < 2 || px < minX || px > maxX
                || py < minY || py > maxY || pz < minZ || pz > maxZ) {
            return new Inspection(null, "Build a closed box at least 3 × 3 × 3");
        }

        var grid = new FissionGrid(BlockPos.pack(minX, minY, minZ), maxX - minX - 1, maxZ - minZ - 1, maxY - minY - 1);
        for (int z = minZ; z <= maxZ; z++) {
            for (int x = minX; x <= maxX; x++) {
                int sides = ((x == minX || x == maxX) ? 1 : 0) + ((z == minZ || z == maxZ) ? 1 : 0);
                int key = (z - minZ - 1) * grid.width + (x - minX - 1);
                for (int y = minY; y <= maxY; y++) {
                    Part p = blocks.get(x, y, z);
                    int walls = sides + (y == minY || y == maxY ? 1 : 0);
                    if (p == null) return fault("Load the area", x, y, z);
                    if (walls > 0) {
                        if (walls > 1 && !p.edge()) return fault("Use a wall at the edge", x, y, z);
                        if (!p.shell()) return fault("Close the shell", x, y, z);
                        if (p == Part.PANEL && BlockPos.pack(x, y, z) != panel) return fault("Extra controller", x, y, z);
                        if (y == maxY && sides == 0) {
                            Part below = grid.parts[key];
                            if (below.rods != 0 && p != Part.FUEL) return fault("Fit a fuel port", x, y, z);
                            if (below == Part.SINK && p != Part.COOLANT) return fault("Fit a coolant port", x, y, z);
                            if (p == Part.FUEL && below.rods == 0) return fault("No rod underneath", x, y, z);
                            if (p == Part.COOLANT && below != Part.SINK) return fault("No absorber below", x, y, z);
                        } else if (p == Part.FUEL || p == Part.COOLANT) return fault("Feed from the roof", x, y, z);
                        if (p == Part.OUTLET || p == Part.SENSOR || p == Part.FUEL || p == Part.COOLANT) {
                            Direction dir = x == minX ? Direction.WEST : x == maxX ? Direction.EAST
                                : z == minZ ? Direction.NORTH : z == maxZ ? Direction.SOUTH
                                : y == minY ? Direction.DOWN : Direction.UP;
                            grid.terminals.add(new Terminal(BlockPos.pack(x, y, z), p, dir, sides == 0 ? key : -1));
                        }
                    } else if (!p.internal()) return fault("Clear the interior", x, y, z);
                    else if (y == minY + 1) grid.parts[key] = p;
                    else if (grid.parts[key] != p) return fault("Match the layer below", x, y, z);
                }
            }
        }
        grid.connect();
        return new Inspection(grid, grid.rods == 0 ? "No rods installed" : "Structure complete");
    }

    private static Inspection fault(String issue, int x, int y, int z) {
        return new Inspection(null, issue + " · " + x + ", " + y + ", " + z);
    }

    private static int edge(Reader blocks, int x, int y, int z, Direction d) {
        for (int i = 0; i < LIMIT; i++) {
            Part next = blocks.get(x + d.dx, y + d.dy, z + d.dz);
            if (next == null || !next.shell()) break;
            x += d.dx;
            y += d.dy;
            z += d.dz;
        }
        return d.dx != 0 ? x : d.dy != 0 ? y : z;
    }

    private void connect() {
        for (int i = 0; i < size(); i++) {
            Part p = parts[i];
            if (p == Part.EMPTY) continue;
            int[] near = new int[4];
            int n = 0;
            if (i % width > 0 && parts[i - 1] != Part.EMPTY) near[n++] = i - 1;
            if (i % width < width - 1 && parts[i + 1] != Part.EMPTY) near[n++] = i + 1;
            if (i >= width && parts[i - width] != Part.EMPTY) near[n++] = i - width;
            if (i + width < size() && parts[i + width] != Part.EMPTY) near[n++] = i + width;
            links[i] = Arrays.copyOf(near, n);
            if (p.rods == 0) continue;
            rods++;
            pulses[i] = p.pulses;
            for (int j : links[i]) pulses[i] += parts[j] == Part.MIRROR ? p.rods : parts[j].rods;
        }
    }

    /** Keep the existing temperatures at the same horizontal coordinates when the shell changes. */
    int[] restore(long oldOrigin, int oldWidth, int[] saved) {
        if (oldWidth < 1 || oldWidth > LIMIT - 2) return heat;
        int dx = BlockPos.x(oldOrigin) - BlockPos.x(origin);
        int dz = BlockPos.z(oldOrigin) - BlockPos.z(origin);
        for (int i = 0; i < saved.length; i++) {
            int x = dx + i % oldWidth;
            int z = dz + i / oldWidth;
            if (x >= 0 && x < width && z >= 0 && z < depth) {
                int index = z * width + x;
                if (parts[index].rods != 0 || parts[index] == Part.PIPE) {
                    heat[index] = Math.clamp(saved[i], 0, 1_000_000);
                    peak = Math.max(peak, heat[index]);
                }
            }
        }
        return heat;
    }

    /** Each column observes its neighbours' latest heat in stable row order. No heat is created by cooling. */
    public long step(Feed feed, boolean allowFresh, boolean disabled) {
        active = 0;
        peak = 0;
        heatProduction = 0;
        long generated = 0;
        for (int i = 0; i < size(); i++) {
            Part type = parts[i];
            if (type == Part.EMPTY) continue;
            delta[i] = 0;
            if (type.rods != 0) {
                lit[i] = feed.spend(i, type.rods * height, allowFresh && !disabled);
                if (lit[i]) {
                    int count = pulses[i];
                    if (!disabled) {
                        active++;
                        generated += (long) PER_PULSE * count * height;
                    }
                    delta[i] = count / 2 * count + 4;
                    heatProduction += delta[i];
                    heat[i] += delta[i];
                }
            } else if (type == Part.PIPE) {
                for (int j : links[i]) {
                    int difference = heat[j] - heat[i];
                    if (difference > 0) {
                        int flow = Math.min(difference, 10 + difference / 4);
                        heat[i] += flow;
                        heat[j] -= flow;
                        delta[i] += flow;
                    }
                }
            } else if (type == Part.VENT) {
                int hottest = i;
                for (int j : links[i]) if (heat[j] > heat[hottest]) hottest = j;
                delta[i] = Math.min(heat[hottest], 4 + heat[hottest] / 100);
                heat[hottest] -= delta[i];
            } else if (type == Part.SINK) {
                for (int j : links[i]) delta[i] += Math.min(16, heat[j]);
                if (delta[i] > 0 && feed.spend(i, height, true)) {
                    for (int j : links[i]) heat[j] = Math.max(0, heat[j] - 16);
                } else delta[i] = 0;
            }
            // Record the peak during the step, including a rod cooled by a later vent in the same step.
            peak = Math.max(peak, heat[i]);
        }
        return generated;
    }

    public int radius() {
        int scale = active * height;
        return scale > 25 ? 20 : scale > 8 ? 14 : 9;
    }
}
