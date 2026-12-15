package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.model.BlockyModelBoundsParser;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemDisplays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.joml.Vector3d;

/** The space available to one pile of display items on the steel tray. */
enum DepotPile {
    // The lip starts 14 texels from centre. Side piles sit 10 texels out, leaving one
    // texel clear on either side. The smaller middle also fits between the post collars.
    OPEN(13, 1), MIDDLE(6, 1), SIDE(3, .75);

    /** Leave half a texel below the first face, including sprites drawn right at their origin. */
    private static final double CLEARANCE = .5 / 32;
    private static final double HEIGHT = 24.0 / 32;
    private static final double SHIFT = 1.0 / 32;
    private static final float TURN = .25f;
    private static final double TURNED_WIDTH = Math.cos(TURN) + Math.sin(TURN);

    /** Half-width about the origin, lowest face and total height in model blocks. */
    private record Bounds(double radius, double bottom, double height) {}

    private static final Bounds CUBE = new Bounds(.5, 0, 1);
    private static final Bounds SPRITE = new Bounds(.5, 0, .125);
    private static final Bounds UNKNOWN = new Bounds(0, 0, 0);
    private static final Map<String, Bounds> MODELS = new ConcurrentHashMap<>();

    private final double radius;
    private final double maxScale;

    DepotPile(int texels, double maxScale) {
        this.radius = texels / 32.0;
        this.maxScale = maxScale;
    }

    void show(ItemDisplays.Shown[] look, int slot, ItemStack stack, int quantity, Vector3d surface) {
        var item = stack.getItem();
        String model = item.getModel();
        Bounds bounds = model == null ? UNKNOWN : MODELS.computeIfAbsent(model, DepotPile::bounds);
        if (bounds == UNKNOWN) {
            bounds = item.hasBlockType() ? CUBE : SPRITE;
        }
        int count = Math.min(quantity, ItemDisplays.PILE);
        // Stationary items draw at half model size. Fit even the turned upper layers inside
        // this pile's square, and shrink tall stacks instead of sinking one into the next.
        float modelScale = item.getScale();
        double size = modelScale > 0 && Float.isFinite(modelScale) ? .5 * modelScale : .5;
        double reach = bounds.radius * size;
        if (count > 1) {
            reach = reach * TURNED_WIDTH + SHIFT;
        }
        double height = Math.max(bounds.height * size, CLEARANCE);
        float scale = (float) Math.min(maxScale, Math.min(radius / reach, HEIGHT / (height * count)));
        double bottom = CLEARANCE - bounds.bottom * size * scale;
        double spacing = height * scale + CLEARANCE / 2;
        for (int i = 0; i < count; i++) {
            int side = i == 0 ? 0 : i == 1 ? 1 : -1;
            var at = new Vector3d(surface).add(side * SHIFT * scale, bottom + i * spacing, 0);
            look[slot * ItemDisplays.PILE + i] = new ItemDisplays.Shown(stack, at, side * TURN, scale);
        }
    }

    private static Bounds bounds(String model) {
        try {
            Box box = BlockyModelBoundsParser.computeBounds(model);
            if (box != null && box.min.isFinite() && box.max.isFinite()
                    && box.max.x >= box.min.x && box.max.y >= box.min.y && box.max.z >= box.min.z) {
                double x = Math.max(Math.abs(box.min.x), Math.abs(box.max.x));
                double z = Math.max(Math.abs(box.min.z), Math.abs(box.max.z));
                if (Math.max(x, z) > 0) {
                    return new Bounds(Math.max(x, z), box.min.y, box.max.y - box.min.y);
                }
            }
        } catch (RuntimeException ignored) {
            // Fall back once per missing model, just as for quads without box bounds.
        }
        return UNKNOWN;
    }
}
