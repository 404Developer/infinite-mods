package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.Format;
import javax.annotation.Nonnull;

/** The cab owns only this HUD key, independent of goggles, breathing and the server's HUDs. */
final class CabHud extends CustomUIHud {
    private static final String ID = "Infinite_Kinetic_Cab";
    private record Reading(String service, String speed, int throttle, String order, String track) {}
    private Reading shown;

    private CabHud(PlayerRef player, Reading reading) {
        super(player, ID);
        shown = reading;
    }

    static void display(Player body, PlayerRef player, Train train, int throttle, int direction, String controls) {
        var lead = train.head();
        var car = lead.wagon();
        String trainName = car.trainName.isEmpty() ? "Line " + car.line : car.trainName;
        String travel = direction == 0 ? "Brake" : direction > 0 ? "Ahead" : "Reverse";
        String detail = car.status;
        if (detail.isEmpty() && lead.rail().kind() == Rail.STOP) detail = lead.rail().name();
        if (detail.isEmpty()) detail = "Wheel to adjust throttle · K to leave";
        if (detail.length() > 39) detail = detail.substring(0, 38) + "…";
        var reading = new Reading(trainName + " · " + car.out, Format.number((float) lead.rail().speed()) + " blocks/s",
            throttle, controls.isEmpty() ? travel : travel + " · " + controls, detail);
        var manager = body.getHudManager();
        var current = manager.getCustomHud(ID);
        if (current == null) manager.addCustomHud(player, new CabHud(player, reading));
        else if (current instanceof CabHud panel && !panel.shown.equals(reading)) {
            var previous = panel.shown;
            panel.shown = reading;
            var changes = new UICommandBuilder();
            panel.render(changes, previous);
            panel.update(false, changes);
        }
    }

    static void clear(Player body, PlayerRef player) {
        var manager = body.getHudManager();
        if (manager.getCustomHud(ID) instanceof CabHud) manager.removeCustomHud(player, ID);
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Kinetic_Train_Cab.ui");
        render(ui, null);
    }

    private void render(UICommandBuilder ui, Reading before) {
        if (before == null || !before.service.equals(shown.service)) ui.set("#Train.Text", shown.service);
        if (before == null || !before.speed.equals(shown.speed)) ui.set("#Speed.Text", shown.speed);
        if (before == null || !before.order.equals(shown.order)) ui.set("#Order.Text", shown.order);
        if (before == null || !before.track.equals(shown.track)) ui.set("#Track.Text", shown.track);
        if (before == null || before.throttle != shown.throttle) {
            ui.set("#Throttle.Text", "Throttle  " + shown.throttle + " / 18");
            for (int i = 1; i <= 18; i++) {
                if (before == null || (i <= before.throttle) != (i <= shown.throttle))
                    ui.set("#Notch" + i + ".Visible", i <= shown.throttle);
            }
        }
    }
}
