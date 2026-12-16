package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import javax.annotation.Nonnull;

/** The client plays each wire's loop. Only edits and chunk arrivals need an animation update. */
final class WirePulse {
    // wire_flow.py paints half a step on either side of a joint. One full step costs one level.
    private static final int PERIOD = 96;
    private static final int STEP = 16;
    static final int PHASES = PERIOD / STEP;
    private static final long EPOCH = System.nanoTime();
    private final LongOpenHashSet arrivals = new LongOpenHashSet();
    private final Long2IntOpenHashMap pending = new Long2IntOpenHashMap();

    private static float frame(int level, long now) {
        double elapsed = (now - EPOCH) * 6e-8;
        return (float) ((elapsed + level * STEP) % PERIOD);
    }

    /** The edge is half a step past the stronger lead. Match its animated red texels. */
    static int edgeShade(int level, long now) {
        double phase = (frame(level, now) - STEP * .5) / PERIOD;
        double wave = .5 + .5 * Math.cos(Math.TAU * phase);
        return (int) Math.round(7 * wave * wave);
    }

    /** A queued phase update must not be sent to whatever now occupies the old wire's cell. */
    void forget(long pos) {
        pending.remove(pos);
        synchronized (arrivals) {
            arrivals.remove(pos);
        }
    }

    void changed(World world, long pos, int level) {
        if (level == 0) {
            pending.remove(pos);
            return;
        }
        send(world, pos, level);
        pending.put(pos, 20);
    }

    private static void send(World world, long pos, int level) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        float start = frame(level, System.nanoTime());
        if (animations.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, 1f, start)
                && BlockAnimations.afterChange(world, x, y, z)) {
            animations.setBlockAnimationPhase(world.getChunkStore(), x, y, z, start);
            BlockAnimations.afterChange(world, x, y, z);
        }
    }

    void refresh(World world, SignalNetwork network) {
        synchronized (arrivals) {
            if (!arrivals.isEmpty()) {
                for (long pos : arrivals) {
                    pending.put(pos, 21);
                }
                arrivals.clear();
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        // A newly sent model can start at frame zero. Rejoin the running wave after it loads.
        var it = pending.long2IntEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            int left = entry.getIntValue() - 1;
            entry.setValue(left);
            if (left == 20 || left == 15 || left == 0) {
                long pos = entry.getLongKey();
                int level = network.wireLevel(pos);
                if (level > 0) {
                    send(world, pos, level);
                }
                if (left == 0 || level == 0) {
                    it.remove();
                }
            }
        }
    }

    static final class ChunkSync extends ChunkStore.LoadPacketDataQuerySystem {
        private final Query<ChunkStore> query = Query.and(BlockModule.BlockStateInfo.getComponentType(), SignalPart.type);

        @Override
        public Query<ChunkStore> getQuery() {
            return query;
        }

        @Override
        public void fetch(int index, @Nonnull ArchetypeChunk<ChunkStore> chunk, @Nonnull Store<ChunkStore> store,
                          @Nonnull CommandBuffer<ChunkStore> buffer, @Nonnull PlayerRef player,
                          @Nonnull List<ToClientPacket> packets) {
            SignalPart part = chunk.getComponent(index, SignalPart.type);
            if (part == null || part.source() || part.routed() || part.cable()) {
                return;
            }
            var pos = BlockEntities.position(chunk.getReferenceTo(index), buffer);
            if (pos != null) {
                var arrivals = SignalNetwork.of(buffer.getExternalData().getWorld()).pulse.arrivals;
                synchronized (arrivals) {
                    arrivals.add(BlockPos.pack(pos.x, pos.y, pos.z));
                }
            }
        }
    }
}
