package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.Arrays;
import org.joml.Vector3d;

/** One prop per carried block, kept in assembly order across changes of rail cell or direction. */
final class WagonBodyView {
    final BlockProp[] parts;
    private final Vector3d[] offsets;
    private final boolean[] seats;
    private final int[] rotations;
    private final Rotation3f[] orientations = new Rotation3f[RotationTuple.VALUES.length];
    private final Vector3d center = new Vector3d();
    WagonBody body;
    private WagonPose pose;
    boolean seen;

    WagonBodyView(int size) {
        parts = new BlockProp[size];
        Arrays.setAll(parts, i -> new BlockProp());
        offsets = new Vector3d[size];
        Arrays.setAll(offsets, i -> new Vector3d());
        seats = new boolean[size];
        rotations = new int[size];
    }

    /** A placed chair faces local +Z. Its moving entity uses the same front as a fitted chair. */
    private static int visualRotation(int rotation, boolean seat) {
        if (!seat || RailSeat.FRONT == Direction.SOUTH) return rotation;
        RotationTuple part = RotationTuple.get(rotation);
        // Apply the half turn in the chair's own basis before the carriage pitch and yaw.
        return RotationTuple.of(part.yaw().add(Rotation.ofDegrees(180)),
            part.pitch().toInverse(), part.roll().toInverse()).index();
    }

    private void layout(WagonBody next, WagonPose at) {
        var blocks = next.parts();
        // Rotate the three axes once per carriage and reuse the offsets through each bend.
        var basis = new WagonPose(0, 0, 0, at.dx(), at.dz(), at.pitch());
        var x = basis.center(1, 0, 0, next.forward());
        var y = basis.center(0, 1, 0, next.forward());
        var z = basis.center(0, 0, 1, next.forward());
        Arrays.fill(orientations, null);
        for (int i = 0; i < parts.length; i++) {
            var block = blocks.get(i);
            if (body != next) {
                seats[i] = RailRiders.isSeat(block.id());
                rotations[i] = visualRotation(block.rotation(), seats[i]);
            }
            int rotation = rotations[i];
            if (orientations[rotation] == null) {
                orientations[rotation] = at.rotation(next.forward(), RotationTuple.get(rotation));
            }
            offsets[i].set(x).mul(block.dx()).fma(block.dy(), y).fma(block.dz(), z);
        }
        body = next;
    }

    boolean update(World world, Long2ByteOpenHashMap sections, Wagon wagon, WagonPose at) {
        boolean rebuilt = body != wagon.body;
        boolean moved = rebuilt || !at.equals(pose);
        // Moving on a straight needs only a translation, even for a full 2,048-block carriage.
        if (rebuilt || pose == null || pose.dx() != at.dx() || pose.dz() != at.dz() || pose.pitch() != at.pitch()) {
            layout(wagon.body, at);
        }
        // An interrupted update must retry all transforms even if the train has since stopped.
        pose = null;
        var blocks = body.parts();
        boolean visible = false;
        for (int i = 0; i < parts.length; i++) {
            var prop = parts[i];
            center.set(offsets[i]).add(at.x(), at.y(), at.z());
            if (!WagonDisplays.loaded(world, center, sections)) {
                // Only the part beyond a loaded edge goes away. The rest keep their entity IDs.
                prop.remove(world);
                continue;
            }
            if (!moved && !seats[i] && prop.live(world) != null) {
                visible = true;
                continue;
            }
            var block = blocks.get(i);
            String id = seats[i] ? RailRiders.visual(world, wagon, block) : block.id();
            if (!move(world, prop, id, center, orientations[rotations[i]])) continue;
            if (seats[i]) RailSeatTargets.attach(world, wagon, block, prop);
            visible = true;
        }
        pose = at;
        return visible;
    }

    /** BlockProp handles spawning and physics. Keep the full transform on a slope, including roll. */
    static boolean move(World world, BlockProp prop, String id, Vector3d center, Rotation3f turn) {
        var ref = prop.live(world);
        var model = ref == null ? null : ref.getStore().getComponent(ref, BlockEntity.getComponentType());
        if (model == null || !id.equals(model.getBlockTypeKey())) {
            if (!prop.move(world, id, RotationTuple.NONE_INDEX, center, turn.yaw())) return false;
            ref = prop.live(world);
        }
        var transform = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            prop.remove(world);
            return false;
        }
        if (!transform.getPosition().equals(center)) transform.setPosition(center);
        if (!transform.getRotation().equals(turn)) transform.setRotation(turn);
        return true;
    }

    void remove(World world) {
        for (var part : parts) part.remove(world);
    }
}
