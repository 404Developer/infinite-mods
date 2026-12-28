package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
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
    private enum Tool { MOVE, LIST, PROTECT }
    private static final List<String> EDIT = List.of("Back", "Next", "Move", "ListMode", "Guard",
        "Less", "More", "Sixteen", "Max", "Clear");
    private static final List<String> ACTIONS = List.of("Back", "Next", "Bind", "Stow", "Restock",
        "Both", "Earlier", "Later", "Confirm");
    private static final List<String> GRIDS = List.of("Cargo", "Pockets", "Belt", "List", "Sockets");

    private final Wall wall;
    private final ReturnTrip.Slot held;
    private ItemStack shell;
    private ReturnTrip.Slot selectedPack;
    private ReturnTrip.Slot selectedTag;
    private long revision;
    private int page, lines;
    private Tool tool = Tool.MOVE;
    private String notice = "";
    private ItemStack selected;
    private Mode mode;
    private ReturnTrip trip;
    private List<ItemStack> pockets = List.of(), belt = List.of();

    private StorePage(Carry carry, Vector3i block, Wall wall) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage.ui");
        this.wall = wall;
        held = wall == null ? carry.hand() : null;
        if (held != null) shell = held.get();
    }

    public static StorePage open(PlayerRef player, Ref<ChunkStore> ref) {
        if (ref == null || !ref.isValid()) return null;
        World world = ref.getStore().getExternalData().getWorld();
        var pos = BlockEntities.position(ref, ref.getStore());
        var carry = Carry.of(world, player);
        if (pos == null || carry == null) return null;
        var wall = Wall.open(world, pack(pos.x, pos.y, pos.z), null, player.getUuid());
        if (wall == null) return null;
        var page = new StorePage(carry, pos, wall);
        return page.isThere() ? page : null;
    }

    public static StorePage carried(World world, PlayerRef player) {
        var carry = Carry.of(world, player);
        if (carry == null || Pack.read(carry.hand().get()) == null) return null;
        var p = carry.at();
        return new StorePage(carry, new Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)), null);
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null) return false;
        if (held != null) return held.equals(carry.hand()) && held.get() == shell;
        return carry.at().distanceSquared(x + .5, y + .5, z + .5) <= 36 && wall.live();
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() { return held == null ? ACTIONS : EDIT; }
    @Override protected List<String> previewGrids() { return GRIDS; }

    private String name(ItemStack stack) {
        String label = Format.name(stack.getItem(), playerRef.getLanguage());
        return label.length() > 21 ? label.substring(0, 20) + "…" : label;
    }

    private String instruction() {
        if (held != null) return switch (tool) {
            case MOVE -> "Click to move a stack. Right-click for one. Click a fitting or an Iron Kit to install.";
            case LIST -> "Click a supply in either inventory to set its target. Click a list entry to adjust or clear it.";
            case PROTECT -> "Click a pack slot to toggle protection. A gold bar marks a protected slot.";
        };
        if (wall.root.controller()) return "Hold the Return Tag, bind it here and choose Stow, Restock or Both to preview.";
        return wall.root.drawer() ? "Click to move a stack or right-click for one. Lock uses the drawer contents or held sample."
            : "Click to move a stack or right-click for one. Choose a pack action to preview.";
    }

    @Override protected void show(View view) {
        var carry = Carry.of(world, playerRef);
        if (carry == null) return;
        var currentPack = held == null ? carry.pack() : held;
        shell = currentPack == null ? null : currentPack.get();
        var bag = Pack.read(shell);
        boolean packView = held != null || wall.root.controller();
        String packName = bag == null ? "No usable pack" : bag.iron() ? "Iron Pack" : "Field Pack";
        view.text("#Title", held != null ? packName : wall.root.controller() ? "Store Controller"
            : wall.root.drawer() ? "Drawer" : "Field Chest");
        view.text("#Summary", held != null ? Containers.stacks(bag.items()).size() + " / " + bag.items().getCapacity()
            + " slots used" : StowagePlugin.describe(wall));
        if (wall != null) revision = wall.root.revision();
        int size = packView ? bag == null ? 0 : bag.items().getCapacity() : wall.root.slots();
        page = Math.min(page, size > 27 ? 1 : 0);
        String shelf = packView ? packName : wall.root.drawer() ? "Drawer stacks" : "Chest";
        view.text("#Shelf", shelf + (size > 27 ? "    /    " + (page + 1) + " of 2" : ""));
        view.slots("#Cargo", size == 0 ? Collections.nCopies(27, ItemStack.EMPTY)
            : Cargo.grid(packView ? bag.items() : wall.root.items(), page * 27, 27));
        for (int i = 0; i < 27; i++) {
            view.visible("#Guard" + i, packView && bag != null && bag.protectedSlot(page * 27 + i));
        }
        view.slots("#Pockets", pockets = Cargo.grid(carry.pockets(), 0, 36));
        view.slots("#Belt", belt = Cargo.grid(carry.bar(), 0, 9));
        view.visible("#Edit", held != null);
        view.visible("#Transfer", held == null);
        view.text("#SideTitle", held == null ? packName + "   /   Packing list" : "Packing list   /   " + switch (tool) {
            case MOVE -> "Move";
            case LIST -> "Set list";
            case PROTECT -> "Protect";
        });
        view.text("#Modules", bag == null ? "Carry a pack to use a fitting" :
            (bag.fitted(Pack.PICKUP) ? "Pickup   " : "") + (bag.fitted(Pack.DEPOSIT) ? "Deposit   " : "")
            + (bag.fitted(Pack.RESTOCK) ? "Restock" : "") + (bag.sockets().isEmpty() ? "No fittings installed" : ""));
        view.slots("#List", bag == null ? Collections.nCopies(9, ItemStack.EMPTY) : Cargo.grid(bag.targets(), 0, 9));
        if (held != null) {
            view.slots("#Sockets", Cargo.grid(bag.sockets(), 0, bag.sockets().getCapacity()));
            view.text("#Selection", selected == null ? "Select a supply to set its target"
                : name(selected) + "   /   " + Cargo.count(bag.targets(), selected) + " wanted");
        } else {
            view.text("#BindText", wall.root.controller() ? "Bind held Return Tag here" : wall.root.drawer()
                ? wall.root.locked() ? "Unlock sample" : "Lock sample" : "Store matching stacks");
            showTrip(view);
        }
        view.text("#Notice", notice.isBlank() ? instruction() : notice);
    }

    private void showTrip(View view) {
        var rows = trip == null ? List.<ReturnTrip.Line>of() : trip.lines();
        lines = Math.clamp(lines, 0, Math.max(0, (rows.size() - 1) / 5));
        String title = trip == null ? "Choose an action to preview" : mode + "   /   " + trip.stowed()
            + " in   /   " + trip.supplied() + " out" + (rows.size() > 5 ? "    " + (lines+1) + "/" + Math.ceilDiv(rows.size(), 5) : "");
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
        var carry = Carry.of(world, playerRef);
        if (carry == null || !stillViewing()) return;
        int limit = right ? 1 : Integer.MAX_VALUE;
        notice = "";
        if (held == null && wall.root.controller()) return;
        if (held == null && revision != wall.root.revision()) { notice = "The store changed. Check the updated stacks."; return; }
        trip = null;
        var bag = Pack.read(shell);
        if ("Pockets".equals(grid) || "Belt".equals(grid)) {
            boolean hot = "Belt".equals(grid);
            var source = new ReturnTrip.Slot(hot ? carry.bar() : carry.pockets(), (short) index);
            var shown = hot ? belt : pockets;
            if (index >= shown.size() || ItemStack.isEmpty(source.get()) || source.get() != shown.get(index)) return;
            if (held == null) {
                int n = Containers.move(source.container(), source.index(), wall, limit);
                notice = n > 0 ? "Stored " + n : "No room or incompatible item.";
            } else if (tool == Tool.LIST) setTarget(bag, source.get(), source.get().getQuantity());
            else if (tool == Tool.MOVE && !held.equals(source)) {
                int n = carry.load(held, source, limit, false);
                if (n > 0) shell = held.get();
                notice = n > 0 ? "Packed " + n : "No room, incompatible fitting or unsafe cargo.";
            }
        } else if ("Cargo".equals(grid) && index < 27) {
            short i = (short) (page * 27 + index);
            if (held == null) {
                int n = wall.root.withdraw(i, limit, carry.receiver());
                if (n > 0) inventoryChanged();
                notice = n > 0 ? "Withdrew " + n : "Nothing moved. Check your inventory space.";
            } else if (i < bag.items().getCapacity()) {
                var stack = bag.items().getItemStack(i);
                if (tool == Tool.PROTECT) {
                    boolean protectedNow = bag.protect(i);
                    save(bag, protectedNow ? "Slot protected." : "Slot available.");
                } else if (!ItemStack.isEmpty(stack)) {
                    if (tool == Tool.LIST) setTarget(bag, stack, stack.getQuantity());
                    else unload(carry, false, i, limit);
                }
            }
        } else if (held != null && grid.equals("Sockets") && index < 2) {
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

    private void unload(Carry carry, boolean fitting, short index, int limit) {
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
        if ("Back".equals(button)) { page = 0; return; }
        if ("Next".equals(button)) { page = 1; return; }
        if (held != null) {
            switch (button) {
                case "Move" -> tool = Tool.MOVE;
                case "ListMode" -> tool = Tool.LIST;
                case "Guard" -> tool = Tool.PROTECT;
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
        switch (button) {
            case "Bind" -> {
                trip = null;
                if (wall.root.controller()) {
                    notice = ReturnTrip.bind(world, wall.pos, playerRef.getUuid(), carry.hand())
                        ? "Tag bound. Choose a transfer to preview." : "Hold a Return Tag first.";
                } else if (wall.root.drawer()) {
                    if (revision != wall.root.revision() || !Cabinet.toggleLock(world, wall.pos, playerRef.getUuid(), carry.hand().get()))
                        notice = "Check the drawer or hold an item to mark an empty drawer.";
                } else if (wall.root.revision() != revision) notice = "The chest changed. Check the updated stacks.";
                else storeMatches(carry);
            }
            case "Stow", "Restock", "Both" -> preview(carry, Mode.valueOf(button.toUpperCase(java.util.Locale.ROOT)));
            case "Earlier" -> lines--;
            case "Later" -> lines++;
            case "Confirm" -> confirm(carry);
        }
    }

    private void storeMatches(Carry carry) {
        int n = 0;
        for (short i = 0; i < carry.pockets().getCapacity(); i++) {
            var stack = carry.pockets().getItemStack(i);
            if (Cargo.automatic(stack) && wall.root.priority(stack) == 1) n += Containers.move(carry.pockets(), i, wall, stack.getQuantity());
        }
        notice = "Stored " + n + " matching supplies from ordinary storage.";
    }

    private void preview(Carry carry, Mode choice) {
        mode = choice;
        lines = 0;
        selectedPack = carry.pack();
        selectedTag = wall.root.controller() ? carry.hand() : null;
        trip = ReturnTrip.preview(world, wall.pos, playerRef.getUuid(), selectedPack, selectedTag, choice);
        notice = trip == null ? "Store unavailable." : !trip.problem().isEmpty() ? trip.problem()
            : "Preview only. Down goes to the store, up goes into your pack.";
    }

    private void confirm(Carry carry) {
        if (trip == null || !trip.problem().isEmpty()) { notice = "Choose a valid preview first."; return; }
        if (!Objects.equals(selectedPack, carry.pack()) || selectedTag != null && !selectedTag.equals(carry.hand()) || !trip.current()) {
            trip = null;
            notice = "Things changed. No transfer made. Choose an action to preview again.";
            return;
        }
        if (trip.confirm()) {
            int in = trip.stowed(), out = trip.supplied();
            preview(carry, mode);
            notice = "Stored " + in + " and collected " + out + ". Showing what remains.";
        } else notice = "Nothing moved. Check the preview.";
    }
}
