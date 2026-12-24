package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** Remaining whole steps and the last accepted input travel with the fixture. */
public final class SignalTimer implements Component<ChunkStore> {
    static final String ID = "InfiniteSignalTimer";
    static final int PULSE = 20;
    static final int WOODEN = 30;
    static final int AFTERGLOW = 4;
    static ComponentType<ChunkStore, SignalTimer> type;
    public static final BuilderCodec<SignalTimer> CODEC = BuilderCodec.builder(SignalTimer.class, SignalTimer::new)
        .append(new KeyedCodec<>("Boundary", Codec.INTEGER), (t, n) -> t.boundary = n & 0xffffff, t -> t.boundary)
        .documentation("Connections across chunk sections that must resume together.").add()
        .append(new KeyedCodec<>("InputHigh", Codec.BOOLEAN), (t, v) -> t.inputHigh = v, t -> t.inputHigh)
        .documentation("Whether the fixture last received power, including before a reload.").add()
        .append(new KeyedCodec<>("Faces", Codec.INTEGER), (t, n) -> t.faces = validFaces(n) ? n : 0, t -> t.faces)
        .documentation("Last settled input on each face, held while a circuit is unloaded.").add()
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER), (t, n) -> t.remaining = Math.clamp(n, 0, WOODEN + 1), t -> t.remaining)
        .documentation("Remaining steps of a button pulse or a lamp's turn-off delay.").add().build();

    int remaining;
    int boundary;
    int faces;
    private boolean inputHigh;

    @Override
    public SignalTimer clone() {
        SignalTimer timer = new SignalTimer();
        timer.remaining = remaining;
        timer.boundary = boundary;
        timer.faces = faces;
        timer.inputHigh = inputHigh;
        return timer;
    }

    @Nullable
    public static SignalTimer at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public static ComponentType<ChunkStore, SignalTimer> getComponentType() {
        return type;
    }

    public int remaining() {
        return remaining;
    }

    /** Low nibble is the maximum of the six following four-bit face readings. */
    static boolean validFaces(int faces) {
        if ((faces >>> 28) != 0) return false;
        int high = 0;
        for (int values = faces >>> 4; values != 0; values >>>= 4) {
            high = Math.max(high, values & 15);
        }
        return high == (faces & 15);
    }

    /** A restored component may arrive after its initial placement notification. Enrol it
     * before releases so even a one-step countdown expires on its original boundary. */
    static void rejoin(World world, long pos) {
        SignalTimer timer = at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (timer != null && timer.remaining > 0) {
            SignalNetwork.of(world).track(pos, timer);
        }
    }

    /** Remember the state even when a load or a picture refresh supplies the same level again. */
    boolean input(boolean high) {
        boolean changed = high != inputHigh;
        inputHigh = high;
        return changed;
    }

    int afterglow(boolean lit, int before, int level) {
        if (!lit || level > 0) {
            return 0;
        }
        // A button can expire before the very first solve. The new network has no prior
        // reading then. A lamp already counting down must keep its exact remaining time.
        return inputHigh || before > 0 ? AFTERGLOW : Math.min(AFTERGLOW, remaining);
    }

    /** A lever has no pulse of its own. */
    record Travel(int steps) implements SignalFittings.Switch {
        @Override public int pulse() { return steps == 0 ? 0 : steps + 1; }

        @Override public int read(World world, long position) {
            int x = BlockPos.x(position), y = BlockPos.y(position), z = BlockPos.z(position);
            var part = SignalPart.of(Blocks.type(world, x, y, z));
            boolean button = steps > 0;
            if (part == null || (button ? !part.button || part.pulse() != steps : !part.lever)) return -1;
            if (!button) return SwitchAppearance.powered(Blocks.state(world, x, y, z)) ? 1 : 0;
            var timer = at(world, x, y, z);
            return timer == null ? -1 : Math.clamp(timer.remaining, 0, pulse());
        }

        @Override public boolean restore(World world, long position, int value) {
            if (value < 0 || value > Math.max(1, pulse()) || read(world, position) < 0) return false;
            int x = BlockPos.x(position), y = BlockPos.y(position), z = BlockPos.z(position);
            String state = Blocks.state(world, x, y, z);
            if (SwitchAppearance.powered(state) != (value > 0)
                && !Blocks.setState(world, x, y, z, SwitchAppearance.move(state, value > 0))) return false;
            if (steps > 0) {
                var timer = at(world, x, y, z);
                if (timer == null) return false;
                timer.remaining = value;
                BlockEntities.markChanged(world, x, y, z);
                // Restoring zero also cancels a previous pulse. Otherwise the next
                // boundary would decrement it to -1 and replay the release.
                SignalNetwork.of(world).track(position, timer);
            }
            SignalNetwork.of(world).changed(position);
            return true;
        }
    }

    static boolean press(World world, int x, int y, int z) {
        String state = Blocks.state(world, x, y, z);
        if (SwitchAppearance.powered(state) || at(world, x, y, z) == null
            || !Blocks.setState(world, x, y, z, SwitchAppearance.move(state, true))) {
            return false;
        }
        // The next boundary samples the press. Release exactly one pulse of boundaries after that.
        SignalTimer button = at(world, x, y, z);
        SignalPart part = SignalPart.of(Blocks.type(world, x, y, z));
        if (button == null || part == null) {
            Blocks.setState(world, x, y, z, SwitchAppearance.move(state, false));
            return false;
        }
        button.remaining = part.pulse() + 1;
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
        int delay = lamp.afterglow(lit, before, level);
        if (lit && level == 0 && delay == 0) {
            Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
        }
        boolean changed = lamp.input(level > 0);
        if (changed || lamp.remaining != delay) {
            lamp.remaining = delay;
            BlockEntities.markChanged(world, x, y, z);
        }
        SignalNetwork.of(world).track(BlockPos.pack(x, y, z), lamp);
    }
}
