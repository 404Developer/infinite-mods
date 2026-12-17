package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import java.util.ArrayList;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Short, non-colliding brass strips on the common mounting plane. Reuse the same props each frame. */
final class GaugeArrows {
    private static final class Strip {
        final BlockProp prop = new BlockProp();
        float scale;
    }

    private final ArrayList<Strip> strips = new ArrayList<>();
    private int used;
    private int arrows;

    int live(World world) {
        for (var strip : strips) if (strip.prop.live(world) == null) return 0;
        return arrows;
    }

    void trim(World world, int keep) {
        while (strips.size() > keep) strips.removeLast().prop.remove(world);
    }

    void draw(World world, long pos, StockMarket plate) {
        used = arrows = 0;
        for (int slot = 0; slot < plate.panelCount(); slot++) {
            var product = plate.panel(slot);
            if (!product.ordersRecipes()) continue;
            for (var route : product.routes()) {
                var source = route.source(world, pos, product);
                if (source == null) continue;
                var from = route.block(world);
                var origin = StockMarket.at(world, x(from), y(from), z(from));
                if (origin == null || origin.indexOf(source) < 0) continue;
                var basis = new Basis(world, pos);
                var a = basis.center(from, origin, origin.indexOf(source));
                var b = basis.center(pos, plate, slot);
                var corner = new Vector3d(a);
                var delta = new Vector3d(b).sub(a);
                if (route.style() == 1) corner.fma(delta.dot(basis.right), basis.right);
                if (route.style() == 2) corner.fma(delta.dot(basis.up), basis.up);
                double start = origin.panelCount() > 1 ? .14 : .32;
                double end = plate.panelCount() > 1 ? .14 : .32;
                if (corner.distance(a) <= start || corner.distance(b) <= end) {
                    connect(world, basis, a, b, start, end);
                } else {
                    connect(world, basis, a, corner, start, 0);
                    connect(world, basis, corner, b, 0, end);
                }
            }
        }
        trim(world, used);
    }

    private static final class Basis {
        final RotationTuple pose;
        final Direction face;
        final Vector3d right;
        final Vector3d up;

        Basis(World world, long pos) {
            pose = Blocks.rotation(world, x(pos), y(pos), z(pos));
            face = Direction.of(Blocks.rotate(pose, 0, 0, -1));
            right = new Vector3d(Blocks.rotate(pose, -1, 0, 0));
            up = new Vector3d(Blocks.rotate(pose, 0, 1, 0));
        }

        Vector3d center(long pos, StockMarket plate, int slot) {
            var center = new Vector3d(x(pos) + .5 - .20 * face.dx, y(pos) + .5 - .20 * face.dy, z(pos) + .5 - .20 * face.dz);
            if (plate.panelCount() > 1) center.fma(slot % 2 == 0 ? -.22 : .22, right).fma(slot < 2 ? .20 : -.20, up);
            return center;
        }
    }

    private void connect(World world, Basis basis, Vector3d a, Vector3d b, double start, double end) {
        var dir = new Vector3d(b).sub(a);
        double length = dir.length() - start - end;
        if (length < .01) return;
        dir.normalize();
        var first = new Vector3d(a).fma(start, dir);
        var last = new Vector3d(b).fma(-end, dir);
        var section = length < .30 ? "Tip" : "Trace";
        int count = (int) Math.ceil(length / 1.6);
        for (int i = 0; i < count; i++) {
            strip(world, basis, section, new Vector3d(first).lerp(last, (i + .5) / count), dir, length / count);
        }
        if (end <= 0) return;
        arrows++;
        double size = Math.min(.18, length * .65);
        for (int sign : new int[]{-1, 1}) {
            var wing = new Vector3d(dir).rotateAxis(sign * .61, basis.face.dx, basis.face.dy, basis.face.dz);
            strip(world, basis, "Tip", new Vector3d(last).fma(-size * .5, wing), wing, size);
        }
    }

    private void strip(World world, Basis basis, String name, Vector3d center, Vector3d dir, double length) {
        var type = BlockType.getAssetMap().getAsset("Kinetic_Factory_Gauge").getBlockForState(name);
        if (type == null || type.isUnknown()) return;
        if (used == strips.size()) strips.add(new Strip());
        Strip strip = strips.get(used++);
        var old = strip.prop.live(world);
        double angle = Math.atan2(dir.dot(basis.up), dir.dot(basis.right));
        if (!strip.prop.move(world, type.getId(), basis.pose.index(), center, angle, basis.face)) return;
        float scale = (float) ("Tip".equals(name) ? length * 32 / 6 : length);
        var ref = strip.prop.live(world);
        if (ref != null && (scale != strip.scale || !ref.equals(old))) {
            ref.getStore().putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
            strip.scale = scale;
        }
    }
}
