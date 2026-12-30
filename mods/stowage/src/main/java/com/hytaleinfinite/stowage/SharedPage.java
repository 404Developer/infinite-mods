package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A window into one immutable balance. Only an actual empty shell can become a new view. */
public final class SharedPage extends BlockScreen {
    private static final List<String> ACTIONS = List.of("Create", "Copy", "Join", "Leave", "Reset", "Forget", "Clear",
        "Back", "Next", "Lock", "Front", "Lift");
    private final long pos;
    private final Cabinet block;
    private final PlacedPack placed;
    private final ReturnTrip.Slot bag;
    private final String kind;
    private ItemStack shell, tool;
    private Channels.Balance shown;
    private String token, pending = "", notice = "";
    private int page, pages, part;
    private List<ItemStack> pockets = List.of(), belt = List.of();

    private SharedPage(Carry carry, Vector3i point, Cabinet block, PlacedPack placed, ReturnTrip.Slot bag) {
        super(carry.player(), carry.world(), point, "Pages/Infinite/Stowage_Channel.ui");
        this.pos = pack(point.x, point.y, point.z);
        this.block = block;
        this.placed = placed;
        this.bag = bag;
        shell = bag == null ? null : bag.get();
        kind = block != null ? block.spec().id() : shell.getItemId();
    }

    /** Page factory registered for the ordinary use interaction. */
    public static BlockScreen placed(PlayerRef player, Ref<ChunkStore> ref) {
        if (ref == null || !ref.isValid()) return null;
        var world = ref.getStore().getExternalData().getWorld();
        var at = BlockEntities.position(ref, ref.getStore());
        var block = ref.getStore().getComponent(ref, Cabinet.type);
        var placed = ref.getStore().getComponent(ref, PlacedPack.type);
        if (at == null) return null;
        if (block != null && block.channel() || placed != null && Channels.bound(placed.slot().get())) return open(world, player, at);
        if (block != null && StoreControls.quick(world, at, block, player)) return null;
        return StorePage.open(player, ref);
    }

    public static BlockScreen carried(World world, PlayerRef player) {
        var carry = Carry.of(world, player);
        if (carry == null) return null;
        var slot = carry.pack();
        if (slot == null || !Channels.bound(slot.get())) return StorePage.carried(world, player);
        if (!Channels.validBag(slot.get())) return null;
        var p = carry.at();
        var point = new Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
        return new SharedPage(carry, point, null, null, slot);
    }

