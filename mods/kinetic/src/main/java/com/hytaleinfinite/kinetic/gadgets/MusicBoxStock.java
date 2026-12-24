package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.builtin.audio.AudioPlugin;
import com.hypixel.hytale.builtin.audio.components.MusicEmitterBlock;
import com.hypixel.hytale.builtin.audio.components.MusicPlayerBlock;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;

/** Media can leave the slot before the final sound has stopped. */
final class MusicBoxStock extends IdleStock<MusicPlayerBlock> {
    private MusicBoxStock(ComponentType<ChunkStore, MusicPlayerBlock> type) { super(type); }

    static void start() {
        var audio = AudioPlugin.get();
        if (audio != null && audio.getMusicPlayerBlockComponentType() != null && audio.getMusicEmitterBlockComponentType() != null)
            new MusicBoxStock(audio.getMusicPlayerBlockComponentType()).register("Kinetic_Music_Box");
    }

    @Override protected boolean singleSlot() { return true; }

    @Override public boolean clear(World world, long pos) {
        return !ToolSafety.moving(world, pos) && !ToolSafety.moving(world, BlockPos.offset(pos, Direction.DOWN));
    }

    @Override protected boolean idle(World world, long pos, MusicPlayerBlock player) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var box = BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z);
        return box != null && box.getCapacity() == 1 && box.getDroplist() == null && !box.isStayOpenWhenEmpty()
            && box.getWindows().isEmpty() && box.getItemContainer() != null && box.getItemContainer().getCapacity() == 1
            && box.getItemContainer().isEmpty() && player.getObservedItemId() == null
            && player.getPendingStartDeadline() == null && player.getPendingRemoveSoundDeadline() == null
            && BlockEntities.get(MusicEmitterBlock.getComponentType(), world, x, y, z) == null;
    }
}
