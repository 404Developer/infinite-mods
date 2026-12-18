package com.hytaleinfinite.kinetic.farm;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.PrefabFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** Ask the native farming system to grow this species. It chooses and checks its own mature tree. */
final class TreeGrowth implements Resource<EntityStore> {
    private static ResourceType<EntityStore, TreeGrowth> type;
    private final Map<Long, Pending> growing = new HashMap<>();
    private record Pending(FarmingBlock root, long until, @Nullable ItemStack paid) {}
    private record Stage(FarmingBlock root, FarmingStageData before, PrefabFarmingStageData tree) {}

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(TreeGrowth.class, TreeGrowth::new);
        WorldTicks.register(world -> of(world).finish(world));
    }

    @Override public TreeGrowth clone() { return new TreeGrowth(); }

    private static TreeGrowth of(World world) {
        return world.getEntityStore().getStore().getResource(type);
    }

    private void finish(World world) {
        if (growing.isEmpty()) return;
        for (var it = growing.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            long pos = entry.getKey();
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var job = entry.getValue();
            var same = job.root == BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
            if (same && world.getTick() < job.until) continue;
            it.remove();
            if (same && job.paid != null && sapling(world, x, y, z)) {
                DroppedItems.drop(world, x + .5, y + .6, z + .5, job.paid);
            }
        }
    }

    private static boolean sapling(World world, int x, int y, int z) {
        var block = Blocks.type(world, x, y, z);
        return block != null && block.getId().startsWith(FieldMaterials.SAPLING) && block.getFarming() != null;
    }

    @Nullable
    private static Stage stage(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        if (!world.isInThread() || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            || !sapling(world, x, y, z) || of(world).growing.containsKey(pos)
            || Blocks.origin(world, x, y, z) != pos || BlockMotion.occupied(world, pos)
            || Fluids.fluid(world, x, y, z) != null) return null;
        for (int i = 1; i <= 2; i++) {
            if (!BlockMotion.clear(world, BlockPos.pack(x, y + i, z)) || Fluids.fluid(world, x, y + i, z) != null) return null;
        }
        var root = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        var data = Blocks.type(world, x, y, z).getFarming();
        if (root == null || data.getStages() == null || root.getGrowthProgress() >= 1) return null;
        var name = root.getCurrentStageSet();
        if (name == null || !data.getStages().containsKey(name)) name = data.getStartingStageSet();
        var steps = name == null ? null : data.getStages().get(name);
        if (steps == null || steps.length < 2 || !(steps[steps.length - 1] instanceof PrefabFarmingStageData tree)
            || tree.getPrefabStages() == null || steps[0] == null) return null;
        return new Stage(root, steps[0], tree);
    }

    static boolean ready(World world, int x, int y, int z) {
        return stage(world, x, y, z) != null;
    }

    static boolean grow(World world, int x, int y, int z, @Nullable ItemStack paid) {
        var stage = stage(world, x, y, z);
        if (stage == null) return false;
        var entity = BlockModule.getBlockEntity(world, x, y, z);
        var section = Blocks.sectionRef(world, x, y, z);
        if (entity == null || section == null) return false;
        var jobs = of(world).growing;
        long pos = BlockPos.pack(x, y, z);
        jobs.put(pos, new Pending(stage.root, world.getTick() + 5L * world.getTps(), paid));
        try {
            stage.tree.apply(entity.getStore(), section, entity, x, y, z, stage.before);
            return true;
        } catch (RuntimeException failure) {
            jobs.remove(pos);
            throw failure;
        }
    }
}
