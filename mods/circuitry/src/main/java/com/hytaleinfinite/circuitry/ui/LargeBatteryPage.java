package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import java.util.ArrayList;
import java.util.Collection;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A large battery's controls, the add-ons on each face and up to thirty minutes of net flow. */
public final class LargeBatteryPage extends BatterySocketPage {
    public static final String ID = "Circuitry_Large_Battery";
    private static final int ADDONS = 8;
    private static final int CELLS = 22;
    private static final int SAMPLES = 30;
    private static final int[] WINDOWS = {30, 60, 300, 1800};
    private int window;
    private boolean charging;
    private boolean fine;
    private static final int LEVELS = 8;

    private LargeBatteryPage(PlayerRef player, World world, Vector3i block, Battery battery) {
        super(player, world, block, battery, ID, 9);
    }

    @Nullable
    public static LargeBatteryPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        var type = Blocks.withoutState(Blocks.type(world, block.x, block.y, block.z));
        if (type == null || !ID.equals(type.getId())) {
            return null;
        }
        LargeBatteryPage page = new LargeBatteryPage(player, world, block, Batteries.at(world, block.x, block.y, block.z));
        return page.isThere() ? page : null;
    }

    @Override boolean socketVisible() { return charging; }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("OpenHistory");
        buttons.add("ToggleSocket");
        buttons.add(MODE);
        buttons.add("LimitDown");
        buttons.add("LimitUp");
        buttons.add("LimitMode");
        buttons.add("WindowDown");
        buttons.add("WindowUp");
        return buttons;
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("OpenHistory".equals(button)) {
            var at = new Vector3i(x, y, z);
            HistoryPage.open(playerRef, world, at, "bank", block()::history, this::isThere, () -> {
                var page = open(playerRef, world, at);
                if (page != null) {
                    page.fine = fine;
                    page.charging = charging;
                    page.window = window;
                }
                return page;
            });
            return;
        }
        if ("LimitMode".equals(button)) {
            fine = !fine;
            return;
        }
        if (MODE.equals(button)) {
            changeSocket();
            return;
        }
        if ("ToggleSocket".equals(button)) {
            charging = !charging;
            return;
        }
        if (charging && !"LimitUp".equals(button) && !"LimitDown".equals(button)) return;
        if ("WindowDown".equals(button) || "WindowUp".equals(button)) {
            window = Math.clamp(window + ("WindowUp".equals(button) ? 1 : -1), 0, WINDOWS.length - 1);
            return;
        }
        if (!"LimitDown".equals(button) && !"LimitUp".equals(button)) {
            super.click(button);
            return;
        }
        if (ExportSteps.adjust(block(), fine, "LimitUp".equals(button))) BlockEntities.markChanged(world, x, y, z);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        Battery bank = block();
        long stored = bank.getAmount(), capacity = bank.fittedCapacity();
        // Keep even larger configured reserves readable when they exceed the nine physical digits.
        boolean fits = stored < 1_000_000_000L;
        view.visible("#Digits", fits);
        view.visible("#Exact", !fits);
        if (fits) {
            super.showLive(view);
        } else {
            view.text("#Exact", Format.number(stored));
        }

        // Add-ons and export settings can change while another player has the screen open.
        view.text("#Capacity", "/ " + Format.number(capacity) + " E");
        view.text("#Limit", Format.number(bank.outputLimit()) + " E");
        view.text("#LimitLabel", words(fine ? "battery.fine" : "battery.quick"));
        long percent = capacity > 0 ? stored * 100 / capacity : 0;
        view.text("#Percent", percent == 0 && stored > 0 ? "<1%" : percent + "%");
        long filled = capacity > 0 ? Math.ceilDiv(stored * CELLS, capacity) : 0;
        int cells = stored > 0 && stored >= capacity ? CELLS : (int) Math.min(CELLS - 1, filled);
        showLit(view, "#Cell", CELLS, cells);

        int mask = bank.expansionMask() & 0xff;
        view.text("#Count", Integer.bitCount(mask) + " / " + ADDONS);
        for (int bit = 0; bit < ADDONS; bit++) {
            view.visible("#Addon" + (bit + 1), (mask & (1 << bit)) != 0);
        }

        float in = bank.inPerTick(), out = bank.outPerTick();
        showRate(view, "#In", in);
        showRate(view, "#Out", out);
        int frame = driveFrame();
        showTop(view, in == 0 && out == 0 ? 0 : out > in ? TOP_FRAMES + 1 - frame : frame);
    }

    /** Sample once per second, including the history the battery gathered before the screen opened. */
    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        view.visible("#Charging", charging);
        view.visible("#Overview", !charging);
        view.text("#SwitchLabel", words(charging ? "bank.overview" : "bank.openSocket"));
        view.text("#Hint", words(charging ? "bank.socketHint" : "bank.howTo"));
        if (charging) return;
        Battery bank = block();
        long[] samples = new long[SAMPLES];
        int seconds = WINDOWS[window];
        int interval = seconds / SAMPLES;
        view.text("#Window", seconds < 60 ? seconds + " s" : seconds / 60 + " min");
        for (int i = 0; i < 3; i++) {
            int age = seconds * (3 - i) / 3;
            view.text("#Time" + (i + 1), "-" + (age % 60 == 0 ? age / 60 + " m" : age + " s"));
        }
        long peak = 0;
        for (int age = 0; age < SAMPLES; age++) {
            samples[age] = bank.netSample(age * interval, interval);
            peak = Math.max(peak, Math.abs(samples[age]));
        }

        // Both halves share a scale. A small non-zero flow always shows at least one segment.
        long scale = peak == 0 ? Math.max(1, bank.maxTransfer()) : peak;
        view.text("#Upper", "+" + Format.number(scale));
        view.text("#Lower", "-" + Format.number(scale));
        view.text("#Net", (samples[0] > 0 ? "+" : "") + Format.number(samples[0]) + " E/t");
        for (int age = 0; age < SAMPLES; age++) {
            long sample = samples[age];
            int height = Math.max(1, (int) Math.round(LEVELS * (double) Math.abs(sample) / scale));
            String bar = "#Bar" + (age + 1);
            showLit(view, bar + " #Gain", LEVELS, sample > 0 ? height : 0);
            showLit(view, bar + " #Loss", LEVELS, sample < 0 ? height : 0);
        }
    }
}
