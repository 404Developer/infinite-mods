package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.StringJoiner;
import javax.annotation.Nullable;

/** Portable checklists, a separate snapshot of printer supplies, and validated machine presets. */
public final class ClipboardBook {
    public static final int PAGES = 51;
    public static final int ROWS = 4;
    public static final int LIMIT = ROWS * PAGES;
    public static final int NOTE_LENGTH = 72;
    public static final int LENGTH = 40;
    private static final String NOTES = "KineticChecklist";
    private static final String BILL = "KineticRequirements";

    private static final String PARTS = "KineticSupplyItems";
    private static final ArrayCodec<ItemStack> MATERIALS = new ArrayCodec<>(ItemStack.CODEC, n -> {
        if (n > BlueprintStation.MATERIALS) throw new IllegalArgumentException("Too many building materials");
        return new ItemStack[n];
    });

    public static int limit(boolean bill) { return bill ? BlueprintStation.MATERIALS : LIMIT; }

    public record Line(String text, boolean done) {}

    private ClipboardBook() {}

    private static boolean board(@Nullable ItemStack item) {
        return !ItemStack.isEmpty(item) && WorkshopKit.CLIPBOARD.equals(item.getItemId()) && item.getQuantity() == 1;
    }

    static boolean valid(String text) { return valid(text, true); }

    static boolean valid(String text, boolean bill) {
        return text != null && !text.isBlank() && text.length() <= (bill ? LENGTH : NOTE_LENGTH)
            && text.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT
                || Character.getType(c) == Character.SURROGATE || c == '<' || c == '>' || c == 0x2028 || c == 0x2029);
    }

    public static List<Line> lines(ItemStack item, boolean bill) {
        if (!board(item)) return List.of();
        try {
            return parse(item.getFromMetadataOrNull(bill ? BILL : NOTES, Codec.STRING), bill);
        } catch (RuntimeException invalid) {
            return List.of();
        }
    }

    private static List<Line> parse(@Nullable String raw, boolean bill) {
        int limit = limit(bill);
        if (raw == null || raw.isEmpty() || raw.length() > ((bill ? LENGTH : NOTE_LENGTH) + 2) * limit) return List.of();
        var result = new ArrayList<Line>();
        for (String line : raw.split("\n", -1)) {
            if (result.size() >= limit || line.length() < 2 || (line.charAt(0) != '0' && line.charAt(0) != '1')
                    || !valid(line.substring(1), bill)) return List.of();
            result.add(new Line(line.substring(1), line.charAt(0) == '1'));
        }
        return List.copyOf(result);
    }

    public interface Profile {
        String line(ItemStack clipboard);
        ItemStack forget(ItemStack clipboard);
        ItemStack transfer(ItemStack source, ItemStack recipient);
    }

    public static List<Profile> profiles(ItemStack item) {
        if (!board(item)) return List.of();
        var settings = new ArrayList<Profile>();
        for (var type : ControlNotes.values()) if (type.note(item) != null) settings.add(type);
        for (var route : RoutingNotes.values()) if (route.saved(item) != null) settings.add(route);
        if (!AddressNote.selected(item).isEmpty()) settings.add(AddressNote.DESTINATION);
        return List.copyOf(settings);
    }

    /** Replace just one page. A rejected edit preserves the original, including any unrelated metadata. */
    public static ItemStack write(ItemStack item, boolean bill, List<Line> entries) {
        if (!board(item) || entries.size() > limit(bill)) return item;
        var result = new StringJoiner("\n");
        for (Line entry : entries) {
            if (!valid(entry.text, bill)) return item;
            result.add((entry.done ? "1" : "0") + entry.text.strip());
        }
        var updated = item.withMetadata(bill ? BILL : NOTES, Codec.STRING, result.toString());
        return describe(bill ? retain(updated, materials(item, true)) : updated);
    }

    private static String label(ItemStack stack) {
        return shorten(Format.items(stack));
    }

    private static String shorten(String text) {
        if (text.length() <= LENGTH) return text;
        int end = LENGTH - 1;
        return text.substring(0, Character.isLowSurrogate(text.charAt(end)) ? end - 1 : end) + "…";
    }

    /** Only typed printer data can become an order. Never interpret arbitrary notes as item ids. */
    public static List<ItemStack> materials(@Nullable ItemStack item) {
        return materials(item, false);
    }

    private static List<ItemStack> materials(@Nullable ItemStack item, boolean includeDone) {
        if (!board(item)) return List.of();
        try {
            var parts = item.getFromMetadataOrNull(PARTS, MATERIALS);
            if (parts == null) return List.of();
            int total = 0;
            var rows = lines(item, true);
            var result = new ArrayList<ItemStack>();
            var seen = new java.util.HashSet<String>();
            for (var part : parts) {
                if (ItemStack.isEmpty(part) || !BlueprintStation.billable(part.withQuantity(1))
                    || part.getQuantity() < 1 || part.getQuantity() > BlueprintStation.MAX_LAYOUT - total
                    || !seen.add(part.getItemId())) return List.of();
                total += part.getQuantity();
                String text = label(part);
                if (rows.stream().anyMatch(line -> (includeDone || !line.done) && line.text.equals(text))) result.add(part);
            }
            return List.copyOf(result);
        } catch (RuntimeException damaged) {
            return List.of();
        }
    }

    private static ItemStack retain(ItemStack board, List<ItemStack> parts) {
        var rows = lines(board, true);
        var keep = parts.stream().filter(part -> rows.stream().anyMatch(row -> row.text.equals(label(part))));
        return board.withMetadata(PARTS, MATERIALS, keep.toArray(ItemStack[]::new));
    }

    static ItemStack requirements(ItemStack item, BlueprintStation station) {
        var rows = new ArrayList<Line>();
        var parts = new ArrayList<ItemStack>();
        var ready = new ArrayList<Line>();
        for (var material : station.materials()) {
            int need = material.needed() - material.available();
            if (need <= 0) {
                var total = new ItemStack(material.item(), material.planned());
                String text = shorten((material.needed() == 0 ? "Placed · " : "Ready · ") + Format.items(total));
                if (valid(text)) ready.add(new Line(text, true));
                continue;
            }
            var part = new ItemStack(material.item(), need);
            var text = label(part);
            if (valid(text)) {
                rows.add(new Line(text, false));
                parts.add(part);
            }
        }
        rows.addAll(ready);
        return retain(write(item, true, rows), parts);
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
        copy = retain(copy, materials(source, true));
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
