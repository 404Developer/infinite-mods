package com.hytaleinfinite.kinetic.logistics;

import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;

/** The same timed paths as a placed column, with all lookups confined to one rigid body. */
public final class MountedChutes {
    public interface Connections {
        @Nullable ItemPort port(long pos, Direction inlet);
        float fan(long pos, Direction front);
        boolean clear(long pos);
        boolean powered(long pos);
    }

    public record Segment(long pos, Chute chute, Direction outlet) {}

    final Connections ports;
    boolean changed;
    private final List<Segment> parts;
    private final List<ChuteRun> runs = new ArrayList<>();

    public MountedChutes(List<Segment> segments, Connections ports) {
        this.ports = ports;
        parts = segments.stream().sorted(Comparator.comparingInt((Segment s) -> BlockPos.y(s.pos))
            .thenComparingLong(Segment::pos)).toList();
        var below = new Long2ObjectOpenHashMap<ChuteRun>(parts.size());
        for (var part : parts) {
            var chute = part.chute;
            var outlet = part.outlet;
            chute.blocked = false;
            if (outlet != Direction.DOWN) {
                var across = BlockPos.offset(part.pos, outlet);
                chute.blocked = !below.containsKey(BlockPos.offset(across, 0, -chute.drop(), 0));
                for (int i = 0; i < chute.drop(); i++) {
                    if (!ports.clear(BlockPos.offset(across, 0, -i, 0))) chute.blocked = true;
                }
            }
            var run = new ChuteRun(null, this, part.pos, chute, outlet, below);
            below.put(part.pos, run);
            runs.add(run);
        }
        for (var run : runs.reversed()) run.pull();
        for (var run : runs) run.push();
    }

    public boolean advance() {
        changed = false;
        for (var part : parts) {
            var chute = part.chute;
            if (!chute.smart()) continue;
            boolean high = ports.powered(part.pos);
            if (chute.powered != high) {
                chute.powered = high;
                changed = true;
            }
        }
        for (var run : runs) run.tick(false);
        for (var run : runs.reversed()) run.tick(true);
        return changed;
    }
}
