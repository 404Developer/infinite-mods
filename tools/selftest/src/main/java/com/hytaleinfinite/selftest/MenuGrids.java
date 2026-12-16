package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import java.util.Set;
import org.bson.BsonArray;
import org.bson.BsonDocument;

/** Check the actual UI commands. A valid server stack can carry fields the client's grid rejects. */
final class MenuGrids {
    private static final Set<String> FLAGS = Set.of("IsItemIncompatible", "SkipItemQualityBackground",
        "IsActivatable", "IsItemUncraftable");
    private static final Set<String> ITEM = Set.of("Id", "Quantity", "Durability", "MaxDurability",
        "OverrideDroppedItemAnimation");

    private MenuGrids() {}

    static boolean grid(CustomUICommand command) {
        return command != null && command.selector != null && command.selector.endsWith(".Slots");
    }

    static void check(SelfTest test, String page, CustomUICommand[] commands) {
        if (commands == null) return;
        int grids = 0;
        String failure = null;
        for (var command : commands) {
            if (!grid(command)) continue;
            grids++;
            try {
                read(command);
            } catch (IllegalArgumentException e) {
                failure = e.getMessage();
                break;
            }
        }
        if (grids > 0) test.expect(failure == null, page + " " + (failure == null
            ? "uses only client fields across " + grids + " grids" : failure));
    }

    static BsonArray read(CustomUICommand command) {
        BsonDocument data;
        try {
            data = BsonDocument.parse(command.data);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(command.selector + " missing or malformed grid data", e);
        }
        if (data.size() != 1 || !data.isArray("0")) {
            throw new IllegalArgumentException(command.selector + " expected one array, got " + data.keySet());
        }
        var slots = data.getArray("0");
        for (int i = 0; i < slots.size(); i++) {
            var value = slots.get(i);
            if (value.isNull()) continue;
            String issue = value.isDocument() ? problem(value.asDocument()) : "expected a slot";
            if (issue != null) {
                throw new IllegalArgumentException(command.selector + "[" + i + "] " + issue);
            }
        }
        return slots;
    }

    private static String problem(BsonDocument slot) {
        for (String key : slot.keySet()) {
            if (FLAGS.contains(key) && slot.isBoolean(key)) continue;
            if (("Name".equals(key) || "Description".equals(key)) && slot.isString(key)) continue;
            if ("ItemStack".equals(key) && (slot.isDocument(key) || slot.isNull(key))) continue;
            return "unexpected slot field " + key;
        }
        if (!slot.isDocument("ItemStack")) {
            return slot.containsKey("Name") || slot.containsKey("Description") ? "tooltip on empty slot" : null;
        }
        var stack = slot.getDocument("ItemStack");
        // Even a valid QualityOverride here can close the connection on the first frame.
        for (String key : stack.keySet()) {
            if (!ITEM.contains(key)) return "unexpected ItemStack." + key;
        }
        if (!stack.isString("Id") || stack.getString("Id").getValue().isBlank()
                || !stack.isInt32("Quantity") || stack.getInt32("Quantity").getValue() < 1
                || !stack.isNumber("Durability") || !stack.isNumber("MaxDurability")) {
            return "invalid item identity, count or durability";
        }
        if (stack.containsKey("OverrideDroppedItemAnimation") && (!stack.isBoolean("OverrideDroppedItemAnimation")
                || stack.getBoolean("OverrideDroppedItemAnimation").getValue())) {
            return "unexpected dropped item animation";
        }
        return null;
    }
}
