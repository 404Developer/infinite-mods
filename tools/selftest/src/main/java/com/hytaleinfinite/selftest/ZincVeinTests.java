package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.events.ChunkSectionPreLoadProcessEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.worldgen.ZincVeins;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import org.bson.BsonDocument;

record ZincVeinTests(SelfTest test, World world, int x, int z) {
    private static final List<String> HOSTS = List.of("Stone", "Slate", "Basalt", "Shale", "Calcite", "Lime", "Sandstone", "Volcanic");

    void schedule() {
        test.step(1, this::terrain);
        test.step(2, this::samples);
    }

    private void terrain() {
        var store = world.getChunkStore();
        var ids = new HashSet<Integer>();
        for (String host : HOSTS) ids.add(id("Kinetic_Zinc_Ore_" + host));
        int found = 0;
        boolean valid = true;
        for (int y : List.of(16, 48)) {
            var ref = store.getChunkSectionReferenceAtBlock(x, y, z);
            var section = ref.getStore().getComponent(ref, ChunkSection.getComponentType());
            var blocks = ref.getStore().getComponent(ref, BlockSection.getComponentType());
            int count = 0;
            for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
                if (!ids.contains(blocks.get(i))) continue;
                count++;
                valid &= section.getY() * ChunkUtil.SIZE + ChunkUtil.yFromIndex(i) >= 8;
            }
            valid &= count <= 8;
            found += count;
        }
        test.expect(valid && found > 0, "native terrain generation places zinc inside the default band · " + found);

        var ref = store.getChunkSectionReferenceAtBlock(x, 48, z);
        var parent = ref.getStore().getComponent(ref, ChunkSection.getComponentType()).getChunkColumnReference();
        var holder = ChunkStore.REGISTRY.newHolder();
        var blocks = sample("Stone");
        holder.addComponent(BlockSection.getComponentType(), blocks);
        holder.addComponent(ChunkSection.getComponentType(), new ChunkSection(parent, -11, 1, 5, false));
        ZincVeins.fresh(new ChunkSectionPreLoadProcessEvent(world, holder, false, 0));
        test.expect(ore(blocks, "Stone").isEmpty(), "an existing section of plain stone remains untouched on load");
        ZincVeins.fresh(new ChunkSectionPreLoadProcessEvent(world, holder, true, 0));
        test.expect(!ore(blocks, "Stone").isEmpty(), "only the newly generated copy receives a vein");
    }

    private void samples() {
        var normal = new KineticSettings();
        for (var host : HOSTS) {
            var first = sample(host);
            int count = ZincVeins.generate(42, -13, 0, 8, first, null, null, normal);
            var sites = ore(first, host);
            var again = sample(host);
            ZincVeins.generate(42, -13, 0, 8, again, null, null, normal);
            test.expect(count >= 5 && count <= 8 && sites.cardinality() == count && sites.equals(ore(again, host))
                    && sites.stream().allMatch(i -> ChunkUtil.yFromIndex(i) >= 8),
                "repeatable bounded zinc vein with matching host · " + host);
            var shifted = sample(host);
            ZincVeins.generate(43, -13, 0, 8, shifted, null, null, normal);
            test.expect(!sites.equals(ore(shifted, host)), "vein pattern depends on seed · " + host);
        }
        var single = options("""
            {"ZincVeins":99,"ZincClusterSize":0,"ZincMinHeight":46,"ZincMaxHeight":46}
            """);
        var rock = sample("Stone");
        int count = ZincVeins.generate(83, 3, 1, -19, rock, null, null, single);
        test.expect(count == 12 && ore(rock, "Stone").stream().allMatch(i -> ChunkUtil.yFromIndex(i) == 14),
            "clamped vein count and size respect a one-block height interval");
        var off = options("{\"ZincVeins\":-1}");
        test.expect(ZincVeins.generate(2, 2, 0, 5, rock, null, null, off) == 0
                && ZincVeins.generate(2, 2, 3, 5, rock, null, null, normal) == 0
                && ZincVeins.generate(2, 2, 1, 5, sample("Stone_Cobble"), null, null, normal) == 0,
            "disabled veins, surface rock and dressed blocks are preserved");
        var fluids = new FluidSection();
        var protectedRock = new BlockSection();
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
            protectedRock.set(i, id("Rock_Stone"), i % 3 == 1 ? 1 : 0, i % 3 == 2 ? 1 : 0);
            if (i % 3 == 0) fluids.setFluid(i, 1, (byte) 1);
        }
        test.expect(ZincVeins.generate(2, 2, 1, 5, protectedRock, fluids, null, normal) == 0,
            "zinc skips rotated, filler and waterlogged blocks");
    }

    private static KineticSettings options(String json) {
        return KineticSettings.CODEC.decode(BsonDocument.parse(json), new ExtraInfo());
    }

    private static int id(String name) {
        return BlockType.getAssetMap().getIndex(name);
    }

    private static BitSet ore(BlockSection section, String host) {
        var result = new BitSet();
        int ore = id("Kinetic_Zinc_Ore_" + host);
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) if (section.get(i) == ore) result.set(i);
        return result;
    }

    private static BlockSection sample(String host) {
        var sample = new BlockSection();
        int rock = id("Rock_" + host);
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) sample.set(i, rock, 0, 0);
        return sample;
    }
}
