package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.random.RandomGenerator;

/** Every reel is a real item. Only playlist settings and paid media persist, never playback or timing. */
final class ReelDeck {
    static final BuilderCodec<ReelDeck> CODEC = BuilderCodec.builder(ReelDeck.class,ReelDeck::new)
        .append(new KeyedCodec<>("Reels",SimpleItemContainer.CODEC), (d,v) -> d.slots=v, d -> d.slots).add()
        .append(new KeyedCodec<>("Start",Codec.INTEGER), (d,v) -> d.selected=v, d -> d.selected).add()
        .append(new KeyedCodec<>("Shuffle",Codec.BOOLEAN), (d,v) -> d.shuffle=v, d -> d.shuffle).add()
        .append(new KeyedCodec<>("Repeat",Codec.INTEGER), (d,v) -> d.repeat=v, d -> d.repeat).add()
        .build();
    SimpleItemContainer slots;
    int selected, repeat;
    boolean shuffle;

    private ReelDeck() {}
    ReelDeck(ItemStack module) {
        slots = new SimpleItemContainer((short)(Fitting.PLAYER.advanced(module) ? 12 : 1));
    }

    boolean valid(ItemStack module) {
        if (slots == null || slots.getCapacity() != (Fitting.PLAYER.advanced(module) ? 12 : 1) || selected < 0
                || selected >= slots.getCapacity() || repeat < 0 || repeat > 2 || shuffle && slots.getCapacity() == 1) return false;
        for (short i = 0; i < slots.getCapacity(); i++) {
            var reel = slots.getItemStack(i);
            // A removed provider may leave an ordinary item. The owner can still take that item back.
            if (!ItemStack.isEmpty(reel) && (!Cargo.allowed(reel) || reel.getQuantity() != 1 || Fitting.type(reel) != null)) return false;
        }
        return true;
    }

    static boolean occupied(ItemStack item) {
        if (Fitting.type(item) != Fitting.PLAYER) return false;
        var settings = FittingRule.read(item);
        return settings == null || !settings.deck.slots.isEmpty();
    }

    int load(ItemStack item) {
        if (ReelMedia.lookup(item) == null || !Cargo.allowed(item) || Fitting.ITEMS.containsKey(item.getItemId())) return -1;
        for (short i = 0; i < slots.getCapacity(); i++) {
            if (!ItemStack.isEmpty(slots.getItemStack(i))) continue;
            boolean first = slots.isEmpty();
            slots.setItemStackForSlot(i,item.withQuantity(1),false);
            if (first) selected = i;
            return i;
        }
        return -1;
    }

    ItemStack eject(int slot) {
        if (slot < 0 || slot >= slots.getCapacity()) return null;
        var reel = slots.getItemStack((short)slot);
        if (ItemStack.isEmpty(reel)) return null;
        slots.setItemStackForSlot((short)slot,ItemStack.EMPTY,false);
        if (selected == slot) selected = Math.max(0, first());
        return reel;
    }

    ReelMedia.Recording media(int slot) {
        return slot < 0 || slot >= slots.getCapacity() ? null : ReelMedia.lookup(slots.getItemStack((short)slot));
    }

    int first() {
        if (media(selected) != null) return selected;
        for (int i = 0; i < slots.getCapacity(); i++) if (media(i) != null) return i;
        return -1;
    }

    /** Walk each available track once per cycle. Manual skips may advance past repeat-one. */
    int next(int current, int played, boolean manual, RandomGenerator random) {
        if (!manual && repeat == 2 && media(current) != null) return current;
        int chosen = -1, found = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 1; i <= slots.getCapacity(); i++) {
                int slot = (current + i) % slots.getCapacity();
                if ((played & (1 << slot)) != 0 || media(slot) == null) continue;
                if (!shuffle) return slot;
                if (random.nextInt(++found) == 0) chosen = slot;
            }
            if (chosen >= 0 || !manual && repeat == 0) return chosen;
            played = 0;
        }
        return chosen;
    }
}
