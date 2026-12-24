package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.MountedTool;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** One full-size animated head. The carriage supplies all three axes, including the twist around the tool. */
final class WagonToolView {
    final String id;
    private final String model;
    private final boolean socket;
    private UUID uuid;

    WagonToolView(String id) {
        this.id = id;
        // The Up mesh is already centred, with the working end along the captured block's local +Y.
        model = "Kinetic_Mounted_" + id.substring("Kinetic_".length()) + "_Up";
        socket = MobileWorkshop.socket(id);
    }

    @Nullable
    Ref<EntityStore> live(World world) {
        var ref = uuid == null ? null : world.getEntityStore().getRefFromUUID(uuid);
        return ref != null && ref.isValid() ? ref : null;
    }

    void remove(World world) {
        var ref = live(world);
        if (ref != null) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        uuid = null;
    }

    String action(@Nullable MobileTool tool, long tick, boolean travelling) {
        String state = tool == null ? Blocks.DEFAULT_STATE : tool.animation(tick);
        if (!travelling) return state;
        // A sleeve must retract before the train leaves the stationary interface.
        if (socket) return Blocks.DEFAULT_STATE;
        return Blocks.DEFAULT_STATE.equals(state) ? "Moving" : state;
    }

    boolean update(World world, @Nullable MobileTool tool, boolean travelling, Vector3d center, Rotation3f turn) {
        var ref = live(world);
        if (ref == null) {
            ref = MountedTool.spawn(world.getEntityStore().getStore(), model, center, turn);
            if (ref == null || !ref.isValid()) return false;
            uuid = ref.getStore().getComponent(ref, UUIDComponent.getComponentType()).getUuid();
        }
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null || !MountedTool.pose(ref, action(tool, world.getTick(), travelling))) {
            remove(world);
            return false;
        }
        if (!transform.getPosition().equals(center)) transform.setPosition(center);
        if (!transform.getRotation().equals(turn)) transform.setRotation(turn);
        return true;
    }
}
