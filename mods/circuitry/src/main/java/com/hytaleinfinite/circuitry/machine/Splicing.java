package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Repeated passes can add different fittings to the same heart. Breaking it returns each ingredient. */
final class Splicing {
    static final String HEART = "Circuitry_Heart_Module";
    private static final KeyedCodec<String> PARTS = new KeyedCodec<>("CircuitryFittings", Codec.STRING);
    static final int LIMIT = 29;
    private static final KeyedCodec<Boolean> INTEGRATED = new KeyedCodec<>("CircuitryIntegrated", Codec.BOOLEAN);

    private Splicing() {}

    static boolean accepts(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (HEART.equals(stack.getItemId())
            || MachineModule.canSplice(MachineModule.kind(stack.getItemId())));
    }

    private static List<String> parts(ItemStack stack) {
        return MachineModule.unpack(stack.getFromMetadataOrNull(PARTS));
    }

    record Job(ItemStack result, int[] costs, String key) {}

    static Job plan(PoweredMachine machine) {
        var tray = machine.input();
        short heart = -1;
        List<String> parts = new ArrayList<>();
        int[] costs = new int[machine.inputSlots()];
        for (short i = 0; i < costs.length; i++) {
            var stack = tray.getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            if (!accepts(stack)) return null;
            if (HEART.equals(stack.getItemId())) {
                if (heart >= 0) return null;
                heart = i;
                parts.addAll(parts(stack));
                costs[i] = 1;
            }
        }
        if (parts.size() >= LIMIT) return null;
        boolean integrated = heart < 0 || Boolean.TRUE.equals(tray.getItemStack(heart).getFromMetadataOrNull(INTEGRATED));
        int previous = parts.size();
        for (short i = 0; i < costs.length && parts.size() < LIMIT; i++) {
            var stack = tray.getItemStack(i);
            if (i == heart || ItemStack.isEmpty(stack)) continue;
            costs[i] = Math.min(stack.getQuantity(), LIMIT - parts.size());
            for (int j = 0; j < costs[i]; j++) parts.add(stack.getItemId());
        }
        if (parts.size() == previous) return null;
        return job(parts, integrated, costs);
    }

    static String count(List<String> parts) {
        int supports = parts.size() > LIMIT ? (int) parts.stream()
            .filter(id -> UpgradeRack.extendsRack(MachineModule.kind(id))).count() : 0;
        return (parts.size() - supports) + " / " + LIMIT + (supports == 0 ? "" : " + " + supports + " supports");
    }

    static Job job(List<String> parts, boolean integrated, int[] costs) {
        String names = parts.stream().collect(Collectors.groupingBy(id -> id, java.util.TreeMap::new, Collectors.counting()))
            .entrySet().stream().map(entry -> entry.getValue() + " × " +
                entry.getKey().replace("Circuitry_", "").replace("_Module", "").replace('_', ' '))
            .collect(Collectors.joining(" · "));
        String key = String.join(",", parts);
        var stack = new ItemStack(HEART, 1).withMetadata(PARTS, key);
        if (integrated) stack = stack.withMetadata(INTEGRATED, true);
        var description = new ItemDisplayMetadata(stack.getItem().getTranslationMessage(),
            Message.raw(count(parts) + " · " + names));
        return new Job(stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, description), costs, integrated ? "Integrated/" + key : key);
    }

    static void install(MachineModule module, ItemStack stack) {
        if (!module.contents.isEmpty()) return;
        module.contents = parts(stack);
        module.integrated = !module.contents.isEmpty() && Boolean.TRUE.equals(stack.getFromMetadataOrNull(INTEGRATED));
    }
}
