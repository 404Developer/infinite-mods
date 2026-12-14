package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import javax.annotation.Nonnull;

/** The drum, line and intake share one pose. Late arrivals see the same depth as nearby players. */
public final class HosePulleys extends BlockTracker {
    private static final int FRAMES_PER_BLOCK = 8;

    private HosePulleys() {
        super(HosePulley.type);
    }

    public static void setup(JavaPlugin plugin) {
        HosePulley.type = plugin.getChunkStoreRegistry().registerComponent(
            HosePulley.class, HosePulley.ID, HosePulley.CODEC);
        FluidLookup.registerComponent(HosePulley.type);
        Inspector.register(HosePulleys::inspect);
    }

    public static void start(JavaPlugin plugin) {
        HosePulleys pulleys = new HosePulleys();
        plugin.getChunkStoreRegistry().registerSystem(pulleys);
        plugin.getEntityStoreRegistry().registerSystem(new HosePlacement());
        WorldTicks.register(pulleys::tick);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        HosePulley hose = buffer.getComponent(ref, HosePulley.type);
        if (hose != null) {
            hose.detach();
        }
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            BlockFrames.of(buffer.getExternalData().getWorld()).letGo(pos.x, pos.y, pos.z);
        }
    }

    private void tick(World world) {
        for (long pos : positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            HosePulley hose = HosePulley.at(world, x, y, z);
            if (hose == null) {
                continue;
            }
            float speed = KineticNetworks.of(world).speed(x, y, z);
            if (hose.tick(world, x, y, z, speed)) {
                BlockEntities.markChanged(world, x, y, z);
                KineticSounds.of(world).working(x, y, z);
            }
            float frame = Math.round(hose.depth() * FRAMES_PER_BLOCK);
            BlockFrames frames = BlockFrames.of(world);
            if (frames.frame(x, y, z) != frame) {
                frames.hold(x, y, z, frame);
            }
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        HosePulley hose = HosePulley.at(world, x, y, z);
        if (hose == null || hose.socket() == null) {
            return;
        }
        String status = hose.depth() == 0 ? "Retracted" : !hose.settled() ? "Moving"
            : hose.fluid().isEmpty() ? "No source" : hose.fluid();
        lines.add("Hose · " + Math.round(hose.depth() * 10) / 10.0 + " blocks · " + status);
        lines.add("Pipe " + hose.socket() + " · Shaft " + hose.socket().opposite());
        if (hose.buffered() > 0) {
            lines.add("In hose · " + hose.buffered() + " mB " + hose.stored());
        }
    }
}
