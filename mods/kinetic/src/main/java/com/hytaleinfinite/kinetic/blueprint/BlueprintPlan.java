package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A sparse, bottom-up drawing. No references to a source world or to the contents of its blocks. */
record BlueprintPlan(int width, int height, int depth, List<Cell> cells, List<PlanBonds.Face> faces) {
    static final String ITEM = "Kinetic_Blueprint";
    // Limit decoded work independently of the 256 KiB archive. Each recorded cell takes one 64-bit word.
    static final int MAX_BLOCKS = (1 << 20) / Long.BYTES;
    static final int DOCUMENT_CELLS = 4096;
    static final int MATERIALS = 256;
    static final int SIDE = 65535;
    static final int NOTES = 32768;
    private static final String PACKED = "KBP3:";

    record Cell(int x, int y, int z, String item, RotationTuple rotation, String settings,
                @Nullable PlanBelts.Part belt, boolean mount) {
        Cell {
            if (PlanWater.source(item)) rotation = RotationTuple.NONE;
        }
        Cell(int x, int y, int z, String item, RotationTuple rotation, String settings, @Nullable PlanBelts.Part belt) {
            this(x, y, z, item, rotation, settings, belt, false);
        }
        Cell(int x, int y, int z, String item, RotationTuple rotation, String settings) {
            this(x, y, z, item, rotation, settings, null);
        }
        boolean connector() { return belt != null && belt.connector(); }
        boolean water() { return PlanWater.source(item); }
        String placementItem() { return water() ? PlanWater.MATERIAL : item; }

        boolean pays(ItemStack stack) {
            return water() ? PlanWater.remainder(stack) != null
                : BlueprintStation.plain(stack) && material().equals(stack.getItemId());
        }

        String material() {
            if (water()) return PlanWater.MATERIAL;
            return !mount && com.hytaleinfinite.kinetic.workshop.PostedClipboard.ID.equals(item)
                ? com.hytaleinfinite.kinetic.workshop.WorkshopKit.CLIPBOARD : item;
        }
        Cell(int x, int y, int z, String item, RotationTuple rotation) { this(x, y, z, item, rotation, ""); }

        String oriented(int turns, int axis) {
            if (PlanWires.SURFACE.equals(item) && PlanWires.valid(settings)) return PlanWires.orient(settings, turns, axis);
            return axis == 3 ? settings : ControlNotes.orient(item, settings, turns, axis);
        }

        Cell flipHeight() {
            // Invert vertical facing, retaining upright yaw for blocks that only offer compass rotations.
            return Footprint.reflect(this, new Cell(x, -y, z, item, RotationTuple.of(rotation.yaw(),
                rotation.pitch().toInverse(), rotation.roll().toInverse()), oriented(0, 3)), 3);
        }

        Cell quarter(int size) {
            return new Cell(z, y, size - 1 - x, item, RotationTuple.of(
                rotation.yaw().add(Rotation.ofDegrees(90)), rotation.pitch(), rotation.roll()),
                oriented(1, 0));
        }

        /** Reflect the local right axis, keeping a stair's front and top pointing the right way. */
        Cell reflect(int axis, int width, int depth) {
            var yaw = (axis == 1 ? Rotation.None : Rotation.OneEighty).subtract(rotation.yaw());
            var turned = RotationTuple.of(yaw, rotation.pitch(), rotation.roll().toInverse());
            return Footprint.reflect(this, new Cell(axis == 1 ? width - 1 - x : x, y,
                axis == 2 ? depth - 1 - z : z, item, turned, oriented(0, axis)), axis);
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
            Cell turned = new Cell(x, cell.y, z, cell.item, RotationTuple.of(yaw, r.pitch(), r.roll()),
                cell.oriented(turns, 0));
            if (mirror == 4) {
                // Even rectangular motifs touch both centre lines in their own quadrant.
                result.add(new Cell(x + square - w, cell.y, z + square - d, cell.item, turned.rotation, turned.settings));
                for (int i = 1; i < 4; i++) result.add(result.getLast().quarter(fullWidth));
            } else {
                if (pair || mirror == 0) result.add(turned);
                Cell acrossX = turned.reflect(1, fullWidth, fullDepth);
                if (mirror == 1 || pair && mirror == 3) result.add(acrossX);
                if (mirror == 2 || pair && mirror == 3) result.add(turned.reflect(2, fullWidth, fullDepth));
                if (mirror == 3) result.add(acrossX.reflect(2, fullWidth, fullDepth));
            }
        }
        int copies = result.size() / cells.size();
        if (!PlanBelts.expand(result, copies) || !PlanDisplays.expand(result, copies))
            throw new IllegalStateException("Invalid transformed attachment");
        var links = PlanWires.expand(result, copies, PlanBonds.repeat(faces, copies));
        if (links == null) throw new IllegalStateException("Invalid surface wiring");
        return new BlueprintPlan(fullWidth, height, fullDepth, List.copyOf(result), links);
    }

    String dimensions() {
        return width + " × " + height + " × " + depth;
    }

