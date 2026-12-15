package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.ShaderType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonString;

/** Match registered fluid surfaces to paired, directional pipe models once, outside the pump tick. */
public final class PipeFluids {
    private record Surface(String texture, List<ShaderType> effects) {
        Surface(String texture, ShaderType[] effects) {
            // The same unshaded surface can arrive as null, an empty array or explicit None.
            this(texture, effects == null || (effects.length == 1 && effects[0] == ShaderType.None)
                ? List.of() : List.of(effects));
        }
    }

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static volatile Map<String, String> labels = Map.of();

    private PipeFluids() {}

    public static void start() {
        Map<String, Surface> fluids = new TreeMap<>();
        Fluid.getAssetMap().getAssetMap().forEach((id, fluid) -> {
            if (fluid == Fluid.EMPTY || fluid.isUnknown()) {
                return;
            }
            var packet = fluid.toPacket();
            if (packet.cubeTextures != null && packet.cubeTextures.length > 0) {
                String tile = packet.cubeTextures[0].front;
                if (tile != null && !tile.isBlank() && !Fluid.UNKNOWN_TEXTURE.equals(tile)) {
                    fluids.put(id, new Surface(tile, packet.shaderEffect));
                }
            }
        });
        Map<Surface, String> models = surfaces();
        Map<Surface, String> additions = new LinkedHashMap<>();
        fluids.forEach((id, surface) -> {
            if (!models.containsKey(surface)) {
                additions.putIfAbsent(surface, id);
            }
        });
        if (!additions.isEmpty()) {
            addSurfaces(additions);
            models.putAll(surfaces());
        }
        // Source, finite and other variants with the same surface share both animations.
        Map<String, String> resolved = new HashMap<>();
        fluids.forEach((id, surface) -> {
            String label = models.get(surface);
            if (label != null) {
                resolved.put(id, label);
                if (id.startsWith("Infinite_")) {
                    resolved.put(id.substring("Infinite_".length()), label);
                }
            }
        });
        labels = Map.copyOf(resolved);
    }

    private static Map<Surface, String> surfaces() {
        BlockType glass = BlockType.getAssetMap().getAsset(FluidPipe.GLASS);
        if (glass == null || glass.getState() == null) {
            return new HashMap<>();
        }
        Map<Surface, String> models = new HashMap<>();
        for (String name : glass.getState().getStateNames()) {
            if (!name.endsWith("Forward") || name.equals("OtherForward")) {
                continue;
            }
            String stem = name.substring(0, name.length() - "Forward".length());
            BlockType state = glass.getBlockForState(name);
            if (state == null || glass.getBlockForState(stem + "Reverse") == null) {
                continue;
            }
            var textures = state.getCustomModelTexture();
            if (textures != null && textures.length > 0) {
                models.put(new Surface(textures[0].getTexture(), state.getEffect()), stem);
            }
        }
        return models;
    }

    /** Extend our own block at startup if another pack provides an additional fluid surface. */
    private static void addSurfaces(Map<Surface, String> additions) {
        String pack = Item.getAssetMap().getAssetPack(FluidPipe.GLASS);
        if (!"Infinite:Kinetic".equals(pack)) {
            return; // Respect a replacement from a higher-priority resource pack.
        }
        String asset = "/Server/Item/Items/Infinite/" + FluidPipe.GLASS + ".json";
        try (var stream = PipeFluids.class.getResourceAsStream(asset)) {
            if (stream == null) {
                throw new IOException("Missing pipe template");
            }
            var item = BsonDocument.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            var definitions = item.getDocument("BlockType").getDocument("State").getDocument("Definitions");
            additions.forEach((surface, id) -> {
                String stem = id.matches("[A-Za-z0-9_]+") ? "Surface_" + id
                    : "SurfaceKey_" + UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
                for (String direction : List.of("Forward", "Reverse")) {
                    var state = definitions.getDocument("Water" + direction).clone();
                    var tile = new BsonString(surface.texture());
                    state.getArray("CustomModelTexture").get(0).asDocument().put("Texture", tile);
                    state.getArray("Textures").get(0).asDocument().put("All", tile);
                    BsonArray effects = new BsonArray();
                    surface.effects().forEach(effect -> effects.add(new BsonString(effect.name())));
                    state.put("Effect", effects);
                    definitions.put(stem + direction, state);
                }
            });
            var info = new AssetExtraInfo<String>(new AssetExtraInfo.Data(Item.class, FluidPipe.GLASS, null));
            try (var reader = new RawJsonReader(item.toJson().toCharArray())) {
                Item expanded = Item.CODEC.decodeJsonAsset(reader, info);
                if (Item.getAssetStore().loadAssets(pack, List.of(expanded)).hasFailed()) {
                    LOGGER.atWarning().log("Could not register additional glass pipe surfaces");
                }
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.atWarning().withCause(error).log("Could not prepare additional glass pipe surfaces");
        }
    }

    @Nonnull
    public static String label(@Nonnull String id) {
        return labels.getOrDefault(id, "Other");
    }
}
