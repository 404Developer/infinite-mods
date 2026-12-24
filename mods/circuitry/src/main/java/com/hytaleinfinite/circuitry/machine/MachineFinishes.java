package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Set;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** Generate the colour states from the installed machine definitions once at startup.
 * Each finish uses the same models, animation, collisions and components as the unpainted state. */
public final class MachineFinishes {
    private static final String PACK = "Infinite:Circuitry";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Set<String> COMPONENTS = Set.of("CircuitryMachine", "CircuitryModule",
        "CircuitryFieldMachine", "CircuitryLab", "CircuitryArcane", "CircuitryAtomicForge", "CircuitryBattery",
        "CircuitryGenerator", "CircuitryCompactGenerator", "CircuitryCellReclaimer", "CircuitryChargeStation",
        "CircuitryCrystalReactor", "CircuitryDroneStation", "CircuitryFieldAccelerator", "CircuitryFieldPower",
        "CircuitryFissionReactor", "CircuitryFluidProcessor", "CircuitryFluidPump", "CircuitryMiningMachine",
        "CircuitryPrismRing", "CircuitryRefineryChamber", "CircuitrySolar", "CircuitrySteamBoiler",
        "CircuitrySteamTurbine", "CircuitryQuantumResearch", "CircuitryBulkStore", "CircuitryCreativePower",
        "CircuitryDoorAccess", "CircuitryHangar", "CircuitryFluidTank", "CircuitryPortableTank",
        "CircuitryTransmission", "CircuitryItemFilter", "CircuitryItemSplitter", "CircuitrySouls");

    private enum Finish {
        Glacier("#67EAFF"), Scarlet("#FF585F"), Amber("#FFB041"), Woodland("#8CC665"),
        Amethyst("#C280FF"), Chalk("#F2F9FF"), Industrial("#CEBDA6"), Graphite("#686A79"), Lagoon("#42AFBF");
        final String tint;
        Finish(String tint) { this.tint = tint; }
    }

    private MachineFinishes() {}

    public static void start() {
        var batch = new ArrayList<Item>();
        var assets = Item.getAssetMap();
        var colours = java.util.Arrays.stream(Finish.values()).map(Enum::name).collect(java.util.stream.Collectors.toSet());
        for (String id : assets.getAssetMap().keySet().stream().sorted().toList()) {
            if (!id.startsWith("Circuitry_") || !PACK.equals(assets.getAssetPack(id))) continue;
            var base = BlockType.getAssetMap().getAsset(id);
            if (base == null || base.getBlockEntity() == null && !support(id)) continue;
            try {
                var expanded = expand(id);
                if (expanded != null) {
                    batch.add(expanded);
                    if (support(id) && !WorkArea.MARKER.equals(id)) BlockMotion.registerShapeFinishes(id, colours);
                }
            } catch (IOException | RuntimeException failure) {
                LOGGER.atWarning().withCause(failure).log("Cannot prepare the machine finishes for %s", id);
            }
        }
        if (!batch.isEmpty() && Item.getAssetStore().loadAssets(PACK, batch).hasFailed())
            LOGGER.atWarning().log("Could not register machine finishes");
    }

    private static boolean support(String id) {
        return WorkArea.MARKER.equals(id) || id.endsWith("_Pillar") || id.endsWith("_Girder");
    }

    private static Item expand(String id) throws IOException {
        String resource = "/Server/Item/Items/Infinite/" + id + ".json";
        try (var stream = MachineFinishes.class.getResourceAsStream(resource)) {
            if (stream == null) return null;
            var item = BsonDocument.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            var block = item.getDocument("BlockType");
            if (!support(id)) {
                var components = block.getDocument("BlockEntity").getDocument("Components");
                if (components.keySet().stream().noneMatch(COMPONENTS::contains)) return null;
            }
            var state = block.getDocument("State", new BsonDocument());
            var definitions = state.getDocument("Definitions", new BsonDocument());
            var templates = definitions.clone();
            templates.putIfAbsent(Blocks.DEFAULT_STATE, new BsonDocument());
            var joins = block.getDocument("ConnectedBlockRuleSet", null);
            for (var row : templates.entrySet()) {
                for (var colour : Finish.values()) {
                    var model = row.getValue().asDocument().clone();
                    // The native connection solver keys shapes by exact state ID. Supply all outputs
                    // in the same finish, including the single, disconnected support.
                    if (joins != null && support(id)) {
                        var painted = joins.clone();
                        for (var value : painted.getDocument("TemplatedShapes").values()) {
                            var output = value.asDocument();
                            String shape = output.getString("State").getValue();
                            output.put("State", new BsonString(Blocks.finished(shape, colour.name())));
                        }
                        model.put("ConnectedBlockRuleSet", painted);
                    }
                    var tint = new BsonArray();
                    tint.add(new BsonString(colour.tint));
                    model.put("Tint", tint);
                    model.put("BiomeTint", new BsonInt32(0));
                    model.put("ParticleColor", new BsonString(colour.tint));
                    definitions.put(Blocks.finished(row.getKey(), colour.name()), model);
                }
            }
            state.put("Definitions", definitions);
            block.put("State", state);
            var info = new AssetExtraInfo<String>(new AssetExtraInfo.Data(Item.class, id, null));
            try (var reader = new RawJsonReader(item.toJson().toCharArray())) {
                return Item.CODEC.decodeJsonAsset(reader, info);
            }
        }
    }
}
