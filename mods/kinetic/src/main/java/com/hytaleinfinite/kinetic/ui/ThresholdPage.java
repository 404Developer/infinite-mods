package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The two rows describe the actual output, including when the player reverses it. */
public final class ThresholdPage extends BlockScreen {
    public static final String ID = "Kinetic_Threshold_Switch";
    private static final List<String> BUTTONS = List.of("HighLess", "HighMinus", "HighPlus", "HighMore",
        "LowLess", "LowMinus", "LowPlus", "LowMore", "Kind", "Invert", "Reset");
    private final ThresholdSwitch sensor;
    private final Map<String, String> labels = new HashMap<>();

    private ThresholdPage(PlayerRef player, World world, Vector3i pos, ThresholdSwitch sensor) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.sensor = sensor;
    }

    @Nullable
    public static ThresholdPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        ThresholdSwitch sensor = pos == null ? null : ThresholdSwitch.at(world, pos.x, pos.y, pos.z);
        return sensor == null ? null : new ThresholdPage(player, world, pos, sensor);
    }

    @Override protected boolean isThere() { return ThresholdSwitch.at(world, x, y, z) == sensor; }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override
    protected void click(@Nonnull String button) {
        int low = sensor.low(), high = sensor.high();
        boolean inverted = sensor.inverted();
        Kind kind = sensor.kind();
        switch (button) {
            case "HighLess" -> high -= 10;
            case "HighMinus" -> high--;
            case "HighPlus" -> high++;
            case "HighMore" -> high += 10;
            case "LowLess" -> low -= 10;
            case "LowMinus" -> low--;
            case "LowPlus" -> low = Math.min(high - 1, low + 1);
            case "LowMore" -> low = Math.min(high - 1, low + 10);
            case "Kind" -> {
                Kind[] choices = Kind.values();
                kind = choices[(kind.ordinal() + 1) % choices.length];
            }
            case "Invert" -> inverted = !inverted;
            case "Reset" -> {
                low = ThresholdSwitch.DEFAULT_LOW;
                high = ThresholdSwitch.DEFAULT_HIGH;
                inverted = false;
                kind = Kind.AUTO;
            }
            default -> { return; }
        }
        sensor.configure(low, high, inverted, kind);
        BlockEntities.markChanged(world, x, y, z);
    }

    private String text(String key) {
        return labels.computeIfAbsent(key, k -> Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), "kinetic.customUI.threshold." + k), k));
    }

    private String name(Kind kind) { return text(kind.name().toLowerCase(Locale.ROOT)); }

    @Override
    protected void show(@Nonnull View view) {
        view.text("#High", sensor.high() + "%");
        view.text("#Low", sensor.low() + "%");
        view.text("#HighRule", text(sensor.inverted() ? "highOff" : "highOn"));
        view.text("#LowRule", text(sensor.inverted() ? "lowOn" : "lowOff"));
        view.text("#KindText", name(sensor.kind()));
        view.text("#InvertText", text(sensor.inverted() ? "inverted" : "invert"));
        view.visible("#Reversed", sensor.inverted());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        Reading reading = sensor.reading();
        boolean powered = sensor.powered();
        int frame = powered ? (int) (world.getTick() & 15) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, i == frame);
        }
        view.visible("#Lit", powered);
        view.text("#Output", text(powered ? "on" : "off"));
        view.text("#Reading", reading == null ? text("missing") : name(reading.kind()));
        view.text("#Percent", sensor.percentText());
        double fill = reading == null ? 0 : reading.fraction();
        int cells = fill <= 0 ? 0 : fill >= 1 ? 20 : Math.clamp((int) (fill * 20), 1, 19);
        for (int i = 1; i <= 20; i++) {
            view.visible("#Fill" + i, i <= cells);
        }
        view.text("#Status", text(reading == null ? "attach" : fill >= sensor.high() / 100.0 ? "above"
            : fill <= sensor.low() / 100.0 ? "below" : "holding"));
    }
}
