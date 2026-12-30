package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Direct neighbours and the solid block behind a mounted source, without a wiring plugin. */
final class DirectSignals extends RefSystem<ChunkStore> implements SignalInputs.Driver {
    private static final class Port {
        final SignalInputs.Receiver receiver;
        final SignalOutputs.Source source;
        int current;
        int next;
        int previous;
        boolean fresh = true;

        Port(SignalInputs.Receiver receiver, SignalOutputs.Source source) {
            this.receiver = receiver;
            this.source = source;
        }

        // Four low bits hold the strongest accepted level, then four per face.
        void accept(World world, long pos, Direction face, int level) {
            if (receiver == null) return;
            if (receiver instanceof SignalInputs.Directional d) {
                var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
                if (!d.accepts(Direction.of(Blocks.rotate(rotation, 0, 0, 1)), face)) return;
            }
            int shift = 4 + face.ordinal() * 4;
            if ((next >> shift & 15) < level) next = (next & ~(15 << shift)) | level << shift;
            if ((next & 15) < level) next = (next & ~15) | level;
        }
    }

    private static final class Circuit {
        final int turn;
        final LongOpenHashSet added = new LongOpenHashSet();
        final LongOpenHashSet removed = new LongOpenHashSet();
        final Long2ObjectLinkedOpenHashMap<Port> ports = new Long2ObjectLinkedOpenHashMap<>();

        Circuit(int turn) { this.turn = turn; }

        void refresh(World world) {
            for (var it = removed.iterator(); it.hasNext();) ports.remove(it.nextLong());
            removed.clear();
            for (var it = added.iterator(); it.hasNext();) {
                long pos = it.nextLong();
                var type = Blocks.type(world, x(pos), y(pos), z(pos));
                var receiver = SignalInputs.receiver(type);
                var source = SignalOutputs.source(type);
                if (receiver != null || source != null) ports.put(pos, new Port(receiver, source));
            }
            added.clear();
        }

        void send(World world, long pos, Direction out, int level) {
            long target = offset(pos, out);
            var receiver = ports.get(target);
            if (receiver == null) {
                long below = offset(target, Direction.DOWN);
                var lower = ports.get(below);
                if (lower != null && lower.receiver instanceof SignalInputs.Tall tall && tall.hasTop(world, below)) {
                    target = below;
                    receiver = lower;
                }
            }
            if (receiver != null) receiver.accept(world, target, out.opposite(), level);
        }

        void step(World world) {
            refresh(world);
            // Keep the previous readings intact until every source has taken one sample.
            for (var entry : ports.long2ObjectEntrySet()) {
                var port = entry.getValue();
                if (port.source == null) continue;
                long pos = entry.getLongKey();
                var output = port.source.sample(world, x(pos), y(pos), z(pos));
                if (output == null || output.level() == 0) continue;
                for (var face : Direction.ALL) {
                    if (output.emits(face)) send(world, pos, face, output.toward(face));
                }
                if (output.support() == null) continue;
                long support = offset(pos, output.support());
                var block = Blocks.type(world, x(support), y(support), z(support));
                if (block != null && block.isCubeDrawType() && block.getMaterial() == BlockMaterial.Solid
                    && block.getOpacity() == Opacity.Solid) {
                    for (var face : Direction.ALL) {
                        if (face != output.support().opposite()) send(world, support, face, output.level());
                    }
                }
            }
            for (var p : ports.values()) {
                p.previous = p.current;
                p.current = p.next;
                p.next = 0;
            }
            for (var entry : ports.long2ObjectEntrySet()) {
                var p = entry.getValue();
                if (p.receiver == null || !p.fresh && p.previous == p.current) continue;
                p.fresh = false;
                long pos = entry.getLongKey();
                if (!removed.contains(pos)) {
                    p.receiver.changed(world, x(pos), y(pos), z(pos), p.previous & 15, p.current & 15);
                }
            }
        }
    }

    private final WorldCache<Circuit> worlds = new WorldCache<>();
    /** Goes up each time a wiring mod leaves. Nothing was tracked while that mod did the work. */
    private volatile int turn;

    void takeOver() { turn++; }

    @Override public boolean sampled(World world, long pos) {
        var circuit = worlds.get(world);
        var port = circuit == null ? null : circuit.ports.get(pos);
        return port != null && !port.fresh;
    }

    @Override public int input(World world, long pos) {
        var circuit = worlds.get(world);
        var port = circuit == null ? null : circuit.ports.get(pos);
        return port == null ? 0 : port.current & 15;
    }

    @Override public int input(World world, long pos, Direction face) {
        var circuit = worlds.get(world);
        var port = circuit == null ? null : circuit.ports.get(pos);
        return port == null ? 0 : port.current >> (4 + face.ordinal() * 4) & 15;
    }

    @Override public void tick(World world) {
        var circuit = worlds.get(world);
        int now = turn;
        if (now > 0 && (circuit == null || circuit.turn != now)) {
            var joined = new Circuit(now);
            BlockEntities.visitLoaded(world, getQuery(), (ref, buffer) -> {
                var at = BlockEntities.position(ref, buffer);
                if (at != null) joined.added.add(BlockPos.pack(at.x, at.y, at.z));
            });
            worlds.put(world, circuit = joined);
        }
        if (circuit == null) return;
        int rate = Math.max(1, world.getTps()), tick = Math.floorMod(world.getTick(), rate);
        int steps = (tick + 1) * 20 / rate - tick * 20 / rate;
        for (int i = 0; i < steps; i++) circuit.step(world);
    }

    @Nonnull @Override public Query<ChunkStore> getQuery() {
        return BlockModule.BlockStateInfo.getComponentType();
    }

    private void changed(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer, boolean add) {
        if (!SignalInputs.direct()) return;
        var at = BlockEntities.position(ref, buffer);
        if (at == null) return;
        var circuit = worlds.computeIfAbsent(buffer.getExternalData().getWorld(), w -> new Circuit(turn));
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (add) circuit.added.add(pos);
        else {
            circuit.added.remove(pos);
            circuit.removed.add(pos);
        }
    }

    @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                        @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        changed(ref, buffer, true);
    }

    @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                         @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        changed(ref, buffer, false);
    }
}
