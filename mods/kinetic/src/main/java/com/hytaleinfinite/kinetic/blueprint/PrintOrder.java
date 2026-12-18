package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.Base64;
import java.util.BitSet;
import java.util.UUID;
import javax.annotation.Nullable;

/** Only non-destructive orders can restart. No live player, permission result or projectile is saved. */
final class PrintOrder {
    static final BuilderCodec<PrintOrder> CODEC = BuilderCodec.builder(PrintOrder.class, PrintOrder::new)
        .append(new KeyedCodec<>("Operator", Codec.UUID_STRING), (o, v) -> o.operator = v, o -> o.operator)
        .documentation("The original operator must be present for placement checks.").add()
        .append(new KeyedCodec<>("Layout", Codec.STRING), (o, v) -> o.key = v.length() == 64 ? v : "", o -> o.key)
        .documentation("Drawing, destination, orientation and world.").add()
        .append(new KeyedCodec<>("Fill", Codec.BOOLEAN), (o, v) -> o.fill = v, o -> o.fill)
        .documentation("Leave occupied sites alone.").add()
        .append(new KeyedCodec<>("Paused", Codec.BOOLEAN), (o, v) -> o.paused = v, o -> o.paused)
        .documentation("An operator pause survives the reload.").add()
        .append(new KeyedCodec<>("Built", Codec.STRING), (o, v) -> o.built = bits(v), o -> encode(o.built))
        .documentation("Cells placed by this order that may be joined when finished.").add()
        .append(new KeyedCodec<>("Skipped", Codec.STRING), (o, v) -> o.skipped = bits(v), o -> encode(o.skipped))
        .documentation("Missing supplies to report at completion.").add().build();

    private UUID operator;
    String key = "";
    boolean fill, paused;
    private BitSet built = new BitSet(), skipped = new BitSet();

    private PrintOrder() {}

    PrintOrder(PlayerRef viewer, String key, boolean fill) {
        operator = viewer.getUuid();
        this.key = key;
        this.fill = fill;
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

    boolean valid() { return operator != null && !key.isEmpty(); }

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
        copy.paused = paused;
        copy.built = (BitSet) (job == null ? built : job.built).clone();
        copy.skipped = (BitSet) (job == null ? skipped : job.skipped).clone();
        return copy;
    }

    void restore(BlueprintPreview job, int progress) {
        job.built.or(built.get(0, progress));
        job.skipped.or(skipped.get(0, progress));
    }
}
