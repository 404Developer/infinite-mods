package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A store and its drawer fittings commit together. Every socket represents a paid item. */
final class RackControls {
    static final List<String> ACTIONS = List.of("FitCapacity", "Rack0", "Rack1", "Rack2", "Rack3",
        "UtilityFit", "UtilityRun", "UtilityRate", "UtilityFace", "UtilityCell", "UtilityPulse");
    private final long pos;
    private ItemStack shown, confirmed;
    private long confirmRevision, deadline;
    private DrawerFittings rack;
    RackControls(long pos) { this.pos = pos; }
    void cancelDiscard() { confirmed = null; }

    void show(BlockScreen.View view, DrawerFittings fittings, int width, ItemStack held) {
        if (this.rack != fittings || held != shown) confirmed = null;
        this.rack = fittings;
        this.shown = held;
        for (int i = 0; i < 4; i++) {
            view.visible("#Rack" + i, i < width);
            String title = "Empty";
            if (i < fittings.count()) {
                String size = fittings.id(i).substring(DrawerFittings.PREFIX.length());
                title = Character.isDigit(size.charAt(0)) ? "x" + size : size;
            }
            view.text("#Rack" + i + "Text", title);
        }
        var tool = rack.tool();
        view.text("#UtilityFitText", tool == null ? "Fit held utility" : "Remove " + tool.type());
        for (String key : List.of("Run", "Rate", "Face", "Cell", "Pulse")) {
            boolean show = tool != null && switch (key) {
                case "Run" -> !tool.type().manual();
                case "Rate", "Face" -> tool.type().timed();
                case "Pulse" -> tool.type() != DrawerUtility.Type.Signal;
                default -> true;
            };
            view.visible("#Utility" + key, show);
        }
        if (tool != null) {
            view.text("#UtilityRunText", tool.enabled() ? "Running / pause" : "Paused / start");
            view.text("#UtilityRateText", "Every " + tool.rate() + " ticks");
            view.text("#UtilityFaceText", "Side  " + tool.face());
            view.text("#UtilityCellText", "Front  " + (tool.cell() + 1));
            view.text("#UtilityPulseText", switch (tool.type()) {
                case Overflow -> confirmed == null ? "Discard surplus" : "Confirm discard";
                case Provider -> "Supply stack";
                default -> "Run once";
            });
        }
    }

    private static boolean creative(Carry carry) {
        var ref = carry.player().getReference();
        var player = ref == null || !ref.isValid() ? null : ref.getStore().getComponent(ref, Player.getComponentType());
        return player != null && player.getGameMode() == GameMode.Creative;
    }

    private String pulse(Carry carry, Cabinet store, Cistern tank, DrawerUtility tool, ItemStack previous) {
        if (tool.type().timed()) {
            int n = DrawerAutomation.pulse(carry.world(), pos, store, tank, tool);
            return n == 0 ? "No transfer. Check the face, source, permissions and space."
                : "Moved " + n + (tank != null ? " mB." : " items.");
        }
        if (!tool.type().manual() || store == null) return "Use Start to enable the signal.";
        int cell = tool.cell();
        var sample = store.sample(cell);
        if (!store.locked(cell) || !Cargo.automatic(sample) || DrawerFittings.isFitting(sample.getItemId())
                || !Cargo.same(sample, new ItemStack(sample.getItemId()))) return "Lock a plain supply sample first.";
        if (tool.type() == DrawerUtility.Type.Provider) {
            if (!creative(carry)) return "Creative mode required.";
            int n = carry.receiver().insert(sample.withQuantity(sample.getItem().getMaxStack()), false);
            return "Supplied " + n + " items.";
        }
        var hand = carry.hand();
        if (store.capacity(cell) == 0 || store.count(cell) < store.capacity(cell) || hand.get() != shown
                || !Cargo.same(sample, shown) || !Cargo.automatic(shown)) return "Hold matching surplus at a full, locked front.";
        if (previous != shown || confirmRevision != store.revision() || carry.world().getTick() > deadline) {
            confirmed = shown;
            confirmRevision = store.revision();
            deadline = carry.world().getTick() + 150;
            return "Confirm to destroy held " + shown.getQuantity() + " x " + shown.getItemId() + ".";
        }
        return hand.container().removeItemStackFromSlot(hand.index(), shown, shown.getQuantity(), true, true).succeeded()
            ? "Discarded the held surplus." : "Held stack changed.";
    }

