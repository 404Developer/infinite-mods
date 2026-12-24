package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.LongConsumer;

/** Each removed block travels for its own duration. A copied gate cannot replay another site's emissions. */
final class RiftPulls {
    static final BuilderCodec<RiftPulls> CODEC = BuilderCodec.builder(RiftPulls.class, RiftPulls::new)
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (p, v) -> p.world = v, p -> p.world).add()
        .append(new KeyedCodec<>("Gate", Codec.LONG), (p, v) -> p.gate = v, p -> p.gate).add()
        .append(new KeyedCodec<>("Flights", Codec.LONG_ARRAY), RiftPulls::read, RiftPulls::write).add()
        .build();

    private static final class Pull {
        final long from;
        int remaining;
        Pull(long from, int remaining) {
            this.from = from;
            this.remaining = remaining;
        }
    }

    private UUID world;
    private long gate = Long.MIN_VALUE;
    private final ArrayList<Pull> active = new ArrayList<>();

    int size() { return active.size(); }

    private void read(long[] fields) {
        // At most one block can start per tick. Even a corner-to-centre flight lasts under twenty seconds.
        if ((fields.length & 1) != 0 || fields.length > 8192) return;
        for (int i = 0; i < fields.length; i += 2) {
            long remaining = fields[i + 1];
            if (remaining > 0 && remaining <= 4096) active.add(new Pull(fields[i], (int) remaining));
        }
    }

    private long[] write() {
        long[] fields = new long[2 * active.size()];
        for (int i = 0; i < active.size(); i++) {
            fields[i * 2] = active.get(i).from;
            fields[i * 2 + 1] = active.get(i).remaining;
        }
        return fields;
    }

    RiftPulls copy() {
        var copy = new RiftPulls();
        copy.world = world;
        copy.gate = gate;
        for (var pull : active) copy.active.add(new Pull(pull.from, pull.remaining));
        return copy;
    }

    void start(World world, long gate, long from, int ticks) {
        this.world = world.getWorldConfig().getUuid();
        this.gate = gate;
        active.add(new Pull(from, Math.max(1, ticks)));
    }

    static int duration(World world, long pos, long from) {
        long dx = Math.abs((long) BlockPos.x(pos) - BlockPos.x(from));
        long dy = Math.abs((long) BlockPos.y(pos) - BlockPos.y(from));
        long dz = Math.abs((long) BlockPos.z(pos) - BlockPos.z(from));
        if (pos == from || dx > 16 || dy > 16 || dz > 16) return 0;
        return Math.max(1, (int) (8 * (dx + dy + dz) - 5) * world.getTps() / 20);
    }

    void tick(World world, long pos, int capacity, LongConsumer finish) {
        if (pos != gate || !world.getWorldConfig().getUuid().equals(this.world) || active.size() > capacity) {
            active.clear();
            return;
        }
        int drawn = 0;
        for (var iterator = active.iterator(); iterator.hasNext();) {
            var pull = iterator.next();
            int duration = duration(world, pos, pull.from);
            if (duration == 0) {
                iterator.remove();
                continue;
            }
            if (--pull.remaining <= 0) {
                iterator.remove();
                finish.accept(pull.from);
            } else if (pull.remaining % 4 == 0 && drawn < 12 && !world.getPlayerRefs().isEmpty()) {
                var point = FieldImpact.centre(pull.from);
                point.lerp(FieldImpact.centre(pos), Math.clamp(1 - (double) pull.remaining / duration, 0, 1));
                ParticleUtil.spawnParticleEffect("Circuitry_Field_Pulse", point, world.getEntityStore().getStore());
                drawn++;
            }
        }
    }
}
