package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import javax.annotation.Nullable;

/** Copy only the held selector. The train never owns an extra physical item or filter card. */
final class RailDetector {
    static final BuilderCodec<RailDetector> CODEC = BuilderCodec.builder(RailDetector.class, RailDetector::new)
        .append(new KeyedCodec<>("Item", Codec.STRING), (d, v) -> d.item = v, d -> d.item)
        .documentation("Exact cargo item id.").add()
        .append(new KeyedCodec<>("Liquid", Codec.STRING), (d, v) -> d.liquid = v, d -> d.liquid)
        .documentation("Liquid identity of a sampled canister.").add()
        .append(new KeyedCodec<>("Filter", HandlingFilter.CODEC), (d, v) -> d.filter = v, d -> d.filter)
        .documentation("Saved allow, deny or attribute rule.").add()
        .build();

    private String item = "";
    private String liquid = "";
    @Nullable private HandlingFilter filter;

    @Nullable
    static RailDetector sample(ItemStack held) {
        var selection = new RailDetector();
        if (RoutingTools.card(held)) {
            selection.filter = HandlingFilter.read(held);
            if (!selection.filter.ready()) return null;
        } else {
            selection.liquid = FluidContainers.fluid(held);
            if (selection.liquid.isEmpty()) selection.item = held.getItemId();
        }
        return selection;
    }

    boolean matches(String id) { return !liquid.isEmpty() && liquid.equals(id); }

    boolean matches(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        if (filter != null) return filter.ready() && filter.accepts(stack);
        if (!liquid.isEmpty()) return liquid.equals(FluidContainers.fluid(stack));
        return item.equals(stack.getItemId());
    }

    String label() {
        if (filter != null) return filter.describe();
        return liquid.isEmpty() ? "Cargo · " + item : "Liquid · " + FluidContainers.name(liquid);
    }
}
