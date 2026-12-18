package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.fluid.Spout;
import java.util.concurrent.ThreadLocalRandom;

/** Only a sampled, exposed roof weathers. No clocks, chunk scans or stored data per tile. */
public final class RoofPatina implements BlockMotion.SurfaceWeathering {
    private static final BuilderCodec<RoofPatina> CODEC = BuilderCodec.builder(RoofPatina.class, RoofPatina::new)
        .documentation("Age one exposed copper roof surface by one stage.").build();

    static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(com.hypixel.hytale.server.core.asset.type.blocktick.config.RandomTickProcedure.CODEC)
            .register("KineticRoofPatina", RoofPatina.class, CODEC);
    }

    @Override
    public void onRandomTick(Store<ChunkStore> store, CommandBuffer<ChunkStore> buffer, BlockSection section,
                             int x, int y, int z, int index, BlockType block) {
        int samples = KineticSettings.current().copperWeatherSamples();
        if (samples == 0 || ThreadLocalRandom.current().nextInt(samples) != 0) return;
        var world = store.getExternalData().getWorld();
        // A player or machine may move, remove or seal the sampled tile before the edit.
        world.execute(() -> {
            if (Blocks.section(world, x, y, z) == section) expose(world, x, y, z, block);
        });
    }

    public static boolean expose(World world, int x, int y, int z, BlockType sampled) {
        if (sampled == null || !(sampled.getRandomTickProcedure() instanceof RoofPatina)
                || Blocks.type(world, x, y, z) != sampled || Blocks.type(world, x, y + 1, z) != BlockType.EMPTY
                || Spout.at(world, x, y + 2, z) != null || Deployer.at(world, x, y + 2, z) != null) return false;
        var drives = KineticNetworks.of(world);
        if (drives.isCarried(x, y, z) || drives.carrying(x, y, z) != null) return false;
        String next = CopperWork.next(world, x, y, z, "Water");
        return next != null && CopperWork.apply(world, x, y, z, "Water", next);
    }
}
