package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;

/** A manual latch or a live signal can hold a fixture open. The block state saves the latch. */
public final class SignalFittings implements Component<ChunkStore> {
    private static final Map<String, Fitting> FITTINGS = new HashMap<>();
    private static ComponentType<ChunkStore, SignalFittings> type;

    public static void setup(JavaPlugin plugin) {
        var codec = BuilderCodec.builder(SignalFittings.class, SignalFittings::new)
            .documentation("A light or shutter operated by a wrench or a signal.").build();
        type = plugin.getChunkStoreRegistry().registerComponent(SignalFittings.class, "InfiniteFixture", codec);
        WrenchInteraction.register((world, buffer, player, pos) -> toggle(world, pos.x, pos.y, pos.z));
    }

    public static void register(String mod, String... themes) {
        for (String theme : themes) {
            String base = mod + "_" + theme + "_";
            new Fitting("On", Blocks.DEFAULT_STATE, null).bind(base + "Strip_Light");
            String motor = "SFX_" + mod + "_Shutter";
            new Fitting("Open", "Closed", motor).bind(base + "Service_Shutter");
            new Fitting("Open", "Closed", motor).bind(base + "Floor_Hatch");
        }
    }

    public static boolean toggle(World world, int x, int y, int z) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        var fitting = base == null ? null : FITTINGS.get(base.getId());
        if (fitting == null || BlockEntities.get(type, world, x, y, z) == null) {
            return false;
        }
        if (SignalInputs.level(world, x, y, z) == 0) {
            String now = Blocks.state(world, x, y, z);
            fitting.change(world, x, y, z, now.equals("Manual") ? fitting.off : "Manual");
        }
        return true;
    }

    private record Fitting(String on, String off, String motor) implements SignalInputs.Receiver {
        void bind(String id) {
            SignalInputs.register(id, this);
            FITTINGS.put(id, this);
        }

        @Override
        public void changed(World world, int x, int y, int z, int before, int level) {
            String now = Blocks.state(world, x, y, z);
            if (!now.equals("Manual") && now.equals(on) != (level > 0)) {
                change(world, x, y, z, level > 0 ? on : off);
            }
        }

        private void change(World world, int x, int y, int z, String state) {
            if (!Blocks.setState(world, x, y, z, state) || motor == null) {
                return;
            }
            int sound = SoundEvent.getAssetMap().getIndexOrDefault(motor, -1);
            if (sound >= 0) {
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5,
                    world.getEntityStore().getStore());
            }
        }
    }

    @Override
    @Nonnull
    public SignalFittings clone() {
        return new SignalFittings();
    }
}
