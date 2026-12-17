package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.joml.Vector3d;

/** Nearby readouts share the tube alphabet. Nothing here is saved or available to item ports. */
public final class GaugePanels {
    private static final int RANGE = 12;
    private static final int PERIOD = 5;
    private final ItemDisplays samples = new ItemDisplays();
    private final Long2ObjectOpenHashMap<Panel> panels = new Long2ObjectOpenHashMap<>();

    private static final class Panel {
        long last;
        int rotation;
        String ink = "";
        String line = "";
        BlockProp[] letters = new BlockProp[0];

        void clear(World world) {
            for (BlockProp letter : letters) if (letter != null) letter.remove(world);
        }

        boolean live(World world) {
            for (BlockProp letter : letters) if (letter == null || letter.live(world) == null) return false;
            return true;
        }
    }

    public static String visible(World world, int x, int y, int z) {
        var displays = Radio.spectrum(world).gauges;
        Panel panel = displays.panels.get(BlockPos.pack(x, y, z));
        return panel == null || !panel.live(world) || displays.samples.shown(world, x, y, z).isEmpty()
            ? "" : panel.ink + " " + panel.line;
    }

    public static void show(World world, long pos, StockMarket market) {
        if (world.getTick() % PERIOD != 0 || market.sample() == null) return;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!SignLetters.nearby(world, x, y, z, RANGE)) return;
        var displays = Radio.spectrum(world).gauges;
        var panel = displays.panels.computeIfAbsent(pos, unused -> new Panel());
        panel.last = world.getTick();
        var pose = Blocks.rotation(world, x, y, z);
        String ink = market.current() >= market.target() ? "Green_Light" : market.pending() > 0 ? "Yellow" : "Red_Light";
        String line = (market.incomplete() ? "?" : market.current()) + "/" + market.target();
        var face = Blocks.rotate(pose, 0, 0, -1);
        var right = Blocks.rotate(pose, -1, 0, 0);
        var up = Blocks.rotate(pose, 0, 1, 0);
        var origin = new Vector3d(x + .5, y + .5, z + .5);
        var at = new Vector3d(origin).add(-.18 * face.x - .09 * up.x, -.18 * face.y - .09 * up.y, -.18 * face.z - .09 * up.z);
        float yaw = face.y == 0 ? (float) Math.atan2(-face.x, -face.z) : 0;
        displays.samples.show(world, pos, new ItemDisplays.Shown(market.sample(), at, yaw, (float) (face.y * Math.PI / 2), .57f));
        if (pose.index() == panel.rotation && panel.line.equals(line) && panel.ink.equals(ink) && panel.live(world)) return;
        panel.clear(world);
        panel.rotation = pose.index();
        panel.ink = ink;
        panel.line = line;
        panel.letters = new BlockProp[line.length()];
        float scale = Math.min(.29f, 2.7f / line.length());
        var tube = BlockType.getAssetMap().getAsset(Instruments.TUBE);
        for (int i = 0; i < line.length(); i++) {
            String glyph = DisplayText.cell(line, i, line.length(), 0);
            var type = tube.getBlockForState(DisplayInk.state(ink, glyph));
            if (type == null || type.isUnknown()) continue;
            var prop = panel.letters[i] = new BlockProp();
            double offset = (i - (line.length() - 1) * .5) * .27 * scale;
            var center = new Vector3d(origin).add(-.255 * face.x + .195 * up.x + offset * right.x,
                -.255 * face.y + .195 * up.y + offset * right.y, -.255 * face.z + .195 * up.z + offset * right.z);
            if (!prop.move(world, type.getId(), pose.index(), center, 0)) continue;
            var ref = prop.live(world);
            if (ref != null) ref.getStore().addComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
        }
    }

    public static void finish(World world) {
        if (world.getTick() % PERIOD != 0) return;
        var displays = Radio.spectrum(world).gauges;
        if (displays.panels.isEmpty()) return;
        var iterator = displays.panels.values().iterator();
        boolean removed = false;
        while (iterator.hasNext()) {
            var panel = iterator.next();
            if (panel.last == world.getTick()) continue;
            panel.clear(world);
            iterator.remove();
            removed = true;
        }
        if (removed) displays.samples.keep(world, displays.panels.keySet().toLongArray());
    }
}
