package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import java.util.ArrayList;
import java.util.List;

/** A posted clipboard has a read-only live section. Reading a page never writes to the item or its address list. */
public final class LivePages {
    public static final int PAGES = 50;
    private LivePages() {}

    public static List<String> read(World world, int x, int y, int z) {
        var frame = Radio.spectrum(world).latest;
        long pos = BlockPos.pack(x, y, z);
        if (frame == null || !frame.addressedTo(pos, world.getTick())) return List.of();
        var result = new ArrayList<String>();
        // A whole-book message starts at the front. More specific page assignments take precedence.
        for (int page = 0; page <= PAGES; page++) {
            var message = frame.addressed(pos, page);
            if (message == null) continue;
            String text = message.text();
            if (text.isEmpty() && !message.letteringOnly()) text = Long.toString(message.reading().value());
            int index = Math.max(0, page - 1) * ClipboardBook.ROWS;
            int start = 0;
            do {
                int end = text.indexOf('|', start);
                int stop = end < 0 ? text.length() : end;
                // Link text uses the display alphabet. Long lines continue on the next ruled line.
                do {
                    if (index >= PAGES * ClipboardBook.ROWS) break;
                    int next = Math.min(start + ClipboardBook.NOTE_LENGTH, stop);
                    while (result.size() <= index) result.add("");
                    result.set(index++, text.substring(start, next).strip());
                    start = next;
                } while (start < stop);
                if (end < 0) break;
                start = end + 1;
            } while (index < PAGES * ClipboardBook.ROWS);
        }
        return List.copyOf(result);
    }
}
