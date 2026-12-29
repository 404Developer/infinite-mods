package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Physical positions, hit selection and the on-screen front numbers use the same model-space order. */
final class Fronts {
    private Fronts() {}

    static int aimed(PlayerRef player, Vector3i pos, Wall wall) {
        int n = wall.root.spec().compartments();
        var ref = player.getReference();
        if (n < 2 || ref == null || !ref.isValid()) return 0;
        var hit = BlockHit.of(wall.world, ref.getStore(), ref, pos);
        var rotation = Blocks.rotation(wall.world, pos.x, pos.y, pos.z);
        if (hit == null || hit.face() != Direction.SOUTH.toWorld(rotation)) return 0;
        var left = Direction.EAST.toWorld(rotation);
        int column = hit.x() * left.dx + hit.z() * left.dz < 0 ? 1 : 0;
        return hit.y() < 0 && n >= 3 ? Math.min(n - 1, column + 2) : column;
    }

    static void show(ItemDisplays labels, World world, long pos, Cabinet drawer) {
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        var front = Direction.SOUTH.toWorld(rotation);
        var stock = Channels.stock(drawer);
        long stamp = 31 * drawer.revision() + (stock == null ? -1 : stock.revision());
        if (drawer.labelRevision == stamp && drawer.labelFace == front) return;
        drawer.labelRevision = stamp;
        if (stock == null) {
            labels.show(world, pos);
            return;
        }
        drawer.labelFace = front;
        if (!drawer.drawer()) {
            var plan = drawer.plan();
            if (!drawer.links().hidden(2) && plan != null && plan.display >= 0) {
                var item = drawer.items().getItemStack((short) plan.display);
                if (com.hypixel.hytale.server.core.inventory.ItemStack.isEmpty(item)) item = plan.sample(plan.display);
                if (item != null && item.isValid()) {
                    var at = new Vector3d(x(pos) + .5 + front.dx * .55, y(pos) + .41 + front.dy * .55,
                        z(pos) + .5 + front.dz * .55);
                    float yaw = (float) (Math.atan2(-front.dx, -front.dz) + plan.turn * Math.PI * .5);
                    labels.show(world, pos, new ItemDisplays.Shown(item.withQuantity(1), at, yaw, .53f));
                    return;
                }
            }
            labels.show(world, pos);
            return;
        }
        var left = Direction.EAST.toWorld(rotation);
        int n = drawer.spec().compartments();
        var shown = new ArrayList<ItemDisplays.Shown>(n);
        for (int i = 0; i < n; i++) {
            var sample = stock.sample(i);
            if (drawer.hidden(i) || sample == null || !sample.isValid()) continue;
            double across = n == 1 || n == 3 && i == 2 ? 0 : (i % 2 == 0 ? 7 : -7) / 32d;
            double up = n < 3 ? .41 : (i < 2 ? 22 : 8) / 32d;
            var at = new Vector3d(x(pos) + .5 + front.dx * .54 + left.dx * across, y(pos) + up,
                z(pos) + .5 + front.dz * .54 + left.dz * across);
            float yaw = (float) Math.atan2(-front.dx, -front.dz);
            float scale = (n == 1 ? .68f : .32f) * (stock.count(i) == 0 ? .65f : 1f);
            shown.add(new ItemDisplays.Shown(sample, at, yaw, scale));
        }
        labels.show(world, pos, shown.toArray(ItemDisplays.Shown[]::new));
    }
}
