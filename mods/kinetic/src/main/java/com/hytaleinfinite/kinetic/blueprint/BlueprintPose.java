package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Placement belongs to this copy of the drawing. The surveyed blocks and library file stay untouched. */
record BlueprintPose(int turns, int mirror, @Nullable Vector3i anchor) {
    static final String ORIENTATION = "KineticOrientation";
    static final String ANCHOR = "KineticAnchor";
    static final String WORLD = "KineticAnchorWorld";

    static BlueprintPose read(World world, ItemStack sheet) {
        try {
            var pose = sheet.getFromMetadataOrNull(ORIENTATION, Codec.INTEGER);
            int value = pose == null || pose < 0 || pose > 15 ? 0 : pose;
            var pos = sheet.getFromMetadataOrNull(ANCHOR, Codec.LONG);
            boolean pinned = pos != null && world.getWorldConfig().getUuid().toString().equals(
                sheet.getFromMetadataOrNull(WORLD, Codec.STRING));
            return new BlueprintPose(value & 3, value >> 2,
                pinned ? new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) : null);
        } catch (RuntimeException invalid) {
            return new BlueprintPose(0, 0, null);
        }
    }

    @SuppressWarnings("deprecation")
    private ItemStack orientation(ItemStack sheet) {
        var result = sheet.withMetadata(ORIENTATION, Codec.INTEGER, turns | mirror << 2);
        if (anchor != null) return result;
        var data = result.getMetadata().clone();
        data.remove(ANCHOR);
        data.remove(WORLD);
        return result.withMetadata(data);
    }

    ItemStack write(World world, ItemStack sheet) {
        var result = orientation(sheet);
        return anchor == null ? result : result.withMetadata(ANCHOR, Codec.LONG,
            BlockPos.pack(anchor.x, anchor.y, anchor.z)).withMetadata(WORLD, Codec.STRING,
            world.getWorldConfig().getUuid().toString());
    }

    BlueprintPlan layout(BlueprintPlan plan) {
        return turns == 0 && mirror == 0 && plan.cells().stream().noneMatch(cell ->
            PlanBelts.marked(cell) || PlanDisplays.marked(cell) || PlanWires.SURFACE.equals(cell.item()))
            ? plan : plan.layout(turns, mirror, false);
    }

    @Nullable
    Vector3i target(World world, Ref<EntityStore> ref, BlueprintPlan layout) {
        if (anchor != null) return anchor;
        var aim = WorkshopAim.survey(world, ref, SurveyBox.reach());
        if (aim == null) return null;
        var hit = BlockHit.of(world, ref.getStore(), ref, aim);
        if (hit == null) return null;
        var normal = hit.face();
        var target = new Vector3i(aim).add(normal.dx, normal.dy, normal.dz);
        if (normal.dx < 0) target.x -= layout.width() - 1;
        if (normal.dy < 0) target.y -= layout.height() - 1;
        if (normal.dz < 0) target.z -= layout.depth() - 1;
        return target;
    }

    static boolean inRange(World world, Ref<EntityStore> ref, Vector3i at) {
        var eye = BlockHit.eye(ref.getStore(), ref);
        int reach = BlueprintStation.OFFSET;
        return eye != null && Math.abs(at.x - Math.floor(eye.x())) <= reach
            && Math.abs(at.y - Math.floor(eye.y())) <= reach && Math.abs(at.z - Math.floor(eye.z())) <= reach
            && BlueprintPlan.loaded(world, at.x, at.y, at.z);
    }
}
