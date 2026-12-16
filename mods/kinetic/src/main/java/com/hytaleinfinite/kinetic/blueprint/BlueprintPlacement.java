package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import org.joml.Vector3i;

/** A single paid placement. No item or permission is reserved across world ticks. */
final class BlueprintPlacement {
    private BlueprintPlacement() {}

    static void sound(World world, int x, int y, int z) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Blueprint", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }

    enum Step {
        PLACED(false), WAITING(true), OCCUPIED(true), DENIED(false), CHANGED(false), BLOCKED(false);

        final boolean retry;
        Step(boolean retry) { this.retry = retry; }

        String reason(BlueprintPlan.Cell cell, Vector3i at) {
            String reason = switch (this) {
                case WAITING -> "Need " + Format.items(new ItemStack(cell.item(), 1));
                case OCCUPIED -> "Stand clear of " + BlueprintPreview.coordinates(at);
                case DENIED -> "Refused at " + BlueprintPreview.coordinates(at);
                case CHANGED -> "Site changed · Preview again";
                case BLOCKED -> "Blocked at " + BlueprintPreview.coordinates(at);
                case PLACED -> "Printing";
            };
            return reason.length() <= 42 ? reason : reason.substring(0, 41) + "…";
        }
    }

    static Step place(BlueprintStation station, BlueprintPreview job, World world, int x, int y, int z,
                      int index, Vector3i target) {
        var cell = job.layout.cells().get(index);
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return Step.DENIED;
        long pos = BlockPos.pack(target.x, target.y, target.z);
        if (!BlockMotion.clear(world, pos)) {
            return BlockMotion.occupied(world, pos) ? Step.OCCUPIED : Step.BLOCKED;
        }
        var items = station.inventory();
        short slot = 1;
        for (; slot < items.getCapacity(); slot++) {
            ItemStack stock = items.getItemStack(slot);
            if (!ItemStack.isEmpty(stock) && cell.item().equals(stock.getItemId()) && BlueprintStation.supply(stock)) break;
        }
        if (slot == items.getCapacity()) return Step.WAITING;
        var stock = items.getItemStack(slot);
        var player = BlueprintPreview.nearby(world, job.viewer, x, y, z, BlueprintStation.REACH);
        if (player == null) return Step.CHANGED;

        // Use the same player-scoped event as a manual build. A listener may cancel, redirect, rotate
        // or even change the block or inventory while handling it. Never follow a redirected target.
        var event = new PlaceBlockEvent(world.getChunkStore(), stock.withQuantity(1), new Vector3i(target), cell.rotation());
        LiveMirror.generated(player, event);
        if (event.isCancelled() || !target.equals(event.getTargetBlock()) || !cell.rotation().equals(event.getRotation())) {
            return Step.DENIED;
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || BlueprintStation.at(world, x, y, z) != station || !station.stillPrinting(job)
                || !player.equals(BlueprintPreview.nearby(world, job.viewer, x, y, z, BlueprintStation.REACH))
                || SignalInputs.level(world, x, y, z) != 0 || !BlockMotion.clear(world, pos)
                || !stock.equals(items.getItemStack(slot))) return Step.CHANGED;
        if (!items.removeItemStackFromSlot(slot, stock, 1).succeeded()) return Step.WAITING;
        boolean placed = false;
        try {
            placed = Blocks.place(world, target.x, target.y, target.z, cell.item(), cell.rotation());
            return placed ? Step.PLACED : Step.BLOCKED;
        } finally {
            // A setter can fail after writing. Never refund a block that is in the world.
            var actual = placed ? null : Blocks.withoutState(Blocks.type(world, target.x, target.y, target.z));
            if (!placed && (actual == null || !cell.item().equals(actual.getId()))) {
                if (BlueprintStation.at(world, x, y, z) != station
                        || !items.addItemStackToSlot(slot, stock.withQuantity(1), true, false).succeeded()) {
                    DroppedItems.scatter(world, x, y, z, List.of(stock.withQuantity(1)));
                }
            }
        }
    }
}
