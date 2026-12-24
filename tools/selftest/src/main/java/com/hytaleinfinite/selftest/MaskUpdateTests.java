package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.BlockUpdate;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlocks;
import com.hypixel.hytale.protocol.packets.world.SetBlockCmd;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.bearing.BlockMasks;
import com.hytaleinfinite.kinetic.bearing.ParkedBlocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

/** Watch actual tracker and terrain writes as one sliding cell changes ownership. */
final class MaskUpdateTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z, grid;
    private final int stone = BlockType.getAssetMap().getIndex("Rock_Stone");
    private final BlockProp model = new BlockProp();
    private final List<String> changes = new ArrayList<>();
    private int network = -1;
    private int parked = -1;

    MaskUpdateTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        grid = world.getChunkStore().getNetworkId();
    }

    private synchronized void observe(Packet packet) {
        if (packet instanceof EntityUpdates entities) {
            if (entities.updates != null) for (var entity : entities.updates) {
                if (entity.networkId != network || entity.updates == null) continue;
                for (var update : entity.updates) if (update instanceof BlockUpdate block && block.blockId == stone) {
                    changes.add("model");
                }
            }
            if (entities.removed != null) for (int id : entities.removed) if (id == network) changes.add("removed");
        } else if (packet instanceof ServerSetBlock one && one.x == x && one.y == y && one.z == z) {
            changes.add(one.blockId == BlockType.EMPTY_ID ? "mask" : one.blockId == parked ? "parked" : "real");
        } else if (packet instanceof ServerSetBlocks batch && batch.x == ChunkUtil.chunkCoordinate(x)
                && batch.y == ChunkUtil.chunkCoordinate(y) && batch.z == ChunkUtil.chunkCoordinate(z)) {
            for (var cmd : batch.cmds) {
                if (cmd.index == ChunkUtil.indexBlock(x, y, z)) changes.add("duplicate");
                if (cmd.index == ChunkUtil.indexBlock(x, y, z + 1)) changes.add("neighbour");
            }
        }
    }

    private synchronized List<String> take() {
        var events = List.copyOf(changes);
        changes.clear();
        return events;
    }

    void use(PretendPlayer player, Runnable then) {
        test.place(x, y, z, "Rock_Stone", Direction.UP);
        test.later(4, () -> start(player, then));
    }

    private void start(PretendPlayer player, Runnable then) {
        var viewer = player.ref();
        var watch = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (who == viewer) observe(packet);
        });
        long p = BlockPos.pack(x, y, z);
        var first = new BlockMasks.Frame(new long[]{p, BlockPos.offset(p, Direction.WEST)}, true);
        var next = new BlockMasks.Frame(new long[]{p, BlockPos.offset(p, Direction.EAST)}, true);
        test.expect(model.move(world, "Rock_Stone", 0, new Vector3d(x + .5, y + .5, z + .5), 0),
            "spawn a native block on the tracked section");
        var ref = model.live(world);
        var id = ref == null ? null : ref.getStore().getComponent(ref, NetworkId.getComponentType());
        if (id != null) network = id.getId();
        first.hide(world);
        test.expect(take().isEmpty(), "keep terrain visible before the first tracking pass");
        test.later(3, () -> {
            var events = take();
            test.expect(events.indexOf("model") >= 0 && events.indexOf("mask") > events.indexOf("model")
                && !events.contains("real"), "the model arrives before its original disappears · " + events);
            first.restore(world);
            next.hide(world);
            test.later(2, () -> {
                var handler = viewer.getPacketHandler();
                handler.writeNoCache(new ServerSetBlock(grid, x, y, z, stone, (short) 0, (byte) 0));
                var changed = new SetBlockCmd((short) ChunkUtil.indexBlock(x, y, z), stone, (short) 0, (byte) 0);
                var other = new SetBlockCmd((short) ChunkUtil.indexBlock(x, y, z + 1), BlockType.EMPTY_ID, (short) 0, (byte) 0);
                var batch = new ServerSetBlocks(grid, ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y),
                    ChunkUtil.chunkCoordinate(z), new SetBlockCmd[]{changed, other});
                handler.writeNoCache(batch);
                var slide = take();
                test.expect(slide.contains("neighbour") && !slide.contains("duplicate") && !slide.contains("real")
                    && batch.cmds.length == 2 && batch.cmds[0] == changed && changed.blockId == stone,
                    "a shared delta keeps the neighbouring edit and never shows a duplicate at the next cell · " + slide);
                next.restore(world);
                var rest = new ParkedBlocks();
                parked = ParkedBlocks.skin(world, p);
                var skin = BlockType.getAssetMap().getAsset(parked);
                test.expect(skin != null && skin.getDrawType() == DrawType.Empty
                        && skin.getMaterial() == BlockMaterial.Solid
                        && rest.add(world, p, parked, ref),
                    "a full stone block keeps a selectable, invisible support at rest");
                rest.finish(world);
                test.later(3, () -> {
                    var dock = take();
                    test.expect(dock.equals(List.of("parked")) && model.live(world) == ref && player.model(network) != null,
                        "dock without replacing the model or revealing the terrain · " + dock);
                    rest.remove(world);
                    next.hide(world);
                });
                test.later(6, () -> {
                    var resume = take();
                    test.expect(resume.equals(List.of("mask")) && model.live(world) == ref && player.model(network) != null,
                        "resume with the very same model · " + resume);
                    next.restore(world);
                    rest.add(world, p, parked, ref);
                    rest.finish(world);
                });
                test.later(9, () -> {
                    take();
                    // Losing the tracked entity must reveal the original, even if a cover is still requested.
                    model.remove(world);
                });
                test.later(12, () -> {
                    PacketAdapters.deregisterOutbound(watch);
                    var stop = take();
                    test.expect(stop.contains("removed") && stop.contains("real") && !stop.contains("mask"),
                        "the last tracking pass releases the live terrain · " + stop);
                    rest.remove(world);
                    test.place(x, y, z, "air", Direction.UP);
                    then.run();
                });
            });
        });
    }
}
