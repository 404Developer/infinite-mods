package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3i;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Selection is per viewer. The chest or compartment on screen is the only manual deposit target. */
final class StoreControls {
    static final List<String> ACTIONS = java.util.stream.Stream.concat(java.util.stream.Stream.of("Return", "Sort", "Matches", "Rename", "Face", "Flow",
        "Upgrade", "PackStore", "StowHand", "StowPockets", "Pair", "Half", "Rotate", "Lock", "Display", "Timber", "Profile",
        "Order", "Reset", "Readout", "Front0", "Front1", "Front2", "Front3",
        "Arrange", "DoneSlots", "Reserve", "Remember", "Exclude", "Exhibit", "TurnIcon", "StowAll", "StowLike",
        "TakeAll", "TakeLike"), RackControls.ACTIONS.stream()).toList();

    private final Wall origin;
    private Wall.Route shown;
    private long[] revisions;
    private Direction face = Direction.NORTH;
    private String draft, query = "";
    private static final List<String> ORDERS = StorePreset.SORTS;
    int order;
    boolean hotbar;
    private boolean refreshQuery;
    private List<Integer> matches;
    // A pair shares cargo pages. Gear, labels and slot editing target the selected physical tray.
    private Wall.Member partner;
    private boolean other;
    Wall focus;
    int part;
    boolean open;
    boolean arranging;
    private int selected = -1;
    private final RackControls rack;

    StoreControls(Wall origin, int part) {
        this.origin = focus = origin;
        rack = new RackControls(origin.pos);
        this.part = part;
        open = origin.root.drawer() && origin.root.spec().compartments() > 1;
    }

    void refresh() {
        shown = origin.route();
        revisions = shown.members().stream().mapToLong(m -> m.store().revision()).toArray();
        if (other && (shown.members().size() != 2 || !focus.live())) {
            other = false;
            focus = origin;
            draft = null;
            selected = -1;
        }
    }

    boolean current() {
        if (!focus.live() || shown == null || !shown.equals(origin.route())) return false;
        for (int i = 0; i < revisions.length; i++) {
            if (shown.members().get(i).store().revision() != revisions[i]) return false;
        }
        return true;
    }

    String shelf(boolean reveal) {
        var store = focus.root;
        if (matches != null) return "Search   /   " + matches.size() + (matches.size() == 1 ? " slot" : " slots");
        if (store.drawer()) return "Front " + (part + 1) + (!reveal && store.links().hidden(4) ? "" : store.locked(part) ? "   /   locked" : "   /   open");
        if (store.partner() != null) return (partner == null ? "" : "Pair    /    ") + (other ? "Other half" : "This half");
        return store.spec().family() == StoreKind.Family.TRUNK ? "Trunk" : reveal ? store.spec().title() : store.displayTitle();
    }

    private static boolean general(Cabinet store) { return !store.drawer() && !store.controller(); }

    int size(String language, boolean showPair) {
        var store = focus.root;
        partner = null;
        if (showPair && !arranging && store.partner() != null && shown.members().size() == 2 && shown.unavailable() == 0) {
            for (var m : shown.members()) if (m.store() != store && m.store().id().equals(store.partner())) partner = m;
        }
        matches = null;
        if (store.bulk() || store.drawer() && store.linked(store.start(part)) != null) return 1;
        int visible = store.spec().stacks() + (partner == null ? 0 : partner.store().slots());
        if (!general(store) || !open || query.isBlank()) return visible;
        matches = new ArrayList<>();
        var find = new TraySearch(query);
        for (int i = 0; i < visible; i++) {
            if (find.matches(preview(i), language)) matches.add(i);
        }
        return matches.size();
    }

    List<ItemStack> display(int page) {
        var rows = grid(page);
        for (int i = 0; i < rows.size(); i++) {
            int slot = slot(page * 27 + i);
            if (slot < 0) continue;
            var space = owner(slot).space();
            if (space != null) rows.set(i, space.display(rows.get(i), local(slot)));
        }
        return rows;
    }

