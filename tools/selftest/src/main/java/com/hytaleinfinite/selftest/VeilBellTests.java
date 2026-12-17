package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkLightDataBuilder;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.VeilBell;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A tiny controlled patch of plains inside the remote-only test world's empty section. */
record VeilBellTests(SelfTest test, World world, int x, int y, int z) {
    void run() {
        test.expect(Airing.HAUNTING.treats(new ItemStack(Instruments.BELL)), "a haunting stream accepts the Workshop Bell");
        test.place(x, y, z, Instruments.VEIL, UP);
        InstrumentUse.adjust(world, x, y, z, false, null, false);
        var bell = Instrument.at(world, x, y, z);
        long until = world.getTick() + (65L * world.getTps() + 19) / 20;
        test.expect(bell != null && bell.count() == 1 && bell.nextSurvey() == until,
            "the Veil Bell recharges for 65 signal steps");
        if (bell != null) {
            VeilBell.carried(world, bell, new Vector3d(x, y, z));
            test.expect(bell.nextSurvey() == until, "a carried sample cannot bypass a ringing bell's cooldown");
        }
        for (int i = 1; i <= 4; i++) test.place(x + i, y - 1, z, "Soil_Dirt", UP);
        test.place(x + 3, y + 1, z, "Rock_Stone", UP);
        var ref = Blocks.sectionRef(world, x, y, z);
        var store = ref.getStore();
        var section = store.getComponent(ref, BlockSection.getComponentType());
        var zone = EnvironmentSection.getComponentType();
        var original = store.getComponent(ref, zone);
        var prior = section.getGlobalLight();
        int plains = Environment.getAssetMap().getIndex("Env_Zone1_Plains");
        try {
            store.putComponent(ref, zone, new EnvironmentSection(plains));
            var light = new ChunkLightDataBuilder(section.getGlobalChangeCounter());
            light.setBlockLight((x + 2) & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK,
                (byte) 15, (byte) 15, (byte) 15);
            section.setGlobalLight(light);
            var near = VeilBell.grounds(world, x, y, z, 3);
            var far = VeilBell.grounds(world, x, y, z, 10);
            test.expect(near.contains(BlockPos.pack(x + 1, y, z)) && !near.contains(BlockPos.pack(x + 4, y, z))
                && far.contains(BlockPos.pack(x + 4, y, z)), "the placed bell sees farther than a carried bell · "
                + near.size() + "/" + far.size() + " plains " + plains);
            test.expect(!far.contains(BlockPos.pack(x + 2, y, z)) && !far.contains(BlockPos.pack(x + 3, y, z)),
                "illumination and a low ceiling exclude two otherwise suitable tiles");
        } finally {
            if (original != null) store.putComponent(ref, zone, original);
            else store.removeComponent(ref, zone);
            if (prior != null) section.setGlobalLight(prior);
            else section.invalidateGlobalLight();
            for (int i = 1; i <= 4; i++) test.place(x + i, y - 1, z, "air", UP);
            test.place(x + 3, y + 1, z, "air", UP);
            test.place(x, y, z, "air", UP);
        }
    }
}