    public static SharedPage open(World world, PlayerRef player, Vector3i at) {
        var carry = Carry.of(world, player);
        if (carry == null) return null;
        var block = Cabinet.at(world, pack(at.x, at.y, at.z));
        var placed = BlockEntities.get(PlacedPack.type, world, at.x, at.y, at.z);
        if (block != null) {
            if (Channels.schema(block.spec().id()) == null) return null;
        } else if (placed == null || !Pack.isPack(placed.slot().get())
                || Channels.bound(placed.slot().get()) && !Channels.validBag(placed.slot().get())) return null;
        var result = new SharedPage(carry, at, block, placed, placed == null ? null : placed.slot());
        return result.isThere() ? result : null;
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null || bag != null && bag.get() != shell) return false;
        if (block == null && placed == null) return bag.equals(carry.pack());
        if (carry.at().distanceSquared(x+.5, y+.5, z+.5) > 36 || !Wall.permitted(world, pos, null, playerRef.getUuid())) return false;
        if (placed != null) return placed.live(world, pos, null, playerRef.getUuid());
        var wall = Wall.open(world, pos, null, playerRef.getUuid());
        return wall != null && block == wall.root && wall.clearLid();
    }
    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String action) { return true; }
    @Override protected List<String> buttons() { return ACTIONS; }
    @Override protected List<String> previewGrids() { return List.of("Cargo", "Pockets", "Belt"); }

    private String current() { return block == null ? Channels.token(shell) : block.ticket(); }
    private boolean fresh() {
        return isThere() && java.util.Objects.equals(token, current()) && Channels.resolve(kind, token) == shown;
    }
    private boolean hasTool() {
        return (block != null || placed != null) && !ItemStack.isEmpty(tool) && tool.getQuantity() == 1
            && tool.getItemId().equals(kind.equals(StoreKind.ECHO) ? NetworkTool.LINK : NetworkTool.KEY);
    }
    private UUID code() {
        if (!hasTool()) return null;
        try {
            var text = tool.getFromMetadataOrNull(Channels.CODE);
            return text == null ? null : UUID.fromString(text);
        } catch (RuntimeException invalid) { return null; }
    }
    private boolean visible(String action) {
        boolean owner = shown != null && shown.owner().equals(playerRef.getUuid());
        boolean primary = owner && shown.primary(Channels.Ticket.read(token));
        return switch (action) {
            case "Create" -> hasTool() && token == null;
            case "Join" -> hasTool() && token == null && code() != null;
            case "Copy" -> hasTool() && owner;
            case "Leave" -> hasTool() && owner;
            case "Reset" -> hasTool() && primary;
            case "Forget" -> hasTool() && shown == null && Channels.retired(token);
            case "Clear" -> hasTool() && code() != null;
            case "Lift" -> placed != null && token != null;
            case "Lock" -> shown != null && shown.tray().drawer();
            case "Front" -> shown != null && shown.tray().spec().compartments() > 1;
            case "Back" -> page > 0;
            case "Next" -> page + 1 < pages;
            default -> false;
        };
    }

    @Override protected void show(View view) {
        var carry = Carry.of(world, playerRef);
        if (carry == null) return;
        token = current();
        shown = Channels.resolve(kind, token);
        tool = carry.hand().get();
        boolean echo = kind.equals(StoreKind.ECHO);
        var tray = shown == null ? null : shown.tray();
        int width = tray == null ? 0 : tray.spec().stacks();
        pages = Math.max(1, Math.ceilDiv(width, 27));
        page = Math.clamp(page, 0, pages - 1);
        view.text("#Title", echo ? "Echo Drawer" : "Shared " + kind.substring(8).replace('_', ' '));
        var seat = Channels.Ticket.read(token);
        boolean held = shown == null && Channels.held(token);
        boolean inspect = held && playerRef.hasPermission(ChannelRecovery.PERMISSION, false);
        view.text("#Status", shown == null ? token == null ? "Unlinked" : held ? "Needs recovery" : "Offline or retired" :
            (shown.primary(seat) ? "Primary" : "View") + "    /    " + shown.seats().size() + " linked");
        view.text("#Code", inspect ? "Held " + seat.id().toString().substring(0, 8) : shown == null ? "No active channel" :
            (echo ? "Frequency " : "Channel ") + shown.id().toString().substring(0, 8));
        view.text("#Tool", !hasTool() ? echo ? "Hold the Linking Tool to edit." : "Hold a Link Key to edit."
            : code() == null ? "Tool has no saved code" : "Saved   " + code().toString().substring(0, 8));
        view.text("#Shelf", (tray != null && tray.drawer() ? "Front " + (part+1) + (tray.locked(part) ? "   locked" : "   open")
            : "Contents") + "    /    " + (page + 1) + " of " + pages);
        var contents = tray == null ? Collections.nCopies(27, ItemStack.EMPTY)
            : Cargo.grid(tray.items(), tray.start(part) + page*27, 27);
        if (tray != null) for (int i = width - page*27; i < 27; i++) contents.set(i, ItemStack.EMPTY);
        view.slots("#Cargo", contents);
        view.slots("#Pockets", pockets = Cargo.grid(carry.pockets(), 0, 36));
        view.slots("#Belt", belt = Cargo.grid(carry.bar(), 0, 9));
        for (String action : ACTIONS) view.visible("#" + action, visible(action));
        view.text("#Notice", held ? (inspect ? "Use /stowagerecovery to check the receipt." : "Ask an operator to inspect this channel.")
            : !notice.isEmpty() ? notice : tray == null ? "Create a primary or join using a copied code."
            : "Click for a stack or right-click for one. Empty the channel before detaching.");
    }

    private boolean assign(String value) {
        if (block != null) {
            if (!isThere() || !java.util.Objects.equals(token, current()) || !Channels.compatible(block)) return false;
            block.ticket(value);
            Linking.dirty(world, pos);
            Routes.changed(world, pos);
            return true;
        }
        var update = shell.withMetadata(Channels.SEAT, value);
        if (!isThere() || (value == null ? Pack.read(update) == null : !Channels.validBag(update)) || !bag.replace(shell, update)) return false;
        shell = bag.get();
        return true;
    }

    private String action(Carry carry, String button) {
        if (button.equals("Next")) { page++; return ""; }
        if (button.equals("Back")) { page--; return ""; }
        if (button.equals("Front")) { page = 0; part = (part+1) % shown.tray().spec().compartments(); return ""; }
        if (button.equals("Lift")) {
            if (placed.lift(carry, pos, shell)) { close(); return ""; }
            return "Cannot retrieve this pack.";
        }
        if (!Linking.allowed(carry, pos) || !fresh()) return "Cannot edit this block.";
        if (button.equals("Lock")) {
            return Channels.lock(shown, part) ? "Sample lock changed." : "Fill this front first.";
        }
        if (!hasTool() || carry.hand().get() != tool) return "Hold the same tool.";
        if (button.equals("Clear") || button.equals("Copy")) {
            var update = tool.withMetadata(Channels.CODE, button.equals("Copy") ? shown.id().toString() : null);
            return carry.hand().replace(tool, update) ? button.equals("Copy") ? "Code saved." : "Code removed." : "Tool changed.";
        }
        if (button.equals("Forget")) return Channels.retired(token) && assign(null) ? "Retired link removed." : "Link changed.";
        if (button.equals("Leave") || button.equals("Reset")) {
            if (!shown.tray().contents().isEmpty()) return "Empty the channel first.";
            if (!pending.equals(button)) {
                pending = button;
                return button.equals("Leave") ? "Press again to detach this empty view." : "Press again to retire all empty views.";
            }
            return Channels.leave(playerRef.getUuid(), kind, token, button.equals("Reset"), this::assign);
        }
        var empty = placed == null ? null : Channels.emptyBag(shell);
        if (block == null ? empty == null : !Channels.compatible(block)) return "Empty it and remove fittings, locks, slot rules and pairs first.";
        return Channels.join(playerRef.getUuid(), kind, block == null ? empty.id() : UUID.randomUUID(),
            button.equals("Join") ? code() : null, this::assign);
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !ACTIONS.contains(button) || !visible(button)) return;
        boolean confirm = pending.equals(button);
        if (!confirm) pending = "";
        notice = fresh() ? action(Carry.of(world, playerRef), button) : "Contents changed. Check the new view.";
        if (confirm) pending = "";
    }

    @Override protected void previewClick(String grid, int index, boolean right) {
        if (!stillViewing() || shown == null) return;
        pending = "";
        if (!fresh()) { notice = "Contents changed. Check the new view."; return; }
        var carry = Carry.of(world, playerRef);
        var old = shown.tray();
        var next = old.clone();
        boolean moved;
        if (grid.equals("Cargo")) {
            if (index >= 27 || page*27 + index >= old.spec().stacks()) return;
            int slot = next.start(part) + page*27 + index;
            var item = old.items().getItemStack((short) slot);
            if (ItemStack.isEmpty(item)) return;
            int n = carry.receiver().insert(right ? item.withQuantity(1) : item, true);
            if (n == 0) { notice = "Make room in your inventory."; return; }
            next.debit((short) slot, n);
            next.touch();
            moved = Channels.commit(List.of(old), List.of(next), () -> {
                carry.recover(item.withQuantity(n));
                return true;
            });
        } else {
            boolean storage = grid.equals("Pockets");
            var seen = storage ? pockets : belt;
            if (index >= seen.size()) return;
            var from = storage ? carry.pockets() : carry.bar();
            var item = seen.get(index);
            if (ItemStack.isEmpty(item) || item != from.getItemStack((short) index) || NetworkTool.isTool(item.getItemId())) return;
            int n = next.put(part, right ? item.withQuantity(1) : item, false);
            moved = n > 0 && Channels.commit(List.of(old), List.of(next), () -> from.getItemStack((short) index) == item
                && from.removeItemStackFromSlot((short) index, item, n, true, true).succeeded());
        }
        notice = moved ? "" : "No items moved. Check the view and available space.";
    }
}
