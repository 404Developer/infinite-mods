package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Single-cell edits made from the player's own stock, shared by the extension grip and live mirrors. */
public final class BuilderEdits {
    private BuilderEdits() {}

    private static boolean clear(World world, Vector3i at) {
        return world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            && BlueprintPlan.loaded(world, at.x, at.y, at.z)
            && BlockMotion.clear(world, BlockPos.pack(at.x, at.y, at.z));
    }

    public static boolean place(World world, PlayerRef player, Vector3i target, RotationTuple rotation,
                                ItemContainer bag, short slot, boolean grip, BooleanSupplier authorised) {
        if (!world.isInThread() || slot < 0 || slot >= bag.getCapacity() || !authorised.getAsBoolean()) return false;
        var stack = bag.getItemStack(slot);
        var ref = BlueprintPreview.nearby(world, player, target.x, target.y, target.z, grip ? 12 : 24);
        if (ref == null || !BlueprintStation.supply(stack) || !clear(world, target)
                || !BlueprintMaterials.supported(world, BlockPos.pack(target.x, target.y, target.z), stack.getItemId(), rotation)) return false;

        var unit = stack.withQuantity(1);
        var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(target), rotation);
        if (grip) ref.getStore().invoke(ref, event);
        else LiveMirror.generated(ref, event);
        if (event.isCancelled() || !target.equals(event.getTargetBlock()) || !rotation.equals(event.getRotation())
                || !ref.equals(BlueprintPreview.nearby(world, player, target.x, target.y, target.z, grip ? 12 : 24))
                || !authorised.getAsBoolean() || !clear(world, target) || !stack.equals(bag.getItemStack(slot))
                || !bag.removeItemStackFromSlot(slot, stack, 1, true, true).succeeded()) return false;

        boolean placed = false;
        boolean attempted = false;
        try {
            if (!authorised.getAsBoolean() || !clear(world, target)
                    || !BlueprintMaterials.supported(world, BlockPos.pack(target.x, target.y, target.z), stack.getItemId(), rotation)) return false;
            attempted = true;
            placed = Blocks.place(world, target.x, target.y, target.z, stack.getItemId(), rotation);
            return placed;
        } finally {
            var type = placed ? null : Blocks.withoutState(Blocks.type(world, target.x, target.y, target.z));
            if (!placed && (!attempted || type == null || !stack.getItemId().equals(type.getId()))
                    && ContainerPort.of(bag).insert(unit, false) == 0) {
                DroppedItems.scatter(world, target.x, target.y, target.z, List.of(unit));
            }
        }
    }
}
