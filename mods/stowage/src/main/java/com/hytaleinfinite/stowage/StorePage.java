package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.stowage.ReturnTrip.Mode;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.pack;

/** A page owns no stock. Clicks refer to the last acknowledged server grids. */
public final class StorePage extends BlockScreen {
    static void navigation(View view, int page, int pages) {
        view.visible("#Back", page > 0);
        view.visible("#Next", page + 1 < pages);
    }

    /** Show a well only for a slot supplied by this pack, drawer or fitting. */
    static void row(View view, String grid, int maximum, List<ItemStack> stacks) {
        view.slots(grid, stacks);
        for (int i = 0; i < maximum; i++) view.visible(grid + "Well" + i, i < stacks.size());
    }

    private enum Tool { MOVE, LIST, PROTECT }
    private static final List<String> EDIT = List.of("Back", "Next", "Move", "ListMode", "Guard",
        "Less", "More", "Sixteen", "Max", "Clear", "Refill", "Lift",
        "BrowsePacks", "BrowseWorn", "BrowseHere", "BrowseCancel", "BrowseOpen");
    private static final List<String> ACTIONS = List.of("Back", "Next", "Bind", "Stow", "Restock",
        "Both", "Earlier", "Later", "Confirm", "Controls");
    private static final List<String> GRIDS = List.of("Cargo", "Pockets", "Belt", "List", "Sockets", "RigSockets", "RigSamples", "WildSockets", "ReelSlots", "WorkGrid", "ServiceBill");

    private final Wall wall;
    private final PlacedPack placed;
    private ReturnTrip.Slot root;
    private boolean browsing, selectedFromInventory;
    private ReturnTrip.Slot stashSource, wornShown;
    private ItemStack stashStack, wornShell;
    private int stashAmount;
    private ReturnTrip.Slot held;
    private final GearPanel gear = new GearPanel();
    private final PackLayout layout = new PackLayout();
    private final Supply supply = new Supply();
    private final WildsPanel wilds = new WildsPanel();
    private final ProcessingPanel work = new ProcessingPanel();
    private final ServicePanel services = new ServicePanel();
    private ItemStack shell, levelsShown;
    private long cargoRevision;
    private ReturnTrip.Slot selectedPack;
    private ReturnTrip.Slot selectedTag;
    private final StoreControls controls;
    private final SettingsPanel settings;
    private int page, pages, lines;
    private Tool tool = Tool.MOVE;
    private String notice = "";
    private ItemStack selected;
    private Mode mode;
    private ReturnTrip trip;
    private List<ItemStack> pockets = List.of(), belt = List.of();

