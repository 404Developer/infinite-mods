package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.elevator.CabinFrames;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import javax.annotation.Nonnull;

/** A saved load may return in pieces, even after its screw is gone. Check its palette once on load. */
final class GantryMaskRecovery extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> sections = Query.and(BlockSection.getComponentType(), ChunkSection.getComponentType());
    private final IntArrayList masks = new IntArrayList();
    private final IntArrayList frames = new IntArrayList();

    GantryMaskRecovery() {
        var assets = BlockType.getAssetMap();
        for (String name : CabinFrames.parts()) {
            BlockType base = assets.getAsset(name);
            BlockType mask = base == null ? null : base.getBlockForState(GantryDisplays.SLIDING);
            if (mask != null) frames.add(assets.getIndex(mask.getId()));
        }
        for (String name : GantryDisplays.PARTS) {
            BlockType base = assets.getAsset(name);
            if (base == null) continue;
            for (String state : GantryDisplays.MASKS) {
                BlockType mask = base.getBlockForState(state);
                if (mask != null && mask != base) masks.add(assets.getIndex(mask.getId()));
            }
        }
    }

    @Override
    public Query<ChunkStore> getQuery() {
        return sections;
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        var blocks = buffer.getComponent(ref, BlockSection.getComponentType());
        if (blocks == null || !blocks.containsAny(masks) && !blocks.containsAny(frames)) {
            return;
        }
        var section = buffer.getComponent(ref, ChunkSection.getComponentType());
        if (section == null) {
            return;
        }
        var scene = GantryDisplays.of(buffer.getExternalData().getWorld());
        int x = ChunkUtil.minBlock(section.getX());
        int y = ChunkUtil.minBlock(section.getY());
        int z = ChunkUtil.minBlock(section.getZ());
        // Editing the section here would race component installation. Recheck after the next drive tick.
        if (blocks.containsAny(frames)) {
            var world = buffer.getExternalData().getWorld();
            blocks.find(frames, index -> CabinFrames.recovered(world, BlockPos.pack(x + ChunkUtil.xFromIndex(index),
                y + ChunkUtil.yFromIndex(index), z + ChunkUtil.zFromIndex(index))));
        }
        blocks.find(masks, index -> scene.recovered(BlockPos.pack(x + ChunkUtil.xFromIndex(index),
            y + ChunkUtil.yFromIndex(index), z + ChunkUtil.zFromIndex(index))));
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {}
}
