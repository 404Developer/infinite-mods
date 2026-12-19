package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Per-character display choices. No live sounds or world state belong in this component. */
public final class WorkshopPreferences implements Component<EntityStore> {
    static ComponentType<EntityStore, WorkshopPreferences> type;

    public enum Captions { OFF, ALERTS, ON }
    public enum SearchSync { OFF, RECIPES_TO_STOCK, STOCK_TO_RECIPES, BOTH }

    /** Only the direction is saved. A query lives for this session and is never part of a stock network. */
    public record Search(SearchSync mode, String text) {
        public static final Search DEFAULT = new Search(SearchSync.OFF, "");

        public Search {
            text = mode == SearchSync.OFF ? "" : bound(text);
        }

        public static String bound(String value) {
            int end = Math.min(48, value.length());
            if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
            return value.substring(0, end);
        }
    }

    /** Centre of the instrument in UI units relative to the reticle. */
    public record Overlay(int x, int y, int accent) {
        public static final int MAX_X = 320, MAX_Y = 160;
        public static final Overlay DEFAULT = new Overlay(252, 0, 0x4fc8bc);

        public Overlay {
            x = Math.clamp(x, -MAX_X, MAX_X);
            y = Math.clamp(y, -MAX_Y, MAX_Y);
            accent &= 0xffffff;
        }

        public String color() { return "#%06x".formatted(accent); }
    }

    public static final BuilderCodec<WorkshopPreferences> CODEC = BuilderCodec.builder(WorkshopPreferences.class, WorkshopPreferences::new)
        .append(new KeyedCodec<>("Captions", new EnumCodec<>(Captions.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.captions = v, s -> s.captions)
        .documentation("Show all workshop sounds, just alerts or none.").add()
        .append(new KeyedCodec<>("SearchSync", new EnumCodec<>(SearchSync.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.search = new Search(v, ""), s -> s.search.mode)
        .documentation("Share search terms between recipes and stock in the selected direction.").add()
        .append(new KeyedCodec<>("OverlayX", Codec.INTEGER),
            (s, v) -> s.overlay = new Overlay(v, s.overlay.y, s.overlay.accent), s -> s.overlay.x)
        .documentation("Horizontal distance from the reticle, positive to the right.").add()
        .append(new KeyedCodec<>("OverlayY", Codec.INTEGER),
            (s, v) -> s.overlay = new Overlay(s.overlay.x, v, s.overlay.accent), s -> s.overlay.y)
        .documentation("Vertical distance from the reticle, positive down.").add()
        .append(new KeyedCodec<>("OverlayAccent", Codec.INTEGER),
            (s, v) -> s.overlay = new Overlay(s.overlay.x, s.overlay.y, v), s -> s.overlay.accent)
        .documentation("Accent and level bar color in RGB.").add()
        .build();

    private Captions captions = Captions.OFF;
    private Overlay overlay = Overlay.DEFAULT;
    private Search search = Search.DEFAULT;

    public Search search() { return search; }

    public static Search search(Ref<EntityStore> player) {
        var options = player.getStore().getComponent(player, type);
        return options == null ? Search.DEFAULT : options.search;
    }

    public static void search(Ref<EntityStore> player, Search next) {
        player.getStore().ensureAndGetComponent(player, type).search = next;
    }

    public Overlay overlay() { return overlay; }

    public static Overlay overlay(Ref<EntityStore> player) {
        var options = player.getStore().getComponent(player, type);
        return options == null ? Overlay.DEFAULT : options.overlay;
    }

    public static void overlay(Ref<EntityStore> player, Overlay next) {
        player.getStore().ensureAndGetComponent(player, type).overlay = next;
    }

    public Captions captions() { return captions; }

    public static ComponentType<EntityStore, WorkshopPreferences> type() { return type; }

    public static Captions captions(Ref<EntityStore> player) {
        var options = player.getStore().getComponent(player, type);
        return options == null ? Captions.OFF : options.captions;
    }

    public static void captions(Ref<EntityStore> player, Captions mode) {
        player.getStore().ensureAndGetComponent(player, type).captions = mode;
    }

    @Override public WorkshopPreferences clone() {
        var copy = new WorkshopPreferences();
        copy.captions = captions;
        copy.overlay = overlay;
        copy.search = search;
        return copy;
    }
}
