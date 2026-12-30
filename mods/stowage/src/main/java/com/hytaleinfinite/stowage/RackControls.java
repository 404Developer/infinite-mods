package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import java.util.function.BooleanSupplier;

/** A store and its drawer fittings commit together. Every socket represents a paid item. */
final class RackControls {
    static final List<String> ACTIONS = List.of("FitCapacity", "Rack0", "Rack1", "Rack2", "Rack3",
        "UtilityFit", "UtilityRun", "UtilityRate", "UtilityFace", "UtilityCell", "UtilityPulse", "UtilityNext");
    private final long pos;
    private ItemStack shown, confirmed;
    private DrawerUtility pendingArm;
    private String pendingSample;
    private long confirmRevision, deadline;
    private DrawerFittings rack;
    private int socket;
    RackControls(long pos) { this.pos = pos; }
    void cancelDiscard() { confirmed = null; pendingArm = null; pendingSample = null; }

    void show(BlockScreen.View view, DrawerFittings fittings, int width, ItemStack held, boolean liquid) {
        if (this.rack != fittings || held != shown) cancelDiscard();
        this.rack = fittings;
        this.shown = held;
        for (int i = 0; i < 4; i++) {
            view.visible("#Rack" + i, i < width);
            String title = "Empty";
            if (i < fittings.count()) {
                String size = fittings.id(i).substring(DrawerFittings.PREFIX.length());
                title = Character.isDigit(size.charAt(0))
                    ? "x" + StowageSettings.current().multiplier(DrawerFittings.SIZES.indexOf(size), liquid) : size;
            }
            view.text("#Rack" + i + "Text", title);
        }
        var tool = rack.tool(socket);
        view.text("#UtilityNextText", "Slot " + (socket + 1) + " / 3   >");
        view.text("#UtilityFitText", tool == null ? "Fit held utility" : "Remove " + tool.type());
        for (String key : List.of("Run", "Rate", "Face", "Cell", "Pulse")) {
            boolean show = tool != null && switch (key) {
                case "Run" -> true;
                case "Rate", "Face" -> tool.type().timed();
                case "Pulse" -> tool.type() != DrawerUtility.Type.Signal && (!liquid || !tool.type().manual());
                default -> true;
            };
            view.visible("#Utility" + key, show);
        }
        if (tool != null) {
            view.text("#UtilityRunText", tool.type() == DrawerUtility.Type.Overflow
                ? tool.enabled() ? "Armed / disarm" : pendingArm == tool ? "Confirm loss" : "Arm overflow"
                : tool.type() == DrawerUtility.Type.Provider
                    ? tool.vending() ? tool.grant() == null ? "Paused / stop" : "Stop vending"
                        : pendingArm == tool ? "Allow copies" : "Vend to pipes"
                : tool.enabled() ? "Running / pause" : "Paused / start");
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

    private String pulse(Carry carry, Cabinet store, Cistern tank, DrawerUtility tool, ItemStack previous) {
        if (tool.type().timed()) {
            int n = DrawerAutomation.pulse(carry.world(), pos, store, tank, tool);
            return n == 0 ? "No transfer. Check the face, source, permissions and space."
                : "Moved " + n + (tank != null ? " mB." : " items.");
        }
        if (!tool.type().manual() || store == null) return "Use Start to enable the signal.";
        int cell = tool.cell();
        var sample = store.sample(cell);
        if (!store.locked(cell) || !Cargo.automatic(sample)
                || !Cargo.same(sample, new ItemStack(sample.getItemId()))) return "Lock a plain supply sample first.";
        if (tool.type() == DrawerUtility.Type.Provider) {
            if (!DrawerVending.permitted(carry.player())) return DrawerVending.REQUIRED;
            if (!DrawerVending.plain(sample)) return "Use a plain stackable supply sample.";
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
        var reviewed = pendingArm;
        var reviewedId = pendingSample;
        cancelDiscard();
        if (rack == null || !current.getAsBoolean() || (store != null ? store.fittings() : tank.fittings()) != rack) {
            return "Drawer changed. Check its fittings.";
        }
        if (carry == null || !Workshop.editable(carry, pos) || !current.getAsBoolean()) return "Cannot change this drawer.";
        boolean utility = action.startsWith("Utility");
        if (action.equals("UtilityNext")) {
            socket = (socket + 1) % DrawerFittings.UTILITY_SLOTS;
            return "Utility " + (socket + 1) + " of 3    /    " + rack.description();
        }
        var tool = rack.tool(socket);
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
                if (type == DrawerUtility.Type.Provider && !DrawerVending.permitted(carry.player())) return DrawerVending.REQUIRED;
                next = rack.with(socket, new DrawerUtility(type));
                if (!next.supports(cells, tank != null, store != null && store.spec().compact()))
                    return "This utility cannot be combined with the other fittings.";
            } else if (action.equals("UtilityRun") && tool.type() == DrawerUtility.Type.Provider) {
                if (tool.vending()) {
                    next = rack.with(socket, tool.vend(null, null));
                } else {
                    if (!DrawerVending.permitted(carry.player())) return DrawerVending.REQUIRED;
                    int part = tool.cell();
                    if (rack.provider(part) != null) return "This front already has a Provider.";
                    String id = DrawerVending.sample(store, tank, part);
                    if (id == null) return "Lock a stored plain item or a supported non-XP liquid first.";
                    long stamp = store == null ? tank.revision() : store.revision();
                    if (reviewed != tool || !id.equals(reviewedId) || confirmRevision != stamp || carry.world().getTick() > deadline) {
                        pendingArm = tool;
                        pendingSample = id;
                        confirmRevision = stamp;
                        deadline = carry.world().getTick() + 150;
                        return "Allow unlimited machine copies of " + id + " on front " + (part + 1) + " this session?";
                    }
                    next = rack.with(socket, tool.vend(id, new DrawerVending.Grant(carry.player(), pos, store == null ? tank : store)));
                }
            } else if (action.equals("UtilityRun") && tool.type() == DrawerUtility.Type.Overflow) {
                int part = tool.cell();
                String id = null;
                if (!tool.enabled()) {
                    if (tank != null) {
                        if (!tank.locked(part) || tank.sample(part).isEmpty()) return "Lock a filled cell first.";
                        id = tank.sample(part);
                    } else {
                        var sample = store.sample(part);
                        if (!store.locked(part) || !Disposal.eligible(sample)
                                || !Cargo.same(sample, new ItemStack(sample.getItemId()))) return "Lock a plain supply sample first.";
                        id = sample.getItemId();
                    }
                    long stamp = store == null ? tank.revision() : store.revision();
                    if (reviewed != tool || !id.equals(reviewedId) || confirmRevision != stamp || carry.world().getTick() > deadline) {
                        pendingArm = tool;
                        pendingSample = id;
                        confirmRevision = stamp;
                        deadline = carry.world().getTick() + 150;
                        return "PERMANENT LOSS. Pipes and controllers will destroy overflow at front " + (part + 1) + " (" + id + ").";
                    }
                }
                next = rack.with(socket, tool.overflow(id));
            } else {
                if (adjust && tool.type().manual() && !action.equals("UtilityCell")) return "Manual use only.";
                next = rack.with(socket, adjust ? tool.change(action, cells) : null);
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
            if (utility && next.tool(socket) != null && next.tool(socket).type() == DrawerUtility.Type.Provider
                    && (install || next.tool(socket).vending()) && !DrawerVending.permitted(carry.player()))
                return DrawerVending.REQUIRED;
            if (store != null) store.adopt(trial);
            else if (!tank.fit(next)) return "Volume changed. No fitting spent.";
            committed = true;
            if (adjust && tool.type() == DrawerUtility.Type.Provider)
                return next.tool(socket).vending() ? "Vending to machines while authorised. Paid stock reserved."
                    : "Vending off. Normal paid output restored.";
            if (adjust && tool.type() == DrawerUtility.Type.Overflow)
                return next.tool(socket).enabled() ? "Armed. Matching overflow will be destroyed." : "Automatic disposal off.";
            if (adjust) return "Utility settings saved.";
            if (!install) carry.recover(part);
            if (utility) return install ? "Utility fitted. Start or use manually." : "Utility recovered.";
            return install ? "Capacity fitting installed." : "Capacity fitting recovered.";
        } finally {
            if (install && !committed) carry.recover(part);
        }
    }
}
