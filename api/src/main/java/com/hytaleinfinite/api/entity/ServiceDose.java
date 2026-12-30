package com.hytaleinfinite.api.entity;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;

/**
 * Explicit opt-in for a server add-on's own plain food or potion. Never register a script, a
 * damaging effect, a random outcome or a dose whose result depends on item metadata. The
 * named native effect should be a single immediate, positive health or stamina change. Each
 * consumption pays one item and returns at most one empty vessel. Multiple declarations for
 * the same item disable the integration. Remove the registration on plugin shutdown.
 */
public record ServiceDose(String item, Kind kind, String effect, @Nullable String empty) {
    public enum Kind { FOOD, HEALTH, STAMINA }
    private static final class Entry {
        final ServiceDose dose;
        Entry(ServiceDose dose) { this.dose = dose; }
    }
    private static final CopyOnWriteArrayList<Entry> ALL = new CopyOnWriteArrayList<>();

    public ServiceDose {
        Objects.requireNonNull(kind);
        if (!id(item) || !id(effect)
                || empty != null && (!id(empty) || item.equals(empty))) throw new IllegalArgumentException("Invalid dose");
    }

    private static boolean id(String text) { return text != null && text.matches("[a-zA-Z0-9_]{1,128}"); }

    public static Runnable register(ServiceDose dose) {
        var entry = new Entry(Objects.requireNonNull(dose));
        ALL.add(entry);
        return () -> ALL.remove(entry);
    }

    @Nullable public static ServiceDose find(String id) {
        ServiceDose found = null;
        for (var entry : ALL) if (entry.dose.item.equals(id)) {
            if (found != null) return null;
            found = entry.dose;
        }
        return found;
    }
}