    List<ItemStack> grid(int page) {
        var store = focus.root;
        if (store.bulk()) {
            var sample = store.sample(part);
            var stacks = new ArrayList<>(java.util.Collections.nCopies(27, ItemStack.EMPTY));
            if (sample != null && store.count(part) > 0) {
                stacks.set(0, sample.withQuantity(Math.min(store.count(part), sample.getItem().getMaxStack())));
            }
            return stacks;
        }
        if (partner != null || matches != null || store.plan() != null || store.compressed()) {
            var stacks = new ArrayList<ItemStack>(27);
            for (int i = 27 * page; i < 27 * (page + 1); i++) {
                int slot = slot(i);
                stacks.add(slot < 0 ? ItemStack.EMPTY : preview(slot));
            }
            return stacks;
        }
        int first = store.start(part) + 27 * page;
        var stacks = Cargo.grid(store.items(), first, 27);
        // Padding on the last page must not show the next compartment's inventory.
        for (int i = store.end(part) - first; i < 27; i++) stacks.set(i, ItemStack.EMPTY);
        return stacks;
    }

    private boolean far(int i) { return partner != null && i >= focus.root.slots(); }
    private Cabinet owner(int i) { return far(i) ? partner.store() : focus.root; }
    private int local(int i) { return far(i) ? i - focus.root.slots() : i; }

    private ItemStack preview(int position) {
        var store = owner(position);
        int i = local(position);
        var band = store.linked(i);
        if (band != null) return band.display(i);
        var real = store.items().getItemStack((short) i);
        if (!ItemStack.isEmpty(real)) return real;
        var sample = store.plan() == null ? null : store.plan().sample(i);
        return sample == null ? ItemStack.EMPTY : sample;
    }

    int slot(int i) {
        if (i < 0 || i >= focus.root.spec().stacks() + (partner == null ? 0 : partner.store().slots())) return -1;
        return matches == null ? focus.root.start(part) + i : i < matches.size() ? matches.get(i) : -1;
    }

    String select(int i) {
        if (!current()) return "The tray changed. Select a slot again.";
        selected = slot(i);
        return selected < 0 ? "Choose a slot in the tray." : "";
    }

    void marks(BlockScreen.View view, int page) {
        for (int i = 0; i < 27; i++) {
            int position = slot(27 * page + i);
            int s = local(position);
            var store = owner(position);
            var plan = store.plan();
            boolean ok = plan != null && s >= 0;
            var group = s < 0 ? null : store.linked(s);
            view.visible("#Guard" + i, group != null && group.anchor(s) || ok && plan.reserved(s));
            view.visible("#Pinned" + i, ok && plan.fixed(s));
            view.visible("#Memo" + i, group != null && s == group.first() || ok && plan.sample(s) != null);
            view.visible("#Chosen" + i, arranging && s >= 0 && selected == s);
        }
    }

    void showSlots(BlockScreen.View view, Carry carry) {
        var store = focus.root;
        var plan = store.plan();
        boolean selectedSlot = selected >= 0 && selected < store.slots();
        boolean configured = selectedSlot && plan != null;
        view.visible("#Rules", store.plannable());
        view.visible("#RackBox", store.spec().rack());
        if (store.spec().rack()) {
            rack.show(view, store.fittings(), store.spec().sockets(), carry.hand().get(), false);
        }
        view.text("#SlotName", selectedSlot ? "Slot " + (selected + 1) + (ItemStack.isEmpty(store.items().getItemStack((short) selected))
            ? "    /    empty" : "    /    stocked") : "Select a tray slot above your inventory");
        view.text("#ReserveText", configured && plan.reserved(selected) ? "Release" : "Reserve");
        view.text("#RememberText", configured && plan.sample(selected) != null ? "Forget sample" : "Remember");
        view.text("#ExcludeText", configured && plan.fixed(selected) ? "Include in sort" : "Skip in sort");
        view.text("#ExhibitText", configured && plan.display == selected ? "Remove display" : "Display slot");
        view.text("#TurnIconText", configured && plan.display == selected ? "Turn   /   " + plan.turn * 90 : "Turn display");
    }

