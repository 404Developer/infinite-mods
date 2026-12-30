package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;

/** Per-world-face directions and optional samples on a hopper or pump. The fitting carries its settings. */
final class Pipeline {
    static final BuilderCodec<Pipeline> CODEC = BuilderCodec.builder(Pipeline.class, Pipeline::new)
        .append(new KeyedCodec<>("Faces", Codec.INTEGER), (p,v) -> p.faces = v, p -> p.faces).add()
        .append(new KeyedCodec<>("Speed", Codec.INTEGER), (p,v) -> p.speed = v, p -> p.speed).add()
        .append(new KeyedCodec<>("Batch", Codec.INTEGER), (p,v) -> p.batch = v, p -> p.batch).add()
        .append(new KeyedCodec<>("Gates", SimpleItemContainer.CODEC), (p,v) -> p.gates = v, p -> p.gates).add()
        .append(new KeyedCodec<>("HandFlow", Codec.INTEGER), (p,v) -> p.hand = v, p -> p.hand == 0 ? null : p.hand).add()
        .append(new KeyedCodec<>("WorldFlow", Codec.INTEGER), (p,v) -> p.area = v, p -> p.area == 0 ? null : p.area).add()
        .append(new KeyedCodec<>("WorldRadius", Codec.INTEGER), (p,v) -> p.radius = v, p -> p.radius == 4 ? null : p.radius).add()
        .build();

    private static final int[] PERIODS = {100, 30, 10};
    private static final int[] ITEMS = {1, 4, 16, 64}, FLUID = {250, 500, 1000, 4000};
    private int faces, speed = 1, batch;
    int hand, area, radius = 4;
    private SimpleItemContainer gates = new SimpleItemContainer((short) 6);

    static boolean role(Fitting kind) { return kind == Fitting.HOPPER || kind == Fitting.PUMP; }

    static Pipeline create(Fitting kind) {
        var pipe = new Pipeline();
        if (kind == Fitting.HOPPER) pipe.faces = 2 | (1 << 2);
        return pipe;
    }

    boolean valid(ItemStack module) {
        var kind = Fitting.type(module);
        if (!role(kind) || speed < 0 || speed >= PERIODS.length || batch < 0 || batch >= ITEMS.length
                || (faces & ~0xfff) != 0 || gates == null || gates.getCapacity() != 6) return false;
        boolean advanced = kind.advanced(module);
        if (hand < 0 || hand > 2 || area < 0 || area > 2 || radius < 1 || radius > 4
                || kind != Fitting.PUMP && (hand != 0 || area != 0 || radius != 4)) return false;
        if (!advanced && (speed == 2 || batch > 1 || !gates.isEmpty())) return false;
        for (var face : Direction.ALL) {
            if (flow(face) > 2 || !advanced && kind == Fitting.HOPPER && face.dy == 0 && flow(face) != 0) return false;
            var sample = sample(face);
            if (!ItemStack.isEmpty(sample) && (!allowed(kind, sample) || sample.getQuantity() != 1)) return false;
        }
        return true;
    }

    boolean due(long tick) { return faces != 0 && tick % PERIODS[speed] == 0; }
    int period() { return PERIODS[speed]; }
    int limit(boolean pump) { return (pump ? FLUID : ITEMS)[batch]; }
    int flow(Direction face) { return faces >>> (face.ordinal() * 2) & 3; }
    String mode(Direction face) { return switch (flow(face)) { case 1 -> "Pull in"; case 2 -> "Push out"; default -> "Off"; }; }
    ItemStack sample(Direction face) { return gates.getItemStack((short) face.ordinal()); }

    void close() { faces = 0; }

    void turn(Direction face) {
        int shift = 2 * face.ordinal();
        faces = (faces & ~(3 << shift)) | ((flow(face) + 1) % 3 << shift);
    }

    void speed(boolean advanced) { speed = (speed + 1) % (advanced ? 3 : 2); }
    void batch(boolean advanced) { batch = (batch + 1) % (advanced ? 4 : 2); }
    void clear(Direction face) { gates.setItemStackForSlot((short) face.ordinal(), ItemStack.EMPTY, false); }

    private static boolean allowed(Fitting kind, ItemStack item) {
        return Cargo.allowed(item) && !Fitting.known(item.getItemId())
            && (kind == Fitting.HOPPER || LiquidMeasure.drain(item) != null);
    }

    boolean sample(Fitting kind, Direction face, ItemStack stack) {
        if (!allowed(kind, stack)) return false;
        gates.setItemStackForSlot((short) face.ordinal(), stack.withQuantity(1), false);
        return true;
    }

    boolean item(FittingRule rule, Direction side, ItemStack stack, SimpleItemContainer stock) {
        if (!Cargo.allowed(stack) || !rule.matches(stack, stock)) return false;
        var gate = sample(side);
        return ItemStack.isEmpty(gate) || rule.mode.test(gate, stack);
    }

    private static boolean liquid(ItemStack sample, String fluid) {
        var measure = LiquidMeasure.drain(sample);
        return measure != null && fluid.equals(measure.liquid());
    }

    boolean fluid(FittingRule rule, Direction side, String id) {
        if (!PackUnit.fluid(id)) return false;
        var gate = side == null ? null : sample(side);
        if (!ItemStack.isEmpty(gate) && !liquid(gate, id)) return false;
        if (rule.mode == FittingRule.Mode.DEFAULT) return true;
        return rule.deny != Containers.stacks(rule.samples).stream().anyMatch(s -> liquid(s, id));
    }
}
