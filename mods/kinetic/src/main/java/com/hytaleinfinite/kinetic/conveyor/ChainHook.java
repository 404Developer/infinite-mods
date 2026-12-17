package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import javax.annotation.Nullable;

/** The originating wheel owns a load up to the instant its neighbour accepts the same object. */
final class ChainHook {
    static final BuilderCodec<ChainHook> CODEC = BuilderCodec.builder(ChainHook.class, ChainHook::new)
        .documentation("One load on the wheel or travelling on an outgoing span.")
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC), (h, s) -> h.cargo = s, h -> h.cargo)
        .documentation("Sealed parcel or loose stack with all metadata.").add()
        .append(new KeyedCodec<>("Destination", Codec.STRING), (h, s) -> h.destination = Parcel.clean(s), h -> h.destination)
        .documentation("Address at dispatch, independent of later station edits.").add()
        .append(new KeyedCodec<>("Exit", Codec.INTEGER), (h, n) -> h.exit = Math.clamp(n, -1, 3), h -> h.exit)
        .documentation("The link used by this hook, or -1 at the wheel.").add()
        .append(new KeyedCodec<>("Strand", Codec.INTEGER), (h, n) -> h.strand = Integer.signum(n), h -> h.strand)
        .documentation("Signed wheel rotation when this load departed.").add()
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE), (h, n) -> h.distance = Double.isFinite(n)
            ? Math.clamp(n, 0, ChainConveyors.RANGE) : 0, h -> h.distance)
        .documentation("Distance from the owner, measured in blocks.").add()
        .afterDecode(h -> {
            if (ItemStack.isEmpty(h.cargo)) return; // The server also validates a blank codec prototype.
            if (h.destination.isEmpty()) h.destination = Parcel.box(h.cargo) ? Parcel.destination(h.cargo) : "1";
            if (h.exit < 0) h.dock();
        })
        .build();

    ItemStack cargo;
    String destination = "";
    int exit = -1;
    int strand;
    double distance;

    private ChainHook() {}

    ChainHook(ItemStack cargo, String destination) {
        this.cargo = cargo;
        this.destination = destination;
    }

    @Nullable
    Direction direction() { return exit < 0 ? null : ChainNode.SIDES[exit]; }

    void dock() {
        exit = -1;
        strand = 0;
        distance = 0;
    }

    ChainHook copy() {
        var copy = new ChainHook(cargo, destination);
        copy.exit = exit;
        copy.strand = strand;
        copy.distance = distance;
        return copy;
    }
}