    void show(BlockScreen.View view, boolean reveal) {
        var store = focus.root;
        boolean chest = store.spec().family() == StoreKind.Family.CHEST;
        view.visible("#StowHand", store.controller());
        view.visible("#StowPockets", store.controller());
        view.visible("#Pair", chest);
        view.visible("#Half", chest && shown.members().size() == 2);
        boolean barrel = store.spec().family() == StoreKind.Family.BARREL;
        view.visible("#Rotate", barrel);
        view.visible("#Timber", barrel);
        view.visible("#Profile", barrel);
        view.text("#TimberText", store.style() < 2 ? "Oak" : "Cedar");
        view.text("#ProfileText", (store.style() & 1) == 0 ? "Inset" : "Flat");
        view.visible("#Filter", general(store));
        view.visible("#Order", general(store));
        view.text("#OrderText", "Sort by   /   " + ORDERS.get(order));
        if (refreshQuery) {
            view.inputValue("#Find", query);
            refreshQuery = false;
        }
        view.visible("#Readout", store.drawer());
        view.text("#ReadoutText", store.countsOn(part) ? store.meterOn(part) ? "Count + fill" : "Count only"
            : store.meterOn(part) ? "Fill only" : "No figures");
        view.visible("#Lock", store.drawer());
        view.visible("#Display", store.drawer());
        view.visible("#Upgrade", !store.controller() && !store.spec().rack() && !store.spec().armoury());
        view.visible("#PackStore", !store.controller());
        view.visible("#Sort", !store.controller() && !store.bulk());
        view.visible("#Matches", !store.controller());
        view.visible("#Arrange", !store.controller());
        view.text("#ArrangeText", store.plannable() ? "Slots + moves" : store.spec().rack() ? "Fittings" : "Moves");
        view.text("#PairText", store.partner() == null ? "Join chest" : "Split pair");
        view.text("#LockText", !reveal && store.links().hidden(4) ? "Toggle lock" : store.locked(part) ? "Unlock" : "Lock");
        view.text("#DisplayText", store.iconOff(part) ? "Show icon" : "Hide icon");
        for (int i = 0; i < 4; i++) view.visible("#Front" + i, store.drawer() && i < store.spec().compartments());
        view.text("#FaceText", face.name());
        view.text("#FlowText", "Port   /   " + switch (store.closed(face)) {
            case 1 -> "Output only";
            case 2 -> "Input only";
            case 3 -> "Closed";
            default -> "Both ways";
        });
        if (draft == null) view.inputValue("#Draft", draft = store.name());
        var sample = store.sample(part);
        view.text("#Detail", !store.drawer() ? (reveal ? store.spec().title() : store.displayTitle()) : "Front " + (part + 1) + "   /   "
            + (!reveal && store.hidden(part) ? "Hidden" : sample == null ? "No sample" : sample.getItemId()));
        String gauge = "Hold tape to pack or a higher kit to upgrade.";
        if (store.spec().armoury()) gauge = "Single tools, weapons and armour only.";
        if (store.controller()) gauge = "Port settings apply to this controller only.";
        view.visible("#Meter", store.drawer() && (reveal || store.showFill(part)));
        if (store.drawer()) {
            int count = store.count(part);
            long max = store.capacity(part);
            gauge = max == 0 ? store.spec().compact() ? "Use bars, bundles or a matching crate." : store.spec().stacks() + " stacks available"
                : (reveal || store.showAmount(part) ? Format.number(count) + " / " + Format.number(max) : "")
                + (reveal || store.showFill(part) ? "     " + (100L * count / max) + "% full" : "");
            for (int i = 0; i < 20; i++) {
                view.background("#Fill" + i, (reveal || store.showFill(part)) && max > 0 && i * max < count * 20L ? "#5bc0b5" : "#493846");
            }
        }
        view.text("#Gauge", gauge);
    }

    String query() { return query; }

    void restoreQuery(String saved) {
        query = saved;
        refreshQuery = true;
    }