    String edit(String action, Carry carry, Cabinet store, Cistern tank, BooleanSupplier current) {
        var previous = confirmed;
        confirmed = null;
        if (rack == null || !current.getAsBoolean() || (store != null ? store.fittings() : tank.fittings()) != rack) {
            return "Drawer changed. Check its fittings.";
        }
        if (carry == null || !Workshop.editable(carry, pos) || !current.getAsBoolean()) return "Cannot change this drawer.";
        boolean utility = action.startsWith("Utility");
        var tool = rack.tool();
        int cells = store == null ? tank.spec().cells() : store.spec().compartments();
        boolean adjust = utility && !action.equals("UtilityFit");
        if (adjust && tool == null) return "Fit a utility first.";
        if (action.equals("UtilityPulse")) return pulse(carry, store, tank, tool, previous);
        boolean install = action.equals("FitCapacity") || utility && !adjust && tool == null;
        var hand = carry.hand();
        int index = ACTIONS.indexOf(action) - 1;
        int width = store == null ? 4 : store.spec().sockets();
        if (install && (shown != hand.get() || ItemStack.isEmpty(shown) || !Cargo.allowed(shown)
                || !Cargo.same(shown, new ItemStack(shown.getItemId())))) return "Hold a plain drawer fitting first.";
        DrawerFittings next;
        if (utility) {
            if (install) {
                var type = DrawerUtility.Type.of(shown.getItemId());
                if (type == null || !type.fits(tank != null, store != null && store.spec().compact())) return "Incompatible utility.";
                if (type == DrawerUtility.Type.Provider && !creative(carry)) return "Creative mode required.";
                next = rack.with(new DrawerUtility(type));
            } else {
                if (adjust && tool.type().manual() && !action.equals("UtilityCell")) return "Manual use only.";
                next = rack.with(adjust ? tool.change(action, cells) : null);
            }
        } else {
            if (!install && (index < 0 || index >= rack.count())) return "Choose an occupied socket.";
            next = install ? rack.install(shown.getItemId(), width) : rack.remove(index);
            if (next == null) return "Check free sockets. Max and Single must be used alone.";
        }
        var trial = store == null ? null : store.clone();
        if (trial == null ? !tank.canFit(next) : !trial.fit(next)) return "Take out excess stock first.";
        var part = install ? shown.withQuantity(1) : adjust ? null : new ItemStack(utility ? tool.type().id() : rack.id(index));
        if (!adjust && !install && carry.receiver().insert(part, true) != 1) return "Make room for the fitting first.";
        if (install && (hand.get() != shown
                || !hand.container().removeItemStackFromSlot(hand.index(), shown, 1, true, true).succeeded())) {
            return "The fitting moved.";
        }
        boolean committed = false;
        try {
            if (!current.getAsBoolean() || !Workshop.editable(carry, pos) || !current.getAsBoolean()
                    || (store != null ? store.fittings() : tank.fittings()) != rack) return "Drawer changed. No fitting spent.";
            if (install && utility && next.tool().type() == DrawerUtility.Type.Provider && !creative(carry)) {
                return "Creative mode required.";
            }
            if (store != null) store.adopt(trial);
            else if (!tank.fit(next)) return "Volume changed. No fitting spent.";
            committed = true;
            if (adjust) return "Utility settings saved.";
            if (!install) carry.recover(part);
            if (utility) return install ? "Utility fitted. Start or use manually." : "Utility recovered.";
            return install ? "Capacity fitting installed." : "Capacity fitting recovered.";
        } finally {
            if (install && !committed) carry.recover(part);
        }
    }
}
