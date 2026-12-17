package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import java.util.List;
import org.joml.Vector3i;

/** A mount takes the actual held tool. Placement listeners run before the item leaves the slot. */
final class MountedTool {
    private MountedTool() {}

    interface Attachment {
        boolean bind(World world, int x, int y, int z, ItemStack item);
    }

    static boolean place(WorkshopUse.Hand hand, Vector3i wall, String id, boolean posted, Attachment attach) {
        if (hand.context() != null) {
            hand.world().execute(() -> place(hand.detached(), wall, id, posted, attach));
            return true;
        }
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !hand.holding() || hand.item().getQuantity() != 1 || posted && !hand.crouch()
            || !wall.equals(WorkshopAim.find(world, ref, 6))) return false;
        var block = Blocks.type(world, wall.x, wall.y, wall.z);
        var hit = BlockHit.of(world, ref.getStore(), ref, wall);
        if (block == null || block.getMaterial() != BlockMaterial.Solid || hit == null
            || hit.x() == 0 && hit.y() == 0 && hit.z() == 0) return hand.fail("blocked");
        var face = hit.face();
        var target = new Vector3i(wall).add(face.dx, face.dy, face.dz);
        long key = BlockPos.pack(target.x, target.y, target.z);
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !BlockMotion.clear(world, key))
            return hand.fail("blocked");
        var r = posted ? PostedClipboard.rotation(face) : RotationTuple.NONE;
        var unit = new ItemStack(id);
        var place = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(target), r);
        LiveMirror.generated(ref, place);
        if (place.isCancelled() || !target.equals(place.getTargetBlock()) || !r.equals(place.getRotation())
            || !unit.equals(place.getItemInHand()) || !hand.holding() || !wall.equals(WorkshopAim.find(world, ref, 6))
            || block != Blocks.type(world, wall.x, wall.y, wall.z) || !BlockMotion.clear(world, key))
            return hand.fail("blocked");
        if (!hand.replace(ItemStack.EMPTY)) return false;
        boolean attached = false;
        try {
            if (!BlockMotion.clear(world, key) || !Blocks.place(world, target.x, target.y, target.z, id, r))
                return hand.fail("blocked");
            attached = attach.bind(world, target.x, target.y, target.z, hand.item());
            if (!attached) {
                Blocks.place(world, target.x, target.y, target.z, "air", Direction.UP);
                return hand.fail("blocked");
            }
            if (id.startsWith(PlacedParcel.PREFIX)) hand.feedback(target, "Clipboard", null, .5);
            else hand.feedback(target, posted ? "Clipboard" : "Air_Fill", posted ? "Mark" : "Air", .6);
            return true;
        } finally {
            if (!attached && ContainerPort.of(hand.bar()).insert(hand.item(), false) == 0)
                DroppedItems.scatter(world, target.x, target.y, target.z, List.of(hand.item()));
        }
    }
}
