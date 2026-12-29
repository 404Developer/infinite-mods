package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.LinkedHashMap;
import java.util.UUID;

/** Player-owned state. Per-store choices follow the physical ID, never just a world position. */
public final class StorePreferences implements Component<EntityStore> {
    private static final int LIMIT = 64;
    static ComponentType<EntityStore, StorePreferences> type;

    private static final class Entry {
        static final BuilderCodec<Entry> CODEC = BuilderCodec.builder(Entry.class, Entry::new)
            .append(new KeyedCodec<>("Store", Codec.UUID_STRING), (e, v) -> e.id = v, e -> e.id).add()
            .append(new KeyedCodec<>("Preset", StorePreset.CODEC), (e, v) -> e.override = v, e -> e.override).add()
            .append(new KeyedCodec<>("Query", Codec.STRING), (e, v) -> e.query = v, e -> e.query).add()
            .append(new KeyedCodec<>("Tab", Codec.INTEGER), (e, v) -> e.tab = v, e -> e.tab).add()
            .build();
        private UUID id;
        private StorePreset override;
        private String query = "";
        private int tab = -1;
    }

    static final BuilderCodec<StorePreferences> CODEC = BuilderCodec.builder(StorePreferences.class, StorePreferences::new)
        .append(new KeyedCodec<>("Default", StorePreset.CODEC), (p, v) -> {
            if (v.valid()) p.defaults = v;
        }, p -> p.defaults).add()
        .append(new KeyedCodec<>("Stores", new ArrayCodec<>(Entry.CODEC, n -> {
            if (n > LIMIT) throw new IllegalArgumentException("Too many personal store preferences");
            return new Entry[n];
        })), StorePreferences::read, p -> p.stores.values().toArray(Entry[]::new)).add()
        .build();

    private final LinkedHashMap<UUID, Entry> stores = new LinkedHashMap<>();
    private StorePreset defaults = StorePreset.STANDARD;

    static StorePreferences of(PlayerRef player, boolean save) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid()) return null;
        var store = ref.getStore();
        return save ? store.ensureAndGetComponent(ref, type) : store.getComponent(ref, type);
    }

    private void read(Entry[] entries) {
        for (var entry : entries) {
            if (entry == null || entry.id == null || entry.query == null || entry.query.length() > 40
                    || entry.tab < -1 || entry.tab > 1 || entry.override != null && !entry.override.valid()) continue;
            stores.put(entry.id, entry);
        }
    }

    @Override public StorePreferences clone() {
        var copy = new StorePreferences();
        copy.defaults = defaults;
        // Saved entries and presets are immutable after construction. Updates replace a whole entry.
        copy.stores.putAll(stores);
        return copy;
    }

    boolean custom(UUID id) {
        var entry = stores.get(id);
        return entry != null && entry.override != null;
    }

    StorePreset preset(UUID id) { return custom(id) ? stores.get(id).override : defaults; }

    String query(UUID id) {
        return preset(id).has(StorePreset.SEARCH) && stores.containsKey(id) ? stores.get(id).query : "";
    }

    boolean controls(UUID id, boolean initial) {
        var entry = stores.get(id);
        return preset(id).has(StorePreset.TAB) && entry != null && entry.tab >= 0 ? entry.tab == 1 : initial;
    }

    boolean save(UUID id, StorePreset choice) {
        if (choice == null || !choice.valid()) return false;
        if (id == null) {
            defaults = choice;
            // Keep another store's history when only the sort order or destination changes.
            // Turning either memory off erases that field, even if later turned back on.
            if (!choice.has(StorePreset.SEARCH) || !choice.has(StorePreset.TAB)) {
                stores.replaceAll((key, old) -> {
                    if (old.override != null) return old;
                    var next = new Entry();
                    next.id = key;
                    if (choice.has(StorePreset.SEARCH)) next.query = old.query;
                    if (choice.has(StorePreset.TAB)) next.tab = old.tab;
                    return next;
                });
                stores.values().removeIf(e -> e.override == null && e.query.isEmpty() && e.tab < 0);
            }
        } else {
            var next = new Entry();
            next.id = id;
            next.override = choice;
            if (!put(next)) return false;
        }
        return true;
    }

    void forget(UUID id) { stores.remove(id); }

    /** A dismantled store can leave an unreachable override. Offer its slot only on a full list. */
    UUID oldestIfFull() {
        if (stores.size() < LIMIT || stores.values().stream().anyMatch(e -> e.override == null)) return null;
        return stores.firstEntry().getKey();
    }

    boolean replaceOldest(UUID expected, UUID id, StorePreset choice) {
        if (expected == null || !expected.equals(oldestIfFull()) || id == null || stores.containsKey(id)
                || choice == null || !choice.valid()) return false;
        forget(expected);
        return save(id, choice);
    }

    void remember(UUID id, String query, boolean controls) {
        var options = preset(id);
        if (id == null || query == null || query.length() > 40 ||
                !options.has(StorePreset.SEARCH) && !options.has(StorePreset.TAB)) return;
        var next = new Entry();
        next.id = id;
        next.override = custom(id) ? options : null;
        if (options.has(StorePreset.SEARCH)) next.query = query;
        if (options.has(StorePreset.TAB)) next.tab = controls ? 1 : 0;
        put(next);
    }

    private boolean put(Entry next) {
        if (!stores.containsKey(next.id) && stores.size() >= LIMIT) {
            // Only evict passive history. A saved override needs an explicit reset.
            var oldest = stores.values().stream().filter(e -> e.override == null).findFirst().orElse(null);
            if (oldest == null) return false;
            stores.remove(oldest.id);
        }
        stores.putLast(next.id, next);
        return true;
    }
}
