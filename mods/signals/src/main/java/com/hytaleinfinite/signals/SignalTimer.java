package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** Time left on a placed button or lamp, in whole simulation steps. Pauses while unloaded. */
public final class SignalTimer implements Component<ChunkStore> {
    static final String ID = "InfiniteSignalTimer";
    static final int PULSE = 20;
    static final int AFTERGLOW = 4;
    static ComponentType<ChunkStore, SignalTimer> type;
    public static final BuilderCodec<SignalTimer> CODEC = BuilderCodec.builder(SignalTimer.class, SignalTimer::new)
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (t, n) -> t.remaining = Math.clamp(n, 0, PULSE + 1), t -> t.remaining)
        .documentation("Remaining steps of a button pulse or a lamp's turn-off delay.").add().build();

    int remaining;

    @Override
    public SignalTimer clone() {
        SignalTimer timer = new SignalTimer();
        timer.remaining = remaining;
        return timer;
    }

    @Nullable
    public static SignalTimer at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public int remaining() {
        return remaining;
    }

    static boolean press(World world, int x, int y, int z) {
        String state = Blocks.state(world, x, y, z);
        if (SwitchAppearance.powered(state) || at(world, x, y, z) == null
            || !Blocks.setState(world, x, y, z, SwitchAppearance.move(state, true))) {
            return false;
        }
        // The next boundary samples the press. Release exactly PULSE boundaries after that.
        SignalTimer button = at(world, x, y, z);
        if (button == null) {
            Blocks.setState(world, x, y, z, SwitchAppearance.move(state, false));
            return false;
        }
        button.remaining = PULSE + 1;
        BlockEntities.markChanged(world, x, y, z);
        long pos = BlockPos.pack(x, y, z);
        SignalNetwork network = SignalNetwork.of(world);
        network.track(pos, button);
        network.changed(pos);
        LeverInteraction.sound(world, x, y, z, "Press");
        return true;
    }

    static void lamp(World world, int x, int y, int z, int before, int level) {
        boolean lit = SignalNetwork.ON.equals(Blocks.state(world, x, y, z));
        if (!lit && level > 0) {
            Blocks.setState(world, x, y, z, SignalNetwork.ON);
        }
        SignalTimer lamp = at(world, x, y, z);
        if (lamp == null) {
            return;
        }
        int delay = 0;
        if (lit && level == 0) {
            delay = before > 0 ? AFTERGLOW : Math.min(AFTERGLOW, lamp.remaining);
            if (delay == 0) {
                Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
            }
        }
        if (lamp.remaining != delay) {
            lamp.remaining = delay;
            BlockEntities.markChanged(world, x, y, z);
        }
        SignalNetwork.of(world).track(BlockPos.pack(x, y, z), lamp);
    }
}
