package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.PlacementSupport;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Single-item building checks shared by deployers, extension grips and live mirrors. */
public final class BuilderEdits {
    private BuilderEdits() {}

    /** Live construction spends an actual plain item and fires a placement event for each copy.
     * It does not need to serialize the block's state, inventory, seat or machine settings. */
    static boolean material(String id) {
        if (com.hytaleinfinite.kinetic.workshop.PostedClipboard.ID.equals(id)) return false;
        if (BlueprintMaterials.printable(id)) return true;
        if (id == null || id.length() > 128) return false;
        var item = Item.getAssetMap().getAsset(id);
        if (item == null || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())
                || item.getCategories() == null || item.getCategories().length == 0) return false;
        var block = BlockType.getAssetMap().getAsset(id);
        if (block == null || block.isUnknown() || block.isState() || !id.equals(block.getId())
                || block.getMaterial() != BlockMaterial.Solid || block.getFarming() != null
                || block.getExplosionConfig() != null || block.getDamageToEntities() > 0
                || block.getFallingBlockSettings() != null || BlockBreaking.hardness(block) < 0) return false;
        return Footprint.live(block, RotationTuple.NONE) != null;
    }

    public static boolean supply(ItemStack stack) {
        return BlueprintStation.plain(stack) && material(stack.getItemId());
    }

    /** Preflight a plain supply. The caller owns the event, final recheck, placement and payment. */
    public static boolean canPlace(World world, Vector3i at, ItemStack stack, RotationTuple rotation) {
        return supply(stack) && allowed(world, at, stack.getItemId(), rotation);
    }

    /** A moving builder must also keep the complete item outside the carrier and its reserved cells. */
    public static boolean fits(long pos, String id, RotationTuple rotation, java.util.function.LongPredicate allowed) {
        var block = BlockType.getAssetMap().getAsset(id);
        var shape = block == null ? null : Footprint.live(block, rotation);
        return shape != null && shape.inside(pos, allowed);
    }

    private static boolean allowed(World world, Vector3i at, String id, RotationTuple rotation) {
        if (!clear(world, at)) return false;
        var block = BlockType.getAssetMap().getAsset(id);
        var shape = Footprint.live(block, rotation);
        return shape != null && shape.clear(world, at.x, at.y, at.z, block, rotation, true)
            && PlacementSupport.valid(world, BlockPos.pack(at.x, at.y, at.z), block, rotation)
            && KineticPlacement.decide(world, block, at, rotation, null, null, true).refusal() == null;
    }

    private static boolean clear(World world, Vector3i at) {
        return world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            && BlueprintPlan.loaded(world, at.x, at.y, at.z)
            && BlockMotion.clear(world, BlockPos.pack(at.x, at.y, at.z));
    }

    public static boolean place(World world, PlayerRef player, Vector3i target, RotationTuple rotation,
                                ItemContainer bag, short slot, boolean grip, BooleanSupplier authorised) {
        return attempt(world, player, target, rotation, bag, slot, grip, null, authorised);
    }

    static boolean creative(World world, PlayerRef player) {
        var ref = BlueprintPreview.owner(world, player);
        if (ref == null) return false;
        var actor = ref.getStore().getComponent(ref, Player.getComponentType());
        return actor != null && actor.getGameMode() == GameMode.Creative;
    }

    static boolean attempt(World world, PlayerRef player, Vector3i target, RotationTuple rotation, ItemContainer bag,
                           short slot, boolean grip, ItemStack free, BooleanSupplier authorised) {
        if (!world.isInThread() || !authorised.getAsBoolean()) return false;
        boolean inCreative = creative(world, player);
        if (free == null ? slot < 0 || slot >= bag.getCapacity() : grip || !inCreative) return false;
        var stack = free == null ? bag.getItemStack(slot) : free;
        int reach = grip ? 12 : 2 * LiveMirror.range() + 1;
        var ref = BlueprintPreview.nearby(world, player, target.x, target.y, target.z, reach);
        if (ref == null || !supply(stack) || !allowed(world, target, stack.getItemId(), rotation)) return false;

        var unit = stack.withQuantity(1);
        var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(target), rotation);
        // The grip already resolved the hit, including diagonal meshes. A second fit would move
        // the proposed part a second time or measure from a different neighbour.
        if (grip) KineticPlacement.planned(ref, event);
        else LiveMirror.generated(ref, event);
        if (event.isCancelled() || !target.equals(event.getTargetBlock()) || !rotation.equals(event.getRotation())
                || !ref.equals(BlueprintPreview.nearby(world, player, target.x, target.y, target.z, reach))
                || !authorised.getAsBoolean() || !allowed(world, target, stack.getItemId(), rotation)) return false;
        // A creative grip still needs the selected sample. Only an automatic reflection
        // can supply a sample without a slot. Recheck both after placement listeners run.
        if (inCreative != creative(world, player) || free == null && !stack.equals(bag.getItemStack(slot))) return false;
        if (!inCreative && !bag.removeItemStackFromSlot(slot, stack, 1, true, true).succeeded()) return false;

        boolean placed = false;
        boolean attempted = false;
        try {
            if (inCreative != creative(world, player) || !authorised.getAsBoolean()
                    || !allowed(world, target, stack.getItemId(), rotation)) return false;
            attempted = true;
            placed = Blocks.place(world, target.x, target.y, target.z, stack.getItemId(), rotation);
            return placed;
        } finally {
            var type = placed ? null : Blocks.withoutState(Blocks.type(world, target.x, target.y, target.z));
            if (!inCreative && !placed && (!attempted || type == null || !stack.getItemId().equals(type.getId()))
                    && ContainerPort.of(bag).insert(unit, false) == 0) {
                DroppedItems.scatter(world, target.x, target.y, target.z, List.of(unit));
            }
        }
    }
}
