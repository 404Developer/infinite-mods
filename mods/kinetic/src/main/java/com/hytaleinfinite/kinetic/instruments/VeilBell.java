package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.blockset.BlockSetModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.spawning.assets.spawns.LightType;
import com.hypixel.hytale.server.spawning.assets.spawns.config.WorldNPCSpawn;
import com.hypixel.hytale.server.spawning.suppression.component.ChunkSuppressionEntry;
import com.hypixel.hytale.server.spawning.suppression.component.SpawnSuppressionController;
import com.hypixel.hytale.server.spawning.util.LightRangePredicate;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.ints.IntSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Survey low-light world spawns as if it were night. Populations, moon phases and actual spawn rolls stay with the game. */
public final class VeilBell {
    private record Rule(IntSet floors, IntSet environments, int role, LightRangePredicate light) {
        boolean fits(int floor, int environment, byte level, int y, @Nullable ChunkSuppressionEntry suppression) {
            if (!floors.contains(floor) || !light.testLight(level)
                || environments != null && !environments.isEmpty() && !environments.contains(environment)) return false;
            if (suppression != null) {
                for (var span : suppression.getSuppressionSpans()) {
                    if (span.getMinY() <= y && y <= span.getMaxY() && span.includesRole(role)) return false;
                }
            }
            return true;
        }
    }

    private final Map<UUID, Long> held = new HashMap<>();
    private long sampled = Long.MIN_VALUE;
    private final List<Rule> rules = new ArrayList<>();

    private List<Rule> rules(World world) {
        if (sampled == world.getTick()) return rules;
        sampled = world.getTick();
        rules.clear();
        var assets = WorldNPCSpawn.getAssetMap();
        var sets = BlockSetModule.getInstance();
        var npc = NPCPlugin.get();
        if (assets == null || sets == null || npc == null) return rules;
        for (var spawn : assets.getAssetMap().values()) {
            var range = spawn.getLightRange(LightType.Light);
            if (range == null || range.length != 2 || range[1] > 50 || spawn.getNPCs() == null) continue;
            var light = new LightRangePredicate();
            light.setLightRange(range);
            for (var entry : spawn.getNPCs()) {
                var floors = sets.getBlockSets().get(entry.getSpawnBlockSetIndex());
                if (floors == null || floors.isEmpty() || entry.getWeight() <= 0) continue;
                int role = npc.getIndex(entry.getId());
                if (role >= 0) rules.add(new Rule(floors, spawn.getEnvironmentIds(), role, light));
            }
        }
        return rules;
    }

    /** Check feet above the floor, only in loaded sections. Require dry space for a standing creature. */
    private static boolean candidate(World world, List<Rule> rules, int x, int y, int z) {
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) return false;
        var store = ref.getStore();
        var blocks = store.getComponent(ref, BlockSection.getComponentType());
        int i = x & ChunkUtil.SIZE_MASK, j = y & ChunkUtil.SIZE_MASK, k = z & ChunkUtil.SIZE_MASK;
        if (blocks == null || blocks.get(i, j, k) != 0) return false;
        int floor;
        if (j == 0) {
            var below = Blocks.sectionRef(world, x, y - 1, z);
            if (below == null) return false;
            var other = store.getComponent(below, BlockSection.getComponentType());
            if (other == null) return false;
            floor = other.get(i, ChunkUtil.SIZE_MASK, k);
        } else floor = blocks.get(i, j - 1, k);
        if (floor == 0 || !Blocks.isClear(Blocks.type(world, x, y + 1, z))
            || Fluids.fluid(world, x, y, z) != null || Fluids.fluid(world, x, y + 1, z) != null) return false;
        var zones = store.getComponent(ref, EnvironmentSection.getComponentType());
        if (zones == null || !blocks.hasGlobalLight()) return false;
        int environment = zones.get(i, j, k);
        byte level = LightRangePredicate.calculateLightValue(blocks, i, j, k, 0);
        var type = SpawnSuppressionController.getResourceType();
        var controller = type == null ? null : world.getEntityStore().getStore().getResource(type);
        var suppression = controller == null ? null : controller.getChunkSuppressionMap().get(ChunkUtil.indexChunkFromBlock(x, z));
        for (var rule : rules) if (rule.fits(floor, environment, level, y, suppression)) return true;
        return false;
    }

    private void scan(World world, int x, int y, int z, int radius) {
        if (world.getPlayerRefs().isEmpty()) return;
        var store = world.getEntityStore().getStore();
        for (long pos : grounds(world, x, y, z, radius)) {
            var marker = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .18, BlockPos.z(pos) + .5);
            ParticleUtil.spawnParticleEffect("Kinetic_Veil_Puff", marker, store);
        }
    }

    /** Loaded low-light spawning grounds at the feet of a potential creature. */
    public static List<Long> grounds(World world, int x, int y, int z, int radius) {
        if (radius < 0 || radius > 10) return List.of();
        var rules = Radio.spectrum(world).veil.rules(world);
        if (rules.isEmpty()) return List.of();
        var points = new ArrayList<Long>();
        for (int dy = -radius; dy <= radius; dy++) for (int dx = -radius; dx <= radius; dx++) {
            int square = radius * radius - dy * dy - dx * dx;
            if (square < 0) continue;
            int span = (int) Math.sqrt(square);
            for (int dz = -span; dz <= span; dz++) {
                if (!candidate(world, rules, x + dx, y + dy, z + dz)) continue;
                points.add(BlockPos.pack(x + dx, y + dy, z + dz));
                if (points.size() == 320) return points;
            }
        }
        return points;
    }

    static long cooldown(World world) { return Math.max(1, (65L * world.getTps() + 19) / 20); }

    static void ring(World world, Instrument bell, int x, int y, int z) {
        if (world.getTick() < bell.veilReady) return;
        bell.veilReady = world.getTick() + cooldown(world);
        Radio.spectrum(world).veil.scan(world, x, y, z, 10);
    }

    public static void carried(World world, Instrument bell, Vector3dc center) {
        if (world.getTick() < bell.veilReady) return;
        bell.veilReady = world.getTick() + cooldown(world);
        Radio.spectrum(world).veil.scan(world, (int) Math.floor(center.x()), (int) Math.floor(center.y()),
            (int) Math.floor(center.z()), 3);
    }

    void tick(World world) {
        long now = world.getTick();
        if (now % 5 != 0) return;
        held.values().removeIf(until -> until <= now);
        for (var viewer : world.getPlayerRefs()) {
            var ref = viewer.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore() || held.containsKey(viewer.getUuid())) continue;
            var hand = InventoryComponent.getItemInHand(ref.getStore(), ref);
            if (ItemStack.isEmpty(hand) || !Instruments.VEIL.equals(hand.getItemId())) continue;
            var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (pose == null) continue;
            held.put(viewer.getUuid(), now + cooldown(world));
            var at = pose.getPosition();
            scan(world, (int) Math.floor(at.x()), (int) Math.floor(at.y()), (int) Math.floor(at.z()), 3);
        }
    }
}
