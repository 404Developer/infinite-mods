package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;

/** Resolve the same strings used by client labels when composing server-side text and search indexes. */
public record KineticText(PlayerRef viewer) {
    public static final KineticText DEFAULT = new KineticText(null);

    public String ui(String key) {
        return get(viewer == null ? null : viewer.getLanguage(), "customUI." + key);
    }

    public String ui(String key, Object value) {
        return ui(key).replace("{value}", String.valueOf(value));
    }

    public static String get(String language, String key) {
        if (language == null) language = I18nModule.DEFAULT_LANGUAGE;
        var module = I18nModule.get();
        String path = "kinetic." + key;
        String value = module == null ? null : module.getMessage(language, path);
        if (value == null && module != null && !I18nModule.DEFAULT_LANGUAGE.equals(language))
            value = module.getMessage(I18nModule.DEFAULT_LANGUAGE, path);
        return value == null ? key : value;
    }
}
