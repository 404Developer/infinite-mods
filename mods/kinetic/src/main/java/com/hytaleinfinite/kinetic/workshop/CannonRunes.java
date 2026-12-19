package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.instruments.ArcanePower;
import java.util.ArrayList;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

/** Snapshot the fitted runes before launch. Changing hotbar slots cannot change a projectile in flight. */
public enum CannonRunes {
    POWER("Power", 5), PUNCH("Punch", 2), RECOVERY("Recovery", 3), LOOTING("Looting", 3);

    public record Shot(int power, int punch, int recovery, int looting) {
        /** Each roll is an eighth, with two, three or four winning values. */
        public boolean returns(int roll) { return recovery > 0 && roll >= 0 && roll < Math.min(recovery, 3) + 1; }
        boolean returns() { return returns(ThreadLocalRandom.current().nextInt(8)); }
    }

    private final String label, key;
    private final int max;

    CannonRunes(String label, int max) {
        this.label = label;
        this.max = max;
        key = "KineticCannon" + label;
    }

    public int max() { return max; }
    public String id() { return "Kinetic_" + label + "_Rune"; }

    public int level(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !PotatoCannon.ID.equals(stack.getItemId())) return 0;
        var value = stack.getFromMetadataOrNull(key, Codec.INTEGER);
        return value == null ? 0 : Math.clamp(value, 0, max);
    }

    public static Shot read(ItemStack cannon) {
        return new Shot(POWER.level(cannon), PUNCH.level(cannon), RECOVERY.level(cannon), LOOTING.level(cannon));
    }

    private static String roman(int value) {
        return switch (value) { case 4 -> "IV"; case 5 -> "V"; default -> "I".repeat(value); };
    }

    private static ItemStack label(ItemStack cannon) {
        var lines = new ArrayList<Message>();
        for (var rune : values()) {
            int level = rune.level(cannon);
            if (level > 0) lines.add(Message.raw(rune.label + " " + roman(level) + "\n").color("#84efdd"));
        }
        lines.add(cannon.getItem().getDescriptionTranslationMessage());
        var display = cannon.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var title = display == null || display.getName() == null ? cannon.getItem().getTranslationMessage() : display.getName();
        return cannon.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(title,
            Message.join(lines.toArray(Message[]::new))));
    }

    private static int capacity(WorkshopUse.Hand hand) {
        if (!hand.crouch()) return 1;
        var actor = WorkshopKit.live(hand.world(), hand.player());
        var bench = actor == null ? null : WorkshopAim.find(hand.world(), actor, 6);
        return bench == null ? 1 : ArcanePower.batch(ArcanePower.read(hand.world(), bench.x, bench.y, bench.z));
    }

    static boolean fit(WorkshopUse.Hand hand) {
        if (!hand.holding() || !PotatoCannon.ID.equals(hand.item().getItemId())) return false;
        short slot = (short) ((hand.slot() + 1) % hand.bar().getCapacity());
        var rune = hand.bar().getItemStack(slot);
        if (!ItemStack.isEmpty(rune)) for (var kind : values()) {
            if (!kind.id().equals(rune.getItemId())) continue;
            int before = kind.level(hand.item());
            if (before >= kind.max) return hand.fail("maxRune");
            int count = Math.min(Math.min(rune.getQuantity(), kind.max - before), capacity(hand));
            var upgraded = label(hand.item().withMetadata(kind.key, Codec.INTEGER, before + count));
            if (!hand.replace(upgraded)) return false;
            if (!hand.creative() && !hand.bar().removeItemStackFromSlot(slot, rune, count, true, true).succeeded()) {
                WorkshopKit.replace(hand.bar(), hand.slot(), upgraded, hand.item());
                hand.sync();
                return false;
            }
            hand.player().sendMessage(Message.raw(kind.label + " " + roman(before + count)));
            return true;
        }
        return hand.fail("fitRune");
    }
}
