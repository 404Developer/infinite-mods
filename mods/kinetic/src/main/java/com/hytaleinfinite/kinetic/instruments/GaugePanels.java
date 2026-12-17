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
    private final Long2ObjectOpenHashMap<Plate> panels = new Long2ObjectOpenHashMap<>();

    private static final class Plate {
        long last;
        final GaugeArrows arrows = new GaugeArrows();
        final Panel[] cells = new Panel[4];
        void remove(World world, int slot) {
            if (cells[slot] != null) cells[slot].clear(world);
            cells[slot] = null;
        }
    }

    private static final class Panel {
        boolean compact;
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

    public static int arrows(World world, int x, int y, int z) {
        var plate = Radio.spectrum(world).gauges.panels.get(BlockPos.pack(x, y, z));
        return plate == null ? 0 : plate.arrows.live(world);
    }

    public static String visible(World world, int x, int y, int z) {
        var displays = Radio.spectrum(world).gauges;
        var plate = displays.panels.get(BlockPos.pack(x, y, z));
        if (plate == null) return "";
        var out = new java.util.StringJoiner(" · ");
        for (var panel : plate.cells) {
            if (panel != null && panel.live(world)) out.add(panel.ink + " " + panel.line);
        }
        return displays.samples.shown(world, x, y, z).isEmpty() ? "" : out.toString();
    }

    public static void show(World world, long pos, StockMarket market) {
        if (world.getTick() % PERIOD != 0 || market.panelCount() == 1 && market.sample() == null) return;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!SignLetters.nearby(world, x, y, z, RANGE)) return;
        var displays = Radio.spectrum(world).gauges;
        var plate = displays.panels.computeIfAbsent(pos, unused -> new Plate());
        plate.last = world.getTick();
        plate.arrows.draw(world, pos, market);
        var items = new java.util.ArrayList<ItemDisplays.Shown>(4);
        for (int slot = 0; slot < 4; slot++) {
            if (slot >= market.panelCount() || market.panel(slot).sample() == null) {
                plate.remove(world, slot);
                continue;
            }
            if (plate.cells[slot] == null) plate.cells[slot] = new Panel();
            draw(world, x, y, z, plate.cells[slot], market.panel(slot), slot, market.panelCount() > 1, items);
        }
        displays.samples.show(world, pos, items.toArray(ItemDisplays.Shown[]::new));
    }

    private static void draw(World world, int x, int y, int z, Panel panel, StockMarket market, int slot, boolean compact,
                             java.util.List<ItemDisplays.Shown> items) {
        var pose = Blocks.rotation(world, x, y, z);
        String ink = market.current() >= market.target() ? "Green_Light" : market.pending() > 0 ? "Yellow" : "Red_Light";
        String line = (market.incomplete() ? "?" : market.current()) + "/" + market.target();
        var face = Blocks.rotate(pose, 0, 0, -1);
        var right = Blocks.rotate(pose, -1, 0, 0);
        var up = Blocks.rotate(pose, 0, 1, 0);
        var origin = new Vector3d(x + .5, y + .5, z + .5);
        double unit = compact ? .48 : 1;
        if (compact) {
            double along = slot % 2 == 0 ? -.22 : .22;
            double high = slot < 2 ? .20 : -.20;
            origin.add(along * right.x + high * up.x, along * right.y + high * up.y, along * right.z + high * up.z);
        }
        var at = new Vector3d(origin).add(-.18 * face.x - .09 * unit * up.x,
            -.18 * face.y - .09 * unit * up.y, -.18 * face.z - .09 * unit * up.z);
        float yaw = face.y == 0 ? (float) Math.atan2(-face.x, -face.z) : 0;
        items.add(new ItemDisplays.Shown(market.sample(), at, yaw, (float) (face.y * Math.PI / 2), (float) (.57 * unit)));
        if (pose.index() == panel.rotation && compact == panel.compact && panel.line.equals(line)
            && panel.ink.equals(ink) && panel.live(world)) return;
        panel.compact = compact;
        panel.clear(world);
        panel.rotation = pose.index();
        panel.ink = ink;
        panel.line = line;
        panel.letters = new BlockProp[line.length()];
        float scale = (float) unit * Math.min(.29f, 2.7f / line.length());
        var tube = BlockType.getAssetMap().getAsset(Instruments.TUBE);
        for (int i = 0; i < line.length(); i++) {
            String glyph = DisplayText.cell(line, i, line.length(), 0);
            var type = tube.getBlockForState(DisplayInk.state(ink, glyph));
            if (type == null || type.isUnknown()) continue;
            var prop = panel.letters[i] = new BlockProp();
            double offset = (i - (line.length() - 1) * .5) * .27 * scale;
            var center = new Vector3d(origin).add(-.255 * face.x + .195 * unit * up.x + offset * right.x,
                -.255 * face.y + .195 * unit * up.y + offset * right.y, -.255 * face.z + .195 * unit * up.z + offset * right.z);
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
            panel.arrows.trim(world, 0);
            for (int i = 0; i < 4; i++) panel.remove(world, i);
            iterator.remove();
            removed = true;
        }
        if (removed) displays.samples.keep(world, displays.panels.keySet().toLongArray());
    }
}
