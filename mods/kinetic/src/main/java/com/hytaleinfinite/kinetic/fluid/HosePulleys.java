package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;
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
        WrenchInteraction.register((world, buffer, entity, pos) -> {
            var movement = buffer.getComponent(entity, MovementStatesComponent.getComponentType());
            var states = movement == null ? null : movement.getMovementStates();
            if (!(states != null && states.crouching ? toggleSpread(world, pos.x, pos.y, pos.z)
                    : toggleBasin(world, pos.x, pos.y, pos.z))) return false;
            PlayerRef player = buffer.getComponent(entity, PlayerRef.getComponentType());
            var hose = HosePulley.at(world, pos.x, pos.y, pos.z);
            if (player != null && hose != null) {
                player.sendMessage(Message.translation(hose.basin() ? "kinetic.hose.basin"
                    : hose.spread() ? "kinetic.hose.spread" : "kinetic.hose.nozzle"));
            }
            return true;
        });
    }

    public static boolean toggleBasin(World world, int x, int y, int z) {
        var hose = HosePulley.at(world, x, y, z);
        if (hose == null) return false;
        hose.toggleBasin();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static boolean toggleSpread(World world, int x, int y, int z) {
        var hose = HosePulley.at(world, x, y, z);
        if (hose == null) return false;
        hose.toggleSpread();
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    static void splash(World world, int x, int y, int z) {
        int id = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Hose_Splash", -1);
        if (id >= 0) {
            SoundUtil.playSoundEvent3d(id, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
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
            : hose.searching() ? "Searching pool" : hose.fluid().isEmpty() ? "No source" : hose.fluid();
        lines.add("Hose · " + Math.round(hose.depth() * 10) / 10.0 + " blocks · " + status);
        lines.add("Pipe " + hose.socket() + " · Shaft " + hose.socket().opposite());
        lines.add(hose.basin() ? "Basin · finite sources · wrench for nozzle"
            : hose.spread() ? "Spread · open fill · crouch and wrench for nozzle"
            : "Nozzle · " + (hose.endless() ? "Endless supply" : "Finite sources") + " · wrench for a finite basin");
        if (!hose.basin()) {
            var settings = KineticSettings.current();
            if (!hose.spread()) lines.add("Crouch and wrench for open filling.");
            lines.add("Endless threshold · " + settings.hoseThreshold() + " connected sources");
        }
        if (hose.settled()) {
            lines.add("Nozzle Y " + hose.tip() + (hose.basin() ? " · drain from here up, fill to here"
                : hose.spread() ? " · spread out and down" : " · fill here"));
            if (!hose.fillStatus().isEmpty()) lines.add(hose.fillStatus());
        } else {
            lines.add("Lower with positive RPM. Reverse to raise. Stop to pump.");
        }
        if (hose.buffered() > 0) {
            lines.add("In hose · " + hose.buffered() + " mB " + hose.stored());
            if (hose.buffered() >= 1_000) lines.add("Reverse the pump to recover the held bucket.");
        }
    }
}
