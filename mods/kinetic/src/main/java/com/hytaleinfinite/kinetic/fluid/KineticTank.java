package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** One section saves only its share of the liquid, even if part of a tank is unloaded. */
public final class KineticTank implements Component<ChunkStore>, FluidPorts {
    static final String ID = "KineticTank";
    static ComponentType<ChunkStore, KineticTank> type;
    public static final int CAPACITY = 8_000;
    public static final BuilderCodec<KineticTank> CODEC = BuilderCodec.builder(KineticTank.class, KineticTank::new)
        .documentation("One section of a mechanical or creative fluid tank.")
        .append(new KeyedCodec<>("Creative", Codec.BOOLEAN), (t, v) -> t.creative = v, t -> t.creative)
        .documentation("Provides endless fluid or drains a line.").add()
        .append(new KeyedCodec<>("Selection", Codec.INTEGER), (t, v) -> t.selection = Math.clamp(v, 0, 2), t -> t.selection)
        .documentation("Creative mode, from water to lava to drain.").add()
        .append(new KeyedCodec<>("Covered", Codec.BOOLEAN), (t, v) -> t.covered = v, t -> t.covered)
        .documentation("Whether the shutters cover the windows.").add()
        .append(new KeyedCodec<>("Contents", FluidStore.CODEC), (t, v) -> t.share.set(v.fluid(), v.amount()), t -> t.share)
        .documentation("This section's share of the liquid.").add()
        .build();

    boolean creative;
    boolean covered;
    int selection;
    final FluidStore share = new FluidStore(CAPACITY);

    // Only valid while loaded. A save or a clone must never copy a link to a live tank.
    long position;
    BlockModule.BlockStateInfo info;
    TankVolume volume;
    int level;

    @Nullable
    public static KineticTank at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    @Override
    public FluidPort fluidPort(@Nullable Direction side) {
        return volume;
    }

    /** The amount saved with this block, independent of its current neighbours. */
    public int storedAmount() {
        return share.amount();
    }

    String state() {
        if (creative) {
            return switch (selection) {
                case 1 -> "Lava";
                case 2 -> "Drain";
                default -> Blocks.DEFAULT_STATE;
            };
        }
        if (covered) {
            return "Covered";
        }
        if (level == 0 || volume == null) {
            return Blocks.DEFAULT_STATE;
        }
        return ("Lava".equals(volume.fluid()) ? "Lava" : "Fill") + level;
    }

    @Override
    public KineticTank clone() {
        KineticTank copy = new KineticTank();
        copy.creative = creative;
        copy.selection = selection;
        copy.covered = covered;
        copy.share.set(share.fluid(), share.amount());
        return copy;
    }
}