    // The save format bounds UTF-16 units, so never keep half of the character at the boundary.
    static String bounded(String value, int limit) {
        var clean = value.replaceAll("[\\p{Cntrl}\\p{Cf}\\p{Cs}]", "").strip();
        if (clean.length() <= limit) return clean;
        return clean.substring(0, Character.isHighSurrogate(clean.charAt(limit - 1)) ? limit - 1 : limit);
    }

    void input(String field, String value) {
        if (!open || arranging) return;
        if (field.equals("Find") && general(focus.root)) query = bounded(value, 40);
        else if (field.equals("Draft")) draft = bounded(value, 28);
    }

    static boolean quick(World world, Vector3i at, Cabinet store, PlayerRef player) {
        return DrawerHands.interact(world, at, store, player, false);
    }

    int takeStack(Carry carry, boolean single) {
        var store = focus.root;
        var sample = store.sample(part);
        if (!Cargo.resolved(sample)) return 0;
        int limit = single ? 1 : sample.getItem().getMaxStack();
        if (store.bulk()) return withdraw(0, limit, carry);
        int moved = 0;
        // The first slot of a divided barrel may have been emptied by a pipe.
        for (int i = 0; i < store.spec().stacks() && moved < limit; i++) {
            if (!Cargo.same(store.visible(store.start(part) + i), sample)) continue;
            int n = withdraw(i, limit - moved, carry);
            if (n <= 0) break;
            moved += n;
            if (moved < limit) refresh();
        }
        return moved;
    }

    int deposit(ReturnTrip.Slot slot, int limit) {
        return deposit(slot, limit, null);
    }

    int deposit(ReturnTrip.Slot slot, int limit, Disposal.Receipt receipt) {
        return Containers.move(slot.container(), slot.index(), new ItemPort() {
            @Override public int insert(ItemStack stack, boolean simulate) {
                if (!current()) return 0;
                if (partner != null) return joinedDeposit(stack,simulate,receipt);
                int n = focus.root.spec().compact() ? focus.root.put(stack, simulate)
                    : receipt == null ? focus.root.put(part, stack, simulate)
                    : focus.root.intake(part, stack, true, simulate, receipt);
                if (n > 0 && !simulate) Workshop.dirty(focus);
                return n;
            }
            @Override public boolean canExtract() { return false; }
            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
        }, limit);
    }

    private int joinedDeposit(ItemStack stack, boolean simulate, Disposal.Receipt receipt) {
        var primary = focus.root;
        var secondary = partner.store();
        if (!Cargo.allowed(stack)) return 0;
        java.util.function.IntSupplier fill = () -> {
            int left = stack.getQuantity();
            for (int rank = 0; rank <= 2; rank++) for (var half : List.of(primary,secondary)) {
                if (half == secondary && !partner.inlet() || half.priority(0,stack) != rank) continue;
                int n = half.put(0,stack.withQuantity(left),simulate,receipt != null);
                if (!simulate && n > 0) {
                    if (half == primary) Workshop.dirty(focus);
                    else partner.changed(focus.world);
                }
                left -= n;
                if (left == 0) return stack.getQuantity();
            }
            return stack.getQuantity() - left;
        };
        // Only the selected half can authorise manual loss. Try both inventories before discarding excess.
        return receipt == null || primary.priority(0,stack) < 0 || !primary.acceptsIntake(stack) ? fill.getAsInt()
            : Disposal.admit(primary.rule(Fitting.DISPOSAL),stack,true,fill,simulate ? null : receipt);
    }

    private boolean joinedSort(Carry carry) {
        if (!current() || !Linking.allowed(carry,focus.pos) || !Linking.allowed(carry,partner.pos())) return false;
        var work=shown.copies();
        int first=shown.members().getFirst().store()==focus.root ? 0 : 1;
        if (!Cabinet.sortPair(work.get(first),work.get(1-first),TraySearch.order(order,carry.player().getLanguage()))) return false;
        return Linking.allowed(carry,focus.pos) && Linking.allowed(carry,partner.pos()) && current()
            && focus.apply(shown.members(),work,() -> true);
    }

