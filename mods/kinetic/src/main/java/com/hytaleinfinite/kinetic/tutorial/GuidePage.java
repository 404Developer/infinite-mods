package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.tutorial.GuideBook.Lesson;
import com.hytaleinfinite.kinetic.tutorial.GuideBook.Scene;
import com.hytaleinfinite.kinetic.tutorial.GuideBook.Section;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones.Action;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** A reading session can bookmark this book or write one recipe to an adjacent blank shopping list. */
final class GuidePage extends BlockScreen {
    private static final String MARK = "KineticFieldPage";
    private static final int ROWS = 6;
    private static final List<String> BUTTONS = java.util.stream.Stream.of(RecipeBrowser.BUTTONS, GuideProjection.BUTTONS,
        JournalPage.BUTTONS,
        List.of("GroupPrev", "GroupNext", "PrevIndex", "NextIndex",
        "Read0", "Read1", "Read2", "Read3", "Read4", "Read5", "Choose0", "Choose1", "Choose2",
        "Back", "Play", "Next", "Save", "Resume")).flatMap(List::stream).toList();

    private final ItemContainer inventory;
    private final short slot;
    private final GuideIndex guide;
    private final List<Lesson> book;
    private final List<Section> sections;
    private final List<Lesson> results = new ArrayList<>();
    private ItemStack held;
    private Section section = Section.ALL;
    private String[] words = {};
    private Lesson lesson;
    private int step, index;
    private Lesson saved;
    private int savedStep;
    private boolean changing, playing, recipes, goals, fromGoals;
    private JournalPage journal;
    private RecipeBrowser browser;
    private GuideProjection projection;
    private long advanceAt, soundAt;

    GuidePage(PlayerRef player, World world, InventoryComponent.Hotbar bar, String target, boolean recipes) {
        super(player, world, new Vector3i(), "Pages/Infinite/Kinetic_Field_Guide.ui");
        inventory = bar.getInventory();
        slot = bar.getActiveSlot();
        held = inventory.getItemStack(slot);
        guide = GuideIndex.read(player.getLanguage());
        book = guide.lessons();
        sections = new ArrayList<>(List.of(Section.ALL));
        for (Lesson page : book) if (!sections.contains(page.section())) sections.add(page.section());
        results.addAll(book);
        if (book.isEmpty()) return;
        loadMark();
        lesson = saved == null ? book.getFirst() : saved;
        step = savedStep;
        Lesson nearby = GuideBook.topic(book, target);
        if (nearby != null && nearby != saved) {
            lesson = nearby;
            step = 0;
        }
        index = results.indexOf(lesson) / ROWS;
        this.recipes = recipes;
        if (recipes) browser = new RecipeBrowser(player.getLanguage(), target);
    }

    private void loadMark() {
        String mark;
        try {
            mark = held.getFromMetadataOrNull(MARK, Codec.STRING);
        } catch (RuntimeException unreadable) {
            return;
        }
        if (mark == null || mark.length() > 48) return;
        for (Lesson page : book) {
            for (int i = 0; i < page.steps().size(); i++) {
                if (mark.equals(page.key() + "/" + i)) {
                    saved = page;
                    savedStep = i;
                    return;
                }
            }
        }
    }

    @Override
    protected boolean isThere() {
        var bar = FieldGuide.hand(world, playerRef);
        return lesson != null && bar != null && bar.getActiveSlot() == slot && bar.getInventory() == inventory
            && held.equals(inventory.getItemStack(slot));
    }

    void turnSound() {
        if (world.getTick() < soundAt) return;
        int sound = SoundEvent.getAssetMap().getIndex("SFX_Kinetic_Page_Turn");
        if (sound > 0) SoundUtil.playSoundEvent2dToPlayer(playerRef, sound, SoundCategory.UI);
        soundAt = world.getTick() + Math.max(1, world.getTps() / 6);
    }

    @Override protected List<String> buttons() { return BUTTONS; }
    @Override protected List<String> textFields() { return List.of("Search", "RecipeSearch", "GoalSearch"); }
    @Override protected boolean requiresCurrentView(@Nonnull String button) { return true; }

    private int pages() {
        return Math.max(1, Math.ceilDiv(results.size(), ROWS));
    }

