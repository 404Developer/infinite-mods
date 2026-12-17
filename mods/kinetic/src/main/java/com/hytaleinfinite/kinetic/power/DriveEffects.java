package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Bits;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** One brief, client-animated chase around the shaft when its speed changes. */
public final class DriveEffects implements KineticNetworks.ChangeListener {
    private final Map<World, Budget> worlds = Collections.synchronizedMap(new WeakHashMap<>());

    private static final class Budget {
        long tick = -1;
        int left;
        final Long2LongOpenHashMap recent = new Long2LongOpenHashMap();

        boolean ready(long now, long pos) {
            if (tick != now) {
                tick = now;
                left = 8;
                recent.values().removeIf((long until) -> until <= now);
            }
            return left > 0 && !recent.containsKey(pos);
        }
    }

    @Override
    public void changed(World world, long pos, Direction front, @Nullable KineticNetworks.Node before, KineticNetworks.Node after) {
        if (world.getPlayerRefs().isEmpty()) return;
        var tier = DriveRules.current().tier(after.speed());
        if (tier == DriveRules.Tier.NONE || before != null && before.speed() == after.speed()) return;
        var axis = after.speed() < 0 ? front.opposite() : front;
        String way = axis.name().charAt(0) + axis.name().substring(1).toLowerCase(Locale.ROOT);
        var budget = worlds.computeIfAbsent(world, w -> new Budget());
        if (!budget.ready(world.getTick(), pos)) return;
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        var viewers = Bits.near(world, at);
        if (viewers.isEmpty()) return;
        budget.left--;
        budget.recent.put(pos, world.getTick() + Math.max(1, world.getTps() / 3));
        ParticleUtil.spawnParticleEffect("Kinetic_Ring_" + tier.label() + "_" + way, at, viewers, world.getEntityStore().getStore());
    }
}
