package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import java.util.SplittableRandom;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A single collision changes a patch of loaded soil and rock. No excavation, drops, delayed edits or fire spread. */
record RiftSite(World world, long gate, FieldRift rift, UUID owner) {
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;
    private static final int[] LAYERS = {0, -1, 1, -2, 2, -3, 3, -4, 4};

    private String ground() { return rift.astral() ? "Rock_Calcite" : "Rock_Volcanic"; }

    void form() {
        var random = new SplittableRandom(world.getWorldConfig().getSeed() ^ gate);
        int radius = rift.astral() ? 8 : 12;
        int accents = 0;
        for (int dx = 1 - radius; dx < radius; dx++) {
            for (int dz = 1 - radius; dz < radius; dz++) {
                int square = dx * dx + dz * dz;
                if (square == 0 || square >= radius * radius) continue;
                // One layer per column, dense at the centre and feathered towards the edge.
                double reach = Math.max(3, random.nextDouble(radius));
                if (square > reach * reach) continue;
                for (int dy : LAYERS) {
                    if (square + dy * dy > reach * reach) break;
                    long pos = BlockPos.offset(gate, dx, dy, dz);
                    int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                    if (x != BlockPos.x(gate) + dx || y < 1 || y != BlockPos.y(gate) + dy || z != BlockPos.z(gate) + dz) break;
                    var old = Blocks.type(world, x, y, z);
                    if (old == null) break;
                    if (!QuarryGround.terrain(old.getId())) continue;
                    if (ground().equals(old.getId())) break;
                    if (!rift.enabled(world, gate)) return;
                    if (place(pos, old, ground()) && square >= 8 && dx != 0 && dz != 0 && accents++ % 5 == 0) {
                        // Keep the central landings and the two beam axes clear.
                        place(BlockPos.offset(pos, Direction.UP), BlockType.EMPTY,
                            rift.astral() ? "Rock_Crystal_Void_Small" : "Deco_Fire");
                    }
                    break;
                }
            }
        }
    }

    @Nullable private BlockSection site(long pos, BlockType old) {
        if (!rift.enabled(world, gate) || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        if (old != BlockType.EMPTY) return FieldImpact.safe(world, pos, old);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var base = Blocks.type(world, x, y - 1, z);
        if (base == null || !ground().equals(base.getId())) return null;
        return FieldRift.space(world, x, y, z);
    }

    /** Replace the exact original in a single write, after both the break and placement have been approved. */
    private boolean place(long pos, BlockType old, String product) {
        var actor = FieldImpact.actor(world, owner);
        if (actor == null || !FieldImpact.permitted(world, gate, pos, owner, Kind.PLACE, Accelerators.ID, product)) return false;
        var next = BlockType.getAssetMap().getAsset(product);
        if (next == null || next.isUnknown() || next.getBlockEntity() != null || !next.getId().equals(product)) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(next.getHitboxTypeIndex());
        if (boxes == null || boxes.protrudesUnitBox()) return false;
        var section = site(pos, old);
        if (section == null) return false;
        short revision = section.getLocalChangeCounter();
        if (old != BlockType.EMPTY && !FieldImpact.allowed(world, gate, pos, owner, old, Accelerators.ID,
                () -> rift.enabled(world, gate))) return false;
        var target = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var hand = new ItemStack(product);
        var grid = world.getChunkStore();
        var request = new PlaceBlockEvent(grid, hand, new Vector3i(target), RotationTuple.NONE);
        boolean changed = false;
        try {
            actor.getStore().invoke(actor, request);
            if (request.isCancelled() || request.getChunkGrid() != grid || !target.equals(request.getTargetBlock())
                    || !hand.equals(request.getItemInHand()) || !RotationTuple.NONE.equals(request.getRotation())
                    || !actor.equals(FieldImpact.actor(world, owner)) || site(pos, old) != section
                    || section.getLocalChangeCounter() != revision
                    || !FieldImpact.permitted(world, gate, pos, owner, Kind.PLACE, Accelerators.ID, product)
                    || old != BlockType.EMPTY && !FieldImpact.permitted(world, gate, pos, owner, Kind.BREAK, Accelerators.ID, "")) return false;
            var ref = Blocks.sectionRef(world, target.x, target.y, target.z);
            changed = ref != null && BlockOperations.setBlock(grid, ref, target.x, target.y, target.z,
                BlockType.getAssetMap().getIndex(product), next, RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, FLAGS);
            if (changed) QuarryGround.protect(world, pos);
            return changed;
        } finally {
            if (!changed) request.setCancelled(true);
        }
    }
}
