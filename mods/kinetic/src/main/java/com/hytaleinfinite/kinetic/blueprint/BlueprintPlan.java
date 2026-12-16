package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.builtin.randomtick.procedures.SpreadToProcedure;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A sparse, bottom-up drawing. No references to a source world or to the contents of its blocks. */
record BlueprintPlan(int width, int height, int depth, List<Cell> cells) {
    static final String ITEM = "Kinetic_Blueprint";
    static final int MAX_BLOCKS = 256;
    private static final int SIDE = 16;
    private static final int VOLUME = 1024;
    private static final int MATERIALS = 12;

    record Cell(int x, int y, int z, String item, RotationTuple rotation) {
        Cell quarter(int size) {
            return new Cell(z, y, size - 1 - x, item, RotationTuple.of(
                rotation.yaw().add(Rotation.ofDegrees(90)), rotation.pitch(), rotation.roll()));
        }

        /** Reflect the local right axis, keeping a stair's front and top pointing the right way. */
        Cell reflect(int axis, int width, int depth) {
            var yaw = (axis == 1 ? Rotation.None : Rotation.OneEighty).subtract(rotation.yaw());
            var turned = RotationTuple.of(yaw, rotation.pitch(), rotation.roll().toInverse());
            return new Cell(axis == 1 ? width - 1 - x : x, y, axis == 2 ? depth - 1 - z : z, item, turned);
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
            Cell turned = new Cell(x, cell.y, z, cell.item, RotationTuple.of(yaw, r.pitch(), r.roll()));
            if (mirror == 4) {
                // Even rectangular motifs touch both centre lines in their own quadrant.
                result.add(new Cell(x + square - w, cell.y, z + square - d, cell.item, turned.rotation));
                for (int i = 1; i < 4; i++) result.add(result.getLast().quarter(fullWidth));
            } else {
                if (pair || mirror == 0) result.add(turned);
                Cell acrossX = turned.reflect(1, fullWidth, fullDepth);
                if (mirror == 1 || pair && mirror == 3) result.add(acrossX);
                if (mirror == 2 || pair && mirror == 3) result.add(turned.reflect(2, fullWidth, fullDepth));
                if (mirror == 3) result.add(acrossX.reflect(2, fullWidth, fullDepth));
            }
        }
        return new BlueprintPlan(fullWidth, height, fullDepth, List.copyOf(result));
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

