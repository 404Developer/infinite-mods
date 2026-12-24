package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.energy.EnergyHistory;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** A read-only view. A paused viewer keeps the same samples even when the line splits or reconnects. */
public final class HistoryPage extends CorePage {
    private static final int BARS = 30;
    private static final int LEVELS = 8;
    private static final int[] WINDOWS = {30, 60, 300, 1800};
    private static final List<String> POINTS = IntStream.range(0, BARS).mapToObj(i -> "Point" + i).toList();
    private static final List<String> SPANS = List.of("Span0", "Span1", "Span2", "Span3");
    private static final List<String> BUTTONS = Stream.of(POINTS, SPANS, List.of("Scale", "Freeze", "Back"))
        .flatMap(List::stream).toList();

    private final String title;
    private final Supplier<EnergyHistory> source;
    private final BooleanSupplier available;
    private final Supplier<BlockScreen> back;
    private EnergyHistory frozen;
    private boolean logarithmic;
    private int window, hover = -1, pinned = -1;

    private HistoryPage(PlayerRef player, World world, Vector3i at, String title, Supplier<EnergyHistory> source,
                        BooleanSupplier available, Supplier<BlockScreen> back) {
        super(player, world, at, "Pages/Infinite/Circuitry_Energy_History.ui");
        this.title = title;
        this.source = source;
        this.available = available;
        this.back = back;
    }

    public static void open(PlayerRef player, World world, Vector3i at, String title, Supplier<EnergyHistory> source,
                            BooleanSupplier available, Supplier<BlockScreen> back) {
        var page = new HistoryPage(player, world, at, title, source, available, back);
        if (page.isThere()) page.display(page);
    }

    private void display(BlockScreen page) {
        var ref = playerRef.getReference();
        if (page == null || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) return;
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player != null) player.getPageManager().openCustomPage(ref, ref.getStore(), page);
    }

    @Override protected boolean isThere() { return available.getAsBoolean(); }
    @Override @Nonnull protected Collection<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected Collection<String> hoverButtons() { return POINTS; }

    @Override protected void hover(@Nonnull String button, boolean entered) {
        int point = POINTS.indexOf(button);
        if (entered) hover = point;
        else if (hover == point) hover = -1;
    }

    @Override protected void click(@Nonnull String button) {
        switch (button) {
            case "Back" -> display(back.get());
            case "Scale" -> logarithmic = !logarithmic;
            case "Freeze" -> frozen = frozen == null ? source.get().snapshot() : null;
            default -> {
                int span = SPANS.indexOf(button);
                if (span >= 0) {
                    window = span;
                    pinned = -1;
                } else {
                    int point = POINTS.indexOf(button);
                    if (point >= 0) pinned = pinned == point ? -1 : point;
                }
            }
        }
    }

    private int height(long value, long maximum) {
        if (value <= 0 || maximum <= 0) return 0;
        double fraction = logarithmic ? Math.log1p(value) / Math.log1p(maximum) : (double) value / maximum;
        return Math.max(1, (int) Math.round(LEVELS * fraction));
    }

    private String time(int seconds) {
        return seconds % 60 == 0 ? seconds / 60 + " min" : seconds + " s";
    }

    @Override protected void showLive(@Nonnull View view) {
        var rates = (frozen == null ? source.get() : frozen).reading();
        view.text("#LastIn", Format.number(rates.input()));
        view.text("#LastOut", Format.number(rates.output()));
        view.text("#AverageIn", Format.number(rates.averageIn()));
        view.text("#AverageOut", Format.number(rates.averageOut()));
        view.text("#PeakIn", Format.number(rates.peakIn()));
        view.text("#PeakOut", Format.number(rates.peakOut()));
        view.text("#Inserts", Format.number(rates.inserts()));
    }

    @Override protected void show(@Nonnull View view) {
        EnergyHistory history = frozen == null ? source.get() : frozen;
        int seconds = WINDOWS[window], step = seconds / BARS;
        int cursor = hover >= 0 ? hover : Math.max(0, pinned);
        view.text("#Heading", words("history." + title));
        view.text("#ScaleLabel", words(logarithmic ? "history.log" : "history.linear"));
        view.text("#FreezeLabel", words(frozen == null ? "history.pause" : "history.resume"));
        view.text("#Mode", words(frozen == null ? "history.live" : "history.paused"));
        for (int i = 0; i < WINDOWS.length; i++) {
            view.visible("#Span" + i + " #Active", window == i);
            view.text("#Span" + i + " #Label", time(WINDOWS[i]));
        }

        var samples = new EnergyHistory.Sample[BARS];
        long reserve = 0, rate = 0;
        for (int i = 0; i < BARS; i++) {
            var s = history.sample(i * step, step);
            samples[i] = s;
            reserve = Math.max(reserve, s.stored());
            rate = Math.max(rate, Math.max(s.incoming(), s.outgoing()));
        }
        // Input and output share a scale so equal flows are directly comparable.
        for (int i = 0; i < BARS; i++) {
            var s = samples[i];
            String point = "#Point" + i;
            view.visible(point + " #Focus", i == cursor);
            showLit(view, point + " #Reserve #Lit", LEVELS, height(s.stored(), reserve));
            showLit(view, point + " #Input #Lit", LEVELS, height(s.incoming(), rate));
            showLit(view, point + " #Output #Lit", LEVELS, height(s.outgoing(), rate));
        }
        var focus = samples[cursor];
        boolean empty = focus.ticks() == 0;
        view.text("#Stored", empty ? "—" : Format.number(focus.stored()) + " E");
        view.text("#Received", empty ? "—" : Format.number(focus.incoming()) + " E/t");
        view.text("#Sent", empty ? "—" : Format.number(focus.outgoing()) + " E/t");
        String peak = words("history.peak") + "  ";
        view.text("#MaxStored", peak + Format.number(reserve) + " E");
        view.text("#MaxIn", peak + Format.number(rate) + " E/t");
        view.text("#MaxOut", peak + Format.number(rate) + " E/t");
        int end = cursor * step;
        int start = Math.min(history.size(), end + step);
        view.text("#Age", empty ? words("history.none") : "−" + time(start) + "   /   "
            + (end == 0 ? words("history.now") : "−" + time(end)));
        view.text("#Oldest", "−" + time(seconds));
        view.text("#Middle", "−" + time(seconds / 2));
        view.text("#Help", words(pinned < 0 ? "history.help" : "history.pinned"));
    }
}
