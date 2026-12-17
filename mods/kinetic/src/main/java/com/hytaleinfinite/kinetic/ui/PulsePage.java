package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Controls;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Adjust a signal strength or a time in twentieths of a second. Changes take effect immediately. */
public final class PulsePage extends BlockScreen {
    public static final String ID = "KineticControlSettings";
    private static final List<String> BUTTONS = List.of("Less", "Minus", "Plus", "More", "Short", "Medium", "Long", "Reset",
        "BackMinute", "Minute", "Hour", "Invert", "Queue");
    private final Ref<ChunkStore> block;
    private final String id;
    private final boolean analog;
    private final String outputLabel;

    private PulsePage(PlayerRef player, World world, Vector3i pos, Ref<ChunkStore> block, String id) {
        super(player, world, pos, "Pages/Infinite/Kinetic_Pulse_Control.ui");
        this.block = block;
        this.id = id;
        analog = id.equals("Kinetic_Analog_Lever");
        outputLabel = text("customUI.pulse.output");
    }

    @Nullable
    public static PulsePage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        if (pos == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        var type = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
        if (type == null) {
            return null;
        }
        return switch (type.getId()) {
            case "Kinetic_Analog_Lever", "Kinetic_Pulse_Repeater", "Kinetic_Pulse_Extender", "Kinetic_Timer" ->
                new PulsePage(player, world, pos, block, type.getId());
            default -> null;
        };
    }

    @Override protected boolean isThere() { return block.isValid(); }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override
    protected void click(@Nonnull String button) {
        int current = Controls.setting(world, x, y, z);
        if (!analog && (button.equals("Invert") || button.equals("Queue"))) {
            Controls.mode(world, x, y, z, Controls.inverted(world, x, y, z) ^ button.equals("Invert"),
                Controls.queue(world, x, y, z) ^ button.equals("Queue"));
            return;
        }
        int jump = analog ? 5 : 20;
        int value = switch (button) {
            case "Less" -> current - jump;
            case "Minus" -> current - 1;
            case "Plus" -> current + 1;
            case "More" -> current + jump;
            case "Short" -> analog ? 1 : 5;
            case "Medium" -> analog ? 8 : 100;
            case "Long" -> analog ? 15 : 600;
            case "Reset" -> analog ? 0 : id.equals("Kinetic_Timer") ? 20 : 2;
            case "BackMinute" -> analog ? current : current - 1200;
            case "Minute" -> analog ? current : current + 1200;
            case "Hour" -> analog ? current : Controls.MAX_STEPS;
            default -> current;
        };
        if (value != current) {
            Controls.configure(world, x, y, z, value);
        }
    }

    private String text(String key) {
        return Objects.requireNonNullElse(I18nModule.get().getMessage(playerRef.getLanguage(), "kinetic." + key), key);
    }

    @Override
    protected void show(@Nonnull View view) {
        view.text("#Title", text("items." + id + ".name"));
        view.text("#Hint", text("customUI.pulse." + id));
        view.text("#LessText", analog ? "-5" : "-1 s");
        view.text("#MoreText", analog ? "+5" : "+1 s");
        view.text("#ShortText", analog ? "1" : "0.25 s");
        view.text("#MediumText", analog ? "8" : "5 s");
        view.text("#LongText", analog ? "15" : "30 s");
        int value = Controls.setting(world, x, y, z);
        view.visible("#Timing", !analog);
        view.visible("#Queue", id.equals("Kinetic_Pulse_Repeater"));
        view.text("#QueueText", text("customUI.pulse." + (Controls.queue(world, x, y, z) ? "queued" : "single")));
        view.text("#InvertText", text("customUI.pulse." + (Controls.inverted(world, x, y, z) ? "inverted" : "normal")));
        int fraction = value % 20 * 5;
        int seconds = value / 20 % 60;
        view.text("#Setting", analog ? value + " / 15" :
            (value >= 1200 ? value / 1200 + (seconds < 10 ? ":0" : ":") : "") + seconds
                + (fraction < 10 ? ".0" : ".") + fraction + (value < 1200 ? " s" : ""));
    }

    @Override
    protected void showLive(@Nonnull View view) {
        int output = Controls.output(world, x, y, z);
        boolean running = id.equals("Kinetic_Timer") ? SignalInputs.level(world, x, y, z) == 0 : output > 0;
        int frame = running ? (int) (world.getTick() & 15) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, frame == i);
        }
        view.text("#Output", outputLabel + " " + output);
        for (int i = 1; i <= SignalInputs.MAX; i++) {
            view.visible("#Level" + i, output >= i);
        }
    }
}
