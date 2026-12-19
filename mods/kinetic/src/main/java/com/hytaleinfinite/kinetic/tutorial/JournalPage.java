package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.journal.MilestoneObjectives;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones;
import com.hytaleinfinite.kinetic.journal.Milestones.Chapter;
import com.hytaleinfinite.kinetic.journal.Milestones.Goal;
import com.hytaleinfinite.kinetic.journal.Milestones.Kind;
import com.hytaleinfinite.kinetic.journal.Milestones.Need;
import com.hytaleinfinite.kinetic.journal.WorkshopJournal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;

/** This reader can mute journal updates or track one of their own unfinished goals. */
final class JournalPage {
    static final List<String> BUTTONS = List.of("Goals", "GoalBook", "ChapterPrev", "ChapterNext",
        "GoalsPrev", "GoalsNext", "GoalsFilter", "GoalNext", "GoalTrack", "GoalsMute", "GoalAdvance", "GoalLesson",
        "GoalRecipe", "GoalPick0", "GoalPick1", "GoalPick2", "GoalPick3", "GoalPick4", "GoalPick5",
        "GoalTrace0", "GoalTrace1", "GoalTrace2", "GoalTrace3");
    private static final int ROWS = 6;
    private static final Chapter[] CHAPTERS = Chapter.values();
    private enum Mode {
        ALL, OPEN, DONE;
        boolean include(boolean earned) { return this == ALL || (this == DONE) == earned; }
    }

    private final PlayerRef player;
    private final String language;
    private final List<Goal> found = new ArrayList<>();
    private final List<String> terms = new ArrayList<>();
    private String[] words = {};
    private int chapter, index, revision, chapterCount, chapterTotal;
    private WorkshopJournal journal;
    private Mode mode = Mode.ALL;

    JournalPage(PlayerRef player, WorkshopJournal journal) {
        this.player = player;
        language = player.getLanguage();
        this.journal = journal;
        for (Goal goal : Milestones.ALL) {
            var text = new StringBuilder(goal.title(language)).append(' ').append(goal.chapter().title(language))
                .append(' ').append(goal.title()).append(' ').append(goal.chapter().title);
            for (var need : goal.needs()) text.append(' ').append(need.description(language)).append(' ').append(need.item());
            terms.add(GuideBook.normalize(text.toString()));
        }
        filter(null);
    }

    private String text(String key) { return KineticText.get(language, "journal." + key); }

    void search(String query) {
        words = GuideBook.search(query);
        filter(null);
    }

    boolean refresh() {
        var current = MilestoneTracker.journal(player);
        if (current == null || current == journal && current.revision() == revision) return false;
        journal = current;
        filter(selected());
        return true;
    }

    private void filter(@Nullable Goal keep) {
        revision = journal.revision();
        found.clear();
        chapterCount = chapterTotal = 0;
        rows: for (int i = 0; i < Milestones.ALL.size(); i++) {
            Goal goal = Milestones.ALL.get(i);
            if (chapter != 0 && goal.chapter() != CHAPTERS[chapter - 1]) continue;
            boolean earned = journal.earned(goal);
            chapterTotal++;
            if (earned) chapterCount++;
            if (!mode.include(earned)) continue;
            for (String word : words) if (!terms.get(i).contains(word)) continue rows;
            found.add(goal);
        }
        int row = keep == null ? 0 : found.indexOf(keep);
        index = row >= 0 ? row : Math.max(0, Math.min(index, found.size() - 1));
    }

    @Nullable Goal selected() { return found.isEmpty() ? null : found.get(index); }

    @Nullable Need trace(String button) {
        Goal goal = selected();
        if (goal == null) return null;
        if ("GoalRecipe".equals(button)) {
            for (Need part : goal.needs()) if (!journal.met(part)) return part;
            return goal.needs().getFirst();
        }
        int slot = button.charAt(9) - '0';
        return slot < goal.needs().size() ? goal.needs().get(slot) : null;
    }

    private int pages() { return Math.max(1, Math.ceilDiv(found.size(), ROWS)); }

    private int nextOpen() {
        for (int n = 1; n <= found.size(); n++) {
            int row = (index + n) % found.size();
            if (!journal.earned(found.get(row))) return row;
        }
        return -1;
    }

