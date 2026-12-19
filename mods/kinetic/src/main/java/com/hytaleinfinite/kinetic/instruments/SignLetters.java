package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.joml.Vector3d;

/** Reuse the tube alphabet on nearby signs. Unloaded or distant signs keep only their saved text. */
final class SignLetters {
    private static final float SCALE = .21f;
    private static final int RANGE = 12;

    private static final class Panel {
        final BlockProp[] letters = new BlockProp[WorkshopSign.WIDTH * WorkshopSign.ROWS];
        WorkshopSign written;
        int rotation;
        long last;

        int visible(World world) {
            int total = 0;
            for (var letter : letters) if (letter != null && letter.live(world) != null) total++;
            return total;
        }

        void remove(World world) {
            for (var letter : letters) if (letter != null) letter.remove(world);
        }
    }

    private final Long2ObjectOpenHashMap<Panel> panels = new Long2ObjectOpenHashMap<>();

    int visible(World world, long pos) {
        var panel = panels.get(pos);
        return panel == null ? 0 : panel.visible(world);
    }

    static boolean nearby(World world, int x, int y, int z, int range) {
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= range * range)
                return true;
        }
        return false;
    }

    void show(World world, long pos, WorkshopSign writing) {
        if (world.getTick() % 5 != 0 || writing == WorkshopSign.EMPTY) return;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!nearby(world, x, y, z, RANGE)) return;
        Panel panel = panels.computeIfAbsent(pos, unused -> new Panel());
        panel.last = world.getTick();
        var rotation = Blocks.rotation(world, x, y, z);
        if (panel.rotation == rotation.index() && panel.written != null && panel.written.lines().equals(writing.lines())
                && world.getTick() % 60 != 0) return;
        panel.rotation = rotation.index();
        panel.written = writing;
        var right = Blocks.rotate(rotation, 1, 0, 0);
        var up = Blocks.rotate(rotation, 0, 1, 0);
        var face = Blocks.rotate(rotation, 0, 0, 1);
        var tube = BlockType.getAssetMap().getAsset(Instruments.TUBE);
        for (int row = 0; row < WorkshopSign.ROWS; row++) {
            String line = DisplayText.clean(writing.lines().get(row));
            for (int col = 0; col < WorkshopSign.WIDTH; col++) {
                int index = row * WorkshopSign.WIDTH + col;
                String state = DisplayText.cell(line, col, WorkshopSign.WIDTH, 0);
                var prop = panel.letters[index];
                var type = state.equals(Blocks.DEFAULT_STATE) ? null : tube.getBlockForState(state);
                if (type == null || type.isUnknown()) {
                    if (prop != null) prop.remove(world);
                    panel.letters[index] = null;
                    continue;
                }
                if (prop == null) prop = panel.letters[index] = new BlockProp();
                double across = (col - (line.length() - 1) * .5) * 1.8 / 32;
                double height = (1.5 - row) * 4.25 / 32;
                double depth = -10.7 / 32;
                var center = new Vector3d(x + .5 + right.x * across + up.x * height + face.x * depth,
                    y + .5 + right.y * across + up.y * height + face.y * depth,
                    z + .5 + right.z * across + up.z * height + face.z * depth);
                if (!prop.move(world, type.getId(), panel.rotation, center, 0)) continue;
                var ref = prop.live(world);
                if (ref != null && ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType()) == null) {
                    ref.getStore().addComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(SCALE));
                }
            }
        }
    }

    void finish(World world) {
        if (world.getTick() % 5 != 0 || panels.isEmpty()) return;
        var it = panels.values().iterator();
        while (it.hasNext()) {
            var panel = it.next();
            if (panel.last == world.getTick()) continue;
            panel.remove(world);
            it.remove();
        }
    }
}
