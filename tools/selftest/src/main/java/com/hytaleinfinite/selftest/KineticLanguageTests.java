package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hytaleinfinite.api.Format;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/** Resolve through the same language module used by the journal and recipe index. */
record KineticLanguageTests(SelfTest test) {
    private static final Set<String> CLOCKS = Set.of("kinetic.items.Kinetic_Clock.name", "kinetic.items.Kinetic_Surprise_Clock.name");

    void check(String language, String speedGoal) {
        var translations = I18nModule.get().getMessages(language);
        var names = new HashMap<String, Set<String>>();
        int captions = 0;
        for (var entry : translations.entrySet()) {
            String key = entry.getKey();
            if (entry.getValue().isBlank()) continue;
            if (key.startsWith("kinetic.caption.")) captions++;
            if (!key.startsWith("kinetic.items.") || !key.endsWith(".name")) continue;
            names.computeIfAbsent(entry.getValue(), ignored -> new HashSet<>()).add(key);
        }
        var duplicates = names.values().stream().filter(group -> group.size() > 1).toList();
        test.expect(names.size() >= 874 && duplicates.size() == 1 && duplicates.getFirst().equals(CLOCKS) && captions >= 72,
            "only the Clock variants share a display name in " + language + " · " + names.size() + " names, "
                + captions + " captions · " + duplicates.stream().limit(3).toList());
        String shaft = Format.name(Item.getAssetMap().getAsset("Kinetic_Shaft"), language);
        test.expect(speedGoal.contains(shaft) && language.equals("en-US") == shaft.equals("Shaft"),
            "the speed requirement includes the localized shaft in " + language + " · " + speedGoal);
    }
}
