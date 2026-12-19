package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Bits;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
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
        int puffs;
        final LongLinkedOpenHashSet stalled = new LongLinkedOpenHashSet();
        final Long2LongOpenHashMap puffAfter = new Long2LongOpenHashMap();
        final Long2LongOpenHashMap recent = new Long2LongOpenHashMap();

        void reset(long now) {
            if (tick != now) {
                tick = now;
                var settings = KineticSettings.current();
                left = settings.rotationRingBudget();
                puffs = settings.stressPuffBudget();
                recent.values().removeIf((long until) -> until <= now);
            }
        }
    }

    /** Cycle through stalls in delivery order, including factories bigger than the packet budget. */
    public void tick(World world) {
        var budget = worlds.get(world);
        if (budget == null || budget.stalled.isEmpty()) return;
        long now = world.getTick();
        budget.reset(now);
        var networks = KineticNetworks.of(world);
        boolean occupied = !world.getPlayerRefs().isEmpty();
        int checks = Math.min(64, budget.stalled.size());
        for (int i = 0; i < checks && budget.puffs > 0; i++) {
            long pos = budget.stalled.removeFirstLong();
            var node = networks.node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (node == null || node.network().status() != KineticNetworks.Status.OVERSTRESSED) {
                budget.puffAfter.remove(pos);
                continue;
            }
            budget.stalled.add(pos);
            if (!occupied || budget.puffAfter.get(pos) > now) continue;
            budget.puffAfter.put(pos, now + Math.max(1, world.getTps()));
            puff(world, budget, pos, "Kinetic_Overload");
        }
    }

    private void puff(World world, Budget budget, long pos, String effect) {
        budget.reset(world.getTick());
        if (budget.puffs <= 0) return;
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        var viewers = Bits.near(world, at);
        if (viewers.isEmpty()) return;
        budget.puffs--;
        ParticleUtil.spawnParticleEffect(effect, at, viewers, world.getEntityStore().getStore());
    }

    @Override
    public void changed(World world, long pos, Direction front, @Nullable KineticNetworks.Node before, KineticNetworks.Node after) {
        if (after.network().status() == KineticNetworks.Status.OVERSTRESSED) {
            if (KineticSettings.current().stressPuffBudget() > 0) {
                worlds.computeIfAbsent(world, w -> new Budget()).stalled.add(pos);
            }
            return;
        }
        if (before != null && before.network().status() == KineticNetworks.Status.OVERSTRESSED) {
            var budget = worlds.get(world);
            if (budget != null) {
                budget.stalled.remove(pos);
                budget.puffAfter.remove(pos);
                if (after.network().status() == KineticNetworks.Status.RUNNING) puff(world, budget, pos, "Kinetic_Recovery");
            }
        }
        // Discovering a running factory as its chunks load is not a speed change.
        if (before == null || before.speed() == after.speed() || KineticSettings.current().rotationRingBudget() == 0
                || world.getPlayerRefs().isEmpty()) return;
        var tier = DriveRules.current().tier(after.speed());
        if (tier == DriveRules.Tier.NONE) return;
        var axis = after.speed() < 0 ? front.opposite() : front;
        String way = axis.name().charAt(0) + axis.name().substring(1).toLowerCase(Locale.ROOT);
        var budget = worlds.computeIfAbsent(world, w -> new Budget());
        budget.reset(world.getTick());
        if (budget.left <= 0 || budget.recent.containsKey(pos)) return;
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        var viewers = Bits.near(world, at);
        if (viewers.isEmpty()) return;
        budget.left--;
        budget.recent.put(pos, world.getTick() + Math.max(1, world.getTps() / 3));
        ParticleUtil.spawnParticleEffect("Kinetic_Ring_" + tier.label() + "_" + way, at, viewers, world.getEntityStore().getStore());
    }
}
