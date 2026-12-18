package com.hytaleinfinite.kinetic.building;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;
import javax.annotation.Nullable;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** Project one existing wall tile onto the stock frame meshes. Never build variants from user input. */
final class CladdingFinishes {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final String PACK = "Infinite:Kinetic";
    private CladdingFinishes() {}

    static String state(String material) { return "Finish_" + material; }

    @Nullable
    private static String tile(String id, Item item) {
        if (item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())
            || !id.matches("[A-Za-z0-9_]{1,96}")) return null;
        var block = BlockType.getAssetMap().getAsset(id);
        if (block == null || !block.isCubeDrawType() || block.getFallingBlockSettings() != null
                || block.getTextures() == null || block.getTextures().length == 0
                || !FieldMaterials.paving(new ItemStack(id))) return null;
        for (var texture : block.getTextures()) {
            if (texture != null && texture.getNorth() != null && !texture.getNorth().isBlank()) return texture.getNorth();
        }
        return null;
    }

    static void start() {
        var tiles = new TreeMap<String, String>();
        Item.getAssetMap().getAssetMap().forEach((id, item) -> {
            String texture = tile(id, item);
            if (texture != null) tiles.put(id, texture);
        });
        var items = new ArrayList<Item>();
        for (String frame : Cladding.FRAMES) {
            if (!PACK.equals(Item.getAssetMap().getAssetPack(frame))) continue;
            try {
                items.add(expand(frame, tiles));
            } catch (IOException | RuntimeException failure) {
                LOG.atWarning().withCause(failure).log("Could not prepare cladding for %s", frame);
            }
        }
        if (!items.isEmpty() && Item.getAssetStore().loadAssets(PACK, items).hasFailed()) {
            LOG.atWarning().log("Could not register additional cladding finishes");
        }
    }

    private static Item expand(String id, Map<String, String> tiles) throws IOException {
        String path = "/Server/Item/Items/Infinite/" + id + ".json";
        try (var stream = CladdingFinishes.class.getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Missing cladding template " + id);
            var data = BsonDocument.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            var block = data.getDocument("BlockType");
            var model = new BsonString(block.getString("CustomModel").getValue().replace(".blockymodel", "_Covered.blockymodel"));
            var definitions = new BsonDocument();
            tiles.forEach((material, texture) -> {
                var skin = new BsonDocument("Texture", new BsonString(texture)).append("Weight", new BsonInt32(1));
                definitions.put(state(material), new BsonDocument("CustomModel", model)
                    .append("CustomModelTexture", new BsonArray(java.util.List.of(skin))));
            });
            block.put("State", new BsonDocument("Definitions", definitions));
            var info = new AssetExtraInfo<String>(new AssetExtraInfo.Data(Item.class, id, null));
            try (var reader = new RawJsonReader(data.toJson().toCharArray())) {
                return Item.CODEC.decodeJsonAsset(reader, info);
            }
        }
    }
}
