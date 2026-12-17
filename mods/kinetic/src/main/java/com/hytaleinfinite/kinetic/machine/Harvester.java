package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import java.util.List;
import org.joml.Vector3i;

/** Side shafts let a row of heads share a drive. Each checks the crop at the front of its reel. */
public final class Harvester implements Component<ChunkStore> {
    public static final String ID = "KineticHarvester";
    public static final BuilderCodec<Harvester> CODEC = BuilderCodec.builder(Harvester.class, Harvester::new)
        .append(new KeyedCodec<>("Mounted", MobileTool.CODEC), (h, v) -> h.head = v, h -> h.head)
        .documentation("Whether the mounted harvester already worked at the current stop.").add()
        .build();
    MobileTool head = new MobileTool();
    private static final int CHECK_EVERY = 5;

    @Override
    public Harvester clone() {
        var copy = new Harvester();
        copy.head = head.clone();
        return copy;
    }

    private static Direction facing(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    public static void tick(World world, BlockTracker heads) {
        for (long pos : heads.positions(world)) {
            if (Math.floorMod(pos + world.getTick(), CHECK_EVERY) != 0) {
                continue;
            }
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (KineticNetworks.of(world).speed(x, y, z) == 0) {
                continue;
            }
            Direction front = facing(world, x, y, z);
            harvest(world, x + front.dx, y, z + front.dz);
        }
    }

    /** Keep the game's own drops and growth cycle. Some crops leave an empty bed instead. */
    static void harvest(World world, int x, int y, int z) {
        BlockType crop = Blocks.type(world, x, y, z);
        BlockType base = Blocks.withoutState(crop);
        if (base == null || !base.getId().startsWith("Plant_Crop_") || base.getFarming() == null
            || crop.getGathering() == null || !crop.getGathering().isHarvestable() || !crop.isState()) {
            return;
        }
        var rotation = Blocks.rotation(world, x, y, z);
        HarvestSeed.Batch batch = new HarvestSeed.Batch(base.getId());
        boolean picked = ScopedValue.where(HarvestSeed.ACTIVE, batch).call(() ->
            FarmingUtil.harvest(world.getChunkStore().getStore(), world.getEntityStore().getStore(), null, new Vector3i(x, y, z)));
        BlockType soil = Blocks.type(world, x, y - 1, z);
        if (picked && Blocks.type(world, x, y, z) == BlockType.EMPTY && soil != null && soil != BlockType.EMPTY
            && Blocks.place(world, x, y, z, base.getId(), rotation)) {
            batch.useOne();
        }
    }

    public static void inspect(World world, int x, int y, int z, List<String> lines) {
        BlockType block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block != null && block.getId().equals("Kinetic_Harvester")) {
            lines.add("Harvests ripe crops toward " + facing(world, x, y, z) + " at the reel's height");
        }
    }
}
