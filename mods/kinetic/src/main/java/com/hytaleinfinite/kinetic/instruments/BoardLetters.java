package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.instruments.Instruments.Station;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.joml.Vector3d;

/** Nearby lettering for custom board layouts. Ordinary boards use the native split flap alone. */
final class BoardLetters {
    private static final class Panel {
        final BlockProp[] props = new BlockProp[8];
        final String[] states = new String[8];
        long tick;
        int rotation;
        int columns;

        void clear(int slot, World world) {
            if (props[slot] != null) props[slot].remove(world);
            states[slot] = null;
        }

        void remove(World world) {
            for (int i = 0; i < props.length; i++) clear(i, world);
        }
    }

    private final Long2ObjectOpenHashMap<Panel> panels = new Long2ObjectOpenHashMap<>();

    boolean show(World world, Station at, String value) {
        if (Blocks.DEFAULT_STATE.equals(value)) return false;
        if (value.startsWith("Value")) {
            return draw(world, at, new String[]{"Glyph" + value.charAt(5), "Glyph" + value.charAt(6)}, 2);
        }
        return draw(world, at, new String[]{value}, 1);
    }

    boolean compact(World world, Station at, String[] glyphs) {
        return draw(world, at, glyphs, 4);
    }

    private boolean draw(World world, Station at, String[] glyphs, int columns) {
        long pos = at.pos();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!SignLetters.nearby(world, x, y, z, 24)) return false;
        var panel = panels.computeIfAbsent(pos, unused -> new Panel());
        int rotation = Blocks.rotation(world, x, y, z).index();
        if (rotation != panel.rotation || columns != panel.columns) {
            panel.remove(world);
            panel.columns = columns;
            panel.rotation = rotation;
        }
        panel.tick = world.getTick();
        var face = at.front();
        var sign = at.device();
        for (int i = 0; i < glyphs.length; i++) {
            String glyph = glyphs[i];
            if (Blocks.DEFAULT_STATE.equals(glyph)) {
                panel.clear(i, world);
                continue;
            }
            boolean lower = i >= columns;
            String ink = lower ? sign.lowerInk : sign.ink;
            String state = DisplayInk.state(ink.isEmpty() ? "Cyan_Light" : ink, glyph);
            String base = (lower ? sign.lowerGlow : sign.glowing) ? Instruments.TUBE : Instruments.BOARD;
            var prop = panel.props[i];
            if (prop == null) prop = panel.props[i] = new BlockProp();
            String key = base + state;
            if (key.equals(panel.states[i]) && prop.live(world) != null) continue;
            var type = BlockType.getAssetMap().getAsset(base).getBlockForState(state);
            if (type == null || type.isUnknown()) {
                panel.clear(i, world);
                continue;
            }
            double across = (i % columns - (columns - 1) * .5) * (columns == 4 ? 7.6 : 15) / 32;
            double height = columns == 4 ? (lower ? -5.2 : 5.2) / 32 : 0;
            double forward = columns == 4 ? 15.42 / 32 : 15.75 / 32;
            var center = new Vector3d(x + .5 + face.dx * forward + face.dz * across,
                y + .5 + height, z + .5 + face.dz * forward - face.dx * across);
            if (!prop.move(world, type.getId(), rotation, center, 0)) continue;
            var ref = prop.live(world);
            if (ref != null && ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType()) == null) {
                ref.getStore().addComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(columns == 4 ? .61f : 1.2f));
            }
            panel.states[i] = key;
        }
        return true;
    }

    int visible(World world, long pos, boolean glowing) {
        var panel = panels.get(pos);
        if (panel == null) return 0;
        int count = 0;
        for (int i = 0; i < panel.states.length; i++) {
            if (panel.states[i] != null && panel.states[i].startsWith(glowing ? Instruments.TUBE : Instruments.BOARD)
                && panel.props[i].live(world) != null) count++;
        }
        return count;
    }

    void finish(World world) {
        var iterator = panels.values().iterator();
        while (iterator.hasNext()) {
            var panel = iterator.next();
            if (panel.tick == world.getTick()) continue;
            panel.remove(world);
            iterator.remove();
        }
    }
}
