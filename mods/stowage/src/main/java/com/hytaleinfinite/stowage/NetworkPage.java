package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The tool can reveal labels hidden from the public face. It cannot grant access to a claim. */
public final class NetworkPage extends BlockScreen {
    static final List<String> ACTIONS = List.of("Select", "Inspect", "Connected", "RangeUp", "RangeDown", "Add",
        "Remove", "ClearMark", "Face", "Flow", "First", "AddBox", "RemoveBox", "Auto", "NextCell", "Lock", "Recover", "Prune",
        "Counts", "Samples", "Locks", "Tiers", "Upgrades", "Fill",
        "PriorityDown", "PriorityUp", "PriorityStep", "PriorityReset");
    private static final List<String> LABELS = List.of("Counts", "Samples", "Locks", "Tiers", "Upgrades", "Fill");
    private final long pos;
    private final ReturnTrip.Slot hand;
    private final java.util.UUID id;
    private ItemStack held;
    private Linking.Target target;
    private Linking.Order order;
    private NetworkGroup review;
    private int step = 1;
    private String pending = "", notice = "";
    private int cell;
    private Direction face = Direction.NORTH;

    private NetworkPage(Carry carry, Vector3i block, Linking.Target target) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage_Network.ui");
        this.target = target;
        pos = target.pos();
        id = target.id();
        hand = carry.hand();
        held = hand.get();
    }

    public static NetworkPage open(World world, PlayerRef player, Vector3i block) {
        var carry = Carry.of(world, player);
        if (carry == null || ItemStack.isEmpty(carry.hand().get()) || !NetworkTool.LINK.equals(carry.hand().get().getItemId())) return null;
        var target = Linking.Target.at(world, pack(block.x, block.y, block.z));
        if (target == null) return null;
        var page = new NetworkPage(carry, block, target);
        return page.isThere() ? page : null;
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        var now = Linking.Target.at(world, pos);
        return carry != null && now != null && id.equals(now.id()) && hand.equals(carry.hand()) && hand.get() == held
            && carry.at().distanceSquared(x+.5, y+.5, z+.5) <= 36 && Wall.permitted(world, pos, null, playerRef.getUuid());
    }
    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String action) { return true; }
    @Override protected List<String> buttons() { return ACTIONS; }

    private int cells() { return target.tank() != null ? target.tank().spec().cells() : target.store().spec().compartments(); }
    private boolean operator() { return playerRef.hasPermission("stowage.network.recover", false); }

    private boolean visible(String action) {
        return switch (action) {
            case "Select", "Connected", "RangeUp", "RangeDown" -> target.hub();
            case "Prune" -> target.hub();
            case "ClearMark" -> target.hub() && NetworkTool.read(held) != null;
            case "Face", "Flow" -> target.store() == null || target.store().node() == null || target.store().node().entrance();
            case "Recover" -> target.links().parent() != null;
            case "Add", "Remove" -> target.eligible();
            case "Auto" -> target.eligible() && target.links().parent() == null;
            case "First", "AddBox", "RemoveBox" -> target.drawer();
            case "Lock" -> target.hub() || target.drawer() && (target.store() == null || !target.store().channel());
            case "PriorityDown", "PriorityUp", "PriorityStep", "PriorityReset" -> target.drawer();
            case "NextCell" -> target.drawer() && cells() > 1;
            case "Inspect" -> true;
            default -> target.hub() || target.store() == null || !target.store().controller();
        };
    }

    private String details() {
        if (target.tank() != null) {
            var body = target.tank().body(cell);
            return body != null && body.permitted(playerRef.getUuid(), null)
                ? Cisterns.summary(target.tank(), cell, body, true) : "No access to the whole column.";
        }
        var tray = target.store();
        if (target.hub()) {
            var wall = Wall.open(world, pos, null, playerRef.getUuid());
            if (wall == null) return "No controller access.";
            var route = Routes.resolve(wall);
            return route.items().size() + " trays   /   " + route.tanks().size() + " tanks   /   "
                + route.missing() + " unavailable   /   wall " + NetworkNode.reach() + "   /   drawers " + target.links().radius();
        }
        if (tray.controller()) return tray.node() == NetworkNode.CONNECTOR ? "Bridges a one-block gap" :
            "Endpoint   /   " + (Routes.head(world, pos, tray) != null ? "Online" : "Check binding or group");
        tray = Channels.stock(tray);
        if (tray == null) return "No channel. Open the drawer holding this tool to create or join one.";
        var item = tray.sample(cell);
        String stock = tray.drawer() ? (tray.locked(cell) ? "Locked   " : "Open   ")
            + (item == null ? "Empty" : item.getItemId() + "   " + Format.number(tray.count(cell))
                + " / " + Format.number(tray.capacity(cell))) : tray.contents().size() + " occupied slots";
        return stock;
    }

    @Override protected void show(View view) {
        if (!isThere()) return;
        target = Linking.Target.at(world, pos);
        var links = target.links();
        var mark = NetworkTool.read(held);
        view.text("#Title", target.title() + "    /    " + BlockPos.toString(pos));
        view.text("#Selection", mark == null ? "No controller selected" :
            "Controller    " + BlockPos.toString(mark.pos()) + (mark.resolve(world) == null ? "     offline" : "")
                + (mark.corner() == null ? "" : "     /     First corner    " + BlockPos.toString(mark.corner())));
        view.text("#Binding", target.hub() ? links.size() + " direct links    /    " + links.range() + " range fittings"
            : links.parent() == null ? links.isolated() ? "Isolated from discovery" : "Unmarked" :
                "Linked to   " + BlockPos.toString(links.parent().pos()));
        view.text("#Detail", details());
        String fitting = "";
        if (target.tank() != null || target.store().spec().rack()) {
            var rack = target.tank() != null ? target.tank().fittings() : target.store().fittings();
            fitting = rack.count() + " capacity fittings    /    " + rack.description();
        } else if (!target.store().controller() && target.store().supportsGear()) {
            fitting = com.hytaleinfinite.api.item.Containers.stacks(target.store().gear()).size() + " store fittings";
        }
        if (target.hub()) fitting = "Group controls affect loaded stores. Review the number, then press again.";
        if (target.drawer()) fitting = "Priority " + links.priority() + (fitting.isEmpty() ? "" : "    /    " + fitting);
        view.text("#Fittings", fitting);
        view.visible("#Hint", !target.drawer());
        view.text("#PriorityStepText", "Step   " + step);
        view.text("#PriorityDownText", "Priority   - " + step);
        view.text("#PriorityUpText", "Priority   + " + step);
        view.text("#LockText", target.hub() ? "Group sample locks" : "Toggle sample lock");
        for (String action : ACTIONS) view.visible("#" + action, visible(action));
        view.text("#FaceText", face.name());
        int closed = target.store() == null ? target.tank().closed(face) : target.store().closed(face);
        view.text("#FlowText", "Port  /  " + switch (closed) {
            case 1 -> "Output";
            case 2 -> "Input";
            case 3 -> "Closed";
            default -> "Both";
        });
        view.text("#ConnectedText", links.connected() ? "Use adjacent only" : "Discover connected");
        view.text("#AutoText", links.isolated() ? "Allow discovery" : "Isolate");
        view.text("#NextCellText", "Front " + (cell + 1) + " / next");
        for (int i = 0; i < LABELS.size(); i++) {
            String title = LABELS.get(i);
            String verb = target.hub() ? "Group   /   " : links.hidden(1 << i) ? "Show " : "Hide ";
            view.text("#" + title + "Text", verb + title.toLowerCase(java.util.Locale.ROOT));
        }
        view.text("#Notice", notice.isEmpty() ? "Inspect highlights loaded links. The tool reveals hidden labels." : notice);
    }

    private String save(NetworkTool.Selection next) {
        if (!hand.replace(held, next.write(held))) return "Tool changed. Reopen.";
        held = hand.get();
        NetworkTool.highlight(playerRef, pos, target.hub());
        return "Selection saved to this Linking Tool.";
    }

    private String inspect() {
        NetworkTool.highlight(playerRef, pos, target.hub());
        if (target.hub()) {
            var wall = Wall.open(world, pos, null, playerRef.getUuid());
            if (wall == null) return "No controller access.";
            var routes = Routes.resolve(wall);
            for (var member : routes.items()) NetworkTool.highlight(playerRef, member.pos(), false);
            for (var tank : routes.tanks()) NetworkTool.highlight(playerRef, tank.pos(), false);
        }
        if (!operator() && !playerRef.hasPermission("stowage.network.inspect", false)) return "Highlighted for 8 seconds.";
        return "Highlighted for 8 seconds. Placement " + id.toString().substring(0, 8) + "   /   revision " + target.revision();
    }

    private String recover(Carry carry, boolean prune) {
        if (!isThere() || !Linking.allowed(carry, pos) || !target.current(world)) return "Recovery denied.";
        var links = target.links();
        if (prune) {
            var next = Linking.prune(world, target);
            if (next != links) target.apply(world, next);
            return "Retired " + (links.size() - next.size()) + " missing placements.";
        }
        if (!Linking.orphan(world, target)) return "Controller live or unloaded. Load it and unlink normally.";
        target.apply(world, links.bind(null));
        return "Orphaned link cleared. Discovery stays off.";
    }

    private String act(Carry carry, String button, Linking.Order previous) {
        var links = target.links();
        var mark = NetworkTool.read(held);
        switch (button) {
            case "Inspect" -> { return inspect(); }
            case "PriorityStep" -> {
                step = step == 1_000_000 ? 1 : step * 10;
                return "Higher priority goes first within a routing rank. Ties keep their order.";
            }
            case "PriorityUp", "PriorityDown", "PriorityReset" -> {
                if (!Linking.allowed(carry, pos) || !isThere() || !target.current(world)) return "Cannot edit priority.";
                int next = button.equals("PriorityReset") ? 0 : Math.clamp(
                    (long) links.priority() + (button.equals("PriorityUp") ? step : -step), 0, Integer.MAX_VALUE);
                if (next != links.priority()) target.apply(world, links.priority(next));
                return "Drawer priority " + next + ". Locked and matching stock still precede free space.";
            }
            case "Select" -> { return save(new NetworkTool.Selection(world.getWorldConfig().getUuid(), pos, id, null)); }
            case "Face" -> {
                face = Direction.ALL[(face.ordinal() + 1) % Direction.ALL.length];
                return "Select a world face. The port setting can only narrow its built-in direction.";
            }
            case "Flow" -> {
                if (!Linking.allowed(carry, pos) || !target.current(world)) return "Cannot change this face.";
                if (target.tank() != null) target.tank().cycle(face);
                else target.store().cycle(face);
                Linking.dirty(world, pos);
                return "Port setting saved.";
            }
            case "ClearMark" -> {
                if (!hand.replace(held, NetworkTool.clear(held)))
                    return "Tool changed.";
                held = hand.get();
                return "Controller and corner cleared.";
            }
            case "First" -> { return mark == null ? "Select a controller first." : save(mark.corner(pos)); }
            case "NextCell" -> { cell = (cell + 1) % cells(); return ""; }
            case "RangeUp", "RangeDown" -> { return Linking.range(carry, target, button.equals("RangeUp")); }
            case "Prune", "Recover" -> { return recover(carry, button.equals("Prune")); }
            case "Add", "Remove", "AddBox", "RemoveBox" -> {
                boolean region = button.endsWith("Box");
                var edit = Linking.prepare(carry, mark, target, region, button.startsWith("Add"));
                if (!edit.error().isEmpty()) return edit.error();
                if (previous != null) {
                    // A placement in a previously empty cell has no old target to invalidate.
                    // Re-scan the bounded selection and require the very same ordered membership.
                    if (!previous.controller().equals(edit.controller()) || !previous.targets().equals(edit.targets()))
                        return "Selection or stock changed. Review the area again.";
                    return edit.commit(carry, held);
                }
                if (!region) return edit.commit(carry, held);
                order = edit;
                pending = button;
                return "Press again to " + (edit.add() ? "link " : "unlink ") + edit.targets().size() + " drawers.";
            }
            default -> {
                if (!Linking.allowed(carry, pos) || !isThere() || !target.current(world)) return "Cannot edit this block.";
                if (button.equals("Lock")) {
                    boolean changed;
                    if (target.tank() != null) changed = target.tank().toggle(cell);
                    else if (target.store().channel()) return "Use the shared inventory to change its sample lock.";
                    else changed = target.store().toggleLock(cell, null);
                    if (changed) Linking.dirty(world, pos);
                    return changed ? "Sample lock changed." : "Fill this front first.";
                }
                var next = button.equals("Connected") ? links.expand() : button.equals("Auto")
                    ? links.isolated() ? links.reset() : links.bind(null) : links.visibility(1 << LABELS.indexOf(button));
                target.apply(world, next);
                return "Settings saved.";
            }
        }
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !ACTIONS.contains(button) || !visible(button)) return;
        var old = button.equals(pending) ? order : null;
        var group = button.equals(pending) ? review : null;
        order = null;
        review = null;
        pending = "";
        var carry = Carry.of(world, playerRef);
        if (carry == null || !target.current(world)) {
            notice = "Contents changed. Check the updated tray.";
        } else if (target.hub() && (button.equals("Lock") || LABELS.contains(button))) {
            if (group != null) {
                notice = group.commit(carry, held);
                return;
            }
            var next = NetworkGroup.review(carry, target, button.equals("Lock") ? 0 : 1 << LABELS.indexOf(button));
            if (next == null) {
                notice = "Check editing rights and loaded stores. Nothing changed.";
                return;
            }
            if (next.edits() > 0) { review = next; pending = button; }
            notice = next.preview(button.toLowerCase(java.util.Locale.ROOT));
        } else notice = act(carry, button, old);
    }
}