    int withdraw(int offset, int limit, Carry carry) {
        if (!current()) return 0;
        int index = slot(offset);
        if (index < 0 || far(index) && !partner.outlet()) return 0;
        int n = owner(index).withdraw(local(index), limit, carry.receiver(hotbar));
        if (n > 0) {
            if (far(index)) partner.changed(focus.world);
            else Workshop.dirty(focus);
        }
        return n;
    }

    private String route(Carry carry, boolean matching) {
        var port = new ItemPort() {
            @Override public int insert(ItemStack item, boolean simulate) {
                return current() ? origin.deposit(item, matching, simulate) : 0;
            }
            @Override public boolean canExtract() { return false; }
            @Override public ItemStack extract(int limit, Predicate<ItemStack> filter, boolean simulate) { return null; }
        };
        var bag = matching ? carry.pockets() : carry.hand().container();
        var start = matching ? (short) 0 : carry.hand().index();
        int end = matching ? bag.getCapacity() : start + 1;
        var before = Cargo.grid(bag, start, end - start);
        int count = 0;
        for (short i = start; i < end && current(); i++) {
            var item = bag.getItemStack(i);
            if (item != before.get(i - start) || !Cargo.automatic(item)) continue;
            int moved = Containers.move(bag, i, port, item.getQuantity());
            count += moved;
            if (moved != 0) refresh();
        }
        return count == 0 ? matching ? "No matching supplies in storage." : "Hold supplies that fit in the wall."
            : "Stowed " + Format.number(count) + " items.";
    }

    private String move(Carry carry, boolean incoming, boolean like) {
        var store = focus.root;
        var pockets = carry.pockets();
        var target = ContainerPort.of(pockets);
        int count = 0;
        if (incoming) {
            var shown = Cargo.grid(pockets, 0, pockets.getCapacity());
            for (short i = 0; i < pockets.getCapacity() && current() && store == focus.root; i++) {
                var stack = pockets.getItemStack(i);
                if (stack != shown.get(i) || !Cargo.automatic(stack)) continue;
                int rank = store.spec().compact() ? store.priority(stack) : store.priority(part, stack);
                if (partner != null && partner.inlet()) {
                    int alternative = partner.store().priority(0, stack);
                    if (rank < 0 || alternative >= 0 && alternative < rank) rank = alternative;
                }
                if (rank < 0 || like && rank > 1) continue;
                count += deposit(new ReturnTrip.Slot(pockets, i), stack.getQuantity());
                refresh();
            }
        } else {
            if (store.bulk()) {
                var sample = store.sample(part);
                if (!Cargo.automatic(sample)
                        || like && Cargo.count(pockets, sample) == 0) return "No matching supplies.";
                for (int i = 0; i < pockets.getCapacity() && current() && store == focus.root; i++) {
                    int n = store.withdraw(store.start(part), Integer.MAX_VALUE, target);
                    if (n == 0) break;
                    count += n;
                    Workshop.dirty(focus);
                    refresh();
                }
                return "Collected " + count + " supplies.";
            }
            for (int i = store.start(part); i < store.end(part) && current() && store == focus.root; i++) {
                var group = store.linked(i);
                if (group != null && group.first() != i) continue;
                var stack = store.visible(i);
                if (!Cargo.automatic(stack)
                        || like && Cargo.count(pockets, stack) == 0) continue;
                for (int j = 0; j < pockets.getCapacity() && current() && store == focus.root; j++) {
                    int n = store.withdraw(i, Integer.MAX_VALUE, target);
                    if (n == 0) break;
                    count += n;
                    Workshop.dirty(focus);
                    refresh();
                    if (group == null && store.space() == null) break;
                }
            }
        }
        return (incoming ? "Stored " : "Collected ") + count + (like ? " matching supplies." : " supplies.");
    }

