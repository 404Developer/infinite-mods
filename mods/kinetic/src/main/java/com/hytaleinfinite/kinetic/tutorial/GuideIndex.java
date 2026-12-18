package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.tutorial.GuideBook.Lesson;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Connect inventory names and variant IDs to their working lessons in the installed book. */
public final class GuideIndex {
    private static final Map<String, GuideIndex> INDEX = new HashMap<>();
    private final long revision;
    private final List<Lesson> lessons;
    private final Map<String, Lesson> exact = new HashMap<>();

    public static synchronized GuideIndex read(String language) {
        long revision = MachineRecipes.revision();
        var index = INDEX.get(language);
        if (index == null || index.revision != revision) {
            if (INDEX.size() >= 4) INDEX.clear();
            index = new GuideIndex(language, revision);
            INDEX.put(language, index);
        }
        return index;
    }

    private GuideIndex(String language, long revision) {
        this.revision = revision;
        var book = GuideBook.LESSONS.stream().filter(Lesson::available).toList();
        var terms = new HashMap<String, LinkedHashSet<String>>();
        var names = new HashMap<String, String>();
        var aliases = new HashMap<String, String>();
        var items = Item.getAssetMap();
        for (Lesson page : book) {
            var words = new LinkedHashSet<>(List.of(page.terms().split(" ")));
            terms.put(page.key(), words);
            for (var step : page.steps()) {
                String name = GuideBook.normalize(Format.name(items.getAsset(step.item()), language));
                words.addAll(List.of(name.split(" ")));
                names.putIfAbsent(name, page.key());
                aliases.putIfAbsent(GuideBook.normalize(step.item()), page.key());
            }
        }
        for (var entry : items.getAssetMap().entrySet()) {
            String id = entry.getKey();
            Item item = entry.getValue();
            if (!id.startsWith("Kinetic_") || !id.equals(item.getId()) || item.isState()
                || item.getCategories() == null || item.getCategories().length == 0) continue;
            Lesson page = GuideBook.topic(book, id);
            if (page == null) continue;
            String name = GuideBook.normalize(Format.name(item, language));
            String code = GuideBook.normalize(id);
            var words = terms.get(page.key());
            words.addAll(List.of(name.split(" ")));
            words.addAll(List.of(code.split(" ")));
            names.put(name, page.key());
            aliases.put(code, page.key());
            aliases.put(GuideBook.normalize(id.substring("Kinetic_".length())), page.key());
        }

        var pages = new ArrayList<Lesson>();
        var byKey = new HashMap<String, Lesson>();
        for (Lesson page : book) {
            var indexed = new Lesson(page.key(), page.title(), page.section(), page.scene(),
                String.join(" ", terms.get(page.key())), page.tip(), page.steps());
            pages.add(indexed);
            byKey.put(page.key(), indexed);
        }
        lessons = List.copyOf(pages);
        aliases.putAll(names);
        aliases.remove("");
        aliases.forEach((name, key) -> exact.put(name, byKey.get(key)));
    }

    public List<Lesson> lessons() { return lessons; }

    public Lesson exact(String[] words) { return exact.get(String.join(" ", words)); }
}
