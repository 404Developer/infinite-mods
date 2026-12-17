package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch.Unit;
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
        "LowLess", "LowMinus", "LowPlus", "LowMore", "Kind", "Invert", "Reset", "Units", "Step", "Sample", "Clear");
    private int step = 1;
    private boolean rejected;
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
        Unit unit = sensor.unit();
        rejected = false;
        switch (button) {
            case "HighLess" -> high -= step * 10;
            case "HighMinus" -> high -= step;
            case "HighPlus" -> high += step;
            case "HighMore" -> high += step * 10;
            case "LowLess" -> low -= step * 10;
            case "LowMinus" -> low -= step;
            case "LowPlus" -> low = Math.min(high - 1, low + step);
            case "LowMore" -> low = Math.min(high - 1, low + step * 10);
            case "Units" -> {
                Unit[] units = Unit.values();
                unit = units[(unit.ordinal() + 1) % units.length];
                kind = unit.kind;
                low = unit.low;
                high = unit.high;
                step = 1;
            }
            case "Step" -> step = step >= (unit == Unit.PERCENT ? 10 : 1000) ? 1 : step * 10;
            case "Sample" -> {
                var ref = playerRef.getReference();
                if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return;
                var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                if (bar == null) return;
                short slot = bar.getActiveSlot();
                if (slot < 0 || slot >= bar.getInventory().getCapacity()) return;
                ItemStack sample = bar.getInventory().getItemStack(slot);
                rejected = ItemStack.isEmpty(sample) || !sensor.filter(sample);
                kind = sensor.kind();
            }
            case "Clear" -> sensor.filter(null);
            case "Kind" -> {
                if (unit != Unit.PERCENT) {
                    unit = Unit.PERCENT;
                    low = unit.low;
                    high = unit.high;
                    step = 1;
                }
                Kind[] choices = Kind.values();
                kind = choices[(kind.ordinal() + 1) % choices.length];
            }
            case "Invert" -> inverted = !inverted;
            case "Reset" -> {
                unit = Unit.PERCENT;
                step = 1;
                sensor.filter(null);
                low = ThresholdSwitch.DEFAULT_LOW;
                high = ThresholdSwitch.DEFAULT_HIGH;
                inverted = false;
                kind = Kind.AUTO;
            }
            default -> { return; }
        }
        sensor.configure(low, high, inverted, kind, unit);
        BlockEntities.markChanged(world, x, y, z);
    }

    private String text(String key) {
        return labels.computeIfAbsent(key, k -> Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), "kinetic.customUI.threshold." + k), k));
    }

    private String name(Kind kind) { return text(kind.name().toLowerCase(Locale.ROOT)); }

    @Override
    protected void show(@Nonnull View view) {
        String suffix = sensor.unit() == Unit.PERCENT ? "%" : "";
        view.text("#High", sensor.high() + suffix);
        view.text("#Low", sensor.low() + suffix);
        view.text("#UnitsText", text(sensor.unit().name().toLowerCase(Locale.ROOT)));
        view.text("#StepText", "×" + step);
        String sample = rejected ? text("invalid") : sensor.description(playerRef.getLanguage());
        if (sample.length() > 45) sample = sample.substring(0, 44) + "…";
        view.text("#SampleName", text("filter") + " · " + sample);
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
        view.text("#Percent", sensor.amountText());
        double fill = reading == null ? 0 : reading.fraction();
        int cells = fill <= 0 ? 0 : fill >= 1 ? 20 : Math.clamp((int) (fill * 20), 1, 19);
        for (int i = 1; i <= 20; i++) {
            view.visible("#Fill" + i, i <= cells);
        }
        view.text("#Status", text(reading == null ? "attach" : sensor.above() ? "above"
            : sensor.below() ? "below" : "holding"));
    }
}
