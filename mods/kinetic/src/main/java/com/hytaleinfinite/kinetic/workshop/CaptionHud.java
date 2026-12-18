package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.List;
import javax.annotation.Nonnull;

/** Show at most four captions on a dedicated layer. Repeats without visual changes cost no UI packets. */
final class CaptionHud extends CustomUIHud {
    private static final String KEY = "Infinite_Kinetic_Captions";
    record Row(String title, String direction, boolean alert) {}
    private List<Row> rows;

    private CaptionHud(PlayerRef player, List<Row> rows) {
        super(player, KEY);
        this.rows = rows;
    }

    static void show(Player actor, PlayerRef player, List<Row> next) {
        var manager = actor.getHudManager();
        var previous = manager.getCustomHud(KEY);
        if (previous instanceof CaptionHud panel) {
            if (next.isEmpty()) manager.removeCustomHud(player, KEY);
            else if (!panel.rows.equals(next)) {
                var ui = new UICommandBuilder();
                paint(ui, panel.rows, next);
                panel.rows = next;
                panel.update(false, ui);
            }
        } else if (previous == null && !next.isEmpty()) {
            manager.addCustomHud(player, new CaptionHud(player, next));
        }
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Kinetic_Captions.ui");
        paint(ui, List.of(), rows);
    }

    private static void paint(UICommandBuilder ui, List<Row> old, List<Row> next) {
        for (int i = 0; i < Math.max(old.size(), next.size()); i++) {
            if (i >= next.size()) {
                ui.set("#Cue" + i + ".Visible", false);
                ui.set("#Sound" + i + ".Text", "");
                ui.set("#Range" + i + ".Text", "");
                continue;
            }
            var row = next.get(i);
            if (i < old.size() && old.get(i).equals(row)) continue;
            if (i >= old.size()) ui.set("#Cue" + i + ".Visible", true);
            ui.set("#Sound" + i + ".Text", row.title);
            ui.set("#Range" + i + ".Text", row.direction);
            ui.set("#Alert" + i + ".Visible", row.alert);
        }
    }
}
