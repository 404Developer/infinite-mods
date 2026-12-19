package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticText;
import java.util.List;

/** Compact, bounded brush settings travel with each staff. */
record LandscapeBrush(int shape, int action, int pattern, int x, int y, int z, int radius, int position) {
    static final List<String> SHAPES = List.of("landscape.box", "landscape.sphere", "landscape.cylinder",
        "landscape.surface", "landscape.cluster");
    static final List<String> ACTIONS = List.of("landscape.fill", "landscape.place", "blueprint.replace", "desk.clear",
        "landscape.overlay", "landscape.flatten");
    static final List<String> PATTERNS = List.of("landscape.solid", "landscape.checksA", "landscape.checksB", "25%", "50%", "75%");
    static final List<String> POSITIONS = List.of("threshold.auto", "landscape.merged", "landscape.attached", "landscape.inserted");
    static final int AUTO = 0, MERGED = 1, ATTACHED = 2, INSERTED = 3;
    static final int BOX = 0, SPHERE = 1, CYLINDER = 2, SURFACE = 3, CLUSTER = 4;
    static final int FILL = 0, PLACE = 1, REPLACE = 2, CLEAR = 3, OVERLAY = 4, FLATTEN = 5;
    static final LandscapeBrush DEFAULT = new LandscapeBrush(BOX, FILL, 0, 3, 3, 3, 2, AUTO);

    static LandscapeBrush read(ItemStack tool) {
        try {
            // Decode all settings together. Discard the whole brush if any part is invalid.
            Integer data = tool.getFromMetadataOrNull("LandscapeBrush", Codec.INTEGER);
            if (data == null || data >>> 30 != 0) return DEFAULT;
            int shape = data & 7, action = data >> 3 & 7, pattern = data >> 6 & 7, radius = data >> 24 & 15;
            if (shape >= SHAPES.size() || action >= ACTIONS.size() || pattern >= PATTERNS.size()
                || radius < 1 || radius > 10) return DEFAULT;
            return new LandscapeBrush(shape, action, pattern, (data >> 9 & 31) + 1,
                (data >> 14 & 31) + 1, (data >> 19 & 31) + 1, radius, data >>> 28);
        } catch (RuntimeException ignored) {
            return DEFAULT;
        }
    }

    ItemStack write(ItemStack tool) {
        int data = shape | action << 3 | pattern << 6 | (x - 1) << 9 | (y - 1) << 14 | (z - 1) << 19 | radius << 24 | position << 28;
        var display = new ItemDisplayMetadata(tool.getItem().getTranslationMessage(),
            Message.join(key(SHAPES.get(shape)), Message.raw("  " + size() + "  ·  "), key(ACTIONS.get(action)),
                Message.raw("  ·  "), pattern < 3 ? key(PATTERNS.get(pattern)) : Message.raw(PATTERNS.get(pattern)),
                connected() || position == AUTO ? Message.raw("") : Message.join(Message.raw("  ·  "), key(POSITIONS.get(position))),
                Message.raw("\n"), tool.getItem().getDescriptionTranslationMessage()));
        return tool.withMetadata("LandscapeBrush", Codec.INTEGER, data).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    private static Message key(String id) { return Message.translation("kinetic.customUI." + id); }

    private String size() {
        return shape == BOX ? x + " × " + y + " × " + z : "r " + radius + (shape == CYLINDER ? " × " + y : "");
    }

    String label(KineticText text) {
        return text.ui(SHAPES.get(shape)) + "  " + size() + "  ·  " + text.ui(ACTIONS.get(action))
            + "  ·  " + (pattern < 3 ? text.ui(PATTERNS.get(pattern)) : PATTERNS.get(pattern))
            + (connected() || position == AUTO ? "" : "  ·  " + text.ui(POSITIONS.get(position)));
    }

    boolean connected() { return shape == SURFACE || shape == CLUSTER; }
    int width() { return shape == BOX ? x : 2 * radius + 1; }
    int depth() { return shape == BOX ? z : width(); }
    int height() { return shape == BOX || shape == CYLINDER ? y : width(); }

    /** Old brushes use Auto. Place starts outside the face and other actions straddle the target. */
    private int low(int normal, int size) {
        if (normal == 0) return -size / 2;
        if (position == ATTACHED || position == AUTO && action == PLACE) return normal > 0 ? 1 : -size;
        if (position == INSERTED) return normal > 0 ? 1 - size : 0;
        return -size / 2;
    }

    long cell(long anchor, Direction face, int index) {
        int dx = index % width() + low(face.dx, width());
        int dy = index / (width() * depth()) + low(face.dy, height());
        int dz = index / width() % depth() + low(face.dz, depth());
        return BlockPos.offset(anchor, dx, dy, dz);
    }

    boolean inside(long anchor, Direction face, long pos) {
        if (shape == BOX) return true;
        int dx = BlockPos.x(pos) - BlockPos.x(anchor);
        int dy = BlockPos.y(pos) - BlockPos.y(anchor);
        int dz = BlockPos.z(pos) - BlockPos.z(anchor);
        if (!connected()) {
            dx -= low(face.dx, width()) + radius;
            dy -= low(face.dy, height()) + height() / 2;
            dz -= low(face.dz, depth()) + radius;
        }
        return dx * dx + dz * dz + (shape == CYLINDER ? 0 : dy * dy) <= radius * radius;
    }

    boolean paint(long pos, long seed) {
        if (pattern == 0) return true;
        if (pattern <= 2) return ((BlockPos.x(pos) ^ BlockPos.y(pos) ^ BlockPos.z(pos)) & 1) == pattern - 1;
        // Mix all three coordinates so adjacent cells and successive strokes do not form stripes.
        long bits = pos ^ seed;
        bits = (bits ^ bits >>> 30) * 0xbf58476d1ce4e5b9L;
        bits = (bits ^ bits >>> 27) * 0x94d049bb133111ebL;
        return (bits >>> 62) < pattern - 2;
    }
}
