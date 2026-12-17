package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGridBounds;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EmptyCubicChunkLoader;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.VoidWorldGenProvider;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;

/** Isolated compatibility check for the experimental, non-persistent native moving grid API. */
final class GridTrial {
    private static final int LOAD = GetChunkFlags.SET_TICKING | GetChunkFlags.HIGH_PRIORITY;
    private static final int FLAGS = SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
    private static final int CHEST = ChunkUtil.indexBlock(16, 6, 16);
    private final SelfTest test;
    private final World world;
    private final ItemStack goods = new ItemStack("Ingredient_Bar_Iron", 37);
    private final Vector3d pivot = new Vector3d(16.5, 4.5, 16.5);
    private final ChunkGrid grid;
    private Ref<ChunkStore> reference;
    private Ref<ChunkStore> section;
    private Ref<EntityStore> carrier;
    private int stone;
    private int gridId = -1;
    private Runnable done;

    GridTrial(SelfTest test, World world) {
        this.test = test;
        this.world = world;
        grid = new ChunkGrid(world, new ChunkGridBounds(2, 2, 2));
    }

    @SuppressWarnings("removal")
    void run(Runnable finish) {
        done = finish;
        try {
            var holder = ChunkStore.REGISTRY.newHolder();
            grid.setLoader(EmptyCubicChunkLoader.INSTANCE);
            grid.setGenerator(new VoidWorldGenProvider.VoidWorldGen());
            holder.addComponent(ChunkGrid.getComponentType(), grid);
            holder.addComponent(ChunkStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            reference = world.getChunkStore().getStore().addEntity(holder, AddReason.SPAWN);
            gridId = grid.getNetworkId();
            var body = EntityStore.REGISTRY.newHolder();
            body.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
            body.addComponent(NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
            body.addComponent(PropComponent.getComponentType(), PropComponent.get());
            body.addComponent(TransformComponent.getComponentType(),
                new TransformComponent(new Vector3d(2052.5, 216.5, 2064.5), Rotation3f.ZERO));
            body.addComponent(ChunkGridAttachment.getComponentType(),
                ChunkGridAttachment.dev_createChunkGridAttachment(reference, pivot));
            body.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
            carrier = world.getEntityStore().getStore().addEntity(body, AddReason.SPAWN);
            var column = grid.getChunkReferenceAsync(ChunkUtil.indexChunk(0, 0), LOAD);
            test.when(column::isDone, 240, () -> {
                try {
                    test.expect(carrier != null && carrier.isValid() && reference.isValid() && !grid.isMainChunkGrid()
                        && carrier.equals(grid.getAttachedEntityReference())
                        && world.getChunkStore().getChunkGridByNetworkId(gridId) == grid,
                        "registered native grid " + gridId + " · carrier " + carrier + " · attached " + grid.getAttachedEntityReference());
                    var ref = column.getNow(null);
                    test.log("Bounded column " + ref + " · loaded " + grid.getLoadedChunksCount() + " · sections "
                        + grid.supportsCubicSections() + " · origin " + grid.canContainSection(0, 0, 0));
                    var future = grid.getChunkSectionReferenceAsync(0, 0, 0, LOAD);
                    test.when(future::isDone, 240, () -> build(future));
                } catch (RuntimeException | LinkageError failure) {
                    stop(failure);
                }
            });
        } catch (RuntimeException | LinkageError failed) {
            stop(failed);
        }
    }

    private boolean place(int x, int y, int z, String name) {
        int id = BlockType.getAssetMap().getIndex(name);
        return BlockOperations.setBlock(grid, section, x, y, z, id, BlockType.getAssetMap().getAsset(id),
            RotationTuple.NONE.index(), FillerBlockUtil.NO_FILLER, FLAGS);
    }

    private void build(CompletableFuture<Ref<ChunkStore>> future) {
        try {
            section = future.getNow(null);
            if (section == null || !section.isValid()) throw new IllegalStateException("missing bounded section");
            int count = 0;
            stone = BlockType.getAssetMap().getIndex("Rock_Stone");
            for (int x = 0; x < 32; x++) {
                for (int z = 0; z < 32; z++) {
                    if (place(x, 4, z, "Rock_Stone")) count++;
                    if (place(x, 5, z, "Rock_Stone")) count++;
                }
            }
            test.expect(count == 2048 && place(16, 6, 16, "Furniture_Crude_Chest_Small"),
                "a native two-layer moving deck holds 2,048 blocks and a chest");
            test.later(4, () -> {
                try {
                    var chest = chest();
                    chest.getItemContainer().setItemStackForSlot((short) 0, goods);
                    move(1);
                } catch (RuntimeException | LinkageError failed) {
                    stop(failed);
                }
            });
        } catch (RuntimeException | LinkageError failed) {
            stop(failed);
        }
    }

    private ItemContainerBlock chest() {
        var data = section.getStore().getComponent(section, BlockComponentSection.getComponentType());
        var ref = data.getBlockReference(CHEST);
        return ref == null ? data.getBlockHolder(CHEST).getComponent(ItemContainerBlock.getComponentType())
            : ref.getStore().getComponent(ref, ItemContainerBlock.getComponentType());
    }

    private void move(int tick) {
        try {
            var transform = carrier.getStore().getComponent(carrier, TransformComponent.getComponentType());
            double f = tick / 60.0;
            transform.setPosition(new Vector3d(2052.5 + 15 * f, 216.5 + 4 * f, 2064.5 - 5 * f));
            transform.setRotation(new Rotation3f((float) (f * .35), (float) (f * Math.PI / 2), (float) (f * .15)));
            if (tick < 60) test.later(1, () -> move(tick + 1));
            else test.later(5, this::inspect);
        } catch (RuntimeException | LinkageError failed) {
            stop(failed);
        }
    }

    private void inspect() {
        try {
            var attachment = carrier.getStore().getComponent(carrier, ChunkGridAttachment.getComponentType());
            var blocks = section.getStore().getComponent(section, BlockSection.getComponentType());
            int count = 0;
            for (int x = 0; x < 32; x++) for (int z = 0; z < 32; z++) {
                if (blocks.get(x, 4, z) == stone) count++;
                if (blocks.get(x, 5, z) == stone) count++;
            }
            var data = section.getStore().getComponent(section, BlockComponentSection.getComponentType());
            var snapshot = data.copyBlockHolder(CHEST).getComponent(ItemContainerBlock.getComponentType());
            test.expect(count == 2048 && attachment.getChunkGrid() == grid && attachment.getPivotPoint().equals(pivot)
                && goods.equals(chest().getItemContainer().getItemStack((short) 0))
                && goods.equals(snapshot.getItemContainer().getItemStack((short) 0)),
                "two seconds of translation, pitch, yaw and roll preserve the deck, pivot and exact inventory");
            stop(null);
        } catch (RuntimeException | LinkageError failed) {
            stop(failed);
        }
    }

    private void stop(Throwable failure) {
        if (failure != null) {
            test.fail("native grid trial failed at " + failure.getStackTrace()[0] + " · " + failure);
        }
        try {
            if (carrier != null && carrier.isValid()) carrier.getStore().removeEntity(carrier, RemoveReason.REMOVE);
            if (reference != null && reference.isValid()) reference.getStore().removeEntity(reference, RemoveReason.REMOVE);
            test.expect(gridId > 0 && grid.isDisposed() && world.getChunkStore().getChunkGridByNetworkId(gridId) == null,
                "release removes the moving grid from the world registry");
        } catch (RuntimeException | LinkageError failed) {
            test.fail("native grid cleanup · " + failed);
        } finally {
            done.run();
        }
    }
}
