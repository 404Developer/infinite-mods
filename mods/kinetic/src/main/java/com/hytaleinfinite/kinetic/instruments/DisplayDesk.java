package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticText;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** Draft text belongs to one viewer. Each button edits one property of the live link. */
final class DisplayDesk extends BlockScreen {
    private final KineticText labels = new KineticText(playerRef);
    private static final int PAGE_SIZE = 11;
    private static final int LINES_PER_PAGE = 8;
    private int firstLine;
    private static final List<String> BUTTONS = keys();
    private int page;
    private final Instrument link;
    private String draft = "";

    private DisplayDesk(PlayerRef player, World world, Vector3i pos, Instrument link) {
        super(player, world, pos, "Pages/Infinite/Kinetic_Display_Desk.ui");
        this.link = link;
        page = link.mode.ordinal() / PAGE_SIZE;
        firstLine = Math.max(0, link.line - 1) / LINES_PER_PAGE * LINES_PER_PAGE;
    }

    private static List<String> keys() {
        var buttons = new ArrayList<>(List.of("Write", "WriteHigh", "Erase", "EraseHigh"));
        for (var port : Instrument.Port.values()) {
            buttons.add("Side" + port.ordinal());
        }
        buttons.add("Modes");
        buttons.add("Rows");
        for (int i = 0; i < PAGE_SIZE; i++) buttons.add("Mode" + i);
        for (int i = 1; i <= Instrument.CHANNELS; i++) {
            buttons.add("Ch" + i);
        }
        for (int i = 0; i <= LINES_PER_PAGE; i++) {
            buttons.add("Line" + i);
        }
        return List.copyOf(buttons);
    }

    @Nullable
    static DisplayDesk open(PlayerRef player, World world, Vector3i pos) {
        Instrument link = Instrument.at(world, pos.x, pos.y, pos.z);
        if (link == null || !LINK.equals(block(world, pos.x, pos.y, pos.z))) {
            return null;
        }
        return new DisplayDesk(player, world, pos, link);
    }

    @Override
    protected boolean isThere() {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144
            && Instrument.at(world, x, y, z) == link && LINK.equals(block(world, x, y, z));
    }

    @Override @Nonnull
    protected List<String> buttons() { return BUTTONS; }

    @Override @Nonnull
    protected List<String> textFields() { return List.of("Edit"); }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        draft = DisplayText.clean(value);
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!BUTTONS.contains(button)) {
            return;
        }
        if ("Rows".equals(button)) {
            firstLine = (firstLine + LINES_PER_PAGE) % DisplayText.LINES;
            return;
        }
        if ("Modes".equals(button)) {
            page = (page + 1) % Math.ceilDiv(Instrument.Mode.values().length, PAGE_SIZE);
            return;
        }
        int channel = link.channel, line = link.line;
        var port = link.port;
        var mode = link.mode;
        String caption = link.caption, lit = link.litCaption;
        switch (button) {
            case "Write", "WriteHigh" -> {
                if (draft.isEmpty()) {
                    return; // Only the two Clear buttons should erase a live sign.
                }
                if (button.equals("Write")) {
                    caption = draft;
                } else {
                    lit = draft;
                }
                if (mode == Instrument.Mode.AUTO && link.reading == null) {
                    mode = Instrument.Mode.TEXT;
                }
            }
            case "Erase" -> caption = "";
            case "EraseHigh" -> lit = "";
            default -> {
                // Only the exact names in BUTTONS can reach this branch.
                if (button.startsWith("Ch")) {
                    channel = Integer.parseInt(button.substring(2));
                } else {
                    int index = Integer.parseInt(button.substring(4));
                    switch (button.substring(0, 4)) {
                        case "Line" -> line = index == 0 ? 0 : firstLine + index;
                        case "Mode" -> {
                            int choice = page * PAGE_SIZE + index;
                            if (choice >= Instrument.Mode.values().length) return;
                            mode = Instrument.Mode.values()[choice];
                        }
                        case "Side" -> port = Instrument.Port.values()[index];
                    }
                }
            }
        }
        configure(world, x, y, z, channel, port, mode, line, caption, lit, button.startsWith("Ch"));
    }

    @Override
    protected void show(@Nonnull View view) {
        for (var port : Instrument.Port.values()) {
            view.visible("#SideLit" + port.ordinal(), port == link.port);
        }
        Instrument.Mode[] modes = Instrument.Mode.values();
        view.text("#ModePage", labels.ui("common.more") + " " + (page + 1) + "/" + Math.ceilDiv(modes.length, PAGE_SIZE));
        for (int i = 0; i < PAGE_SIZE; i++) {
            int choice = page * PAGE_SIZE + i;
            view.visible("#Mode" + i, choice < modes.length);
            if (choice >= modes.length) continue;
            var mode = modes[choice];
            view.text("#ModeText" + i, labels.ui("desk.mode" + choice));
            view.visible("#ModeLit" + i, mode == link.mode);
        }
        for (int i = 1; i <= Instrument.CHANNELS; i++) {
            view.visible("#Tuned" + i, link.tuned && i == link.channel);
        }
        view.visible("#LineLit0", link.line == 0);
        for (int i = 1; i <= LINES_PER_PAGE; i++) {
            view.text("#LineText" + i, Integer.toString(firstLine + i));
            view.visible("#LineLit" + i, firstLine + i == link.line);
        }
        String normal = labels.ui(link.mode == Instrument.Mode.TEXT ? "address.blank" : "desk.digits");
        boolean arrivals = link.mode == Instrument.Mode.ARRIVALS;
        if (arrivals) normal = labels.ui("desk.arrivals");
        view.text("#Normal", link.caption.isEmpty() ? normal : clip(link.caption));
        view.text("#High", link.litCaption.isEmpty() ? labels.ui(arrivals ? "desk.destination" : "desk.same") : clip(link.litCaption));
        view.text("#Count", draft.length() + " / " + DisplayText.LIMIT);
        if (link.mode == Instrument.Mode.PLUGIN) {
            view.text("#Source", labels.ui("desk.plugin"));
            return;
        }
        var side = link.port.side(front(world, x, y, z));
        var source = Blocks.withoutState(Blocks.type(world, x + side.dx, y + side.dy, z + side.dz));
        var item = source == null || Blocks.isClear(source) ? null : Item.getAssetMap().getAsset(source.getId());
        String name = item == null ? labels.ui("desk.mode" + link.mode.ordinal()) : Format.name(item, playerRef.getLanguage());
        view.text("#Source", (name.length() > 17 ? name.substring(0, 16) + "…" : name) + "   /   " + labels.ui("face." + side.name()));
    }

    private static String clip(String text) {
        return text.length() <= 25 ? text : text.substring(0, 24) + "…";
    }

    @Override
    protected void showLive(@Nonnull View view) {
        view.text("#LiveValue", link.paused ? labels.ui("common.paused") : link.reading == null
            ? labels.ui(link.mode == Instrument.Mode.PLUGIN ? "desk.awaiting" : "desk.noSource") : clip(link.reading.label()));
        view.visible("#Online", link.reading != null);
        String preview = DisplayText.line(link.text, 1);
        if (link.reading != null && link.text.isEmpty() && link.mode != Instrument.Mode.TEXT) {
            preview = link.reading.unit().equals("time") ? link.reading.label() : Long.toString(link.value());
        }
        long step = world.getTick() / Math.max(1, world.getTps() / 2);
        for (int i = 0; i < 14; i++) {
            view.text("#Flap" + i, Character.toString(DisplayText.symbol(preview, i, 14, step)));
        }
    }
}
