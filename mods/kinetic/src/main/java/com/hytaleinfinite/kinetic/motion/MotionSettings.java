package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.Chassis.Faces;
import com.hytaleinfinite.kinetic.motion.Chassis.Setting;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import javax.annotation.Nullable;

/** Settings for moving blocks that use ordinary block states and no block entity. */
public final class MotionSettings implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore, MotionSettings> type;
    public static final BuilderCodec<MotionSettings> CODEC = BuilderCodec.builder(MotionSettings.class, MotionSettings::new)
        .append(new KeyedCodec<>("Chassis", Codec.STRING_ARRAY), MotionSettings::read, MotionSettings::write)
        .documentation("Chassis position, reach, active faces and shape.").add()
        .append(new KeyedCodec<>("Panels", Codec.STRING_ARRAY), MotionSettings::readPanels, MotionSettings::writePanels)
        .documentation("Motion control position and the tool it switches.").add().build();

    final Long2ObjectOpenHashMap<Setting> overrides = new Long2ObjectOpenHashMap<>();
    final Long2ObjectOpenHashMap<String> panels = new Long2ObjectOpenHashMap<>();

    static void setup(KineticPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(MotionSettings.class, "KineticMotionSettings", CODEC);
        Blocks.onReplaced((world, pos) -> {
            var saved = of(world);
            if (saved == null) return;
            saved.overrides.remove(pos);
            saved.panels.remove(pos);
        });
    }

    @Nullable
    @SuppressWarnings("deprecation")
    static MotionSettings of(World world) {
        if (type == null || !world.isInThread() || world.getChunkStore() == null) return null;
        var store = world.getChunkStore().getStore();
        return store == null || store.isShutdown() || store.isProcessing() ? null : store.getResource(type);
    }

    /** Apply both maps only after the entire move succeeded, allowing overlapping positions. */
    public static void relocate(World world, long[] from, long[] to) {
        var saved = of(world);
        if (saved == null || from.length != to.length) return;
        relocate(saved.overrides, from, to);
        relocate(saved.panels, from, to);
    }

    private static <T> void relocate(Long2ObjectOpenHashMap<T> map, long[] from, long[] to) {
        if (map.isEmpty()) return;
        var moved = new Long2ObjectOpenHashMap<T>();
        for (int i = 0; i < from.length; i++) {
            T value = map.remove(from[i]);
            if (value != null) moved.put(to[i], value);
        }
        for (long p : to) map.remove(p);
        map.putAll(moved);
    }

    private void read(String[] data) {
        overrides.clear();
        for (String row : data) {
            if (row == null || row.length() > 48) continue;
            String[] fields = row.split(",", -1);
            if (fields.length != 4) continue;
            try {
                long pos = Long.parseLong(fields[0]);
                int reach = Integer.parseInt(fields[1]);
                Faces faces = Faces.valueOf(fields[2]);
                if (reach < 0 || reach > 64 || !fields[3].equals("L") && !fields[3].equals("R")) continue;
                overrides.put(pos, new Setting(reach, faces, fields[3].equals("R")));
            } catch (IllegalArgumentException malformed) {
                // Ignore only this override.
            }
        }
    }

    private String[] write() {
        return overrides.long2ObjectEntrySet().stream().map(e -> {
            Setting s = e.getValue();
            return e.getLongKey() + "," + s.reach() + "," + s.faces() + "," + (s.radial() ? "R" : "L");
        }).sorted().toArray(String[]::new);
    }

    private void readPanels(String[] data) {
        panels.clear();
        for (String row : data) {
            if (row == null || row.length() > 64) continue;
            int comma = row.indexOf(',');
            if (comma < 1) continue;
            String name = row.substring(comma + 1);
            if (!MobileWorkshop.tool(name)) continue;
            try {
                panels.put(Long.parseLong(row.substring(0, comma)), name);
            } catch (NumberFormatException malformed) {
                // Skip just this control.
            }
        }
    }

    private String[] writePanels() {
        return panels.long2ObjectEntrySet().stream().map(e -> e.getLongKey() + "," + e.getValue())
            .sorted().toArray(String[]::new);
    }

    @Override public MotionSettings clone() {
        var copy = new MotionSettings();
        copy.overrides.putAll(overrides);
        copy.panels.putAll(panels);
        return copy;
    }
}
