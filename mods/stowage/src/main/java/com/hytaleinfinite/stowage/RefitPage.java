package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Collections;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A server-issued preview. The two inventory rows select a target, never recipe ingredients. */
public final class RefitPage extends BlockScreen {
    private final ReturnTrip.Slot hand;
    private final ItemStack material;
    private final Wall wall;
    private final Wall.Route route;
    private final List<Long> versions;
    private final long policy;
    private final StoreKind upgrade;
    private Refit quote;
    private List<ItemStack> belt, pockets;
    private int page, pages;
    private boolean finished;
    private String message = "";

    private RefitPage(Carry carry, Vector3i at, Wall wall, Wall.Route route, StoreKind upgrade) {
        super(carry.player(),carry.world(),at,"Pages/Infinite/Stowage.ui");
        hand = carry.hand();
        material = hand.get();
        this.wall = wall;
        this.route = route;
        this.upgrade = upgrade;
        versions = versions();
        policy = FittingProviders.revision();
    }

    private List<Long> versions() {
        return route == null ? List.of() : route.members().stream().map(member -> member.store().revision()).toList();
    }

    public static RefitPage carried(World world, PlayerRef player) {
        var carry = Carry.of(world,player);
        if (carry == null || !Refit.material(carry.hand().get(),carry)) return null;
        var p = carry.at();
        return new RefitPage(carry,new Vector3i((int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z)),null,null,null);
    }

    public static RefitPage placed(World world, PlayerRef player, Vector3i at) {
        var carry = Carry.of(world,player);
        if (carry == null || at == null || !Refit.kit(carry.hand().get())
                || carry.at().distanceSquared(at.x+.5,at.y+.5,at.z+.5) > 36) return null;
        var wall = Wall.open(world,pack(at.x,at.y,at.z),null,player.getUuid());
        if (wall == null || wall.root.controller() || wall.root.channel() || !wall.clearLid()) return null;
        var route = wall.route();
        var target = wall.root.spec().upgrade(carry.hand().get().getItemId());
        if (target == null || route.unavailable() != 0 || route.members().isEmpty()) return null;
        for (var part : route.members()) if (part.store().resized(target) == null) return null;
        return new RefitPage(carry,at,wall,route,target);
    }

    private boolean stillPlaced() {
        if (!wall.live() || !wall.clearLid() || !route.equals(wall.route()) || !versions.equals(versions())
                || policy != FittingProviders.revision()) return false;
        for (var member : route.members()) {
            long p = member.pos();
            var block = Blocks.type(world,x(p),y(p),z(p));
            if (block == null || !Blocks.withoutState(block).getId().equals(member.store().spec().id())) return false;
        }
        return true;
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world,playerRef);
        return carry != null && (finished || carry.hand().equals(hand) && hand.get() == material
            && (wall == null || carry.at().distanceSquared(x+.5,y+.5,z+.5) <= 36 && stillPlaced()));
    }

    @Override protected boolean permitInput() { return !finished && isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() { return List.of("Back","Next","RefitApply","RefitClear"); }
    @Override protected List<String> previewGrids() { return wall == null ? List.of("Pockets","Belt") : List.of(); }

    @Override protected void show(View view) {
        var carry = Carry.of(world,playerRef);
        if (carry == null) return;
        boolean ground = wall != null;
        boolean ready = !finished && (ground || quote != null);
        boolean kit = Refit.kit(material);
        int copies = ground ? route.members().size() : 1;
        int slots = !ready ? 0 : ground ? wall.root.slots() : quote.to;
        pages = Math.max(1,Math.ceilDiv(slots,27));
        page = Math.clamp(page,0,pages-1);
        StorePage.navigation(view,page,pages);
        view.visible("#RefitPanel",true);
        view.text("#Title",kit ? "Tier upgrade" : "Fit a socket");
        view.text("#Summary",finished ? "Order closed" : ground ? copies == 2 ? "Both halves of a joined chest" : "Placed store"
            : ready ? quote.destination(carry) + "   /   " + quote.title : "Choose a loose or packed store, trunk or pack");
        view.text("#Shelf",!ready ? "Contents preview" : (ground ? copies == 2 ? "This half" : "Current contents"
            : "After fitting") + "   /   " + (page+1) + " of " + pages);
        view.slots("#Cargo",!ready ? Collections.nCopies(27,ItemStack.EMPTY)
            : ground ? Refit.display(wall.root,page) : quote.display(page));
        view.slots("#Pockets",pockets = Cargo.grid(carry.pockets(),0,36));
        view.slots("#Belt",belt = Cargo.grid(carry.bar(),0,9));
        view.text("#SideTitle",!ready ? finished ? "Result" : "Select in your inventory"
            : ground ? upgrade.title() : quote.title);
        view.text("#Modules",!ready ? "" : ground ? wall.root.name() : quote.name);
        String supply = Fitting.label(material,playerRef.getLanguage());
        view.text("#RefitCost",finished ? "" : copies + " × " + supply);
        view.text("#RefitSize",!ready ? "" : ground ? (wall.root.slots()*copies) + " to " + (upgrade.capacity()*copies) + " slots"
            : quote.from + " to " + quote.to + " slots" + (quote.socket < 0 ? "" : "   /   Socket " + (quote.socket+1)));
        view.text("#RefitHint",finished ? "Close to return to your inventory." : ground ? copies == 2 ? "Both halves must be accessible." : "Stay near the store until paid."
            : kit ? "Use a higher tier. Split stacked boxes first." : "The first free compatible socket is used.");
        view.text("#RefitKeep",finished ? "" : "Keep the same items in their slots until paid.");
        view.visible("#RefitApply",ready && material.getQuantity() >= copies);
        view.visible("#RefitClear",ready && !ground);
        view.text("#Notice",!message.isEmpty() ? message : material.getQuantity() < copies ? "Hold two kits to upgrade both halves."
            : ready ? "Check the preview and confirm to pay." : "Click the destination in your belt or pockets. Nothing is spent yet.");
    }

    @Override protected void previewClick(String grid, int index, boolean right) {
        if (wall != null || finished || index < 0 || !stillViewing() || !isThere()) return;
        boolean hot = "Belt".equals(grid);
        var seen = hot ? belt : pockets;
        var carry = Carry.of(world,playerRef);
        var target = new ReturnTrip.Slot(hot ? carry.bar() : carry.pockets(),(short)index);
        page = 0;
        quote = null;
        if (!hot && !"Pockets".equals(grid) || index >= seen.size() || target.get() != seen.get(index)) {
            message = "Slot changed. Choose the destination again.";
            return;
        }
        quote = Refit.preview(carry,hand,target);
        message = quote != null ? "" : "Choose one readable, unlinked item with a lower tier or a free compatible socket.";
    }

    @Override protected void click(String button) {
        if (finished || !stillViewing() || !isThere()) return;
        switch (button) {
            case "Back" -> page = Math.max(0,page-1);
            case "Next" -> page = Math.min(pages-1,page+1);
            case "RefitClear" -> { page = 0; quote = null; message = ""; }
            case "RefitApply" -> {
                if (wall == null && quote == null || wall != null && material.getQuantity() < route.members().size()) return;
                var carry = Carry.of(world,playerRef);
                finished = true;
                if (wall != null) message = Workshop.upgrade(wall,carry);
                else message = quote.pay(carry) ? "Paid once. Your updated item is in its original slot."
                    : "Item or access changed. Nothing spent.";
                quote = null;
            }
        }
    }
}
