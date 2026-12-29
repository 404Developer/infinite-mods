package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/** Optional media integration. A server plug-in registers item and SoundEvent IDs from its own assets. */
public final class ReelMedia {
    private ReelMedia() {}
    public interface Registration extends AutoCloseable { @Override void close(); }

    /** Ordered short sound events. A stop cancels future events. No remote URLs or item-authored paths. */
    public record Recording(String title, List<String> events, int intervalMillis) {
        public Recording {
            events = List.copyOf(events);
            if (title == null || title.isBlank() || title.length() > 42 || title.chars().anyMatch(Character::isISOControl)
                    || events.isEmpty() || events.size() > 1024 || events.stream().anyMatch(e -> !key(e))
                    || intervalMillis < 100 || intervalMillis > 1000) throw new IllegalArgumentException("Invalid media");
        }
    }

    private static boolean key(String id) { return id != null && id.matches("[a-zA-Z0-9_:-]{1,140}"); }
    private static final ConcurrentHashMap<String,Recording> ITEMS = new ConcurrentHashMap<>();

    static {
        stock("Rain","Rain on Canvas");
        stock("Hearth","Hearth Embers");
        stock("Shore","Pebble Shore");
    }

    private static void stock(String suffix, String name) {
        var sounds = IntStream.range(0,8).mapToObj(i -> "SFX_Stowage_Reel_" + suffix + "_" + i).toList();
        register("Stowage_Field_Reel_" + suffix,new Recording(name,sounds,550));
    }

    public static Registration register(String itemId, Recording recording) {
        if (!key(itemId) || recording == null || ITEMS.putIfAbsent(itemId,recording) != null)
            throw new IllegalArgumentException("Invalid or already registered reel " + itemId);
        var active = new java.util.concurrent.atomic.AtomicBoolean(true);
        return () -> {
            if (active.compareAndSet(true,false)) ITEMS.remove(itemId,recording);
        };
    }

    public static Recording lookup(ItemStack item) {
        return ItemStack.isEmpty(item) ? null : ITEMS.get(item.getItemId());
    }
}
