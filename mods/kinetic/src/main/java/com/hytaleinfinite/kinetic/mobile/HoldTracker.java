package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import java.util.List;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** A break, a chunk unload and a carriage step have distinct ownership rules. */
final class HoldTracker extends BlockTracker {
    HoldTracker() {
        super(MobileHold.type);
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        var hold = buffer.getComponent(ref, MobileHold.type);
        if (hold == null) {
            return;
        }
        hold.retired = false;
        World world = buffer.getExternalData().getWorld();
        if (!hold.tank || hold.filled()) return;
        var p = BlockEntities.position(ref, buffer);
        if (p == null) return;
        var stored = MobileHold.stored(TankPlacement.claim(world, BlockPos.pack(p.x, p.y, p.z), TANK));
        if (stored != null) hold.fill(stored);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        var hold = buffer.getComponent(ref, MobileHold.type);
        if (hold == null) {
            return;
        }
        hold.retired = true;
        if (reason != RemoveReason.REMOVE || hold.inTransit) {
            return;
        }
        var p = BlockEntities.position(ref, buffer);
        if (p != null) {
            World world = buffer.getExternalData().getWorld();
            List<ItemStack> drops = hold.tank ? List.of(hold.sealed()) : hold.contents();
            ScatterOnBreak.release(world, p, drops);
        }
    }

    void tick(World world) {
        // A failed placement must never seed a later, unrelated block at the same site.
        TankPlacement.expire(world);
        for (long pos : positions(world)) {
            var hold = MobileHold.at(world, pos);
            if (hold != null && !hold.inTransit && !hold.retired && !GantryDisplays.hidden(world, pos)) {
                WorkshopStep.collect(world, pos, hold);
                if (!GantryDisplays.mounted(world, pos)) {
                    Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                        hold.filled() ? "Full" : Blocks.DEFAULT_STATE);
                }
            }
        }
    }
}
