package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import org.joml.Vector3i;

/** A preview of the exact held shell. Never retain a second writable inventory between inputs. */
public final class TrunkPage extends BlockScreen {
    private final ReturnTrip.Slot hand;
    private ItemStack shell;
    private int page, pages;
    private String notice = "Choose supplies in your inventory or the trunk.";
    private List<ItemStack> pockets, belt;

    public static TrunkPage open(World world, PlayerRef player) {
        var carry = Carry.of(world, player);
        if (carry == null) return null;
        var store = Packed.read(carry.hand().get());
        if (store == null || store.spec().family() != StoreKind.Family.TRUNK) return null;
        var p = carry.at();
        return new TrunkPage(carry, new Vector3i((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)));
    }

    private TrunkPage(Carry carry, Vector3i pos) {
        super(carry.player(), carry.world(), pos, "Pages/Infinite/Stowage.ui");
        hand = carry.hand();
        shell = hand.get();
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        return carry != null && hand.equals(carry.hand()) && hand.get() == shell;
    }
    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() { return List.of("Back", "Next"); }
    @Override protected List<String> previewGrids() { return List.of("Cargo", "Pockets", "Belt"); }

    @Override protected void show(View view) {
        var carry = Carry.of(world, playerRef);
        var store = Packed.read(shell);
        if (carry == null || store == null) return;
        pages = Math.ceilDiv(store.slots(), 27);
        StorePage.navigation(view, page, pages);
        view.text("#Title", store.spec().title());
        view.text("#Summary", store.contents().size() + " / " + store.slots() + " slots used");
        view.text("#Shelf", "Trunk   /   " + (page + 1) + " of " + pages);
        view.text("#SideTitle", store.name().isBlank() ? "Carried storage" : store.name());
        view.text("#Modules", "Keeps cargo when placed or carried");
        view.visible("#Transit", true);
        var cargo = StackSpace.display(store.space(), store.items(), page * 27);
        for (int i = 0; i < cargo.size(); i++) {
            int slot = page * 27 + i;
            var linked = store.linked(slot);
            if (linked != null) cargo.set(i, linked.display(slot));
        }
        view.slots("#Cargo", cargo);
        view.slots("#Pockets", pockets = Cargo.grid(carry.pockets(), 0, 36));
        view.slots("#Belt", belt = Cargo.grid(carry.bar(), 0, 9));
        view.text("#Notice", notice);
    }

    @Override protected void click(String button) {
        if ("Back".equals(button)) page = Math.max(0, page - 1);
        if ("Next".equals(button)) page = Math.min(pages - 1, page + 1);
    }

    @Override protected void previewClick(String grid, int index, boolean right) {
        var carry = Carry.of(world, playerRef);
        var trial = Packed.read(shell);
        if (carry == null || trial == null || !stillViewing() || !isThere()) return;
        int limit = right ? 1 : Integer.MAX_VALUE;
        notice = "No space or incompatible cargo.";
        if (grid.equals("Cargo")) {
            short i = (short) (page * 27 + index);
            if (index >= 27 || i >= trial.slots()) return;
            var stack = trial.visible(i);
            if (ItemStack.isEmpty(stack)) return;
            int n = carry.receiver().insert(stack.withQuantity(Math.min(limit, stack.getQuantity())), true);
            if (n <= 0) return;
            trial.debit(i, n);
            if (!hand.replace(shell, Packed.write(trial, shell))) return;
            shell = hand.get();
            carry.recover(stack.withQuantity(n));
            notice = "Withdrew " + n + ".";
        } else {
            boolean hot = grid.equals("Belt");
            var source = new ReturnTrip.Slot(hot ? carry.bar() : carry.pockets(), (short) index);
            var shown = hot ? belt : pockets;
            var stack = source.get();
            if (hand.equals(source) || index >= shown.size() || ItemStack.isEmpty(stack) || stack != shown.get(index)) return;
            var receipt = new Disposal.Receipt();
            int n = trial.intake(0, stack.withQuantity(Math.min(limit, stack.getQuantity())), true, false, receipt);
            if (n == 0) return;
            var written = Packed.write(trial, shell);
            if (written == null || source.get() != stack || hand.get() != shell
                    || !source.container().removeItemStackFromSlot(source.index(), stack, n, true, true).succeeded()) return;
            if (!hand.replace(shell, written)) {
                carry.recover(stack.withQuantity(n));
                return;
            }
            shell = hand.get();
            notice = receipt.message(n, "Stashed ") + ".";
        }
    }
}
