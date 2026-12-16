package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyStorage;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Power panel, safety lamps and per-viewer feedback on the crystal and field instruments. */
abstract class AdvancedPage<T extends EnergyStorage> extends EnergyScreen<T> {
    private final List<String> keys;
    private final List<Slot> trays;
    private String feedback = "";
    private String confirming = "";
    private long until;
    private long requested;

    AdvancedPage(PlayerRef player, World world, Vector3i pos, String id, T machine, Finder<T> finder,
                 List<String> actions, List<Slot> trays) {
        // A replacement at the same coordinates must not receive the old viewer's pending clicks.
        super(player, world, pos, id, 0, (w, x, y, z) -> finder.at(w, x, y, z) == machine ? machine : null);
        var controls = new ArrayList<>(super.buttons());
        controls.addAll(actions);
        this.keys = List.copyOf(controls);
        this.trays = List.copyOf(trays);
    }

    @Override
    @Nonnull
    protected final List<Slot> slots() {
        return trays;
    }

    @Override
    @Nonnull
    protected final List<String> buttons() {
        return keys;
    }

    protected final void tell(String key) {
        confirming = "";
        feedback = words(key);
        until = world.getTick() + 3L * world.getTps();
    }

    /** Confirm a particular change only while its warning is still on this viewer's display. */
    protected final boolean restart(String action, float progress) {
        if (progress > 0 && (world.getTick() >= until || !action.equals(confirming)
                || world.getTick() == requested)) {
            tell("panel.change");
            confirming = action;
            requested = world.getTick();
            return false;
        }
        clearNotice();
        return true;
    }

    protected final void cancelRestart() {
        if (!confirming.isEmpty()) clearNotice();
    }

    protected final void clearNotice() {
        confirming = "";
        until = 0;
    }

    /** A nonempty meter lights at least one division, and only a full one lights the last. */
    protected static void meter(View view, String id, int count, double share) {
        int steps = share >= 1 ? count : Math.min(count - 1, (int) Math.ceil(count * share));
        showLit(view, id, count, steps);
    }

    protected static void progress(View view, float share) {
        meter(view, "#Progress", 12, share);
        view.text("#Percent", (int) (share * 100) + "%");
    }

    protected static void switchState(View view, boolean enabled) {
        view.visible("#RunLit", enabled);
        view.visible("#StopLit", !enabled);
    }

    protected int frame(T machine) {
        return driveFrame();
    }

    protected final void instruments(View view, boolean running, boolean alert, String status, String advice) {
        T machine = block();
        showTop(view, running ? frame(machine) : 0);
        showLit(view, "#Active", 2, running && !alert ? 2 : 0);
        showLit(view, "#Alert", 2, alert ? 2 : 0);
        view.text("#Status", status);
        view.text("#Advice", world.getTick() < until ? feedback : advice);
        long stored = machine.getAmount();
        long capacity = machine.getCapacity();
        view.text("#Stored", Format.number(stored) + " E");
        view.text("#Capacity", "/ " + Format.number(capacity) + " E");
        meter(view, "#Energy", 12, (double) stored / Math.max(1, capacity));
    }
}
