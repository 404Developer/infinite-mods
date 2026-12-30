package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import org.joml.Vector3i;

/** Select another carried trunk without transferring a box or keeping a second writable copy. */
public final class TrunkPage extends BlockScreen {
    private final ReturnTrip.Slot hand;
    private ReturnTrip.Slot selected;
    private ItemStack anchor, shell;
    private int page, pages;
    private long policy;
    private String notice = "Choose supplies in your inventory or the trunk.";
    private List<ItemStack> pockets, belt;

    public static TrunkPage open(World world, PlayerRef player) {
        var carry = Carry.of(world, player);
        if (carry == null || TrunkStash.read(carry.hand().get()) == null) return null;
        var p = carry.at();
        return new TrunkPage(carry, new Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)));
    }

    private TrunkPage(Carry carry, Vector3i pos) {
        super(carry.player(),carry.world(),pos,"Pages/Infinite/Stowage.ui");
        selected = hand = carry.hand();
        anchor = shell = hand.get();
        policy = FittingProviders.revision();
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world,playerRef);
        return Refit.personal(carry,selected) && hand.equals(carry.hand()) && hand.get() == anchor
            && selected.get() == shell && policy == FittingProviders.revision();
    }
    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() { return List.of("Back","Next","TrunkHome"); }
    @Override protected List<String> previewGrids() { return List.of("Cargo","Pockets","Belt"); }

    @Override protected void show(View view) {
        var carry = Carry.of(world,playerRef);
        var store = TrunkStash.read(shell);
        if (carry == null || store == null) return;
        pages = Math.ceilDiv(store.slots(),27);
        StorePage.navigation(view,page,pages);
        view.text("#Title",store.spec().title());
        view.text("#Summary",store.contents().size() + " / " + store.slots() + " slots used");
        view.text("#Shelf","Trunk   /   " + (page + 1) + " of " + pages);
        view.text("#SideTitle",store.name().isBlank() ? "Carried storage" : store.name());
        view.text("#Modules",hand.equals(selected) ? "Held trunk" :
            (selected.container() == carry.bar() ? "Belt " : "Pockets ") + (selected.index()+1));
        view.visible("#Transit",true);
        view.visible("#TrunkHome",!hand.equals(selected));
        view.slots("#Cargo",Refit.display(store,page));
        view.slots("#Pockets",pockets = Cargo.grid(carry.pockets(),0,36));
        view.slots("#Belt",belt = Cargo.grid(carry.bar(),0,9));
        view.text("#Notice",notice);
    }

    private void select(ReturnTrip.Slot target) {
        if (TrunkStash.read(target.get()) == null) {
            notice = "That trunk is unavailable.";
            return;
        }
        page = 0;
        selected = target;
        shell = target.get();
        notice = "Viewing this trunk. Click supplies to stash them.";
    }

    @Override protected void click(String button) {
        if ("Back".equals(button)) page = Math.max(0,page-1);
        if ("Next".equals(button)) page = Math.min(pages-1,page+1);
        if ("TrunkHome".equals(button) && isThere()) select(hand);
    }

    @Override protected void previewClick(String grid, int index, boolean right) {
        var carry = Carry.of(world,playerRef);
        if (index < 0 || carry == null || !stillViewing() || !isThere()) return;
        int limit = right ? 1 : Integer.MAX_VALUE;
        notice = "No space or incompatible cargo.";
        if (grid.equals("Cargo")) {
            var trial = TrunkStash.read(shell);
            short i = (short)(page * 27 + index);
            if (trial == null || index >= 27 || i >= trial.slots()) return;
            var stack = trial.visible(i);
            if (!Cargo.resolved(stack)) return;
            int n = carry.receiver().insert(stack.withQuantity(Math.min(limit,stack.getQuantity())),true);
            if (n <= 0 || Cargo.recoverable(stack) && n != stack.getQuantity()) return;
            trial.debit(i,n);
            var written = Packed.write(trial,shell);
            if (written == null || !isThere() || !selected.replace(shell,written)) return;
            shell = written;
            if (hand.equals(selected)) anchor = shell;
            carry.recover(stack.withQuantity(n));
            notice = "Withdrew " + n + ".";
        } else {
            boolean hot = grid.equals("Belt");
            var shown = hot ? belt : pockets;
            if (!hot && !grid.equals("Pockets") || index >= shown.size()) return;
            var source = new ReturnTrip.Slot(hot ? carry.bar() : carry.pockets(),(short)index);
            var stack = source.get();
            if (selected.equals(source) || ItemStack.isEmpty(stack) || stack != shown.get(index)) return;
            if (TrunkStash.trunk(stack)) {
                if (right) select(source);
                else notice = "Right-click another trunk to view it. Trunks cannot nest.";
                return;
            }
            var receipt = new Disposal.Receipt();
            int n = TrunkStash.insert(carry,source,stack,selected,shell,limit,receipt,this::isThere);
            if (n == 0) return;
            shell = selected.get();
            if (hand.equals(selected)) anchor = shell;
            notice = receipt.message(n,"Stashed ") + ".";
        }
    }
}
