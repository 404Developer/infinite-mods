package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.Base64;
import java.util.BitSet;
import java.util.UUID;
import javax.annotation.Nullable;

/** Exact material and site records allow a confirmed order to recheck the live terrain after reload. */
final class PrintOrder {
    static final BuilderCodec<PrintOrder> CODEC = BuilderCodec.builder(PrintOrder.class, PrintOrder::new)
        .append(new KeyedCodec<>("Operator", Codec.UUID_STRING), (o, v) -> o.operator = v, o -> o.operator)
        .documentation("The original operator must be present for placement checks.").add()
        .append(new KeyedCodec<>("Layout", Codec.STRING), (o, v) -> o.key = v.length() == 64 ? v : "", o -> o.key)
        .documentation("Drawing, destination, orientation and world.").add()
        .append(new KeyedCodec<>("Fill", Codec.BOOLEAN), (o, v) -> o.fill = v, o -> o.fill)
        .documentation("Leave occupied sites alone.").add()
        .append(new KeyedCodec<>("Mode", Codec.STRING), (o, v) -> o.mode = v, o -> o.mode)
        .documentation("Which obstructions the operator chose to replace.").add()
        .append(new KeyedCodec<>("Changes", new ArrayCodec<>(PrintChange.CODEC, n -> {
            if (n > BlueprintStation.MAX_LAYOUT + BlueprintPlan.MAX_BLOCKS) throw new IllegalArgumentException("Too many changes");
            return new PrintChange[n];
        })), (o, v) -> o.changes = v, o -> o.changes)
        .documentation("Original block and fluid states for replacements and unfilled spaces.").add()
        .append(new KeyedCodec<>("Paused", Codec.BOOLEAN), (o, v) -> o.paused = v, o -> o.paused)
        .documentation("An operator pause survives the reload.").add()
        .append(new KeyedCodec<>("Built", Codec.STRING), (o, v) -> o.built = bits(v), o -> encode(o.built))
        .documentation("Cells placed by this order that may be joined when finished.").add()
        .append(new KeyedCodec<>("Skipped", Codec.STRING), (o, v) -> o.skipped = bits(v), o -> encode(o.skipped))
        .documentation("Missing supplies to report at completion.").add().build();

    private UUID operator;
    String key = "";
    private boolean fill;
    boolean paused;
    private String mode = "";
    private PrintChange[] changes = {};
    private BitSet built = new BitSet(), skipped = new BitSet();

    private PrintOrder() {}

    PrintOrder(PlayerRef viewer, String key, BlueprintStation.Mode mode) {
        operator = viewer.getUuid();
        this.key = key;
        this.fill = mode == BlueprintStation.Mode.FILL;
        this.mode = mode.name();
    }

    private static String encode(BitSet cells) {
        return Base64.getEncoder().encodeToString(cells.toByteArray());
    }

    private static BitSet bits(String data) {
        try {
            if (data.length() <= 4 * Math.ceilDiv(BlueprintStation.MAX_LAYOUT, 24)) {
                var value = BitSet.valueOf(Base64.getDecoder().decode(data));
                if (value.length() <= BlueprintStation.MAX_LAYOUT) return value;
            }
        } catch (IllegalArgumentException invalid) {
            // Malformed marks must never grant permission to join an existing block.
        }
        return new BitSet();
    }

    BlueprintStation.Mode mode() {
        if (mode.isEmpty()) return fill ? BlueprintStation.Mode.FILL : BlueprintStation.Mode.STRICT;
        return BlueprintStation.Mode.valueOf(mode);
    }

    boolean valid() {
        if (operator == null || key.isEmpty()) return false;
        try { return mode() != null; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    @Nullable
    PlayerRef operator(World world) {
        var ref = MachineOwners.player(world, operator);
        return ref == null ? null : ref.getStore().getComponent(ref, PlayerRef.getComponentType());
    }

    PrintOrder saved(@Nullable BlueprintPreview job, boolean paused) {
        var copy = new PrintOrder();
        copy.operator = operator;
        copy.key = key;
        copy.fill = fill;
        copy.mode = mode;
        copy.changes = job == null ? changes : job.changes();
        copy.paused = paused;
        copy.built = (BitSet) (job == null ? built : job.built).clone();
        copy.skipped = (BitSet) (job == null ? skipped : job.skipped).clone();
        return copy;
    }

    boolean restore(BlueprintPreview job, int progress) {
        job.built.or(built.get(0, progress));
        job.skipped.or(skipped.get(0, progress));
        return job.resume(changes);
    }
}
