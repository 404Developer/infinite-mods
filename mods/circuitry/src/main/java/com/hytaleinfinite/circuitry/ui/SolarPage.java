package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.SolarPanel;
import com.hytaleinfinite.circuitry.energy.SolarPanels;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The roof follows the folding mechanism. Its reflection moves only while the cells are making power. */
public final class SolarPage extends BlockScreen {
    public static final String ID = "Circuitry_Solar_Panel";
    private static final int CELLS = 20;
    private static final int FOLDS = 9;

    private SolarPage(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, "Pages/Infinite/" + ID + ".ui");
    }

    @Nullable
    public static SolarPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        SolarPage page = new SolarPage(player, world, block);
        return page.isThere() ? page : null;
    }

    @Override
    protected boolean isThere() {
        return SolarPanels.at(world, x, y, z) != null && Assemblies.isReady(world, x, y, z);
    }

    @Override @Nonnull
    protected List<String> buttons() { return List.of(); }

    @Override
    protected void click(@Nonnull String button) {}

    @Override
    protected void show(@Nonnull View view) {
        view.text("#Capacity", "/ " + Format.number(SolarPanels.at(world, x, y, z).getCapacity()) + " E");
    }

    @Override
    protected void showLive(@Nonnull View view) {
        SolarPanel panel = SolarPanels.at(world, x, y, z);
        String state = Blocks.state(world, x, y, z);
        long amount = panel.getAmount(), capacity = panel.getCapacity();
        view.text("#Stored", Format.number(amount));
        long percent = amount * 100 / capacity;
        view.text("#Percent", percent == 0 && amount > 0 ? "<1%" : percent + "%");
        // A sliver of charge lights one cell. Only a full reserve lights the last one.
        int lit = amount == capacity ? CELLS : Math.min(CELLS - 1, (int) Math.ceilDiv(amount * CELLS, capacity));
        EnergyScreen.showLit(view, "#Cell", CELLS, lit);
        view.visible("#Producing", panel.generating());
        view.visible("#Sending", panel.delivered() > 0);
        view.text("#Made", panel.produced() + " / " + SolarPanel.POWER + " E/t");
        view.text("#Out", panel.delivered() + " / " + SolarPanel.MAX_TRANSFER + " E/t");
        view.text("#Phase", words(switch (state) {
            case "Opening" -> "opening";
            case "On" -> "deployed";
            case "Closing" -> "closing";
            default -> "parked";
        }));
        view.text("#Status", words(panel.covered() ? "covered" : !panel.day() ? "night"
            : amount == capacity ? "full" : panel.generating() ? "collecting" : "day"));
        view.text("#Load", words(panel.delivered() == 0 ? (amount == 0 ? "empty" : "noLoad")
            : panel.delivered() > panel.produced() ? "discharging" : "supplying"));
        roof(view, state, panel);
    }

    private void roof(View view, String state, SolarPanel panel) {
        long now = world.getTick();
        boolean opening = state.equals("Opening"), closing = state.equals("Closing");
        int pose = 1 + (int) Math.round(panel.extension(world, state) * (FOLDS - 1));
        boolean active = panel.generating();
        EnergyScreen.showTop(view, active ? (int) (now / 2 % EnergyScreen.TOP_FRAMES) + 1 : 0);
        EnergyScreen.showOne(view, "#Fold", FOLDS, active ? 0 : pose);
        boolean still = !active && !opening && !closing;
        view.visible("#Moon", still && !panel.day());
        view.visible("#Cloud", still && panel.day() && panel.covered());
        view.visible("#Sun", still && panel.day() && !panel.covered());
    }

    private String words(String key) {
        return Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), "circuitry.customUI.solar." + key), key);
    }
}
