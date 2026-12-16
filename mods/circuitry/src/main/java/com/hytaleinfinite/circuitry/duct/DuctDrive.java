package com.hytaleinfinite.circuitry.duct;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.List;
import javax.annotation.Nullable;

/** The visual journey reserves nothing. Only an unexpected partial delivery needs a real buffer. */
public final class DuctDrive implements Component<ChunkStore> {
    public enum Load { ITEMS, FLUID, POWER }
    public enum Run { SIGNAL, ALWAYS, STOP }

    public static final BuilderCodec<DuctDrive> CODEC = BuilderCodec.builder(DuctDrive.class, DuctDrive::new)
        .append(new KeyedCodec<>("Load", Codec.INTEGER), (d, n) -> d.load = Load.values()[Math.clamp(n, 0, 2)], d -> d.load.ordinal())
        .documentation("Cargo profile: items, fluid or energy.").add()
        .append(new KeyedCodec<>("Run", Codec.INTEGER), (d, n) -> d.run = Run.values()[Math.clamp(n, 0, 2)], d -> d.run.ordinal())
        .documentation("Signal control, continuous operation or stopped.").add()
        .append(new KeyedCodec<>("Reverse", Codec.BOOLEAN), (d, v) -> d.reverse = v, d -> d.reverse)
        .documentation("Draw from the fan face instead of the back.").add()
        .append(new KeyedCodec<>("Next", Codec.INTEGER), (d, n) -> d.next = Math.max(0, n), d -> d.next)
        .documentation("Advance to a different outlet after a successful delivery.").add()
        .append(new KeyedCodec<>("Spare", ItemStack.CODEC), (d, s) -> d.spare = ItemStack.isEmpty(s) ? null : s, d -> d.spare)
        .documentation("Return slot for an item port that changed after accepting a preview.").add()
        .append(new KeyedCodec<>("Remainder", Codec.INTEGER), (d, n) -> d.remainder = Math.clamp(n, 0, 4096), d -> d.remainder)
        .documentation("Fluid or energy awaiting another delivery attempt.").add()
        .append(new KeyedCodec<>("Fluid", Codec.STRING), (d, s) -> d.fluid = s, d -> d.fluid)
        .documentation("Kind of retained fluid.").add()
        .build();

    Load load = Load.ITEMS;
    Run run = Run.SIGNAL;
    boolean reverse;
    int next;
    @Nullable ItemStack spare;
    int remainder;
    String fluid = "";

    // Derived from live world data. The source owns all travelling cargo until contact.
    @Nullable DuctRoute.Trip trip;
    boolean delivered;
    boolean connected;
    int fitWait;
    int rest;
    String status = "Waiting for signal";

    public Load load() { return load; }
    public Run run() { return run; }
    public boolean reversed() { return reverse; }
    public boolean working() { return trip != null || delivered; }
    public String status() { return status; }
    public List<ItemStack> contents() { return spare == null ? List.of() : List.of(spare); }

    @Override
    public DuctDrive clone() {
        var copy = new DuctDrive();
        copy.load = load;
        copy.run = run;
        copy.reverse = reverse;
        copy.next = next;
        copy.spare = spare;
        copy.remainder = remainder;
        copy.fluid = fluid;
        return copy;
    }
}