    void click(String button) {
        switch (button) {
            case "ChapterPrev", "ChapterNext" -> {
                chapter = Math.floorMod(chapter + ("ChapterNext".equals(button) ? 1 : -1), CHAPTERS.length + 1);
                filter(null);
            }
            case "GoalsPrev", "GoalsNext" ->
                index = ROWS * Math.floorMod(index / ROWS + ("GoalsNext".equals(button) ? 1 : -1), pages());
            case "GoalsFilter" -> {
                mode = Mode.values()[(mode.ordinal() + 1) % Mode.values().length];
                filter(null);
            }
            case "GoalAdvance" -> { if (!found.isEmpty()) index = (index + 1) % found.size(); }
            case "GoalNext" -> {
                int next = nextOpen();
                if (next >= 0) index = next;
            }
            case "GoalTrack" -> {
                var goal = selected();
                if (goal != null && !journal.earned(goal) && journal == MilestoneTracker.journal(player))
                    MilestoneObjectives.toggle(player, goal);
            }
            case "GoalsMute" -> {
                if (KineticSettings.current().milestoneNotifications() && journal == MilestoneTracker.journal(player))
                    journal.quiet(!journal.quiet());
            }
            case "GoalPick0", "GoalPick1", "GoalPick2", "GoalPick3", "GoalPick4", "GoalPick5" -> {
                int row = index / ROWS * ROWS + (button.charAt(8) - '0');
                if (row < found.size()) index = row;
            }
        }
    }

    private String progress(Goal goal) {
        long met = goal.needs().stream().filter(journal::met).count();
        return met == goal.needs().size() ? text("earned") : text("progress")
            .replace("{done}", Long.toString(met)).replace("{total}", Integer.toString(goal.needs().size()));
    }

    void show(View view) {
        refresh();
        view.text("#GoalCount", text("total") + "   " + journal.total() + " / " + Milestones.ALL.size());
        view.text("#GoalChapter", chapter == 0 ? text("chapterAll") : CHAPTERS[chapter - 1].title(language)
            + "    " + chapterCount + " / " + chapterTotal);
        view.text("#GoalsPage", (index / ROWS + 1) + " / " + pages() + "    ·    "
            + text(found.size() == 1 ? "one" : "many").replace("{count}", Integer.toString(found.size())));
        view.text("#GoalsMode", text("mode." + mode.name()));
        view.text("#GoalsSound", !KineticSettings.current().milestoneNotifications() ? text("muted")
            : text(journal.quiet() ? "unmute" : "mute"));
        int open = nextOpen();
        view.visible("#GoalNext", open >= 0 && open != index);
        view.visible("#NoGoals", found.isEmpty());
        for (int i = 0; i < ROWS; i++) {
            int row = index / ROWS * ROWS + i;
            view.visible("#GoalRow" + i, row < found.size());
            if (row >= found.size()) continue;
            var goal = found.get(row);
            view.visible("#GoalActive" + i, index == row);
            view.slots("#GoalIcon" + i, List.of(new ItemStack(goal.icon())));
            view.text("#GoalName" + i, goal.title(language));
            view.text("#GoalInfo" + i, goal.chapter().title(language) + "    ·    " + progress(goal));
        }
        var goal = selected();
        view.visible("#GoalDetail", goal != null);
        view.text("#GoalGroup", goal == null ? "" : goal.chapter().title(language).toUpperCase(Locale.forLanguageTag(language)));
        view.text("#GoalTitle", goal == null ? "" : goal.title(language));
        view.text("#GoalStatus", goal == null ? "" : progress(goal));
        view.text("#GoalHint", text("hint"));
        boolean track = goal != null && !journal.earned(goal) && MilestoneObjectives.available();
        view.visible("#GoalPin", track);
        if (track) view.text("#GoalTracking", text(MilestoneObjectives.selected(player) == goal ? "untrack" : "track"));
        view.text("#GoalProgress", goal == null ? "" : text(journal.earned(goal) ? "complete" : "requirements"));
        for (int i = 0; i < 4; i++) {
            boolean has = goal != null && i < goal.needs().size();
            view.visible("#GoalPart" + i, has);
            view.visible("#GoalNeed" + i, has);
            if (!has) continue;
            var need = goal.needs().get(i);
            view.slots("#GoalPartIcon" + i, List.of(new ItemStack(need.item())));
            view.text("#GoalPartLabel" + i, journal.met(need) ? text("done") : journal.count(need) + " / " + need.amount());
            view.text("#GoalNeed" + i, (journal.met(need) ? "[+]  " : "[  ]  ") + need.description(language));
        }
        var advice = goal == null ? List.<String>of() : GuideBook.lines(advice(goal));
        for (int i = 0; i < 3; i++) view.text("#GoalAdvice" + i, i < advice.size() ? advice.get(i) : "");
    }

    private String advice(Goal goal) {
        if (goal.needs().stream().anyMatch(n -> n.kind() == Kind.INSPECT))
            return text("advice.inspect");
        if (goal.needs().stream().anyMatch(n -> n.kind() == Kind.CARRY && n.amount() > 1))
            return text("advice.carry");
        if (goal.needs().stream().anyMatch(n -> n.kind() == Kind.PLACE))
            return text("advice.place");
        return text("advice.action");
    }
}
