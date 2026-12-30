package com.hytaleinfinite.selftest;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.protocol.InputActionConfig;
import com.hypixel.hytale.protocol.InputKey;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateInputActionConfigs;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionDefinition;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionPacketGenerator;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Check the controls sent to the client before synthesising any key presses. */
final class PackShortcutTests {
    private static final Map<InputKey, String> KEYS = Map.of(
        InputKey.I, "Open_Pack", InputKey.L, "Toggle_Fitting", InputKey.Y, "Select_Tool");
    private static final java.util.List<String> EXTRA = java.util.stream.IntStream.rangeClosed(2,7)
        .mapToObj(i -> "Toggle_Fitting_" + i).toList();

    static Map<InputKey, String> controls() {
        var assets = InputActionDefinition.getAssetMap();
        return controls((UpdateInputActionConfigs) new InputActionPacketGenerator().generateInitPacket(assets, assets.getAssetMap()));
    }

    private static Map<InputKey, String> controls(UpdateInputActionConfigs packet) {
        var bytes = MemorySegment.ofArray(new byte[packet.computeSize()]);
        packet.serialize(bytes, 0);
        var controls = new EnumMap<InputKey, String>(InputKey.class);
        var optional = new java.util.HashSet<>(EXTRA);
        for (var action : UpdateInputActionConfigs.toObject(bytes).inputActions.values()) {
            if (action.id == null || !action.id.startsWith("Stowage_")) {
                if (action.modifiers == 0 && (action.keycode != null && KEYS.containsKey(action.keycode)
                        || action.scancode != null && KEYS.containsKey(action.scancode)))
                    throw new AssertionError("Conflicting pack shortcut " + action.id + " / " + action.packName
                        + " / " + action.keycode + " / " + action.scancode);
                continue;
            }
            boolean unbound = action.keycode == null;
            String name = unbound ? action.id.substring("Stowage_".length()) : KEYS.get(action.keycode);
            String loc = "server.stowagegear.shortcuts." + name;
            if (name == null || !action.id.equals("Stowage_" + name) || action.scancode != null
                    || action.modifiers != 0 || action.interactions != null && !action.interactions.isEmpty()
                    || !(loc + ".name").equals(action.settingNameLocKey)
                    || !(loc + ".help").equals(action.settingDescriptionLocKey)
                    || (unbound ? !optional.remove(name) : controls.put(action.keycode, action.id) != null))
                throw new AssertionError("Incorrect pack binding " + action.id + " / " + action.packName + " / "
                    + action.keycode + " / " + action.scancode);
        }
        if (!controls.keySet().equals(KEYS.keySet())) throw new AssertionError("Missing pack controls " + controls);
        if (!optional.isEmpty()) throw new AssertionError("Missing optional fitting controls " + optional);
        return controls;
    }

    /** Standalone check with the installed server library and the Stowage resources directory. */
    public static void main(String[] args) throws IOException {
        var out = System.out;
        var err = System.err;
        Thread.currentThread().setUncaughtExceptionHandler((thread, cause) -> cause.printStackTrace(err));
        var folder = Path.of(args[0]).resolve("Server/InputActions");
        var definitions = new LinkedHashMap<Integer, InputActionConfig>();
        var names = new java.util.ArrayList<>(KEYS.values());
        names.addAll(EXTRA);
        for (var name : names) {
            String id = "Stowage_" + name;
            var path = folder.resolve(id + ".json");
            var data = new AssetExtraInfo.Data(InputActionDefinition.class, id, null);
            try (var reader = RawJsonReader.fromJsonString(Files.readString(path))) {
                var action = InputActionDefinition.CODEC.decodeJsonAsset(reader, new AssetExtraInfo<>(path, data));
                definitions.put(definitions.size(), action.toPacket());
            }
        }
        out.println(controls(new UpdateInputActionConfigs(UpdateType.Init, definitions.size(), definitions)));
    }
}
