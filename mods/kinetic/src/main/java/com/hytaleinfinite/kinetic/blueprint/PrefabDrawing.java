package com.hytaleinfinite.kinetic.blueprint;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockMigration;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.prefab.config.SelectionPrefabSerializer;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Cell;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.kinetic.workshop.PostedClipboard;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;

/** Portable prefab geometry. Never deserialize a pasted block holder, entity or component. */
final class PrefabDrawing {
    private PrefabDrawing() {}

    private static boolean needsNotes(String id) {
        return PostedClipboard.ID.equals(id) || PlanWires.SURFACE.equals(id);
    }

    @Nullable static String share(ItemStack source) {
        var plan = BlueprintPlan.read(source);
        if (plan == null) return null;
        var text = new StringWriter();
        try (var out = new JsonWriter(text)) {
            out.beginObject().name("version").value(SelectionPrefabSerializer.VERSION)
                .name("blockIdVersion").value(BlockMigration.getAssetMap().getAssetCount())
                .name("anchorX").value(0).name("anchorY").value(0).name("anchorZ").value(0)
                .name("blocks").beginArray();
            for (var cell : plan.cells()) {
                if (cell.water()) continue;
                if (needsNotes(cell.item()) || PlanBelts.marked(cell) || PlanDisplays.marked(cell)) return null;
                var fp = Footprint.of(cell);
                if (fp == null) return null;
                for (int y = 0; y <= fp.top(); y++) for (int z = fp.back(); z <= fp.front(); z++)
                    for (int x = fp.left(); x <= fp.right(); x++) {
                        out.beginObject().name("x").value(cell.x() + x).name("y").value(cell.y() + y)
                            .name("z").value(cell.z() + z).name("name").value(cell.item());
                        if (cell.rotation().index() != 0) out.name("rotation").value(cell.rotation().index());
                        if ((x | y | z) != 0) out.name("filler").value(FillerBlockUtil.pack(x, y, z));
                        out.endObject();
                        if (text.getBuffer().length() > BlueprintArchive.LIMIT) return null;
                    }
            }
            out.endArray().name("fluids").beginArray();
            for (var cell : plan.cells()) {
                if (!cell.water()) continue;
                out.beginObject().name("x").value(cell.x()).name("y").value(cell.y()).name("z").value(cell.z())
                    .name("name").value(cell.item()).name("level").value(1).endObject();
                if (text.getBuffer().length() > BlueprintArchive.LIMIT) return null;
            }
            out.endArray().endObject();
            String json = text.toString();
            return json.getBytes(StandardCharsets.UTF_8).length <= BlueprintArchive.LIMIT ? json : null;
        } catch (IOException invalid) {
            return null;
        }
    }

    @Nullable static BlueprintPlan read(String text) {
        if (text.length() > BlueprintArchive.LIMIT
                || text.getBytes(StandardCharsets.UTF_8).length > BlueprintArchive.LIMIT) return null;
        try (var in = new JsonReader(new StringReader(text))) {
            in.setStrictness(Strictness.STRICT);
            in.beginObject();
            var fields = new HashSet<String>();
            int version = -1;
            var cells = new ArrayList<Cell>();
            while (in.hasNext()) {
                String key = in.nextName();
                if (!fields.add(key)) return null;
                switch (key) {
                    case "version" -> version = number(in);
                    case "blocks", "fluids" -> {
                        in.beginArray();
                        while (in.hasNext()) {
                            if (!entry(in, cells, key.equals("fluids")) || cells.size() > BlueprintPlan.MAX_BLOCKS) return null;
                        }
                        in.endArray();
                    }
                    default -> in.skipValue();
                }
            }
            in.endObject();
            if (version != SelectionPrefabSerializer.VERSION || cells.isEmpty()
                    || in.peek() != JsonToken.END_DOCUMENT) return null;
            return normalize(cells);
        } catch (IOException | IllegalArgumentException | IllegalStateException invalid) {
            return null;
        }
    }

    private static int number(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw new IOException();
        return Integer.parseInt(in.nextString());
    }

    private static boolean entry(JsonReader in, List<Cell> cells, boolean fluid) throws IOException {
        in.beginObject();
        var fields = new HashSet<String>();
        int x = 0, y = 0, z = 0, rotation = 0, filler = 0, level = 1;
        String name = null;
        while (in.hasNext()) {
            String key = in.nextName();
            if (!fields.add(key)) return false;
            switch (key) {
                case "x" -> x = number(in);
                case "y" -> y = number(in);
                case "z" -> z = number(in);
                case "rotation" -> rotation = number(in);
                case "filler" -> filler = number(in);
                case "level" -> level = number(in);
                case "name" -> {
                    if (in.peek() != JsonToken.STRING) return false;
                    name = in.nextString();
                }
                default -> in.skipValue();
            }
        }
        in.endObject();
        if (name == null || name.length() > 128 || rotation < 0 || rotation >= RotationTuple.VALUES.length
                || !fields.contains("x") || !fields.contains("y") || !fields.contains("z")) return false;
        if (fluid) {
            if (level < 0 || level > 255 || filler != 0 || rotation != 0) return false;
            if (level > 0 && PlanWater.available(name)) cells.add(new Cell(x, y, z, name, RotationTuple.NONE));
            return true;
        }
        // Compute the actual occupied volume from the local block definition, never from supplied fillers.
        if (filler != 0 || "Empty".equals(name) || "air".equals(name)) return true;
        var type = Masonry.stock(BlockType.getAssetMap().getAsset(name));
        if (type == null || needsNotes(type.getId()) || !BlueprintPlan.printable(type.getId())) return false;
        cells.add(new Cell(x, y, z, type.getId(), RotationTuple.get(rotation)));
        return true;
    }

    /** Rebase signed prefab coordinates before packing. The print site comes from the new owner. */
    @Nullable private static BlueprintPlan normalize(List<Cell> cells) throws IOException {
        long minX = Long.MAX_VALUE, minY = Long.MAX_VALUE, minZ = Long.MAX_VALUE;
        long maxX = Long.MIN_VALUE, maxY = Long.MIN_VALUE, maxZ = Long.MIN_VALUE;
        var palette = new HashSet<String>();
        for (var cell : cells) {
            if (palette.add(cell.item()) && palette.size() > BlueprintPlan.MATERIALS) return null;
            var fp = Footprint.of(cell);
            if (fp == null) return null;
            minX = Math.min(minX, (long) cell.x() + fp.left());
            minY = Math.min(minY, cell.y());
            minZ = Math.min(minZ, (long) cell.z() + fp.back());
            maxX = Math.max(maxX, (long) cell.x() + fp.right());
            maxY = Math.max(maxY, (long) cell.y() + fp.top());
            maxZ = Math.max(maxZ, (long) cell.z() + fp.front());
        }
        long w = maxX - minX + 1, h = maxY - minY + 1, d = maxZ - minZ + 1;
        if (!BlueprintPlan.fits(w, h, d)) return null;
        var rebased = new ArrayList<Cell>(cells.size());
        for (var cell : cells) {
            rebased.add(new Cell((int) (cell.x() - minX), (int) (cell.y() - minY), (int) (cell.z() - minZ),
                cell.item(), cell.rotation()));
        }
        rebased.sort(Comparator.comparingInt(Cell::y).thenComparingInt(Cell::z).thenComparingInt(Cell::x));
        var plan = new BlueprintPlan((int) w, (int) h, (int) d, rebased, List.of());
        var drawing = plan.drawing();
        return BlueprintArchive.pack(drawing).length <= BlueprintArchive.LIMIT ? BlueprintPlan.decode(drawing) : null;
    }
}
