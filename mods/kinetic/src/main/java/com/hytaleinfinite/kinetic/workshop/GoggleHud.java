package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A private, non-interactive instrument beside the reticle. Only this key belongs to the workshop. */
final class GoggleHud extends CustomUIHud {
    static final String KEY = "Infinite_Kinetic_Instruments";
    private LensReading reading;
    @Nullable private LensReading reserve;

    private GoggleHud(PlayerRef player, LensReading reading, @Nullable LensReading reserve) {
        super(player, KEY);
        this.reading = reading;
        this.reserve = reserve;
    }

    static void refresh(World world, Ref<EntityStore> ref, PlayerRef viewer, boolean goggles, int air, int capacity, boolean tank) {
        var store = ref.getStore();
        var player = store.getComponent(ref, Player.getComponentType());
        if (player == null) return;
        var manager = player.getHudManager();
        var previous = manager.getCustomHud(KEY);
        var config = KineticSettings.current();
        LensReading next = null;
        LensReading reserve = null;
        if (player.getPageManager().getCustomPage() == null) {
            var aim = WorkshopAim.find(world, ref, config.gogglesRange());
            if (aim != null) {
                var pose = store.getComponent(ref, MovementStatesComponent.getComponentType());
                var states = pose == null ? null : pose.getMovementStates();
                boolean crouching = states != null && states.crouching;
                next = LensReading.plan(world, aim, viewer, crouching);
                if (next == null && (goggles || config.hoverWarnings())) {
                    next = LensReading.read(world, aim, viewer, goggles, crouching);
                }
                if (next == null) next = LensReading.sample(world, aim, viewer);
            }
            if (air >= 0) {
                var supply = LensReading.air(air, capacity, tank);
                if (next == null) next = supply;
                else reserve = supply;
            }
        }
        if (previous == null) {
            if (next != null) manager.addCustomHud(viewer, new GoggleHud(viewer, next, reserve));
        } else if (previous instanceof GoggleHud panel) {
            if (next == null) manager.removeCustomHud(viewer, KEY);
            else panel.display(next, reserve);
        }
    }

    @Override
    protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Kinetic_Instruments.ui");
        paint(ui, null, null);
    }

    private void display(LensReading next, @Nullable LensReading supply) {
        if (reading.equals(next) && Objects.equals(reserve, supply)) return;
        var old = reading;
        var prior = reserve;
        reading = next;
        reserve = supply;
        var changes = new UICommandBuilder();
        paint(changes, old, prior);
        update(false, changes);
    }

    private void paint(UICommandBuilder ui, @Nullable LensReading old, @Nullable LensReading prior) {
        if (old == null || !Objects.equals(reserve, prior)) {
            ui.set("#AirStrip.Visible", reserve != null);
            ui.set("#AirReserve.Text", reserve == null ? "" : reserve.name() + "  ·  " + reserve.line(0));
            ui.set("#AirWarning.Visible", reserve != null && reserve.warning());
        }
        if (old == null || !reading.name().equals(old.name())) ui.set("#PartName.Text", reading.name());
        if (old == null || !reading.heading().equals(old.heading())) ui.set("#Mode.Text", reading.heading());
        if (old == null || old.tier() != reading.tier()) {
            if (old != null && !old.tier().label().isEmpty()) ui.set("#Tier" + old.tier().label() + ".Text", "");
            if (!reading.tier().label().isEmpty()) ui.set("#Tier" + reading.tier().label() + ".Text", reading.tier().label());
        }
        if (old == null || reading.warning() != old.warning()) ui.set("#Warning.Visible", reading.warning());
        if (old == null || reading.height() != old.height()) {
            for (int i = 1; i <= 3; i++) ui.set("#Panel" + i + ".Visible", i == reading.height());
        }
        for (int i = 0; i < LensReading.LINES; i++) {
            if (old == null || !reading.line(i).equals(old.line(i))) ui.set("#Line" + i + ".Text", reading.line(i));
        }
        if (old == null || reading.bar() != old.bar()) {
            ui.set("#Scale.Visible", reading.bar() >= 0);
            for (int i = 0; i < LensReading.SEGMENTS; i++) ui.set("#Tick" + i + ".Visible", i < reading.bar());
        }
    }
}
