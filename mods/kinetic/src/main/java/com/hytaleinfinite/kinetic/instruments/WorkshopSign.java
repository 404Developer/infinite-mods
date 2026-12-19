package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** A four-line workshop sign. Stamped labels keep their exact spelling, including postal patterns. */
public final class WorkshopSign {
    static final int WIDTH = 15;
    static final int ROWS = 4;
    static final WorkshopSign EMPTY = new WorkshopSign(List.of("", "", "", ""), "");

    private final List<String> lines;
    private final String stamp;

    private WorkshopSign(List<String> lines, String stamp) {
        this.lines = List.copyOf(lines);
        this.stamp = stamp;
    }

    public List<String> lines() { return lines; }
    public String address() {
        if (!stamp.isEmpty()) return stamp;
        String first = lines.getFirst();
        return Parcel.clean(first.startsWith("#") ? first.substring(1) : first);
    }

    @Nullable
    static WorkshopSign stamp(String label) {
        if (label.isEmpty() || !label.equals(Parcel.clean(label))) return null;
        int split = Math.min(WIDTH, label.length());
        if (split < label.length() && Character.isLowSurrogate(label.charAt(split))) split--;
        return new WorkshopSign(List.of(label.substring(0, split), label.substring(split), "", ""), label);
    }

    /** Explicit links temporarily cover the lettering. Neither an address nor the editor reads live data back. */
    WorkshopSign display(Radio frame, long pos) {
        ArrayList<String> output = null;
        for (int row = 0; row <= ROWS; row++) {
            var message = frame.addressed(pos, row);
            if (message == null) continue;
            if (output == null) output = new ArrayList<>(lines);
            if (row == 0) java.util.Collections.fill(output, "");
            String text = message.text();
            if (text.isEmpty() && !message.letteringOnly()) text = Long.toString(message.reading().value());
            int start = 0;
            for (int i = Math.max(0, row - 1); i < ROWS; i++) {
                int end = text.indexOf('|', start);
                String line = text.substring(start, end < 0 ? text.length() : end).strip();
                output.set(i, line.substring(0, Math.min(WIDTH, line.length())));
                if (end < 0) break;
                start = end + 1;
            }
        }
        return output == null ? this : new WorkshopSign(output, stamp);
    }

    static boolean valid(String line) {
        return line.length() <= WIDTH && !line.contains("|") && DisplayText.clean(line).equalsIgnoreCase(line);
    }

    @Nullable
    WorkshopSign edit(String[] drafts) {
        var updated = new ArrayList<>(lines);
        boolean changed = false;
        for (int i = 0; i < ROWS; i++) {
            String draft = drafts[i];
            if (draft == null || draft.isEmpty()) continue;
            String line = draft.strip();
            if (draft.length() > WIDTH || !valid(line) || draft.codePoints().anyMatch(Character::isISOControl)) return null;
            if (!line.equals(lines.get(i))) changed = true;
            updated.set(i, line);
        }
        if (!changed) return this;
        String address = updated.subList(0, 2).equals(lines.subList(0, 2)) ? stamp : "";
        if (address.isEmpty() && updated.stream().anyMatch(s -> !valid(s))) return null;
        return new WorkshopSign(updated, address);
    }

    String save() { return String.join("\n", lines) + "\n" + stamp; }

    static WorkshopSign read(String value) {
        if (value == null || value.length() > ROWS * (WIDTH + 1) + Parcel.NAME_LENGTH) return EMPTY;
        String[] rows = value.split("\n", -1);
        if (rows.length != ROWS + 1) return EMPTY;
        String label = rows[ROWS];
        if (!label.isEmpty()) {
            var stamped = stamp(label);
            if (stamped == null || !stamped.lines.get(0).equals(rows[0]) || !stamped.lines.get(1).equals(rows[1])) return EMPTY;
        }
        for (int i = label.isEmpty() ? 0 : 2; i < ROWS; i++) if (!valid(rows[i])) return EMPTY;
        return new WorkshopSign(List.of(rows).subList(0, ROWS), label);
    }

    public static String facing(World world, int x, int y, int z, Direction face) {
        if (Blocks.sectionRef(world, x, y, z) == null || !Instruments.SIGN.equals(Instruments.block(world, x, y, z))
            || Instruments.front(world, x, y, z) != face) return "";
        var sign = Instrument.at(world, x, y, z);
        return sign == null ? "" : sign.sign.address();
    }
}
