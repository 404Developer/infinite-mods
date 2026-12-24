package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nullable;

/** Only the stroke clock travels through a save. The terrain itself always stays in the world. */
public final class SignalPiston implements Component<ChunkStore> {
    static ComponentType<ChunkStore, SignalPiston> type;
    static final int STROKE = 4;
    private static final int GRIP = 3;

    public static final BuilderCodec<SignalPiston> CODEC = BuilderCodec.builder(SignalPiston.class, SignalPiston::new)
        .documentation("A signal-driven piston or its attached head.")
        .append(new KeyedCodec<>("Remaining", Codec.INTEGER),
            (p, n) -> p.remaining = Math.clamp(n, 0, STROKE), p -> p.remaining)
        .documentation("Signal steps left in the current stroke.").add()
        .append(new KeyedCodec<>("Hold", Codec.INTEGER), (p, n) -> p.hold = Math.clamp(n, 0, GRIP), p -> p.hold)
        .documentation("How long the extended piston has been powered.").add()
        .append(new KeyedCodec<>("Queued", Codec.BOOLEAN), (p, v) -> p.queued = v, p -> p.queued)
        .documentation("A new pulse arrived during the return stroke.").add()
        .append(new KeyedCodec<>("Detached", Codec.BOOLEAN), (p, v) -> p.detached = v, p -> p.detached)
        .documentation("Wait for a release after the extended head was broken.").add()
        .append(new KeyedCodec<>("Moved", Codec.INTEGER),
            (p, n) -> p.lastMoved = Math.clamp(n, 0, PistonLoad.LIMIT), p -> p.lastMoved)
        .documentation("Number of blocks moved on the last stroke.").add()
        .build();

    private int remaining;
    private int hold;
    private boolean queued;
    private boolean detached;
    private int lastMoved;

    // Recheck obstructions after loading.
    int retry;
    PistonLoad.Stop stop = PistonLoad.Stop.NONE;

    public static ComponentType<ChunkStore, SignalPiston> type() { return type; }

    @Nullable
    public static SignalPiston at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public int remaining() { return remaining; }
    /** A short pulse lets go of what this stroke has pushed. A head that came out empty always pulls. */
    public boolean gripping() { return hold >= GRIP || lastMoved == 0; }
    public boolean queued() { return queued; }
    public boolean detached() { return detached; }
    public int lastMoved() { return lastMoved; }

    /** One signal sample. Two-step pulses from a pulse gate or observer push a block, and the next one fetches it. */
    boolean advance(boolean extended, boolean powered) {
        boolean changed = remaining > 0;
        if (remaining > 0) {
            if (!extended && powered && !detached) {
                queued = true;
            }
            remaining--;
        }
        if (detached && !powered) {
            detached = false;
            changed = true;
        }
        if (extended && !gripping()) {
            int next = powered ? hold + 1 : 0;
            changed |= hold != next;
            hold = next;
        }
        return changed;
    }

    void moved(boolean extended, boolean powered, int count) {
        remaining = STROKE;
        hold = extended && powered ? 1 : 0;
        detached = queued = false;
        stop = PistonLoad.Stop.NONE;
        lastMoved = count;
        retry = 0;
    }

    void lostHead(boolean powered) {
        moved(false, false, 0);
        detached = powered;
    }

    void stop(PistonLoad.Stop reason) {
        stop = reason;
        queued = false;
        retry = STROKE;
    }

    @Override
    public SignalPiston clone() {
        SignalPiston copy = new SignalPiston();
        copy.remaining = remaining;
        copy.hold = hold;
        copy.queued = queued;
        copy.detached = detached;
        copy.lastMoved = lastMoved;
        return copy;
    }
}
