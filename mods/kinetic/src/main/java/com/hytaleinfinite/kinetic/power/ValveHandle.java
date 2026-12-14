package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.ui.ValvePage;
import java.util.List;
import javax.annotation.Nullable;

/** A single turn of a shaft, measured in degrees about the front of the handle. */
public final class ValveHandle implements Component<ChunkStore> {
    private static final String ID = "KineticValveHandle";
    private static final int RPM = 32;
    private static final double COOLDOWN = 4.0 / 20;

    private static final BuilderCodec<ValveHandle> CODEC = BuilderCodec.builder(ValveHandle.class, ValveHandle::new)
        .documentation("Turns a shaft by a chosen angle on each use.")
        .append(new KeyedCodec<>("Angle", Codec.INTEGER), (h, v) -> h.angle = limit(v), h -> h.angle)
        .documentation("Degrees counterclockwise, negative for clockwise.").add()
        .append(new KeyedCodec<>("Remaining", Codec.DOUBLE),
            (h, v) -> h.remaining = Double.isFinite(v) ? Math.clamp(v, -180, 180) : 0, h -> h.remaining)
        .documentation("Signed degrees left in the current turn.").add()
        .build();

    private static ComponentType<ChunkStore, ValveHandle> type;
    private int angle = 45;
    private double remaining;
    private double cooldown;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(ValveHandle.class, ID, CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(ValveInteraction.ID, ValveInteraction.class, ValveInteraction.CODEC);
        Inspector.register(ValveHandle::inspect);
        BlockScreen.register(ID, ValvePage::open);
        WrenchInteraction.register((world, buffer, player, pos) -> at(world, pos.x, pos.y, pos.z) != null
            && BlockScreen.open(ID, player, buffer.getStore(), world, pos));
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker handles = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(handles);
        WorldTicks.register(world -> {
            for (long pos : handles.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                ValveHandle handle = at(world, x, y, z);
                if (handle != null) {
                    handle.tick(world, x, y, z);
                }
            }
        });
    }

    @Nullable
    public static ValveHandle at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public int angle() {
        return angle;
    }

    public boolean turning() {
        return remaining != 0;
    }

    private static int limit(int degrees) {
        return degrees == 0 ? 1 : Math.clamp(degrees, -180, 180);
    }

    public static boolean configure(World world, int x, int y, int z, int degrees) {
        ValveHandle handle = at(world, x, y, z);
        if (handle == null || handle.turning()) {
            return false;
        }
        if (handle.angle != limit(degrees)) {
            handle.angle = limit(degrees);
            BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }

    /** A crouched use reverses this turn only. A driven handle follows its shaft passively. */
    public static boolean turn(World world, int x, int y, int z, boolean reverse) {
        ValveHandle handle = at(world, x, y, z);
        if (handle == null || handle.turning() || handle.cooldown > 1e-8) {
            return false;
        }
        var node = KineticNetworks.of(world).node(x, y, z);
        if (node == null || node.network().status() != KineticNetworks.Status.IDLE) {
            return false;
        }
        int degrees = reverse ? -handle.angle : handle.angle;
        if (!KineticSource.set(world, x, y, z, speed(degrees, world.getTps()))) {
            return false;
        }
        handle.remaining = degrees;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    /** At one RPM a shaft covers six degrees a second. Shorten the final step to meet the target. */
    private static float speed(double degrees, int tps) {
        return (float) Math.clamp(degrees * Math.max(1, tps) / 6, -RPM, RPM);
    }

    private void tick(World world, int x, int y, int z) {
        int tps = Math.max(1, world.getTps());
        if (!turning()) {
            cooldown = Math.max(0, cooldown - 1.0 / tps);
            return;
        }
        var node = KineticNetworks.of(world).node(x, y, z);
        if (node == null) {
            return;
        }
        if (node.network().status() == KineticNetworks.Status.IDLE) {
            // Wait for the next solve. Restore the drive if the section woke mid-turn.
            KineticSource.set(world, x, y, z, speed(remaining, tps));
            return;
        }
        double step = node.speed() * 6.0 / tps;
        if (remaining * step <= 0 || Math.abs(step) + 1e-6 >= Math.abs(remaining)) {
            // Release our drive on a stall as well as at the end of the turn.
            remaining = 0;
            cooldown = COOLDOWN;
        } else {
            remaining -= step;
        }
        float next = speed(remaining, tps);
        if (!turning() || next != node.speed()) {
            KineticSource.set(world, x, y, z, next);
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        ValveHandle handle = at(world, x, y, z);
        if (handle != null) {
            lines.add("Turn: " + Math.abs(handle.angle) + "° " + (handle.angle > 0 ? "counterclockwise" : "clockwise"));
            if (handle.turning()) {
                lines.add((int) Math.ceil(Math.abs(handle.remaining)) + "° left " +
                    (handle.remaining > 0 ? "counterclockwise" : "clockwise"));
            }
            lines.add("Use a wrench to set the angle. Crouch to reverse one turn.");
        }
    }

    @Override
    public ValveHandle clone() {
        ValveHandle copy = new ValveHandle();
        copy.angle = angle;
        copy.remaining = remaining;
        copy.cooldown = cooldown;
        return copy;
    }
}
