package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A sparse, bottom-up drawing. No references to a source world or to the contents of its blocks. */
record BlueprintPlan(int width, int height, int depth, List<Cell> cells, List<PlanBonds.Face> faces) {
    static final String ITEM = "Kinetic_Blueprint";
    static final int MAX_BLOCKS = 4096;
    private static final int SIDE = 64;
    private static final int VOLUME = 32768;
    static final int MATERIALS = 64;
    private static final int NOTES = 32768;

    record Cell(int x, int y, int z, String item, RotationTuple rotation, String settings) {
        Cell(int x, int y, int z, String item, RotationTuple rotation) { this(x, y, z, item, rotation, ""); }

        Cell flipHeight() {
            // Invert vertical facing, retaining upright yaw for blocks that only offer compass rotations.
            return Footprint.reflect(this, new Cell(x, -y, z, item, RotationTuple.of(rotation.yaw(),
                rotation.pitch().toInverse(), rotation.roll().toInverse()), settings), 3);
        }

        Cell quarter(int size) {
            return new Cell(z, y, size - 1 - x, item, RotationTuple.of(
                rotation.yaw().add(Rotation.ofDegrees(90)), rotation.pitch(), rotation.roll()), settings);
        }

        /** Reflect the local right axis, keeping a stair's front and top pointing the right way. */
        Cell reflect(int axis, int width, int depth) {
            var yaw = (axis == 1 ? Rotation.None : Rotation.OneEighty).subtract(rotation.yaw());
            var turned = RotationTuple.of(yaw, rotation.pitch(), rotation.roll().toInverse());
            return Footprint.reflect(this, new Cell(axis == 1 ? width - 1 - x : x, y,
                axis == 2 ? depth - 1 - z : z, item, turned, settings), axis);
        }
    }

    /** The two sides of a seam occupy separate cells. Quarter-turn repeats share a square pivot. */
    BlueprintPlan layout(int turns, int mirror, boolean pair) {
        int w = (turns & 1) == 0 ? width : depth;
        int d = (turns & 1) == 0 ? depth : width;
        int square = Math.max(w, d);
        int fullWidth = mirror == 4 ? 2 * square : pair && (mirror & 1) != 0 ? 2 * w : w;
        int fullDepth = mirror == 4 ? 2 * square : pair && (mirror & 2) != 0 ? 2 * d : d;
        var result = new ArrayList<Cell>();
        for (Cell cell : cells) {
            int x = cell.x, z = cell.z;
            for (int i = 0; i < turns; i++) {
                int nextZ = ((i & 1) == 0 ? width : depth) - 1 - x;
                x = z;
                z = nextZ;
            }
            var r = cell.rotation;
            var yaw = r.yaw().add(Rotation.ofDegrees(90 * turns));
            Cell turned = new Cell(x, cell.y, z, cell.item, RotationTuple.of(yaw, r.pitch(), r.roll()), cell.settings);
            if (mirror == 4) {
                // Even rectangular motifs touch both centre lines in their own quadrant.
                result.add(new Cell(x + square - w, cell.y, z + square - d, cell.item, turned.rotation, cell.settings));
                for (int i = 1; i < 4; i++) result.add(result.getLast().quarter(fullWidth));
            } else {
                if (pair || mirror == 0) result.add(turned);
                Cell acrossX = turned.reflect(1, fullWidth, fullDepth);
                if (mirror == 1 || pair && mirror == 3) result.add(acrossX);
                if (mirror == 2 || pair && mirror == 3) result.add(turned.reflect(2, fullWidth, fullDepth));
                if (mirror == 3) result.add(acrossX.reflect(2, fullWidth, fullDepth));
            }
        }
        return new BlueprintPlan(fullWidth, height, fullDepth, List.copyOf(result),
            PlanBonds.repeat(faces, result.size() / cells.size()));
    }

    String dimensions() {
        return width + " × " + height + " × " + depth;
    }