    Map<String, Integer> costs() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Cell cell : cells) {
            if (!cell.mount && PlanWires.SURFACE.equals(cell.item)) {
                PlanWires.count(cell, counts);
                continue;
            }
            counts.merge(cell.material(), 1, Integer::sum);
            if (PlanBelts.marked(cell)) counts.merge(PlanBelts.ITEM, 1, Integer::sum);
            if (PlanDisplays.marked(cell)) {
                for (String sample : PlanDisplays.samples(cell)) counts.merge(sample, 1, Integer::sum);
            }
        }
        return counts;
    }

    static boolean loaded(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        return y >= 0 && BlockPos.x(pos) == x && BlockPos.y(pos) == y && BlockPos.z(pos) == z
            && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y),
                ChunkUtil.chunkCoordinate(z)) && Blocks.sectionRef(world, x, y, z) != null;
    }

    static boolean printable(String id) { return BlueprintMaterials.printable(id); }

    record Survey(@Nullable BlueprintPlan plan, String error, long position, long omitted) {
        Survey(@Nullable BlueprintPlan plan, String error, long position) { this(plan, error, position, 0); }
        Survey(String error) { this(null, error, 0); }
    }

    static boolean fits(long w, long h, long d) {
        return w > 0 && w <= SIDE && h > 0 && h <= SIDE && d > 0 && d <= SIDE;
    }

    private static boolean compact(int w, int h, int d, int kinds, int count) {
        return w <= 64 && h <= 64 && d <= 64 && w * h * d <= 32768 && kinds <= 64 && count <= DOCUMENT_CELLS;
    }

    static Survey survey(World world, Vector3i a, Vector3i b) {
        var scan = new SurveyScan(a, b);
        Survey result;
        do {
            result = scan.advance(world);
        } while (result == null);
        return result;
    }

    /** Format 1 packs three six-bit axes, six palette bits and an eight-bit rotation. Old scrolls omit Format. */
    static final class Drawing {
        private static final BuilderCodec<Drawing> CODEC = BuilderCodec.builder(Drawing.class, Drawing::new)
            .documentation("A portable list of building materials and their relative positions.")
            .append(new KeyedCodec<>("Format", Codec.INTEGER), (p, n) -> p.format = n, p -> p.format)
            .documentation("Zero for original four-bit drawings, one for six-bit drawings and two for glued faces.").add()
            .append(new KeyedCodec<>("GluedFaces", new ArrayCodec<>(Codec.INTEGER, n -> {
                if (n > 3 * DOCUMENT_CELLS) throw new IllegalArgumentException("Too many glued faces");
                return new Integer[n];
            })), (p, v) -> p.faces = java.util.Arrays.stream(v).map(PlanBonds.Face::unpack).toList(),
                p -> p.faces.stream().map(PlanBonds.Face::packed).toArray(Integer[]::new))
            .documentation("Two ordered cell indexes per adhesive joint.").add()
            .append(new KeyedCodec<>("Settings", new ArrayCodec<>(Codec.STRING, n -> {
                if (n > DOCUMENT_CELLS) throw new IllegalArgumentException("Too many settings");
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
                if (n > DOCUMENT_CELLS) throw new IllegalArgumentException("Too many blocks");
                return new Integer[n];
            })), (p, v) -> p.blocks = v, p -> p.blocks)
            .documentation("Positions, material choices and orientations.").add()
            .build();

        int format, width, height, depth;
        String[] settings = {};
        String[] palette = {};
        // Only the packed archive carries the extended coordinates. Legacy item metadata has none.
        long[] positions = {};
        Integer[] blocks = {};
        List<PlanBonds.Face> faces = List.of();
    }

    static final String KEY = "KineticDrawing";

    ItemStack write(ItemStack scroll) {
        var data = drawing();
        if (data.format == 3) {
            try {
                var file = BlueprintArchive.pack(data);
                if (file.length > BlueprintArchive.LIMIT) throw new IllegalArgumentException("Drawing too large");
                return scroll.withMetadata(KEY, Codec.STRING, PACKED + Base64.getEncoder().encodeToString(file));
            } catch (java.io.IOException invalid) {
                throw new IllegalArgumentException("Drawing cannot be stored", invalid);
            }
        }
        return scroll.withMetadata(KEY, Drawing.CODEC, data);
    }

    Drawing drawing() {
        var drawing = new Drawing();
        var palette = new LinkedHashMap<String, Integer>();
        for (var cell : cells) palette.computeIfAbsent(cell.item, ignored -> palette.size());
        // Two source assets can share a material. Both still need a distinct palette entry.
        int kinds = Math.max(palette.size(), costs().size());
        drawing.format = compact(width, height, depth, kinds, cells.size()) ? (faces.isEmpty() ? 1 : 2) : 3;
        if (drawing.format == 3) drawing.positions = new long[cells.size()];
        drawing.faces = faces;
        var notes = new ArrayList<String>();
        drawing.width = width;
        drawing.height = height;
        drawing.depth = depth;
        drawing.blocks = new Integer[cells.size()];
        int i = 0;
        for (var cell : cells) {
            int index = palette.get(cell.item);
            if (!cell.settings.isEmpty()) notes.add(i + ":" + cell.settings);
            int material = index << 8 | cell.rotation.index();
            if (drawing.format == 3) {
                drawing.positions[i] = (long) cell.y << 32 | (long) cell.z << 16 | cell.x;
                drawing.blocks[i] = material;
            } else {
                drawing.blocks[i] = cell.y << 26 | cell.z << 20 | cell.x << 14 | material;
            }
            i++;
        }
        drawing.settings = notes.toArray(String[]::new);
        drawing.palette = palette.keySet().toArray(String[]::new);
        return drawing;
    }

    @Nullable
    @SuppressWarnings("deprecation") // Existing drawings are documents, extended drawings are bounded strings.
    static BlueprintPlan read(@Nullable ItemStack scroll) {
        if (ItemStack.isEmpty(scroll) || !ITEM.equals(scroll.getItemId()) || scroll.getQuantity() != 1) return null;
        try {
            var raw = scroll.getMetadata();
            if (raw != null && raw.get(KEY) instanceof org.bson.BsonString packed) {
                String text = packed.getValue();
                if (!text.startsWith(PACKED) || text.length() > PACKED.length() + 4 * Math.ceilDiv(BlueprintArchive.LIMIT, 3)) return null;
                return BlueprintArchive.unpack(Base64.getDecoder().decode(text.substring(PACKED.length())));
            }
            Drawing data = scroll.getFromMetadataOrNull(KEY, Drawing.CODEC);
            return decode(data);
        } catch (RuntimeException invalid) {
            // Keep an unreadable sheet intact. It can be removed and cleared by its holder.
            return null;
        }
    }

    @Nullable
    static BlueprintPlan decode(Drawing data) {
        if (data == null || data.format < 0 || data.format > 3 || !fits(data.width, data.height, data.depth)
                || data.format < 3 && !compact(data.width, data.height, data.depth, data.palette.length, data.blocks.length)
                || data.format < 2 && !data.faces.isEmpty() || data.format == 2 && data.faces.isEmpty()
                || data.format == 3 && data.positions.length != data.blocks.length
                || data.format == 0 && (data.width > 16 || data.height > 16 || data.depth > 16
                    || data.palette.length > 16 || data.settings.length != 0)
                || data.blocks.length < 1 || data.blocks.length > MAX_BLOCKS
                || data.palette.length < 1 || data.palette.length > MATERIALS) return null;
        var seen = new HashSet<String>();
        for (String id : data.palette) {
            if (!seen.add(id) || !(PlanWater.available(id) || printable(id))) return null;
        }
        var cells = new ArrayList<Cell>(data.blocks.length);
        int axis = data.format == 3 ? 16 : data.format == 0 ? 4 : 6;
        int mask = (1 << axis) - 1;
        long previous = -1;
        for (int i = 0; i < data.blocks.length; i++) {
            int bits = data.blocks[i];
            long xyz = data.format == 3 ? data.positions[i] : bits >>> (8 + axis);
            int x = (int) xyz & mask, z = (int) (xyz >>> axis) & mask, y = (int) (xyz >>> (2 * axis));
            int index = (bits >>> 8) & mask, rotation = bits & 255;
            if (xyz <= previous || x >= data.width || y >= data.height || z >= data.depth
                    || index >= data.palette.length || rotation >= RotationTuple.VALUES.length) return null;
            cells.add(new Cell(x, y, z, data.palette[index], RotationTuple.get(rotation)));
            previous = xyz;
        }
        int last = -1, bytes = 0;
        for (String note : data.settings) {
            if (note == null) return null;
            int split = note.indexOf(':');
            if (split <= 0 || split > 6 || note.length() - split - 1 > 16_384) return null;
            int index = Integer.parseInt(note.substring(0, split));
            if (index <= last || index >= cells.size()) return null;
            String settings = note.substring(split + 1);
            bytes += settings.length();
            var cell = cells.get(index);
            if (cell.water() || bytes > NOTES || !(PlanWires.SURFACE.equals(cell.item) ? PlanWires.valid(settings)
                    : CraftingPlan.ID.equals(cell.item)
                    ? CraftingPlan.decodeDrawing(settings) != null : PlanBelts.marked(cell.item, settings)
                        || PlanDisplays.accepts(cell.item, settings) || ControlNotes.accepts(cell.item, settings))) return null;
            cells.set(index, new Cell(cell.x, cell.y, cell.z, cell.item, cell.rotation, settings));
            last = index;
        }
        for (var cell : cells) if (com.hytaleinfinite.kinetic.workshop.PostedClipboard.ID.equals(cell.item)
                && cell.settings.isEmpty()) return null;
        if (!Footprint.valid(data.width, data.height, data.depth, cells) || !PlanBonds.valid(cells, data.faces)) return null;
        return new BlueprintPlan(data.width, data.height, data.depth, List.copyOf(cells), data.faces);
    }
}
