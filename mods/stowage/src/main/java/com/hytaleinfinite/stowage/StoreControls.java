package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/** Selection is per viewer. The chest or compartment on screen is the only manual deposit target. */
final class StoreControls {
    static final List<String> ACTIONS = List.of("Return", "Sort", "Matches", "Rename", "Face", "Flow",
        "Upgrade", "PackStore", "Pair", "Half", "Rotate", "Lock", "Display", "Timber", "Profile",
        "Order", "Reset", "Readout", "Front0", "Front1", "Front2", "Front3");

    private final Wall origin;
    private Wall.Route shown;
    private long[] revisions;
    private Direction face = Direction.NORTH;
    private String draft, query = "";
    private static final List<String> ORDERS = List.of("Name", "Source", "Count");
    private int order;
    private boolean clearQuery;
    private List<Integer> matches;
    private boolean other;
    Wall focus;
    int part;
    boolean open;

    StoreControls(Wall origin, int part) {
        this.origin = focus = origin;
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
        }
    }

    boolean current() {
        if (!focus.live() || shown == null || !shown.equals(origin.route())) return false;
        for (int i = 0; i < revisions.length; i++) {
            if (shown.members().get(i).store().revision() != revisions[i]) return false;
        }
        return true;
    }

    String shelf() {
        var store = focus.root;
        if (matches != null) return "Search   /   " + matches.size() + (matches.size() == 1 ? " slot" : " slots");
        if (store.drawer()) return "Front " + (part + 1) + (store.locked(part) ? "   /   locked" : "   /   open");
        if (store.partner() != null) return other ? "Other half" : "This half";
        return store.spec().family() == StoreKind.Family.TRUNK ? "Trunk" : store.spec().title();
    }

    private static boolean general(Cabinet store) { return !store.drawer() && !store.controller(); }

    int size(String language) {
        var store = focus.root;
        matches = null;
        if (!general(store) || !open || query.isBlank()) return store.spec().stacks();
        matches = new ArrayList<>();
        String find = query.strip().toLowerCase(Locale.ROOT).replace(' ', '_');
        for (short i = 0; i < store.slots(); i++) {
            var stack = store.items().getItemStack(i);
            if (ItemStack.isEmpty(stack)) continue;
            if (stack.getItemId().toLowerCase(Locale.ROOT).contains(find)
                    || Format.name(stack.getItem(), language).toLowerCase(Locale.ROOT).replace(' ', '_').contains(find)) {
                matches.add((int) i);
            }
        }
        return matches.size();
    }

    List<ItemStack> grid(int page) {
        var store = focus.root;
        if (matches != null) {
            var stacks = new ArrayList<ItemStack>(27);
            for (int i = 27 * page; i < 27 * (page + 1); i++) {
                stacks.add(i < matches.size() ? store.items().getItemStack(matches.get(i).shortValue()) : ItemStack.EMPTY);
            }
            return stacks;
        }
        int first = store.start(part) + 27 * page;
        var stacks = Cargo.grid(store.items(), first, 27);
        // Padding on the last page must not show the next compartment's inventory.
        for (int i = store.end(part) - first; i < 27; i++) stacks.set(i, ItemStack.EMPTY);
        return stacks;
    }

    void show(BlockScreen.View view) {
        var store = focus.root;
        boolean chest = store.spec().family() == StoreKind.Family.CHEST;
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
        if (clearQuery) {
            view.inputValue("#Find", "");
            clearQuery = false;
        }
        view.visible("#Readout", store.drawer());
        view.text("#ReadoutText", store.showAmount(part) ? store.showFill(part) ? "Count + fill" : "Count only"
            : store.showFill(part) ? "Fill only" : "No figures");
        view.visible("#Lock", store.drawer());
        view.visible("#Display", store.drawer());
        view.visible("#Upgrade", store.spec().family() != StoreKind.Family.DRAWER);
        view.visible("#PackStore", !store.controller());
        view.visible("#Sort", !store.controller());
        view.visible("#Matches", !store.controller());
        view.text("#PairText", store.partner() == null ? "Join chest" : "Split pair");
        view.text("#LockText", store.locked(part) ? "Unlock" : "Lock");
        view.text("#DisplayText", store.hidden(part) ? "Show icon" : "Hide icon");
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
        view.text("#Detail", !store.drawer() ? store.spec().title() : "Front " + (part + 1) + "   /   "
            + (sample == null ? "No sample" : sample.getItemId()));
        String gauge = "Hold tape to pack or a higher kit to upgrade.";
        if (store.controller()) gauge = "Port settings apply to this controller only.";
        view.visible("#Meter", store.drawer() && store.showFill(part));
        if (store.drawer()) {
            int count = store.count(part);
            long max = sample == null ? 0 : (long) store.spec().stacks() * sample.getItem().getMaxStack();
            gauge = max == 0 ? store.spec().stacks() + " stacks available"
                : (store.showAmount(part) ? Format.number(count) + " / " + Format.number(max) : "")
                + (store.showFill(part) ? "     " + (100L * count / max) + "% full" : "");
            for (int i = 0; i < 20; i++) {
                view.background("#Fill" + i, max > 0 && i * max < count * 20L ? "#5bc0b5" : "#493846");
            }
        }
        view.text("#Gauge", gauge);
    }

    void input(String field, String value) {
        if (!open) return;
        var clean = value.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        if (field.equals("Find")) query = clean.substring(0, Math.min(40, clean.length()));
        else draft = clean.substring(0, Math.min(28, clean.length()));
    }

    int deposit(ReturnTrip.Slot slot, int limit) {
        return Containers.move(slot.container(), slot.index(), new ItemPort() {
            @Override public int insert(ItemStack stack, boolean simulate) {
                if (!current()) return 0;
                int n = focus.root.put(part, stack, simulate);
                if (n > 0 && !simulate) Workshop.dirty(focus);
                return n;
            }
            @Override public boolean canExtract() { return false; }
            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
        }, limit);
    }

    int withdraw(int offset, int limit, Carry carry) {
        var store = focus.root;
        if (offset >= store.spec().stacks() || !current()) return 0;
        if (matches != null && offset >= matches.size()) return 0;
        int index = matches == null ? store.start(part) + offset : matches.get(offset);
        int n = store.withdraw(index, limit, carry.receiver());
        if (n > 0) Workshop.dirty(focus);
        return n;
    }

    String click(String button, Carry carry) {
        var store = focus.root;
        if (button.equals("Controls") || button.equals("Return")) {
            open = button.equals("Controls");
            draft = null;
            return "";
        }
        if (!current()) return "The store changed. Check the updated stock.";
        if (button.equals("Face")) {
            face = Direction.ALL[(face.ordinal() + 1) % Direction.ALL.length];
            return "Select a world face, then choose its port mode.";
        }
        if (button.equals("Flow")) store.cycle(face);
        else if (button.equals("Rename") && draft != null) store.rename(draft);
        else if (store.controller()) return "";
        else if (button.equals("Upgrade")) return Workshop.upgrade(origin, carry);
        else if (button.equals("PackStore")) return Workshop.pack(focus, carry);
        else if (button.equals("Rotate")) return Workshop.rotate(focus, carry);
        else if (button.equals("Timber")) return Workshop.style(focus, carry, 2);
        else if (button.equals("Profile")) return Workshop.style(focus, carry, 1);
        else if (button.equals("Order")) {
            order = (order + 1) % ORDERS.size();
            return "Press Sort to rearrange the entire tray by " + ORDERS.get(order).toLowerCase(Locale.ROOT) + ".";
        } else if (button.equals("Reset")) {
            query = "";
            clearQuery = true;
            return "";
        } else if (button.equals("Pair")) return Workshop.pair(origin);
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
            Comparator<ItemStack> byName = Comparator.comparing(s -> Format.name(s.getItem(), carry.player().getLanguage()),
                String.CASE_INSENSITIVE_ORDER);
            Comparator<ItemStack> comparator = switch (order) {
                case 1 -> Comparator.comparing(ItemStack::getItemId);
                case 2 -> Comparator.comparingInt(ItemStack::getQuantity).reversed().thenComparing(byName);
                default -> byName;
            };
            if (!store.sort(comparator)) return "Unable to sort this tray safely.";
        } else if (button.equals("Matches")) {
            int count = 0;
            for (short i = 0; i < carry.pockets().getCapacity(); i++) {
                var stack = carry.pockets().getItemStack(i);
                if (!Cargo.automatic(stack)) continue;
                int rank = store.priority(part, stack);
                if (rank != 0 && rank != 1) continue;
                count += deposit(new ReturnTrip.Slot(carry.pockets(), i), stack.getQuantity());
                refresh();
                if (focus.root != store) break;
            }
            return "Stored " + count + " matching supplies from ordinary storage.";
        } else return "";
        Workshop.dirty(focus);
        return "";
    }
}
