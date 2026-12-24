package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import java.util.UUID;
import javax.annotation.Nullable;

/** The armed state and remaining game time travel together through chunk saves. */
public final class FissionCharge implements Component<ChunkStore> {
    public static final String ID = "CircuitryFissionCharge";
    public static final String SMALL = "Circuitry_Fission_Charge";
    public static final String LARGE = "Circuitry_Nova_Charge";
    public static final BuilderCodec<FissionCharge> CODEC = BuilderCodec.builder(FissionCharge.class, FissionCharge::new)
        .append(new KeyedCodec<>("Large", Codec.BOOLEAN), (c, v) -> c.large = v, c -> c.large).add()
        .append(new KeyedCodec<>("Extended", Codec.BOOLEAN), (c, v) -> c.extended = v, c -> c.extended).add()
        .append(new KeyedCodec<>("Igniter", Codec.UUID_STRING), (c, v) -> c.igniter = v, c -> c.igniter).add()
        .append(new KeyedCodec<>("Fuse", Codec.INTEGER), (c, v) -> c.fuse = Math.clamp(v, 0, 100), c -> c.fuse).add()
        .append(new KeyedCodec<>("Phase", Codec.DOUBLE), (c, v) -> c.clock.restore(v), c -> c.clock.phase()).add()
        .append(new KeyedCodec<>("WaitForLow", Codec.BOOLEAN), (c, v) -> c.waitForLow = v, c -> c.waitForLow).add()
        .build();

    private boolean large, waitForLow, extended;
    private boolean warned;
    private UUID igniter;
    private int fuse;
    private final PowerClock.Steps clock = new PowerClock.Steps();

    public int radius() { return large ? 20 : 14; }
    public boolean extended() { return extended; }
    public int reach() { return extended ? BlastWave.extendedReach(radius()) : radius(); }
    public void setExtended(boolean value) { if (fuse == 0) extended = value; }
    public int fuse() { return fuse; }
    @Nullable UUID igniter() { return igniter; }
    public void arm() { arm(null); }
    public void arm(@Nullable UUID actor) {
        if (fuse != 0) return;
        igniter = actor;
        waitForLow = false;
        warned = false;
        clock.restore(0);
        fuse = 100;
    }

    void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (fuse == 0) {
            if (SignalInputs.level(world, x, y, z) == 0) {
                if (waitForLow) {
                    waitForLow = false;
                    BlockEntities.markChanged(world, x, y, z);
                }
                return;
            }
            if (waitForLow) return;
            arm();
        }
        if (!warned) {
            FissionPlants.warn(world, pos, large ? "Nova Charge" : "Fission Charge", radius(), extended, fuse);
            warned = true;
        }
        Blocks.setState(world, x, y, z, "Armed");
        fuse = Math.max(0, fuse - clock.advance(world.getTps()));
        if (fuse == 0) {
            clock.restore(0);
            if ((igniter == null || BlastWave.mayOperate(world, x, y, z, igniter, true))
                    && FissionPlants.blast(world, pos, radius(), extended, this)) return;
            if (FissionPlants.charge(world, x, y, z) != this) return;
            igniter = null;
            // A denied blast is disarmed. A continuously powered line cannot keep retrying it.
            waitForLow = true;
            Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    @Override
    public FissionCharge clone() {
        var copy = new FissionCharge();
        copy.large = large;
        copy.igniter = igniter;
        copy.extended = extended;
        copy.waitForLow = waitForLow;
        copy.fuse = fuse;
        copy.clock.restore(clock.phase());
        return copy;
    }
}