    private StorePage(Carry carry, Vector3i block, Wall wall, PlacedPack placed) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage.ui");
        this.wall = wall;
        this.placed = placed;
        controls = wall == null ? null : new StoreControls(wall, Fronts.aimed(carry.player(), block, wall));
        settings = wall == null ? null : new SettingsPanel(wall, carry.player(), controls);
        root = held = placed != null ? placed.slot() : wall == null ? carry.pack() : null;
        if (held != null) shell = held.get();
        if (placed != null) cargoRevision = placed.cargoRevision();
    }

    public static StorePage open(PlayerRef player, Ref<ChunkStore> ref) {
        if (ref == null || !ref.isValid()) return null;
        World world = ref.getStore().getExternalData().getWorld();
        var pos = BlockEntities.position(ref, ref.getStore());
        var carry = Carry.of(world, player);
        if (pos == null || carry == null) return null;
        var placed = ref.getStore().getComponent(ref, PlacedPack.type);
        var wall = placed == null ? Wall.open(world, pack(pos.x, pos.y, pos.z), null, player.getUuid()) : null;
        if (placed != null ? Pack.read(placed.slot().get()) == null : wall == null || wall.root.channel()) return null;
        var page = new StorePage(carry, pos, wall, placed);
        return page.isThere() ? page : null;
    }

    public static StorePage carried(World world, PlayerRef player) {
        var carry = Carry.of(world, player);
        if (carry == null) return null;
        var target = carry.pack();
        if (target == null || Pack.read(target.get()) == null) return null;
        var p = carry.at();
        return new StorePage(carry, new Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)), null, null);
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null) return false;
        if (placed != null) {
            if (carry.at().distanceSquared(x + .5, y + .5, z + .5) > 36
                    || !placed.live(world, pack(x, y, z), null, playerRef.getUuid())) return false;
            if (held.get() != shell) {
                if (held != root || placed.cargoRevision() != cargoRevision) return false;
                shell = held.get();
            }
            cargoRevision = placed.cargoRevision();
            return shell != null;
        }
        if (held != null) return (selectedFromInventory ? carry.owns(root) : root.equals(carry.pack()))
            && held.get() == shell && shell != null;
        return carry.at().distanceSquared(x + .5, y + .5, z + .5) <= 36 && wall.live() && !wall.root.channel() && wall.clearLid();
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() {
        if (held != null) return java.util.stream.Stream.of(EDIT, PackLayout.BUTTONS, GearPanel.BUTTONS, WildsPanel.BUTTONS, ServicePanel.BUTTONS, ProcessingPanel.BUTTONS)
            .flatMap(List::stream).toList();
        return java.util.stream.Stream.of(ACTIONS, StoreControls.ACTIONS, SettingsPanel.BUTTONS, GearPanel.BUTTONS, ServicePanel.BUTTONS, ProcessingPanel.BUTTONS)
            .flatMap(List::stream).toList();
    }
    @Override protected List<String> textFields() {
        return wall == null ? List.of("RigName", "WildName", "ServiceField", "WorkFind", "LayoutFind") : List.of("Draft", "Find", "PresetName", "ServiceField", "WorkFind");
    }

    void cargoChanged(ReturnTrip.Slot slot, ItemStack before, ItemStack after) {
        if (held == null || !slot.equals(root) || root.get() != after) return;
        if (held == root) {
            if (shell == before) shell = after;
            return;
        }
        if (!held.follows(root, before)) return;
        var next = root.child(after, held.index());
        var oldBag = Pack.read(shell);
        var current = next == null ? null : Pack.read(next.get());
        if (current != null && oldBag != null && current.id().equals(oldBag.id())) {
            held = next;
            shell = next.get();
        }
    }

    private ServiceHost serviceHost() {
        if (!gear.open || held != root || !work.open && controls != null && !controls.current()) return null;
        return ServiceHost.open(Carry.of(world, playerRef), controls == null ? null : controls.focus, placed, pack(x, y, z), held);
    }

    @Override protected void input(String field, String value) {
        if (layout.open) {
            if ("LayoutFind".equals(field)) { layout.find(value); page = 0; notice = ""; }
            return;
        }
        if ("WorkFind".equals(field)) { work.input(value); return; }
        if (work.open) return;
        if ("ServiceField".equals(field)) { services.input(value); return; }
        if (services.open) return;
        if ("WildName".equals(field) && wilds.open) { wilds.draft = value.strip(); return; }
        if ("RigName".equals(field) && held != null && gear.open) {
            gear.draft = value.strip();
            return;
        }
        if (controls == null || gear.open) return;
        if ("PresetName".equals(field)) { settings.name(value); return; }
        if (settings.visible || controls.arranging) return;
        controls.input(field, value);
        if ("Find".equals(field)) {
            page = 0;
            settings.remember();
        }
    }
    @Override protected List<String> previewGrids() { return GRIDS; }

    private static String fit(String label, int limit) {
        return label.codePointCount(0, label.length()) > limit
            ? label.substring(0, label.offsetByCodePoints(0, limit - 1)) + "…" : label;
    }

    private String name(ItemStack stack) {
        return fit(TraySearch.name(stack, playerRef.getLanguage()), 21);
    }

    private String instruction() {
        if (settings != null && settings.visible) return "Preferences are personal. Imported slots apply to everyone using this tray.";
        if (held != null) return switch (tool) {
            case MOVE -> "Click to move a stack. Right-click for one. Click a fitting or a higher kit to install.";
            case LIST -> "Click a supply in either inventory to set its target. Click a list entry to adjust or clear it.";
            case PROTECT -> "Click a pack slot to toggle protection. A gold bar marks a protected slot.";
        };
        if (controls.arranging) return "Moves use ordinary supplies in pockets. Gold reserves, teal remembers and red skips sorting.";
        if (controls.open) return wall.root.drawer()
            ? "Select a front. Click for a stack or right-click for one. Lock the stored or held sample."
            : "Choose a face to configure automation. Type a label and press Name to save it.";
        if (wall.root.controller()) return "Hold the Return Tag, bind it here and choose Stow, Restock or Both to preview.";
        return wall.root.drawer() ? "Click to move a stack or right-click for one. Lock uses the drawer contents or held sample."
            : "Click to move a stack or right-click for one. Choose a pack action to preview.";
    }

    @Override protected void showLive(View view) {
        if (held == null || levelsShown == shell || world.getTick() % 6 != 0) return;
        var bag = Pack.read(shell);
        if (bag == null) return;
        PackGauges.draw(view, bag);
        levelsShown = shell;
        if (gear.open && gear.selected >= 0 && gear.selected < bag.sockets().getCapacity()) {
            var module = bag.sockets().getItemStack(gear.selected);
            if (PackUnit.role(Fitting.type(module))) {
                var rule = FittingRule.read(module);
                if (rule != null && rule.unit != null) view.text("#RigGauge", rule.unit.amount());
            }
        }
    }

    @Override protected void show(View view) {
        var carry = Carry.of(world, playerRef);
        if (carry == null) return;
        var currentPack = held == null ? carry.pack() : held;
        shell = currentPack == null ? null : currentPack.get();
        var bag = Pack.read(shell);
        boolean packView = held != null || wall.root.controller();
        if (held != null) {
            PackGauges.draw(view, bag);
            levelsShown = shell;
        }
        if (controls != null) controls.refresh();
        var store = controls == null ? null : controls.focus.root;
        boolean preferences = settings != null && settings.visible;
        boolean manage = controls != null && controls.open && !preferences && !gear.open;
        String packName = bag == null ? "No usable pack" : bag.name();
        boolean reveal = NetworkTool.reveals(carry.hand().get());
        String title = store == null ? packName : store.name().isBlank()
            ? (reveal ? store.spec().title() : store.displayTitle()) : store.name();
        view.text("#Title", fit(title, 23));
        view.text("#Summary", held != null ? Containers.stacks(bag.items()).size() + " / " + bag.items().getCapacity()
            + " slots used" : StowagePlugin.describe(wall, reveal));
        int size = layout.open ? layout.size(bag, shell, playerRef.getLanguage())
            : packView ? bag == null ? 0 : bag.items().getCapacity() : controls.size(playerRef.getLanguage(), !gear.open && !preferences);
        pages = Math.max(1, Math.ceilDiv(size, 27));
        page = Math.clamp(page, 0, pages - 1);
        navigation(view, page, pages);
        String shelf = packView ? packName : controls.shelf(reveal);
        view.text("#Shelf", shelf + (pages > 1 ? "    /    " + (page + 1) + " of " + pages : ""));
        view.slots("#Cargo", size == 0 ? Collections.nCopies(27, ItemStack.EMPTY)
            : layout.open ? layout.grid(bag, page) : packView ? StackSpace.display(bag.space(), bag.items(), page * 27) : controls.display(page));
        if (!packView) controls.marks(view, page);
        else layout.marks(view, bag, page);
        view.slots("#Pockets", pockets = Cargo.grid(carry.pockets(), 0, 36));
        view.slots("#Belt", belt = Cargo.grid(carry.bar(), 0, 9));
        view.visible("#Rig", (held != null || store.supportsGear() && !controls.arranging) && !gear.open && !preferences && !wilds.open && !layout.open && !browsing);
        view.visible("#ParentPack", held != root && !layout.open);
        view.visible("#BrowsePacks", held != null && held == root && placed == null && !gear.open && !wilds.open && !layout.open && !browsing);
        view.visible("#PackBrowser", browsing);
        view.visible("#RigPanel", gear.open && !services.open && !work.open);
        view.visible("#WorkPanel", work.open);
        view.visible("#ServicePanel", services.open);
        view.visible("#Edit", held != null && !gear.open && !wilds.open && !layout.open && !browsing);
        view.visible("#PackLayout", layout.open);
        view.visible("#WildPanel", wilds.open);
        view.visible("#Wilds", held != null && held == root && !browsing);
        view.visible("#Transfer", held == null && !manage && !preferences && !gear.open);
        boolean arranging = manage && controls.arranging;
        view.visible("#Manage", manage && !arranging);
        view.visible("#ArrangePanel", arranging);
        view.visible("#Settings", settings != null && !preferences && !gear.open);
        view.visible("#Preferences", preferences);
        view.visible("#ListRow", !preferences && !arranging && !gear.open && !wilds.open && !layout.open && !browsing);
        if (browsing) {
            wornShown = carry.worn();
            wornShell = wornShown == null ? null : wornShown.get();
            view.text("#SideTitle", "ALL PACKS");
            view.text("#Modules", fit(bag.modules(playerRef.getLanguage()), 38));
            view.text("#BrowseSupply", stashSource == null ? "No supply selected" : stashAmount + "   " + fit(name(stashStack),28));
            view.visible("#BrowseWorn", wornShell != null);
            view.visible("#BrowseHere", stashSource != null);
            view.visible("#BrowseCancel", stashSource != null);
            view.text("#Notice", notice.isBlank() ? "Only ordinary supplies move. Fittings, kits and sealed stock stay with you." : notice);
            return;
        }
        if (layout.open) {
            layout.show(view, bag);
            view.text("#Notice", notice.isBlank() ? "Click cargo to select. Gold protects, teal remembers and red skips sorting." : notice);
            return;
        }
        if (wilds.open) {
            wilds.show(view, carry, bag, placed != null);
            view.text("#Notice", notice);
            return;
        }
        if (work.open) {
            work.show(view, serviceHost());
            view.text("#Notice", notice.isBlank() ? work.help() : notice);
            return;
        }
        if (services.open) {
            services.show(view, serviceHost());
            view.text("#Notice", notice);
            return;
        }
        if (gear.open) {
            var sockets = held == null ? store.gear() : bag.sockets();
            gear.show(view, sockets, held != null, playerRef.getLanguage());
            supply.show(view, held == root && Fitting.type(sockets.getItemStack(gear.selected)) == Fitting.SUPPLY
                ? serviceHost() : null, gear.selected);
            ReelPanel.show(view,playerRef,held == null ? store.id() : bag.id(),sockets.getItemStack(gear.selected),held == root);
            services.button(view, sockets, gear.selected, held == root);
            view.visible("#WorkOpen", held == root && WorkOrder.role(Fitting.type(sockets.getItemStack(gear.selected))));
            gear.canvas(view, held != null && placed == null);
            String help = held == null ? "Click a fitting in your inventory to install. Right-click a socket to remove."
                : ItemStack.isEmpty(sockets.getItemStack(gear.selected))
                    ? "Click a fitting to install it. To remove one, choose Back and click its socket."
                    : "Choose a socket, then click an item to copy a filter sample.";
            view.text("#Notice", notice.isBlank() ? help : notice);
            return;
        }
        if (arranging) {
            view.text("#SideTitle", "Tray options");
            view.text("#Modules", store.drawer() ? "Front " + (controls.part + 1) : "Changes apply to this tray");
            controls.showSlots(view, carry);
            view.text("#Notice", notice.isBlank() ? instruction() : notice);
            return;
        }
        if (preferences) {
            settings.show(view, carry);
            view.text("#Notice", notice.isBlank() ? instruction() : notice);
            return;
        }
        view.text("#SideTitle", manage ? "Store controls" : held == null ? packName + "   /   Packing list" : "Packing list   /   " + switch (tool) {
            case MOVE -> "Move";
            case LIST -> "Set list";
            case PROTECT -> "Protect";
        });
        view.text("#Modules", manage ? store.drawer() ? "Front samples   /   click an icon to select" : store.controller() ? "Automation ports on this controller" : "Search by name, source or item ID"
            : bag == null ? "Carry a pack to use a fitting" : bag.modules(playerRef.getLanguage()));
        if (manage) {
            var samples = new java.util.ArrayList<ItemStack>();
            if (store.drawer()) {
                for (int i = 0; i < store.spec().compartments(); i++) {
                    var sample = store.sample(i);
                    samples.add(sample == null ? ItemStack.EMPTY : sample);
                }
            }
            row(view, "#List", 9, samples);
            controls.show(view, reveal);
        } else row(view, "#List", 9, bag == null ? Collections.nCopies(9, ItemStack.EMPTY) : Cargo.grid(bag.targets(), 0, 9));
        if (held != null) {
            row(view, "#Sockets", 7, Cargo.grid(bag.sockets(), 0, bag.sockets().getCapacity()));
            view.visible("#Lift", placed != null && held == root);
            view.visible("#KitHint", placed == null || held != root);
            view.visible("#Amounts", selected != null);
            view.text("#Selection", selected == null ? "Choose Set list, then click a supply"
                : name(selected) + "   /   " + Cargo.count(bag.targets(), selected) + " wanted");
        } else if (!manage) {
            view.text("#BindText", wall.root.controller() ? "Bind held Return Tag here" : wall.root.drawer()
                ? store.locked(controls.part) ? "Unlock sample" : "Lock sample" : "Store matching stacks");
            showTrip(view);
        }
        view.text("#Notice", notice.isBlank() ? instruction() : notice);
    }

    private void showTrip(View view) {
        var rows = trip == null ? List.<ReturnTrip.Line>of() : trip.lines();
        lines = Math.clamp(lines, 0, Math.max(0, (rows.size() - 1) / 5));
        String title = trip == null ? "Choose an action to preview" : mode + "   /   " + trip.stowed()
            + " in   /   " + trip.supplied() + " out" + (rows.size() > 5 ? "    " + (lines+1) + "/" + Math.ceilDiv(rows.size(), 5) : "");
        view.visible("#Earlier", lines > 0);
        view.visible("#Later", (lines + 1) * 5 < rows.size());
        view.visible("#Confirm", trip != null && trip.problem().isEmpty() && (trip.stowed() > 0 || trip.supplied() > 0));
        view.text("#Preview", title);
        for (int i = 0; i < 5; i++) {
            int index = lines * 5 + i;
            String line = "";
            if (index < rows.size()) {
                var row = rows.get(index);
                line = name(row.sample()) + (row.stowed() > 0 ? "   ↓ " + row.stowed() : "")
                    + (row.supplied() > 0 ? "   ↑ " + row.supplied() : "")
                    + (row.left() > 0 ? "   " + row.left() + " " + row.reason() : "");
            }
            view.text("#Line" + i, line);
        }
        view.text("#Result", trip == null ? "" : !trip.current() ? "Stock changed. Preview again."
            : trip.unavailable() > 0 ? trip.unavailable() + " unavailable sides"
            : trip.stowed() + trip.supplied() == 0 ? "Nothing to move" : "Review quantities before confirming");
    }

    @Override protected void previewClick(String grid, int index, boolean right) {
        if (settings != null && settings.visible) return;
        var carry = Carry.of(world, playerRef);
        if (carry == null || !stillViewing()) return;
        int limit = right ? 1 : Integer.MAX_VALUE;
        notice = "";
        if (index < 0) return;
        if (layout.open) {
            var bag = Pack.read(shell);
            if (bag == null || !layout.current(shell)) {
                layout.selected = -1;
                notice = "Pack changed. Select the slot again.";
                return;
            }
            if ("Cargo".equals(grid) && index < 27) {
                layout.selected = layout.slot(bag, page * 27 + index);
                if (layout.selected < 0) notice = "Choose a slot shown in the search.";
                else if (right) unload(carry, false, (short)layout.selected, 1);
            }
            return;
        }
        // A recipe, another page or a pickup can replace a sample between the last redraw and this click.
        if ("Belt".equals(grid) || "Pockets".equals(grid)) {
            boolean hot = "Belt".equals(grid);
            var shown = hot ? belt : pockets;
            var source = hot ? carry.bar() : carry.pockets();
            if (index >= shown.size() || index >= source.getCapacity() || ItemStack.isEmpty(shown.get(index))) return;
            if (source.getItemStack((short) index) != shown.get(index)) {
                notice = "Your inventory changed. Select the item again.";
                return;
            }
            var slot = new ReturnTrip.Slot(source,(short)index);
            if (browsing || right && held != null && held == root && placed == null && tool == Tool.MOVE
                    && !gear.open && !wilds.open && Pack.isPack(slot.get())) {
                var stack = slot.get();
                if (Pack.isPack(stack)) browse(carry,slot,stack,right);
                else if (TrunkStash.trunk(stack) && stashSource != null) {
                    int n = carry.stash(stashSource,stashStack,slot,stack,stashAmount);
                    notice = n == 0 ? "Trunk changed, full or filtered. Nothing stashed."
                        : "Stashed " + n + " of " + stashAmount + " in the Travel Trunk.";
                    cancelStash();
                } else if (Cargo.automatic(stack)) {
                    stashSource = slot;
                    stashStack = stack;
                    stashAmount = right ? 1 : stack.getQuantity();
                    notice = "Choose a pack or Travel Trunk in your inventory, or the pack on display.";
                } else notice = "Choose an ordinary supply.";
                return;
            }
        }
        if (browsing) return;
        if (work.open) {
            var host = serviceHost();
            if (grid.equals("WorkGrid")) notice = work.cell(host, index, right);
            else if ("Cargo".equals(grid) && index < 27 && host != null && (controls == null || controls.current())) {
                int slot = page * 27 + index;
                notice = work.pick(host, host.usable((short) (held == null ? controls.slot(slot) : slot)), right);
            } else if ("Pockets".equals(grid) && index < pockets.size()) notice = work.pick(host, pockets.get(index), right);
            else if ("Belt".equals(grid) && index < belt.size()) notice = work.pick(host, belt.get(index), right);
            if (held != null) shell = held.get();
            return;
        }
        if (services.open) {
            if ("ServiceBill".equals(grid)) notice = services.inspect(serviceHost(),index,right);
            else if ("Cargo".equals(grid) && index < 27 && (controls == null || controls.current())) {
                int slot = page * 27 + index;
                notice = services.select(held == null ? controls.slot(slot) : slot, right);
            }
            return;
        }
        if (wilds.open) {
            if (grid.equals("WildSockets")) {
                notice = wilds.toggle(held, shell, Pack.read(shell), index, playerRef.getLanguage());
                shell = held.get();
            }
            return;
        }
        if (grid.equals("WildSockets")) return;
        if (gear.open && held == root && (grid.equals("ReelSlots") || grid.equals("Cargo"))) {
            var host = serviceHost();
            if (host != null && Fitting.type(host.module(gear.selected)) == Fitting.SUPPLY) {
                if (!grid.equals("Cargo") || index >= 27 || controls != null && !controls.current()) return;
                int slot = page * 27 + index;
                notice = supply.handle(host,gear.selected,grid,held == null ? controls.slot(slot) : slot);
                if (held != null) shell = held.get();
                return;
            }
            if (host != null && Fitting.type(host.module(gear.selected)) == Fitting.PLAYER) {
                int slot = grid.equals("Cargo") ? page * 27 + index : index;
                if (grid.equals("Cargo")) {
                    if (index >= 27) return;
                    if (held == null) slot = controls.slot(slot);
                }
                notice = ReelPanel.handle(host,gear.selected,held == null ? controls.focus : null,placed,held,grid,slot,right);
                if (held != null) shell = held.get();
                return;
            }
        }
        if (grid.equals("ReelSlots")) return;
        if (gear.open && held == null) {
            storeGearClick(carry, grid, index, right);
            return;
        }
        if (gear.open) {
            var bag = Pack.read(shell);
            if (bag == null) return;
            if ("RigSockets".equals(grid)) {
                notice = gear.select(bag.sockets(), index);
                return;
            }
            if ("RigSamples".equals(grid)) {
                var module = bag.sockets().getItemStack(gear.selected);
                boolean aim = right && Fitting.type(module) == Fitting.REFILL && Fitting.REFILL.advanced(module);
                configure(bag, aim ? "RefillSlot" : grid, null, index);
                return;
            }
            ItemStack item;
            if ("Cargo".equals(grid) && index < 27 && page * 27 + index < bag.items().getCapacity()) {
                short source = (short) (page * 27 + index);
                var role = Fitting.type(bag.sockets().getItemStack(gear.selected));
                if (PackUnit.role(role)) {
                    var unit = PackUnit.of(bag, role);
                    if (unit == null) notice = "Enable this fitting first.";
                    else if (right) {
                        if (bag.protectedSlot(source)) { notice = "Unprotect the slot first."; return; }
                        unit.slot = source;
                        if (unit.save(bag)) save(bag, "Service slot " + (source + 1) + " selected.");
                    }
                    else if (unit.service(bag, source, false)) save(bag, unit.amount());
                    else notice = "Select one compatible item in an unprotected cargo slot.";
                    return;
                }
                if (right && placed == null && held == root && role == Fitting.TOOL) {
                    notice = PackShortcuts.swap(carry, held, shell, bag, source);
                    shell = held.get();
                    return;
                }
                item = bag.items().getItemStack(source);
            } else if ("Pockets".equals(grid) && index < pockets.size()) item = pockets.get(index);
            else if ("Belt".equals(grid) && index < belt.size()) item = belt.get(index);
            else return;
            if (!"Cargo".equals(grid) && Fitting.type(item) != null) {
                var from = new ReturnTrip.Slot("Belt".equals(grid) ? carry.bar() : carry.pockets(), (short) index);
                if (from.get() != item || !Pack.fitting(item) || carry.load(held, from, 1, false, null, this::isThere) != 1) {
                    notice = "Check available sockets, cargo space and compatibility.";
                } else {
                    shell = held.get();
                    notice = "Fitting installed.";
                }
            } else if (!ItemStack.isEmpty(item)) {
                var role = Fitting.type(bag.sockets().getItemStack(gear.selected));
                if (!"Cargo".equals(grid) && PackUnit.role(role)) {
                    var unit = PackUnit.of(bag, role);
                    var source = new ReturnTrip.Slot("Belt".equals(grid) ? carry.bar() : carry.pockets(), (short) index);
                    if (unit == null) notice = "Enable this fitting first.";
                    else if (unit.direct(carry, held, shell, bag, source, item, this::isThere)) {
                        shell = held.get();
                        notice = unit.amount();
                    } else notice = "Check the item, available space and permission.";
                } else configure(bag, "Sample", item, index);
            }
            return;
        }
        if (held == null && wall.root.controller()) return;
        if (held == null && !controls.current()) { notice = "The store changed. Check the updated stacks."; return; }
        if (controls != null && controls.arranging) {
            if ("Cargo".equals(grid) && index >= 0 && index < 27) notice = controls.select(page * 27 + index);
            return;
        }
        trip = null;
        var bag = Pack.read(shell);
        if (controls != null && controls.open && grid.equals("List") && index < 4 && wall.root.drawer()) {
            notice = controls.click("Front" + index, carry);
            page = 0;
            return;
        }
        if ("Pockets".equals(grid) || "Belt".equals(grid)) {
            boolean hot = "Belt".equals(grid);
            var source = new ReturnTrip.Slot(hot ? carry.bar() : carry.pockets(), (short) index);
            if (held == null) {
                var receipt = new Disposal.Receipt();
                int n = controls.deposit(source, limit, receipt);
                notice = n > 0 ? receipt.message(n, "Stored ") : "No room or incompatible item.";
            } else if (tool == Tool.LIST) setTarget(bag, source.get(), source.get().getQuantity());
            else if (tool == Tool.MOVE && !held.equals(source) && !root.equals(source)) {
                if (placed != null && held == root && Pack.isKit(source.get().getItemId())) {
                    notice = "Lift the pack before upgrading it.";
                    return;
                }
                var receipt = new Disposal.Receipt();
                int n = carry.load(held, source, limit, false, receipt, this::isThere);
                if (n > 0) shell = held.get();
                notice = n > 0 ? receipt.message(n, "Packed ") : "No room, incompatible fitting or unsafe cargo.";
            }
        } else if ("Cargo".equals(grid) && index < 27) {
            short i = (short) (page * 27 + index);
            if (held == null) {
                int n = controls.withdraw(i, limit, carry);
                notice = n > 0 ? "Withdrew " + n : "Nothing moved. Check your inventory space.";
            } else if (i < bag.items().getCapacity()) {
                var stack = bag.items().getItemStack(i);
                if (tool == Tool.PROTECT) {
                    boolean protectedNow = bag.protect(i);
                    save(bag, protectedNow ? "Slot protected." : "Slot available.");
                } else if (!ItemStack.isEmpty(stack)) {
                    if (tool == Tool.LIST) setTarget(bag, stack, stack.getQuantity());
                    else if (right && Pack.isPack(stack)) {
                        var child = held.child(shell, i);
                        if (child != null) changePack(child);
                    } else unload(carry, false, i, limit);
                }
            }
        } else if (held != null && grid.equals("Sockets") && index < bag.sockets().getCapacity()) {
            unload(carry, true, (short) index, 1);
        } else if (held != null && grid.equals("List") && index < 9) {
            var target = bag.targets().getItemStack((short) index);
            if (!ItemStack.isEmpty(target)) {
                selected = target;
                tool = Tool.LIST;
                if (right) setTarget(bag, target, 0);
            }
        }
    }

    private void storeGearClick(Carry carry, String grid, int index, boolean right) {
        if (!controls.current()) { notice = "The store changed. Check its fittings again."; return; }
        var focus = controls.focus;
        if (!focus.root.supportsGear()) return;
        if (grid.equals("RigSockets")) {
            if (index >= focus.root.spec().sockets()) return;
            if (right) notice = StoreGear.remove(focus, carry, (short) index)
                ? "Fitting returned." : WorkOrder.busy(focus.root.gear().getItemStack((short)index))
                    ? "Stop the current order first." : "Check inventory space and the fitting contents.";
            else notice = gear.select(focus.root.gear(), index);
            return;
        }
        if (grid.equals("RigSamples")) { notice = StoreGear.edit(focus, gear, grid, null, index); return; }
        ItemStack sample;
        if (grid.equals("Pockets") || grid.equals("Belt")) {
            boolean hot = grid.equals("Belt");
            var shown = hot ? belt : pockets;
            if (index >= shown.size()) return;
            var slot = new ReturnTrip.Slot(hot ? carry.bar() : carry.pockets(), (short) index);
            sample = shown.get(index);
            if (ItemStack.isEmpty(sample) || slot.get() != sample) return;
            if (Fitting.type(sample) != null) {
                notice = StoreGear.install(focus, carry, slot) ? "Fitting installed." : "Check socket compatibility and space.";
                return;
            }
        } else if (grid.equals("Cargo") && index < 27) {
            var tray = focus.root.gear();
            int slot = controls.slot(page * 27 + index);
            if (slot < 0) return;
            if (gear.selected >= 0 && gear.selected < tray.getCapacity()
                    && Fitting.type(tray.getItemStack(gear.selected)) == Fitting.COMPRESSION) {
                long before = focus.root.revision();
                notice = focus.root.compress(slot);
                if (focus.root.revision() != before) Workshop.dirty(focus);
                return;
            }
            if (focus.root.linked(slot) != null) {
                sample = focus.root.visible(slot);
                if (!ItemStack.isEmpty(sample)) notice = StoreGear.edit(focus, gear, "Sample", sample.withQuantity(1), index);
                return;
            }
            var displayed = controls.grid(page);
            if (index >= displayed.size()) return;
            sample = displayed.get(index);
        } else return;
        if (!ItemStack.isEmpty(sample)) notice = StoreGear.edit(focus, gear, "Sample", sample, index);
    }

    private void configure(Pack bag, String command, ItemStack sample, int index) {
        notice = gear.operate(bag.sockets(), command, bag.items(), bag::protectedSlot, bag.space());
        if (notice == null) notice = gear.edit(bag.sockets(), command, sample, index, bag.removable(gear.selected));
        if (gear.changed()) save(bag, notice);
    }

    private void organise(String action) {
        if (!layout.open) {
            if ("Organise".equals(action)) { layout.open = true; layout.clear(); }
            return;
        }
        if ("LayoutBack".equals(action)) {
            if (layout.selected >= 0) page = layout.selected / 27;
            layout.open = false;
            return;
        }
        if ("Back".equals(action) || "Next".equals(action)) {
            layout.selected = -1;
            page = Math.clamp(page + ("Back".equals(action) ? -1 : 1), 0, pages-1);
            return;
        }
        if ("LayoutClear".equals(action)) { layout.clear(); page = 0; return; }
        if ("LayoutOrder".equals(action)) { layout.order = (layout.order + 1) % StorePreset.SORTS.size(); return; }
        var bag = Pack.read(shell);
        if (bag == null || !layout.current(shell)) {
            layout.selected = -1;
            notice = "Pack changed. Select the slot again.";
            return;
        }
        if ("LayoutSort".equals(action)) {
            layout.selected = -1;
            if (bag.sort(TraySearch.order(layout.order, playerRef.getLanguage())))
                save(bag, "Pack sorted. Fixed slots kept their positions.");
            else notice = "Unable to sort safely. Check for excess stock.";
            return;
        }
        int slot = layout.selected;
        if (slot < 0 || slot >= bag.items().getCapacity()) { notice = "Choose a cargo slot first."; return; }
        var carry = Carry.of(world, playerRef);
        if (carry == null) return;
        switch (action) {
            case "LayoutExclude" -> save(bag, bag.plan("Exclude", slot, null));
            case "LayoutMemory" -> save(bag, bag.plan("Remember", slot, carry.hand().get()));
            case "LayoutProtect" -> save(bag, bag.protect(slot) ? "Slot protected." : "Slot available.");
            case "LayoutOne", "LayoutTake" -> unload(carry, false, (short)slot, action.equals("LayoutOne") ? 1 : Integer.MAX_VALUE);
        }
    }

    private void cancelStash() {
        stashSource = null;
        stashStack = null;
        stashAmount = 0;
    }

    private void browse(Carry carry, ReturnTrip.Slot next, ItemStack expected, boolean direct) {
        if (!carry.owns(next) || next.get() != expected || next.parent() != null) {
            notice = "That pack moved. Select it again.";
            cancelStash();
            return;
        }
        if (Channels.bound(expected) || Pack.read(expected) == null) {
            notice = "Use a linked pack in hand. Sealed or unreadable cargo stays untouched.";
            cancelStash();
            return;
        }
        if (stashSource != null) {
            int wanted = stashAmount;
            int n = carry.stash(stashSource,stashStack,next,expected,wanted);
            cancelStash();
            notice = n == 0 ? "No room, item changed or filter refused. Nothing stashed."
                : "Stashed " + n + " of " + wanted + ".";
            return;
        }
        root = next;
        selectedFromInventory = true;
        changePack(next);
        browsing = !direct;
        notice = direct ? "Opened this pack from your inventory." : "Previewing this pack. Select supplies to stash.";
    }

    private void changePack(ReturnTrip.Slot next) {
        held = next;
        shell = next.get();
        tool = Tool.MOVE;
        page = 0;
        selected = null;
        gear.open = false;
        notice = held == root ? "Back in the outer pack." : "Editing an inner pack. Outer pack returns to its parent.";
    }

    private void unload(Carry carry, boolean fitting, short index, int limit) {
        if (fitting) {
            var bag = Pack.read(held.get());
            if (bag == null || index < 0 || index >= bag.sockets().getCapacity()) return;
            if (WorkOrder.busy(bag.sockets().getItemStack(index))) {
                notice = "Stop the current order first.";
                return;
            }
        }
        int n = carry.unload(held, fitting, index, limit);
        if (n > 0) shell = held.get();
        notice = n > 0 ? "Recovered " + n : "No space or nothing selected.";
    }

    private void save(Pack bag, String success) {
        var next = bag.write(shell);
        if (held.replace(shell, next)) {
            shell = held.get();
            notice = success;
        } else notice = "Unable to save safely. No changes made.";
    }

    private void setTarget(Pack bag, ItemStack item, int quantity) {
        quantity = Math.clamp(quantity, 0, item.getItem().getMaxStack());
        if (!bag.target(item, quantity)) { notice = "Choose a supply with room on the list. Equipment stays with you."; return; }
        selected = quantity == 0 ? null : item;
        save(bag, quantity == 0 ? "Removed from list." : name(item) + " target saved.");
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !buttons().contains(button)) return;
        notice = "";
        if ("BrowsePacks".equals(button)) {
            if (held != null && held == root && placed == null && !gear.open && !wilds.open && !layout.open) {
                browsing = true;
                cancelStash();
            }
            return;
        }
        if (browsing) {
            var carry = Carry.of(world, playerRef);
            if (carry == null) return;
            switch (button) {
                case "BrowseHere" -> { if (stashSource != null) browse(carry,root,shell,false); }
                case "BrowseWorn" -> { if (wornShown != null) browse(carry,wornShown,wornShell,false); }
                case "BrowseCancel" -> cancelStash();
                case "BrowseOpen" -> { browsing = false; cancelStash(); }
                case "Back" -> page = Math.max(0,page-1);
                case "Next" -> page = Math.min(pages-1,page+1);
            }
            return;
        }
        if (layout.open || PackLayout.BUTTONS.contains(button)) {
            if (held != null && !gear.open && !wilds.open) organise(button);
            return;
        }
        if (work.open || ProcessingPanel.BUTTONS.contains(button)) {
            if (!gear.open || held != root || services.open) return;
            if (work.open && "Back".equals(button)) page = Math.max(0, page - 1);
            else if (work.open && "Next".equals(button)) page = Math.min(pages - 1, page + 1);
            else {
                notice = work.click(serviceHost(), gear.selected, button);
                if (held != null) shell = held.get();
            }
            return;
        }
        if (button.startsWith("Supply")) {
            if (!gear.open || held != root || services.open) return;
            notice = supply.handle(serviceHost(),gear.selected,button,-1);
            if (held != null) shell = held.get();
            return;
        }
        if (button.startsWith("Reel")) {
            if (!gear.open || held != root || services.open) return;
            notice = ReelPanel.handle(serviceHost(),gear.selected,held == null ? controls.focus : null,placed,held,button,-1,false);
            if (held != null) shell = held.get();
            return;
        }
        if (services.open || ServicePanel.BUTTONS.contains(button)) {
            if (!gear.open || held != root) return;
            if (services.open && "Back".equals(button)) page = Math.max(0, page - 1);
            else if (services.open && "Next".equals(button)) page = Math.min(pages - 1, page + 1);
            else {
                notice = services.click(serviceHost(), gear.selected, button);
                if (held != null) shell = held.get();
            }
            return;
        }
        if (wilds.open || WildsPanel.BUTTONS.contains(button)) {
            if (held != null && held == root && !gear.open) {
                notice = wilds.click(Carry.of(world, playerRef), placed, pack(x, y, z), held, shell, button);
                shell = held.get();
                selected = null;
            }
            return;
        }
        if (held == null && (gear.open || GearPanel.BUTTONS.contains(button))) {
            if (settings.visible || !controls.focus.root.supportsGear() || controls.arranging) return;
            if ("RigExit".equals(button)) { gear.open = false; return; }
            if (!controls.current()) { notice = "Check the updated store."; return; }
            if (!gear.open) {
                if ("Rig".equals(button)) { gear.enter(""); trip = null; }
            } else if ("Back".equals(button)) page = Math.max(0, page - 1);
            else if ("Next".equals(button)) page = Math.min(pages - 1, page + 1);
            else notice = StoreGear.edit(controls.focus, gear, button, null, -1);
            return;
        }
        if (settings != null && SettingsPanel.BUTTONS.contains(button)) {
            if ("Settings".equals(button) ? settings.visible : !settings.visible) return;
            trip = null;
            notice = settings.click(button, Carry.of(world, playerRef));
            return;
        }
        if (settings != null && settings.visible) return;
        if ("Back".equals(button)) { page = Math.max(0, page - 1); return; }
        if ("Next".equals(button)) { page = Math.min(pages - 1, page + 1); return; }
        if (held != null) {
            if ("ParentPack".equals(button) && held != root) { changePack(root); return; }
            if ("Rig".equals(button) && !gear.open) {
                var bag = Pack.read(shell);
                gear.enter(bag.label());
                gear.swatch = bag.shade();
                gear.trim = bag.trim();
                return;
            }
            if (gear.open) {
                if ("RigExit".equals(button)) { gear.open = false; return; }
                var bag = Pack.read(shell);
                if (placed == null && ("RigDye".equals(button) || "RigTrim".equals(button))) {
                    if ("RigDye".equals(button)) gear.swatch = PackCanvas.next(gear.swatch);
                    else gear.trim = PackCanvas.next(gear.trim);
                    notice = PackCanvas.quote(bag, gear.swatch, gear.trim);
                } else if ("RigApply".equals(button) && placed == null) {
                    notice = PackCanvas.paint(Carry.of(world, playerRef), held, shell, gear.swatch, gear.trim);
                    shell = held.get();
                } else if ("RigSave".equals(button)) {
                    if (bag.rename(gear.draft)) save(bag, "Pack name saved.");
                    else notice = "Choose a name of up to 32 characters.";
                } else configure(bag, button, null, -1);
                return;
            }
            if (GearPanel.BUTTONS.contains(button)) return;
            switch (button) {
                case "Move" -> tool = Tool.MOVE;
                case "ListMode" -> tool = Tool.LIST;
                case "Guard" -> tool = Tool.PROTECT;
                case "Lift" -> {
                    var carry = Carry.of(world, playerRef);
                    if (placed == null || carry == null || held != root) return;
                    if (placed.lift(carry, pack(x, y, z), shell)) close();
                    else notice = "Fold the bedroll and check pack limit, inventory space and permission.";
                }
                case "Refill" -> {
                    var carry = Carry.of(world, playerRef);
                    if (carry == null) return;
                    int n = 0;
                    for (short i = 0; i < belt.size() && held.get() == shell; i++) {
                        int took = carry.refill(held, i, belt.get(i));
                        if (took > 0) shell = held.get();
                        n += took;
                    }
                    notice = n > 0 ? "Refilled " + n + " supplies." : "Fit Refill and keep matching supplies in your pack.";
                }
                default -> {
                    if (selected == null) { notice = "Select a list entry first."; return; }
                    var bag = Pack.read(shell);
                    int amount = Cargo.count(bag.targets(), selected);
                    setTarget(bag, selected, switch (button) {
                        case "Less" -> amount - 1;
                        case "More" -> amount + 1;
                        case "Sixteen" -> 16;
                        case "Max" -> selected.getItem().getMaxStack();
                        default -> 0;
                    });
                }
            }
            return;
        }
        var carry = Carry.of(world, playerRef);
        if (carry == null) return;
        if (button.equals("Controls") || controls.open) {
            if (controls.open && !StoreControls.ACTIONS.contains(button)) return;
            trip = null;
            notice = controls.click(button, carry);
            if ("Controls".equals(button) || "Return".equals(button) || "Reset".equals(button)) settings.remember();
            if (button.startsWith("Front") || button.equals("Half")) page = 0;
            return;
        }
        switch (button) {
            case "Bind" -> {
                trip = null;
                if (wall.root.controller()) {
                    notice = ReturnTrip.bind(world, wall.pos, playerRef.getUuid(), carry.hand())
                        ? "Tag bound. Choose a transfer to preview." : "Hold a Return Tag first.";
                } else notice = controls.click(wall.root.drawer() ? "Lock" : "Matches", carry);
            }
            case "Stow", "Restock", "Both" -> preview(carry, Mode.valueOf(button.toUpperCase(java.util.Locale.ROOT)));
            case "Earlier" -> lines--;
            case "Later" -> lines++;
            case "Confirm" -> confirm(carry);
        }
    }

    private void preview(Carry carry, Mode choice) {
        mode = choice;
        lines = 0;
        selectedPack = carry.pack();
        selectedTag = wall.root.controller() ? carry.hand() : null;
        trip = ReturnTrip.local(carry, wall.pos, selectedPack, selectedTag, choice);
        notice = trip == null ? "Store unavailable." : !trip.problem().isEmpty() ? trip.problem()
            : "Preview only. Down goes to the store, up goes into your pack.";
    }

    private void confirm(Carry carry) {
        if (trip == null || !trip.problem().isEmpty()) { notice = "Choose a valid preview first."; return; }
        if (!Objects.equals(selectedPack, carry.pack()) || selectedTag != null && !selectedTag.equals(carry.hand()) || !trip.current()) {
            preview(carry, mode);
            notice = "Things changed. No transfer made. Review the refreshed preview.";
            return;
        }
        if (trip.confirm()) {
            long in = trip.stowed(), out = trip.supplied();
            preview(carry, mode);
            notice = "Stored " + in + " and collected " + out + ". Showing what remains.";
        } else notice = "Nothing moved. Check the preview.";
    }
}
