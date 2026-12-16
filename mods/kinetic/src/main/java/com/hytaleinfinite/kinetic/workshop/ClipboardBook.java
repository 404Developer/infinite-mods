package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;
import javax.annotation.Nullable;

/** Portable checklists, a separate snapshot of missing supplies, and validated machine presets. */
public final class ClipboardBook {
    public static final int LIMIT = 16;
    public static final int LENGTH = 40;
    private static final String NOTES = "KineticChecklist";
    private static final String BILL = "KineticRequirements";

    public record Line(String text, boolean done) {}

    private ClipboardBook() {}

    private static boolean board(@Nullable ItemStack item) {
        return !ItemStack.isEmpty(item) && WorkshopKit.CLIPBOARD.equals(item.getItemId()) && item.getQuantity() == 1;
    }

    static boolean valid(String text) {
        return text != null && !text.isBlank() && text.length() <= LENGTH
            && text.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                || Character.getType(c) == Character.SURROGATE || c == '<' || c == '>' || c == 0x2028 || c == 0x2029);
    }

    public static List<Line> lines(ItemStack item, boolean bill) {
        if (!board(item)) return List.of();
        try {
            return parse(item.getFromMetadataOrNull(bill ? BILL : NOTES, Codec.STRING));
        } catch (RuntimeException invalid) {
            return List.of();
        }
    }

    static List<Line> parse(@Nullable String raw) {
        if (raw == null || raw.isEmpty() || raw.length() > (LENGTH + 2) * LIMIT) return List.of();
        var result = new ArrayList<Line>();
        for (String line : raw.split("\n", -1)) {
            if (result.size() >= LIMIT || line.length() < 2 || (line.charAt(0) != '0' && line.charAt(0) != '1')
                    || !valid(line.substring(1))) return List.of();
            result.add(new Line(line.substring(1), line.charAt(0) == '1'));
        }
        return List.copyOf(result);
    }

    public static List<ControlNotes> profiles(ItemStack item) {
        if (!board(item)) return List.of();
        return Arrays.stream(ControlNotes.values()).filter(type -> type.note(item) != null).toList();
    }

    /** Replace just one page. A rejected edit preserves the original, including any unrelated metadata. */
    public static ItemStack write(ItemStack item, boolean bill, List<Line> entries) {
        if (!board(item) || entries.size() > LIMIT) return item;
        var result = new StringJoiner("\n");
        for (Line entry : entries) {
            if (!valid(entry.text)) return item;
            result.add((entry.done ? "1" : "0") + entry.text.strip());
        }
        return describe(item.withMetadata(bill ? BILL : NOTES, Codec.STRING, result.toString()));
    }

    static ItemStack requirements(ItemStack item, BlueprintStation station) {
        var rows = new ArrayList<Line>();
        for (var material : station.materials()) {
            int need = material.needed() - material.available();
            if (need <= 0) continue;
            var label = Format.items(new ItemStack(material.item(), need));
            if (label.length() > LENGTH) label = label.substring(0, LENGTH - 1) + "…";
            if (valid(label)) rows.add(new Line(label, false));
        }
        return write(item, true, rows);
    }

    /** Give the recipient only the board's public data. Never clone an item or copy its unrelated tags. */
    @Nullable
    public static ItemStack share(ItemStack source, @Nullable ItemStack recipient) {
        if (!board(source) || !board(recipient) || !lines(recipient, false).isEmpty()
                || !lines(recipient, true).isEmpty() || !profiles(recipient).isEmpty()) return null;
        var notes = lines(source, false);
        var bill = lines(source, true);
        var settings = profiles(source);
        if (notes.isEmpty() && bill.isEmpty() && settings.isEmpty()) return null;
        var copy = write(write(recipient, false, notes), true, bill);
        for (var type : settings) copy = type.transfer(source, copy);
        return describe(copy);
    }

    static ItemStack describe(ItemStack item) {
        var notes = lines(item, false);
        var bill = lines(item, true);
        var settings = profiles(item);
        var counts = Message.translation("kinetic.workshop.pages")
            .param("notes", notes.size()).param("supplies", bill.size()).param("settings", settings.size());
        if (!settings.isEmpty()) {
            counts = Message.join(counts, Message.raw("\n" + settings.getFirst().line(item)));
        }
        return Headgear.describe(item, counts);
    }
}
