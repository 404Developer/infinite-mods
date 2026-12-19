package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticControl;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import javax.annotation.Nullable;

/** The set point survives a stopped shaft, a missing cog and reloading the world. */
public final class SpeedController implements Component<ChunkStore> {
    public static final String ID = "KineticSpeedController";
    public static final BuilderCodec<SpeedController> CODEC = BuilderCodec.builder(SpeedController.class, SpeedController::new)
        .documentation("Sets the output RPM where a shaft meets a large cog above it.")
        .append(new KeyedCodec<>("Target", Codec.INTEGER), (c, v) -> c.target = limit(v), c -> c.target)
        .documentation("Signed RPM, or zero to disconnect the cog.")
        .add().build();

    private static ComponentType<ChunkStore, SpeedController> type;
    private int target = 16;

    public static void register(ComponentType<ChunkStore, SpeedController> component) {
        type = component;
        CarriedComponent.register("Kinetic_Rotation_Speed_Controller", type);
        KineticControl.register(KineticShape.CONTROLLER, (world, x, y, z) -> {
            SpeedController c = get(world, x, y, z);
            return c == null ? null : new KineticControl(c.target, false);
        });
    }

    @Nullable
    public static SpeedController get(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    private static int limit(int rpm) {
        int max = KineticSource.maxSpeed();
        return Math.clamp(rpm, -max, max);
    }

    public int target() {
        return target;
    }

    public static boolean set(World world, int x, int y, int z, int rpm) {
        SpeedController c = get(world, x, y, z);
        if (c == null) {
            return false;
        }
        int next = limit(rpm);
        if (c.target != next) {
            c.target = next;
            BlockEntities.markChanged(world, x, y, z);
            KineticNetworks.of(world).controlChanged(x, y, z);
        }
        return true;
    }

    public static boolean hasCog(World world, int x, int y, int z) {
        KineticBlock base = KineticBlock.of(Blocks.type(world, x, y, z));
        KineticBlock cog = KineticBlock.of(Blocks.type(world, x, y + 1, z));
        return base != null && cog != null && KineticNetworks.couples(base.shape(), base.front(Blocks.rotation(world, x, y, z)),
            cog.shape(), cog.front(Blocks.rotation(world, x, y + 1, z)));
    }

    @Override
    public SpeedController clone() {
        SpeedController copy = new SpeedController();
        copy.target = target;
        return copy;
    }
}
