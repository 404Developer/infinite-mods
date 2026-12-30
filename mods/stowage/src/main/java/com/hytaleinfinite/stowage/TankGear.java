package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;

/** One paid rack per connected tank. Only its physical owner serialises the hardware. */
final class TankGear {
    static final BuilderCodec<TankGear> CODEC = BuilderCodec.builder(TankGear.class, TankGear::new)
        .append(new KeyedCodec<>("Fittings", SimpleItemContainer.CODEC), (g,v) -> g.parts=v, g -> g.parts).add()
        .append(new KeyedCodec<>("Discard", Codec.STRING), (g,v) -> g.discard=v, g -> g.discard).add()
        .build();

    private SimpleItemContainer parts;
    private String discard;
    private int verified = -1;
    private StackLimit multiplier;

    private TankGear() {}
    TankGear(int width) { parts = StoreGear.copy(null, width); }

    int width() { return parts.getCapacity(); }
    ItemStack get(int at) { return parts.getItemStack((short)at); }
    boolean empty() { return parts.isEmpty(); }
    boolean discards(String liquid) { return discard != null && discard.equals(liquid); }
    boolean armed() { return discard != null; }
    FittingRule pump() { return Fitting.PUMP.active(parts); }
    boolean experience() { return Fitting.EXPERIENCE.active(parts) != null; }

    boolean valid(int expected) {
        if (verified == expected) return true;
        if (expected <= 0 || expected > 5 || parts == null || width() != expected) return false;
        int pumps=0, bins=0, scales=0, experience=0;
        for (var item : Containers.stacks(parts)) {
            var kind = Fitting.type(item);
            var rule = FittingRule.read(item);
            if (kind == null || rule == null || !Cargo.allowed(item)) return false;
            if (kind == Fitting.STACK) {
                if (!StackScale.type(item).store || ++scales > 2) return false;
            } else if (kind == Fitting.PUMP) {
                if (++pumps > 1 || rule.pipe == null) return false;
            } else if (kind == Fitting.EXPERIENCE) {
                if (++experience > 1 || rule.mode != FittingRule.Mode.DEFAULT) return false;
            } else if (kind == Fitting.DISPOSAL) {
                if (++bins > 1 || rule.bin == null || rule.bin.armed() || discard != null && rule.paused) return false;
            } else return false;
        }
        if (discard != null && (bins != 1 || discard.isBlank() || discard.length() > 256)) return false;
        multiplier = StackScale.equipped(parts);
        if (limit(8_000) < 1) return false;
        verified = expected;
        return true;
    }

    int limit(int base) {
        long numer=1, denom=1;
        if (multiplier instanceof StackScale part) {
            numer=part.numerator;
            denom=part.denominator;
        } else if (multiplier instanceof StackLimit.Product product) {
            numer=product.factor();
            denom=product.divisor();
        }
        if (numer > (long)Integer.MAX_VALUE * denom / base) return Integer.MAX_VALUE;
        return (int)(base * numer / denom);
    }

    TankGear resized(int size) {
        if (size < width()) return null;
        var copy = new TankGear();
        copy.parts = StoreGear.copy(parts,size);
        copy.discard = discard;
        return copy.valid(size) ? copy : null;
    }

    TankGear replace(int at, ItemStack part) {
        if (at < 0 || at >= width()) return null;
        var next = new TankGear();
        next.parts = StoreGear.copy(parts,width());
        next.discard = Fitting.type(get(at)) == Fitting.DISPOSAL ? null : discard;
        next.parts.setItemStackForSlot((short)at, part == null ? ItemStack.EMPTY : part, false);
        return next.valid(width()) ? next : null;
    }

    TankGear install(int at, ItemStack part) {
        if (at < 0 || at >= width() || !ItemStack.isEmpty(get(at)) || !Cargo.allowed(part)) return null;
        var item = part.withQuantity(1);
        var type = Fitting.type(item);
        if (type != Fitting.STACK && type != Fitting.DISPOSAL && type != Fitting.PUMP && type != Fitting.EXPERIENCE) return null;
        var paid = FittingProviders.mount(item);
        return paid == null ? null : replace(at, paid);
    }

    TankGear change(int at, String action, Direction face, String liquid, ItemStack held) {
        if (at < 0 || at >= width()) return null;
        var module = get(at);
        var kind = Fitting.type(module);
        if (kind == null) return null;
        var rule = FittingRule.read(module);
        if (rule == null) return null;
        if (kind == Fitting.DISPOSAL && action.equals("TankArm")) {
            var next = replace(at, module);
            if (next == null || rule.paused) return null;
            next.discard = armed() ? null : liquid;
            next.verified = -1;
            return next.valid(width()) ? next : null;
        }
        if (action.equals("TankPower")) rule.paused = !rule.paused;
        else if (kind != Fitting.PUMP) return null;
        else if (action.equals("TankMode")) rule.pipe.turn(face);
        else if (action.equals("TankBatch")) rule.pipe.batch(kind.advanced(module));
        else if (action.equals("TankRate")) rule.pipe.speed(kind.advanced(module));
        else if (action.equals("TankFilter")) {
            if (!ItemStack.isEmpty(rule.pipe.sample(face))) rule.pipe.clear(face);
            else if (ItemStack.isEmpty(held) || !rule.pipe.sample(kind, face, held)) return null;
        }
        else return null;
        var encoded = rule.write(module);
        return encoded == null ? null : replace(at, encoded);
    }
}