    /** Validate the palette again on read. Only a matching plain item can pay for its own block. */
    static boolean printable(String id) {
        if (id == null || id.length() > 96 || !(id.startsWith("Rock_") || id.startsWith("Wood_")
                || id.startsWith("Soil_") || id.startsWith("Cloth_Block_") || id.startsWith("Glass_")
                || id.startsWith("Metal_") || id.startsWith("Kinetic_Riveted_"))) return false;
        Item item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())) return false;
        BlockType block = BlockType.getAssetMap().getAsset(id);
        if (block == null || !id.equals(block.getId()) || block.isUnknown() || block.isState()
                || block.getMaterial() != BlockMaterial.Solid || block.getBlockEntity() != null
                || block.getBench() != null || block.getFarming() != null || block.getSeats() != null
                || block.getBeds() != null || block.getFallingBlockSettings() != null
                || block.getExplosionConfig() != null || block.getDamageToEntities() > 0 || block.isTrigger()
                || block.getTickProcedure() != null || block.hasSupport() && !block.shouldIgnoreSupportWhenPlaced()
                || block.getRandomTickProcedure() != null && !(block.getRandomTickProcedure() instanceof SpreadToProcedure)
                || block.getInteractions() != null && !block.getInteractions().isEmpty()
                || BlockBreaking.hardness(block) < 0) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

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
        for (int dy = 0; dy < h; dy++) {
            for (int dz = 0; dz < d; dz++) {
                for (int dx = 0; dx < w; dx++) {
                    int x = x0 + dx, y = y0 + dy, z = z0 + dz;
                    if (!loaded(world, x, y, z)) return new Survey("unloaded");
                    BlockType type = Blocks.type(world, x, y, z);
                    if (type == null) return new Survey("unloaded");
                    long pos = BlockPos.pack(x, y, z);
                    if (Fluids.fluid(world, x, y, z) != null) return new Survey(null, "unsupported", pos);
                    if (type == BlockType.EMPTY) continue;
                    String id = type.getId();
                    if ((palette.add(id) && !printable(id)) || !BlockMotion.movable(world, pos)) {
                        return new Survey(null, "unsupported", pos);
                    }
                    if (palette.size() > MATERIALS || cells.size() == MAX_BLOCKS) return new Survey("bounds");
                    cells.add(new Cell(dx, dy, dz, id, Blocks.rotation(world, x, y, z)));
                }
            }
        }
        return cells.isEmpty() ? new Survey("empty")
            : new Survey(new BlueprintPlan((int) w, (int) h, (int) d, List.copyOf(cells)), "", 0);
    }

    /** Coordinates use four bits per axis. The low byte is a rotation and the next nibble a palette index. */
    private static final class Drawing {
        private static final BuilderCodec<Drawing> CODEC = BuilderCodec.builder(Drawing.class, Drawing::new)
            .documentation("A portable list of building materials and their relative positions.")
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
            .documentation("Plain blocks in order of first use.").add()
            .append(new KeyedCodec<>("Cells", new ArrayCodec<>(Codec.INTEGER, n -> {
                if (n > MAX_BLOCKS) throw new IllegalArgumentException("Too many blocks");
                return new Integer[n];
            })), (p, v) -> p.blocks = v, p -> p.blocks)
            .documentation("Positions, material choices and orientations.").add()
            .build();

        int width, height, depth;
        String[] palette = {};
        Integer[] blocks = {};
    }

    static final String KEY = "KineticDrawing";

    ItemStack write(ItemStack scroll) {
        var drawing = new Drawing();
        drawing.width = width;
        drawing.height = height;
        drawing.depth = depth;
        var palette = new LinkedHashMap<String, Integer>();
        drawing.blocks = new Integer[cells.size()];
        int i = 0;
        for (var cell : cells) {
            int index = palette.computeIfAbsent(cell.item, ignored -> palette.size());
            drawing.blocks[i++] = cell.y << 20 | cell.z << 16 | cell.x << 12 | index << 8 | cell.rotation.index();
        }
        drawing.palette = palette.keySet().toArray(String[]::new);
        return scroll.withMetadata(KEY, Drawing.CODEC, drawing);
    }

    @Nullable
    static BlueprintPlan read(@Nullable ItemStack scroll) {
        if (ItemStack.isEmpty(scroll) || !ITEM.equals(scroll.getItemId()) || scroll.getQuantity() != 1) return null;
        try {
            Drawing data = scroll.getFromMetadataOrNull(KEY, Drawing.CODEC);
            if (data == null || !fits(data.width, data.height, data.depth)
                    || data.blocks.length < 1 || data.blocks.length > MAX_BLOCKS
                    || data.palette.length < 1 || data.palette.length > MATERIALS) return null;
            var seen = new HashSet<String>();
            for (String id : data.palette) {
                if (!seen.add(id) || !printable(id)) return null;
            }
            var cells = new ArrayList<Cell>(data.blocks.length);
            int previous = -1;
            for (int bits : data.blocks) {
                int xyz = bits >>> 12;
                int x = xyz & 15, z = (xyz >>> 4) & 15, y = xyz >>> 8;
                int index = (bits >>> 8) & 15, rotation = bits & 255;
                if (xyz <= previous || x >= data.width || y >= data.height || z >= data.depth
                        || index >= data.palette.length || rotation >= RotationTuple.VALUES.length) return null;
                cells.add(new Cell(x, y, z, data.palette[index], RotationTuple.get(rotation)));
                previous = xyz;
            }
            return new BlueprintPlan(data.width, data.height, data.depth, List.copyOf(cells));
        } catch (RuntimeException invalid) {
            // Keep an unreadable sheet intact. It can be removed and cleared by its holder.
            return null;
        }
    }
}