    private void filter(Section group) {
        section = group;
        results.clear();
        Lesson direct = guide.exact(words);
        if (direct != null && (group == Section.ALL || group == direct.section())) results.add(direct);
        for (Lesson page : book) {
            if (page != direct && (group == Section.ALL || group == page.section()) && page.matches(words)) results.add(page);
        }
        index = 0;
        changing = true;
        playing = false;
    }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        if (projection != null) return;
        if (goals) {
            if ("GoalSearch".equals(field) && KineticSettings.current().milestones()) {
                journal.search(value);
                changing = true;
            }
            return;
        }
        if (recipes) {
            if ("RecipeSearch".equals(field)) {
                browser.search(value);
                changing = true;
            }
            return;
        }
        if (!"Search".equals(field)) return;
        words = GuideBook.search(value);
        filter(Section.ALL);
    }

    private void readGoal(Goal goal) {
        for (var page : book) {
            if (!page.key().equals(goal.lesson())) continue;
            lesson = page;
            step = 0;
            for (int i = 0; i < page.steps().size(); i++) {
                String part = page.steps().get(i).item();
                if (goal.needs().stream().anyMatch(n -> n.item().equals(part))) {
                    step = i;
                    break;
                }
            }
            if (results.contains(lesson)) index = results.indexOf(lesson) / ROWS;
            goals = false;
            return;
        }
    }

    private void goals(String button) {
        if (projection != null || recipes || !KineticSettings.current().milestones()) return;
        var record = MilestoneTracker.journal(playerRef);
        if (record == null) return;
        if (!goals) {
            if (!"Goals".equals(button)) return;
            if (journal == null) journal = new JournalPage(playerRef, record);
            goals = true;
        } else {
            if (!JournalPage.BUTTONS.contains(button)) return;
            if (journal.refresh()) {
                changing = true;
                return;
            }
            if ("GoalBook".equals(button)) goals = false;
            else if ("GoalLesson".equals(button)) {
                var goal = journal.selected();
                if (goal == null) return;
                readGoal(goal);
            } else if ("GoalRecipe".equals(button) || button.startsWith("GoalTrace")) {
                var need = journal.trace(button);
                if (need == null) return;
                if (browser == null) browser = new RecipeBrowser(playerRef.getLanguage(), "");
                browser.product(need.item());
                recipes = fromGoals = true;
                goals = false;
            } else journal.click(button);
        }
        playing = false;
        changing = true;
        turnSound();
    }

    private void turn(int delta) {
        int next = step + delta;
        if (next < 0 || next > 2) {
            List<Lesson> list = results.contains(lesson) ? results : book;
            lesson = list.get(Math.floorMod(list.indexOf(lesson) + delta, list.size()));
            if (list == results) index = results.indexOf(lesson) / ROWS;
        }
        step = Math.floorMod(next, 3);
    }

    @Override
    protected void click(@Nonnull String button) {
        // A search event and a click on an old row can arrive together, before a redraw.
        if (changing || !BUTTONS.contains(button)) return;
        if (goals || JournalPage.BUTTONS.contains(button)) {
            goals(button);
            return;
        }
        if (projection != null || GuideProjection.BUTTONS.contains(button)) {
            if (recipes) return;
            if (projection == null) {
                if (!"ModelOpen".equals(button) || !GuideProjection.enabled(lesson)) return;
                projection = new GuideProjection(world, playerRef, lesson, step);
            } else if ("ModelBook".equals(button)) {
                step = projection.step();
                releaseView();
            } else {
                if (!GuideProjection.BUTTONS.contains(button)) return;
                projection.click(button);
            }
            playing = false;
            changing = true;
            turnSound();
            return;
        }
        if (recipes && browser.refresh()) {
            changing = true;
            return;
        }
        if (recipes || RecipeBrowser.BUTTONS.contains(button)) {
            if (recipes) {
                if ("Lessons".equals(button)) {
                    recipes = false;
                    goals = fromGoals && KineticSettings.current().milestones();
                    fromGoals = false;
                } else if ("RecipeList".equals(button)) browser.write(inventory, slot, playerRef);
                else browser.click(button);
            } else if ("Recipes".equals(button)) {
                recipes = true;
                if (browser == null) browser = new RecipeBrowser(playerRef.getLanguage(), lesson.steps().get(step).item());
            } else return;
            playing = false;
            changing = true;
            turnSound();
            return;
        }
        if ("Play".equals(button)) {
            playing = !playing;
            if (playing && step == 2) step = 0;
            advanceAt = world.getTick() + (long) KineticSettings.current().guideStepSeconds() * world.getTps();
        } else {
            playing = false;
            switch (button) {
                case "GroupPrev", "GroupNext" -> filter(sections.get(Math.floorMod(sections.indexOf(section)
                    + ("GroupNext".equals(button) ? 1 : -1), sections.size())));
                case "PrevIndex" -> index = Math.floorMod(index - 1, pages());
                case "NextIndex" -> index = (index + 1) % pages();
                case "Next" -> turn(1);
                case "Back" -> turn(-1);
                case "Save" -> {
                    if (saved == lesson && savedStep == step) return;
                    ItemStack next = held.withMetadata(MARK, Codec.STRING, lesson.key() + "/" + step);
                    if (!isThere() || !inventory.replaceItemStackInSlot(slot, held, next).succeeded()) return;
                    held = next;
                    MilestoneTracker.action(playerRef, Action.BOOKMARK);
                    saved = lesson;
                    savedStep = step;
                }
                case "Resume" -> {
                    if (saved == null) return;
                    lesson = saved;
                    step = savedStep;
                    if (results.contains(lesson)) index = results.indexOf(lesson) / ROWS;
                }
                case "Choose0", "Choose1", "Choose2" -> step = button.charAt(6) - '0';
                default -> {
                    int row = index * ROWS + button.charAt(4) - '0';
                    if (row >= results.size()) return;
                    lesson = results.get(row);
                    step = 0;
                }
            }
        }
        changing = true;
        turnSound();
    }

    @Override
    protected void show(@Nonnull View view) {
        view.visible("#BookShade", projection == null);
        view.visible("#BookPaper", projection == null);
        view.visible("#ModelPanel", projection != null);
        boolean enabled = KineticSettings.current().milestones() && MilestoneTracker.journal(playerRef) != null;
        if (!enabled) goals = fromGoals = false;
        boolean reading = !goals && !recipes && projection == null;
        view.visible("#LessonPanel", reading);
        view.visible("#GuideHeading", !enabled);
        view.visible("#GuideShort", enabled);
        view.visible("#Goals", reading && enabled);
        view.visible("#ModelOpen", reading && GuideProjection.enabled(lesson));
        view.visible("#JournalPanel", goals);
        if (projection != null) {
            projection.show(view);
            changing = false;
            return;
        }
        view.visible("#RecipePanel", recipes);
        if (goals) {
            journal.show(view);
            changing = false;
            return;
        }
        if (recipes) {
            view.text("#RecipeReturn", fromGoals ? "Goals" : "Lessons");
            browser.show(view);
            changing = false;
            return;
        }
        view.text("#Section", section.title);
        view.text("#IndexPage", (index + 1) + " / " + pages() + "     •     " + results.size()
            + (results.size() == 1 ? " topic" : " topics"));
        view.visible("#Empty", results.isEmpty());
        for (int row = 0; row < ROWS; row++) {
            int number = index * ROWS + row;
            view.visible("#Row" + row, number < results.size());
            if (number >= results.size()) continue;
            Lesson page = results.get(number);
            view.text("#RowName" + row, page.title());
            view.visible("#Selected" + row, lesson == page);
            view.slots("#RowIcon" + row, List.of(new ItemStack(page.steps().getFirst().item())));
        }
        view.text("#Ribbon", saved == null ? "Bookmark a step to return here" : saved.title() + "   /   " + (savedStep + 1));
        view.text("#Rubric", lesson.section().title.toUpperCase(Locale.ROOT) + "    /    " + (book.indexOf(lesson) + 1));
        view.text("#Lesson", lesson.title());
        for (int i = 0; i < 3; i++) {
            var part = lesson.steps().get(i);
            view.slots("#Image" + i, List.of(new ItemStack(part.item())));
            view.text("#Caption" + i, part.caption());
        }
        for (Scene scene : Scene.values()) view.visible("#Scene" + scene, lesson.scene() == scene);
        paragraph(view, "#Tip", lesson.tip(), 3);
        showStep(view);
        changing = false;
    }

    private static void paragraph(View view, String field, String text, int count) {
        var lines = GuideBook.lines(text);
        for (int i = 0; i < count; i++) view.text(field + i, i < lines.size() ? lines.get(i) : "");
    }

    private void showStep(View view) {
        var part = lesson.steps().get(step);
        for (int i = 0; i < 3; i++) view.visible("#Active" + i, i == step);
        view.visible("#Veil1", step == 0);
        view.visible("#Veil2", step < 2);
        view.text("#Stage", "STEP " + (step + 1) + " / 3     " + part.caption());
        view.text("#PlayText", playing ? "Pause" : step == 2 ? "Replay" : "Play");
        view.text("#MarkText", saved == lesson && step == savedStep ? "Saved" : "Save");
        paragraph(view, "#Line", part.text(), 5);
    }

    @Override
    protected void releaseView() {
        if (projection != null) projection.clear();
        projection = null;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        if (projection != null) {
            projection.tick(view);
            return;
        }
        if (goals) {
            if (!KineticSettings.current().milestones()) show(view);
            else if (journal.refresh()) journal.show(view);
            return;
        }
        if (recipes && browser.refresh()) browser.show(view);
        if (playing && world.getTick() >= advanceAt) {
            step++;
            playing = step < 2;
            advanceAt = world.getTick() + (long) KineticSettings.current().guideStepSeconds() * world.getTps();
            showStep(view);
            turnSound();
        }
    }
}
