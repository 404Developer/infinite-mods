package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;

/** Quantities are always whole items. Single tools and other unique items never stack. */
enum StackScale {
    HALF_MORE("1_5",3,2,false,true),
    DOUBLE("2",2,1,true,true),
    TRIPLE("3",3,1,true,false),
    FOUR("4",4,1,true,true),
    EIGHT("8",8,1,true,true),
    SIXTEEN("16",16,1,true,true),
    THIRTY_TWO("32",32,1,true,false),
    EXTREME("Extreme",Integer.MAX_VALUE,1,true,true),
    EIGHTH("Divide_8",1,8,true,true),
    SIXTEENTH("Divide_16",1,16,true,true),
    THIRTY_SECOND("Divide_32",1,32,true,true);

    final String id;
    final int numerator, denominator;
    final boolean store, pack;

    StackScale(String name, int numerator, int denominator, boolean store, boolean pack) {
        id = "Stowage_Stack_" + name;
        this.numerator = numerator;
        this.denominator = denominator;
        this.store = store;
        this.pack = pack;
    }

    static StackScale type(ItemStack item) {
        if (!ItemStack.isEmpty(item)) for (var s : values()) if (s.id.equals(item.getItemId())) return s;
        return null;
    }

    static StackScale equipped(SimpleItemContainer tray) {
        if (tray == null || tray.isEmpty()) return null;
        short i = Fitting.STACK.index(tray);
        if (i < 0) return null;
        var module = tray.getItemStack(i);
        var rule = FittingRule.read(module);
        return rule == null || rule.paused ? null : type(module);
    }

    int limit(ItemStack item) {
        int normal = item.getItem().getMaxStack();
        if (normal <= 1 || !Cargo.stackCandidate(item.withQuantity(1))) return normal;
        return (int)Math.clamp((long)normal * numerator / denominator, 1L, (long)Integer.MAX_VALUE);
    }

    String label() {
        if (this == EXTREME) return "2,147,483,647 per stack";
        if (this == HALF_MORE) return "x1.5, rounded down";
        return numerator > 1 ? "x" + numerator + " per stack" : "Divide by " + denominator + ", minimum 1";
    }
}
