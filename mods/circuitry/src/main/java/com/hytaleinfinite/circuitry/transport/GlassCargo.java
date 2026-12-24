package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One short-lived display per sight glass. The real transfer has already finished at both ports. */
final class GlassCargo {
    static final String ID = "Circuitry_Glass_Item_Pipe";
    private static final int MAX_VISIBLE = 128;
    private static final ItemDisplays DISPLAYS = new ItemDisplays();

    private record Hop(long pos, Direction from, int distance, @Nullable Hop parent) {}
    private record Sample(ItemStack item, Direction from, Direction to, long first, int duration) {}

    private final Map<Long, Sample> samples = new HashMap<>();
    private final LongOpenHashSet glass = new LongOpenHashSet();
    private final LongOpenHashSet sources = new LongOpenHashSet();
    private boolean shown;

    void reset() {
        glass.clear();
        sources.clear();
    }

    boolean register(World world, long pos) {
        var block = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return block != null && ID.equals(block.getId()) && glass.add(pos);
    }

    /** Follow an open path to the chosen receiver. Never animate a rejected or unrelated branch. */
    void transfer(World world, long start, Direction input, long last, Direction output, ItemStack stack) {
        if (glass.isEmpty() || samples.size() >= MAX_VISIBLE || !sources.add(start)) return;
        var queue = new ArrayDeque<Hop>();
        var seen = new LongOpenHashSet();
        seen.add(start);
        queue.add(new Hop(start, input, 0, null));
        while (!queue.isEmpty() && seen.size() <= 512) {
            var hop = queue.removeFirst();
            if (hop.pos == last) {
                int duration = Math.max(3, world.getTps() / 5);
                for (; hop != null && samples.size() < MAX_VISIBLE; hop = hop.parent) {
                    if (glass.contains(hop.pos)) {
                        long delay = Math.min(world.getTps(), hop.distance * duration);
                        samples.putIfAbsent(hop.pos, new Sample(stack.withQuantity(1), hop.from, output,
                            world.getTick() + delay, duration));
                    }
                    output = hop.from.opposite();
                }
                return;
            }
            var pipe = ItemPipe.at(world, x(hop.pos), y(hop.pos), z(hop.pos));
            if (pipe == null) continue;
            for (var face : Direction.ALL) {
                long neighbor = BlockPos.offset(hop.pos, face);
                if (!pipe.open(face) || seen.contains(neighbor)) continue;
                var other = ItemPipe.at(world, x(neighbor), y(neighbor), z(neighbor));
                if (other == null || !other.open(face.opposite())) continue;
                seen.add(neighbor);
                queue.addLast(new Hop(neighbor, face.opposite(), hop.distance + 1, hop));
            }
        }
    }

    void tick(World world) {
        if (samples.isEmpty() && !shown) return;
        var visible = new LongOpenHashSet();
        samples.entrySet().removeIf(e -> {
            long p = e.getKey();
            var sample = e.getValue();
            double t = (world.getTick() - sample.first) / (double) sample.duration;
            if (t >= 1 || !glass.contains(p) || Blocks.sectionRef(world, x(p), y(p), z(p)) == null) return true;
            if (t < 0) return false;
            Direction face = t < .5 ? sample.from : sample.to;
            double offset = Math.abs(.5 - t);
            var at = new Vector3d(x(p) + .5 + face.dx * offset, y(p) + .42 + face.dy * offset, z(p) + .5 + face.dz * offset);
            DISPLAYS.show(world, p, new ItemDisplays.Shown(sample.item, at, (float) (Math.PI * t), .34f));
            visible.add(p);
            return false;
        });
        DISPLAYS.keep(world, visible.toLongArray());
        shown = !visible.isEmpty();
    }

    static boolean showing(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z).stream().anyMatch(stack -> !ItemStack.isEmpty(stack));
    }
}
