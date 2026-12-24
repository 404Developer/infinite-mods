package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;
import java.util.function.UnaryOperator;

/** Charge and both liquids travel on the one dropped station. ScatterOnBreak handles only stacks. */
final class StationContents extends KeepEnergy<DroneStation> {
    private static final KeyedCodec<FluidStore> SEND = new KeyedCodec<>("CircuitryDroneSend", FluidStore.CODEC);
    private static final KeyedCodec<FluidStore> TAKE = new KeyedCodec<>("CircuitryDroneTake", FluidStore.CODEC);

    static void register() {
        ItemMetadataValidation.registerCodec(SEND);
        ItemMetadataValidation.registerCodec(TAKE);
    }

    StationContents(ComponentType<ChunkStore, DroneStation> stations) {
        super(stations, Transmission.STATION, DroneStation::setEnergy);
    }

    @Override protected long restoreCapacity(DroneStation block, EnergyStorage storage) {
        return DroneStation.PORTABLE_CAPACITY;
    }

    @Override protected boolean carriesContents(DroneStation pad) {
        pad.settle();
        return pad.send.amount() > 0 || pad.take.amount() > 0 || pad.liquid.amount() > 0;
    }

    @Override protected boolean hasContents(ItemStack stack) {
        return stack.getFromMetadataOrNull(SEND) != null || stack.getFromMetadataOrNull(TAKE) != null;
    }

    @Override protected UnaryOperator<ItemStack> captureEnergy(DroneStation pad, EnergyStorage storage) {
        // Resolve a cross-world acknowledgement before reading either half of a mixed load.
        pad.settle();
        var send = pad.send.copy();
        var take = pad.take.copy();
        // A paid flight reserves this space at launch. On a break the owning end keeps the load.
        var reserved = pad.landing() ? take : send;
        reserved.insert(pad.liquid.fluid(), pad.liquid.amount(), false);
        long energy = storage.getAmount(), capacity = storage.getCapacity();
        return stack -> {
            var old = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            var title = old == null || old.getName() == null ? stack.getItem().getTranslationMessage() : old.getName();
            Message detail = Message.translation("infinite.energy.held")
                .param("energy", Format.number(energy)).param("capacity", Format.number(capacity));
            if (send.amount() > 0) {
                stack = stack.withMetadata(SEND, send);
                detail = describe(detail, "Send", send);
            }
            if (take.amount() > 0) {
                stack = stack.withMetadata(TAKE, take);
                detail = describe(detail, "Take", take);
            }
            if (old != null && old.getDescription() != null) {
                detail = Message.join(detail, Message.raw("\n"), old.getDescription());
            }
            return stack.withMetadata(ItemEnergy.KEY, energy)
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title, detail));
        };
    }

    private static Message describe(Message detail, String bay, FluidStore contents) {
        return Message.join(detail, Message.raw("\n" + bay + " · " + FluidContainers.name(contents.fluid())
            + " · " + Format.number(contents.amount()) + " mB"));
    }

    @Override protected void restoreEnergy(DroneStation pad, ItemStack stack, long total) {
        super.restoreEnergy(pad, stack, total);
        var send = stack.getFromMetadataOrNull(SEND);
        var take = stack.getFromMetadataOrNull(TAKE);
        if (send != null) pad.send.insert(send.fluid(), send.amount(), false);
        if (take != null) pad.take.insert(take.fluid(), take.amount(), false);
    }
}