    Map<String, Integer> costs() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Cell cell : cells) counts.merge(cell.item, 1, Integer::sum);
        return counts;
    }

    static boolean loaded(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        return y >= 0 && BlockPos.x(pos) == x && BlockPos.y(pos) == y && BlockPos.z(pos) == z
            && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y),
                ChunkUtil.chunkCoordinate(z)) && Blocks.sectionRef(world, x, y, z) != null;
    }

    static boolean printable(String id) { return BlueprintMaterials.printable(id); }

    record Survey(@Nullable BlueprintPlan plan, String error, long position) {
        private Survey(String error) { this(null, error, 0); }
    }

    private static boolean fits(long w, long h, long d) {
        return w > 0 && w <= SIDE && h > 0 && h <= SIDE && d > 0 && d <= SIDE && w * h * d <= VOLUME;
    }

    static Survey survey(World world, Vector3i a, Vector3i b) {
        int x0 = Math.min(a.x, b.x), y0 = Math.min(a.y, b.y), z0 = Math.min(a.z, b.z);
        long w = 1L + Math.max(a.x, b.x) - x0;
        long h = 1L + Math.max(a.y, b.y) - y0;
        long d = 1L + Math.max(a.z, b.z) - z0;
        if (!fits(w, h, d)) return new Survey("bounds");
        if (!world.isInThread()) return new Survey("unloaded");
        var cells = new ArrayList<Cell>();
        var palette = new HashSet<String>();
        int settingsBytes = 0;
        for (int dy = 0; dy < h; dy++) {
            for (int dz = 0; dz < d; dz++) {
                for (int dx = 0; dx < w; dx++) {
                    int x = x0 + dx, y = y0 + dy, z = z0 + dz;
                    if (!loaded(world, x, y, z)) return new Survey("unloaded");
                    BlockType type = Blocks.type(world, x, y, z);
                    if (type == null) return new Survey("unloaded");
                    long pos = BlockPos.pack(x, y, z);
                    if (Fluids.fluid(world, x, y, z) != null) return new Survey(null, "unsupported", pos);
                    long master = Blocks.origin(world, x, y, z);
                    if (master != pos) {
                        int ox = BlockPos.x(master), oy = BlockPos.y(master), oz = BlockPos.z(master);
                        if (ox < x0 || oy < y0 || oz < z0 || ox >= x0 + w || oy >= y0 + h || oz >= z0 + d
                            || Blocks.type(world, ox, oy, oz) == BlockType.EMPTY) return new Survey(null, "unsupported", pos);
                        continue;
                    }
                    if (type == BlockType.EMPTY) continue;
                    var base = Blocks.withoutState(type);
                    String id = base == null ? "" : base.getId();
                    if ((palette.add(id) && !printable(id)) || !BlueprintMaterials.readable(world, pos, id)) {
                        return new Survey(null, "unsupported", pos);
                    }
                    if (palette.size() > MATERIALS || cells.size() == MAX_BLOCKS) return new Survey("bounds");
                    String settings;
                    if (CraftingPlan.ID.equals(id)) {
                        var sheet = CraftingPlan.at(world, x, y, z);
                        settings = sheet == null ? null : sheet.drawing();
                        if (settings == null) return new Survey(null, "unsupported", pos);
                    } else settings = BlueprintMaterials.machine(id) ? ControlNotes.drawing(world, new Vector3i(x, y, z)) : "";
                    settingsBytes += settings.length();
                    if (settingsBytes > NOTES) return new Survey("bounds");
                    cells.add(new Cell(dx, dy, dz, id, Blocks.rotation(world, x, y, z), settings));
                }
            }
        }
        if (!Footprint.valid((int) w, (int) h, (int) d, cells)) return new Survey(null, "unsupported", BlockPos.pack(x0, y0, z0));
        return cells.isEmpty() ? new Survey("empty")
            : new Survey(new BlueprintPlan((int) w, (int) h, (int) d, List.copyOf(cells),
                PlanBonds.survey(world, cells, x0, y0, z0)), "", 0);
    }

    /** Format 1 packs three six-bit axes, six palette bits and an eight-bit rotation. Old scrolls omit Format. */
    static final class Drawing {
        private static final BuilderCodec<Drawing> CODEC = BuilderCodec.builder(Drawing.class, Drawing::new)
            .documentation("A portable list of building materials and their relative positions.")
            .append(new KeyedCodec<>("Format", Codec.INTEGER), (p, n) -> p.format = n, p -> p.format)
            .documentation("Zero for original four-bit drawings, one for six-bit drawings and two for glued faces.").add()
            .append(new KeyedCodec<>("GluedFaces", new ArrayCodec<>(Codec.INTEGER, n -> {
                if (n > 3 * MAX_BLOCKS) throw new IllegalArgumentException("Too many glued faces");
                return new Integer[n];
            })), (p, v) -> p.faces = v, p -> p.faces)
            .documentation("Two ordered cell indexes per adhesive joint.").add()
            .append(new KeyedCodec<>("Settings", new ArrayCodec<>(Codec.STRING, n -> {
                if (n > MAX_BLOCKS) throw new IllegalArgumentException("Too many settings");
                return new String[n];
            })), (p, v) -> p.settings = v, p -> p.settings)
            .documentation("Optional editable control settings by cell. No inventory or active states.").add()
            .append(new KeyedCodec<>("Width", Codec.INTEGER), (p, n) -> p.width = n, p -> p.width)
            .documentation("Extent along X.").add()
            .append(new KeyedCodec<>("Height", Codec.INTEGER), (p, n) -> p.height = n, p -> p.height)
            .documentation("Extent along Y.").add()
            .append(new KeyedCodec<>("Depth", Codec.INTEGER), (p, n) -> p.depth = n, p -> p.depth)
            .documentation("Extent along Z.").add()
            .append(new KeyedCodec<>("Palette", new ArrayCodec<>(Codec.STRING, n -> {
                if (n > MATERIALS) throw new IllegalArgumentException("Too many materials");
                return new String[n];
            })), (p, v) -> p.palette = v, p -> p.palette)
            .documentation("Matching items in order of first use.").add()
            .append(new KeyedCodec<>("Cells", new ArrayCodec<>(Codec.INTEGER, n -> {
                if (n > MAX_BLOCKS) throw new IllegalArgumentException("Too many blocks");
                return new Integer[n];
            })), (p, v) -> p.blocks = v, p -> p.blocks)
            .documentation("Positions, material choices and orientations.").add()
            .build();

        int format, width, height, depth;
        String[] settings = {};
        String[] palette = {};
        Integer[] blocks = {};
        Integer[] faces = {};
    }

    static final String KEY = "KineticDrawing";

    ItemStack write(ItemStack scroll) {
        return scroll.withMetadata(KEY, Drawing.CODEC, drawing());
    }

    Drawing drawing() {
        var drawing = new Drawing();
        drawing.format = faces.isEmpty() ? 1 : 2;
        drawing.faces = faces.stream().map(PlanBonds.Face::packed).toArray(Integer[]::new);
        var notes = new ArrayList<String>();
        drawing.width = width;
        drawing.height = height;
        drawing.depth = depth;
        var palette = new LinkedHashMap<String, Integer>();
        drawing.blocks = new Integer[cells.size()];
        int i = 0;
        for (var cell : cells) {
            int index = palette.computeIfAbsent(cell.item, ignored -> palette.size());
            if (!cell.settings.isEmpty()) notes.add(i + ":" + cell.settings);
            drawing.blocks[i++] = cell.y << 26 | cell.z << 20 | cell.x << 14 | index << 8 | cell.rotation.index();
        }
        drawing.settings = notes.toArray(String[]::new);
        drawing.palette = palette.keySet().toArray(String[]::new);
        return drawing;
    }

    @Nullable
    static BlueprintPlan read(@Nullable ItemStack scroll) {
        if (ItemStack.isEmpty(scroll) || !ITEM.equals(scroll.getItemId()) || scroll.getQuantity() != 1) return null;
        try {
            Drawing data = scroll.getFromMetadataOrNull(KEY, Drawing.CODEC);
            return decode(data);
        } catch (RuntimeException invalid) {
            // Keep an unreadable sheet intact. It can be removed and cleared by its holder.
            return null;
        }
    }

    @Nullable
    static BlueprintPlan decode(Drawing data) {
        if (data == null || data.format < 0 || data.format > 2 || !fits(data.width, data.height, data.depth)
                || (data.format == 2) != (data.faces.length > 0)
                || data.format == 0 && (data.width > 16 || data.height > 16 || data.depth > 16 || data.settings.length != 0)
                || data.blocks.length < 1 || data.blocks.length > MAX_BLOCKS
                || data.palette.length < 1 || data.palette.length > MATERIALS) return null;
        var seen = new HashSet<String>();
        for (String id : data.palette) {
            if (!seen.add(id) || !printable(id)) return null;
        }
        var cells = new ArrayList<Cell>(data.blocks.length);
        int axis = data.format == 0 ? 4 : 6;
        int mask = (1 << axis) - 1;
        int previous = -1;
        for (int bits : data.blocks) {
            int xyz = bits >>> (8 + axis);
            int x = xyz & mask, z = (xyz >>> axis) & mask, y = xyz >>> (2 * axis);
            int index = (bits >>> 8) & mask, rotation = bits & 255;
            if (xyz <= previous || x >= data.width || y >= data.height || z >= data.depth
                    || index >= data.palette.length || rotation >= RotationTuple.VALUES.length) return null;
            cells.add(new Cell(x, y, z, data.palette[index], RotationTuple.get(rotation)));
            previous = xyz;
        }
        if (!Footprint.valid(data.width, data.height, data.depth, cells)) return null;
        int last = -1, bytes = 0;
        for (String note : data.settings) {
            if (note == null || note.length() > 16389) return null;
            int split = note.indexOf(':');
            if (split <= 0 || split > 4) return null;
            int index = Integer.parseInt(note.substring(0, split));
            if (index <= last || index >= cells.size()) return null;
            String settings = note.substring(split + 1);
            bytes += settings.length();
            var cell = cells.get(index);
            if (bytes > NOTES || !(CraftingPlan.ID.equals(cell.item)
                    ? CraftingPlan.decodeDrawing(settings) != null : ControlNotes.accepts(cell.item, settings))) return null;
            cells.set(index, new Cell(cell.x, cell.y, cell.z, cell.item, cell.rotation, settings));
            last = index;
        }
        var faces = PlanBonds.decode(cells, data.faces);
        return faces == null ? null : new BlueprintPlan(data.width, data.height, data.depth, List.copyOf(cells), faces);
    }
}