    String click(String button, Carry carry) {
        if (!button.equals("UtilityPulse") && !button.equals("UtilityRun")) rack.cancelDiscard();
        var store = focus.root;
        if (button.equals("Controls") || button.equals("Return")) {
            open = button.equals("Controls");
            arranging = false;
            draft = null;
            return "";
        }
        if (!current()) return "The store changed. Check the updated stock.";
        if (List.of("Flow", "Rename", "Lock", "Display", "Readout", "Reserve", "Remember", "Exclude", "Exhibit", "TurnIcon")
                .contains(button) && (!Linking.allowed(carry, focus.pos) || !current())) return "Cannot edit this store.";
        if (arranging) {
            if (button.equals("DoneSlots")) { arranging = false; return ""; }
            if (store.spec().rack() && RackControls.ACTIONS.contains(button)) {
                var result = rack.edit(button, carry, store, null, this::current);
                Workshop.dirty(focus);
                return result;
            }
            if (button.equals("StowAll") || button.equals("StowLike")) return move(carry, true, button.endsWith("Like"));
            if (button.equals("TakeAll") || button.equals("TakeLike")) return move(carry, false, button.endsWith("Like"));
            if (!List.of("Reserve", "Remember", "Exclude", "Exhibit", "TurnIcon").contains(button)) return "";
            var result = store.plan(button, selected, carry.hand().get());
            Workshop.dirty(focus);
            return result;
        }
        if (button.equals("Face")) {
            face = Direction.ALL[(face.ordinal() + 1) % Direction.ALL.length];
            return "Select a world face, then choose its port mode.";
        }
        if (button.equals("Flow")) store.cycle(face);
        else if (button.equals("Rename") && draft != null) store.rename(draft);
        else if (store.controller() && button.equals("StowHand")) return route(carry, false);
        else if (store.controller() && button.equals("StowPockets")) return route(carry, true);
        else if (store.controller()) return "";
        else if (button.equals("Arrange")) { arranging = true; selected = -1; return ""; }
        else if (button.equals("Upgrade")) return Workshop.upgrade(origin, carry);
        else if (button.equals("PackStore")) return Workshop.pack(focus, carry);
        else if (button.equals("Rotate")) return Workshop.rotate(focus, carry);
        else if (button.equals("Timber")) return Workshop.style(focus, carry, 2);
        else if (button.equals("Profile")) return Workshop.style(focus, carry, 1);
        else if (button.equals("Order")) {
            order = (order + 1) % ORDERS.size();
            return "Press Sort to rearrange the entire tray by " + ORDERS.get(order).toLowerCase(Locale.ROOT) + ".";
        } else if (button.equals("Reset")) {
            restoreQuery("");
            return "";
        } else if (button.equals("Pair")) return Workshop.pair(origin, carry);
        else if (button.equals("Half")) {
            if (shown.members().size() == 2 && store.partner() != null) {
                for (var m : shown.members()) {
                    if (m.store() == store) continue;
                    var next = Wall.open(origin.world, m.pos(), null, origin.actor);
                    if (next == null) return "Other half unavailable.";
                    focus = next;
                    other = focus.root != origin.root;
                    draft = null;
                    break;
                }
            }
            return "";
        } else if (button.startsWith("Front") && store.drawer()) {
            int index = button.charAt(5) - '0';
            if (index >= 0 && index < store.spec().compartments()) part = index;
            return "";
        } else if (button.equals("Lock")) {
            if (!store.toggleLock(part, carry.hand().get())) return "Store a sample or hold a supply first.";
        } else if (button.equals("Display") && store.drawer()) store.toggleDisplay(part);
        else if (button.equals("Readout") && store.drawer()) store.cycleReadout(part);
        else if (button.equals("Sort")) {
            if (partner != null) return joinedSort(carry) ? "Sorted both halves." : "Check access, filters and capacity in both trays.";
            if (!store.sort(TraySearch.order(order, carry.player().getLanguage()))) return "Unable to sort this tray safely.";
        } else if (button.equals("Matches")) return move(carry, true, true);
        else return "";
        Workshop.dirty(focus);
        if (button.equals("Display") && store.links().hidden(2)
                || button.equals("Readout") && (store.links().hidden(1) || store.links().hidden(32))) {
            return "Front saved. The Linking Tool still hides some labels.";
        }
        return "";
    }
}
