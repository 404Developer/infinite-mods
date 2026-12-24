package com.hytaleinfinite.circuitry.monitor;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;
import javax.annotation.Nullable;

/** A reader keeps its selection when its target disappears. Only that selection is saved. */
public final class MachineReader implements Component<ChunkStore> {
    static final String ID = "CircuitryMachineReader";
    static ComponentType<ChunkStore, MachineReader> type;
    private static final Kind[] MODES = Kind.values();
    public static final BuilderCodec<MachineReader> CODEC = BuilderCodec.builder(MachineReader.class, MachineReader::new)
        .documentation("Reads the block on the mounting face and powers the opposite face.")
        .append(new KeyedCodec<>("Mode", new EnumCodec<>(Kind.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (reader, mode) -> reader.mode = mode, MachineReader::mode)
        .documentation("Which measurement to send, or Auto to follow the target.").add().build();

    private Kind mode = Kind.AUTO;
    @Nullable private Reading reading;
    private long nextPreview;
    private boolean repaint = true;

    @Nullable
    public static MachineReader at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public Kind mode() { return mode; }

    @Nullable
    Reading reading() { return reading; }

    static Direction mount(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
    }

    /** Auto remains available even with the mounting face empty. */
    public Kind cycle(World world, int x, int y, int z) {
        Direction d = mount(world, x, y, z);
        for (int i = 1; i <= MODES.length; i++) {
            Kind next = MODES[(mode.ordinal() + i) % MODES.length];
            Reading value = SignalReadings.read(world, x + d.dx, y + d.dy, z + d.dz, next);
            if (value != null || next == Kind.AUTO) {
                if (next != mode) {
                    mode = next;
                    BlockEntities.markChanged(world, x, y, z);
                }
                remember(world, value);
                break;
            }
        }
        return mode;
    }

    int sample(World world, int x, int y, int z, Direction d) {
        remember(world, SignalReadings.read(world, x + d.dx, y + d.dy, z + d.dz, mode));
        return reading == null ? 0 : reading.level();
    }

    private void remember(World world, @Nullable Reading value) {
        repaint |= !Objects.equals(reading, value);
        reading = value;
        nextPreview = world.getTick() + Math.max(2, world.getTps() / 4);
    }

    /** Update after signal evaluation. Without a wiring mod, take a reading about four times a second. */
    void display(World world, int x, int y, int z) {
        if (world.getTick() >= nextPreview) {
            sample(world, x, y, z, mount(world, x, y, z));
        }
        if (repaint && Blocks.setState(world, x, y, z, state(reading))) {
            repaint = false;
        }
    }

    static String state(@Nullable Reading reading) {
        if (reading == null) {
            return Blocks.DEFAULT_STATE;
        }
        // Reserve four bars for a completely full store. Even a single item lights the first.
        double fraction = reading.fraction();
        int bars = fraction <= 0 ? 0 : 1 + (int) (fraction * 3);
        // Both live measurements use the four activity lamps, with separate selectable readouts.
        return label(reading.kind() == Kind.PROGRESS ? Kind.ACTIVITY : reading.kind()) + bars;
    }

    static String label(Kind kind) {
        return switch (kind) {
            case AUTO -> "Auto";
            case ITEMS -> "Items";
            case ENERGY -> "Energy";
            case FLUID -> "Fluid";
            case ACTIVITY -> "Activity";
            case PROGRESS -> "Progress";
        };
    }

    @Override
    public MachineReader clone() {
        MachineReader copy = new MachineReader();
        copy.mode = mode;
        return copy;
    }
}
