package com.hytaleinfinite.kinetic.control;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nullable;

/** The base block ID selects the behaviour. Each placed control owns its setting and clock. */
public final class Control implements Component<ChunkStore> {
    public static final String ID = "KineticControl";
    static ComponentType<ChunkStore, Control> type;
    public static final BuilderCodec<Control> CODEC = BuilderCodec.builder(Control.class, Control::new)
        .append(new KeyedCodec<>("Setting", Codec.INTEGER),
            (c, n) -> c.logic.value = Math.clamp(n, -1, ControlLogic.MAX_STEPS), c -> c.logic.value)
        .documentation("Lever level or signal steps. A value of -1 selects the block default.").add()
        .append(new KeyedCodec<>("Phase", Codec.INTEGER),
            (c, n) -> c.logic.phase = Math.clamp(n, 0, ControlLogic.MAX_STEPS - 1), c -> c.logic.phase)
        .documentation("Timer progress or the next slot of the pulse repeater.").add()
        .append(new KeyedCodec<>("Active", Codec.INTEGER),
            (c, n) -> c.logic.active = Math.clamp(n, 0, ControlLogic.MAX_STEPS + 1), c -> c.logic.active)
        .documentation("High steps including the present one, or one for a set latch.").add()
        .append(new KeyedCodec<>("RearHigh", Codec.BOOLEAN), (c, v) -> c.logic.restoreRear(v), c -> c.logic.rearHigh)
        .documentation("Last rear level for controls triggered by a rising edge.").add()
        .append(new KeyedCodec<>("ResetHigh", Codec.BOOLEAN), (c, v) -> c.logic.restoreReset(v), c -> c.logic.resetHigh)
        .documentation("Last side input of a powered latch.").add()
        .append(new KeyedCodec<>("Inverted", Codec.BOOLEAN), (c, v) -> c.logic.inverted = v, c -> c.logic.inverted)
        .documentation("Reverse the output of a timed control.").add()
        .append(new KeyedCodec<>("Queue", Codec.BOOLEAN), (c, v) -> c.logic.queue = v, c -> c.logic.queue)
        .documentation("Accept another rising edge while counting down.").add()
        .append(new KeyedCodec<>("Pending", Codec.INT_ARRAY), (c, v) -> c.oldSlots = v, c -> null)
        .documentation("Legacy one-minute clock.").add()
        .append(new KeyedCodec<>("PendingSteps", Codec.INT_ARRAY), (c, v) -> c.logic.restorePending(v), c -> c.logic.pending())
        .documentation("Steps of the repeater clock at which delayed pulses start.").add()
        .afterDecode(c -> {
            if (c.oldSlots != null) {
                c.logic.restoreMinuteClock(c.oldSlots);
                c.oldSlots = null;
            }
        }).build();

    private int[] oldSlots;

    ControlLogic logic = new ControlLogic();

    @Nullable
    public static Control at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void copyInto(Control copy) {
        copy.logic = logic.copy();
    }

    @Override
    public Control clone() {
        Control copy = new Control();
        copyInto(copy);
        return copy;
    }
}
