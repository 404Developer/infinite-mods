package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.Sequencer.Mode;
import com.hytaleinfinite.kinetic.power.Sequencer.Step;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each key edits the placed gearshift immediately. Its program is locked during playback. */
public final class SequencerPage extends BlockScreen {
    public static final String ID = "Kinetic_Sequenced_Gearshift";
    private static final List<String> ADJUST = List.of("Less", "Minus", "Plus", "More");

    private SequencerPage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        super(player, world, block, "Pages/Infinite/" + ID + ".ui");
    }

    @Nullable
    public static SequencerPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        Store<ChunkStore> store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        return pos == null || Sequencer.get(world, pos.x, pos.y, pos.z) == null
            ? null : new SequencerPage(player, world, pos);
    }

    @Override
    protected boolean isThere() {
        return Sequencer.get(world, x, y, z) != null;
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        List<String> keys = new ArrayList<>(List.of("Pulse", "Stop"));
        for (int i = 0; i < Sequencer.SIZE; i++) {
            keys.add("Mode" + i);
            keys.add("Rate" + i);
            for (String adjust : ADJUST) {
                keys.add(adjust + i);
            }
        }
        return keys;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (button.equals("Pulse")) {
            Sequencer.pulse(world, x, y, z);
            return;
        }
        if (button.equals("Stop")) {
            Sequencer.stop(world, x, y, z);
            return;
        }
        if (button.isEmpty()) {
            return;
        }
        Sequencer s = Sequencer.get(world, x, y, z);
        int last = button.length() - 1;
        int index = button.charAt(last) - '0';
        if (index < 0 || index >= Sequencer.SIZE || s == null || s.playing() >= 0) {
            return;
        }
        for (int i = 0; i < index; i++) {
            if (s.step(i).mode() == Mode.END) {
                return;
            }
        }
        Step step = s.step(index);
        Step next = switch (button.substring(0, last)) {
            case "Mode" -> step.cycle();
            case "Rate" -> step.shift();
            case "Less" -> step.adjust(-step.mode().increment);
            case "More" -> step.adjust(step.mode().increment);
            case "Minus" -> step.adjust(-1);
            case "Plus" -> step.adjust(1);
            default -> null;
        };
        if (next != null) {
            Sequencer.set(world, x, y, z, index, next);
        }
    }

    @Override
    protected void show(@Nonnull View view) {
        Sequencer s = Sequencer.get(world, x, y, z);
        boolean used = true;
        for (int i = 0; i < Sequencer.SIZE; i++) {
            Step step = s.step(i);
            Mode mode = step.mode();
            view.visible("#Step" + i, used);
            view.visible("#Mode" + i, used);
            view.visible("#Display" + i, used && mode != Mode.END);
            view.text("#Mode" + i + "Text", mode.label);
            view.visible("#Rate" + i, used && mode.turns());
            view.text("#Rate" + i + "Text", mode.turns() ? (step.factor() > 0 ? "+" : "") + step.factor() + "x" : "");
            view.text("#Value" + i, !used ? "" : switch (mode) {
                case TURN -> step.amount() + " deg";
                case MOVE -> step.amount() + (step.amount() == 1 ? " block" : " blocks");
                case DELAY -> java.math.BigDecimal.valueOf(step.amount() * 5L, 2).stripTrailingZeros().toPlainString() + " s";
                case WAIT -> "Pulse";
                case END -> "";
            });
            for (String adjust : ADJUST) {
                view.visible("#" + adjust + i, used && mode.max > 0);
            }
            used &= mode != Mode.END;
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        Sequencer s = Sequencer.get(world, x, y, z);
        int playing = s.playing();
        boolean waiting = s.current().mode() == Mode.WAIT;
        for (int i = 0; i < Sequencer.SIZE; i++) {
            view.visible("#Active" + i, i == playing);
        }
        for (int i = 0; i < 24; i++) {
            view.visible("#Progress" + i, i < s.fraction() * 24);
        }
        String status;
        String help = "Click action or speed to cycle";
        boolean pulse = true;
        KineticNetworks networks = KineticNetworks.of(world);
        if (playing < 0) {
            boolean front = networks.endSpeed(x, y, z, true) != 0;
            boolean back = networks.endSpeed(x, y, z, false) != 0;
            pulse = front != back && s.step(0).mode() != Mode.END;
            status = front && back ? "Drive one end only"
                : !front && !back ? "Connect a turning shaft to one end"
                : !pulse ? "Click End to add a step"
                : s.stopped().isEmpty() ? "Ready   /   End finishes the program" : s.stopped();
        } else {
            Step step = s.current();
            String output = step.mode().turns() ? "   /   " + Format.number(s.output(world, x, y, z)) + " RPM" : "";
            String action = waiting ? "Waiting for a pulse" : step.mode().label + " " + Math.round(s.fraction() * 100) + "%";
            status = "Step " + (playing + 1) + "   /   " + action + output;
            pulse = waiting;
            help = waiting ? "Continue or send a new pulse" : "Stop to edit the program";
        }
        view.text("#Status", status);
        view.text("#Help", help);
        view.text("#PulseText", waiting ? "Continue" : "Run");
        view.visible("#Pulse", pulse);
        view.visible("#Stop", playing >= 0);
    }
}
