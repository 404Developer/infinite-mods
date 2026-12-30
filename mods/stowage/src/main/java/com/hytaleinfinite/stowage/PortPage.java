package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3i;

/** Foreign ports have no general transaction or revision contract. Quote one exact stack at a time. */
public final class PortPage extends BlockScreen {
    private record Quote(boolean deposit, short index, ItemStack stack) {}

    private final long pos;
    private final Direction face;
    private final Ref<ChunkStore> entity;
    private final BlockType type;
    private final RotationTuple turn;
    private final Object key;
    private final ReturnTrip.Slot tag, pack;
    private final ItemStack ticket;
    private ItemStack shell;
    private int page;
    private Quote quote;
    private String notice = "Select a pack stack to stow or a packing list entry to restock.";

    public static PortPage open(World world, PlayerRef ref, Vector3i block, Direction face) {
        var carry = Carry.of(world, ref);
        if (carry == null || face == null || !ReturnTrip.isTag(carry.hand().get()) || carry.pack() == null
                || Pack.read(carry.pack().get()) == null) return null;
        long pos = BlockPos.pack(block.x, block.y, block.z);
        if (carry.at().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 36
                || Blocks.base(world, block.x, block.y, block.z) != pos || Cabinet.at(world, pos) != null
                || !Wall.permitted(world, pos, face, ref.getUuid())) return null;
        var port = ItemLookup.find(world, block.x, block.y, block.z, face);
        if (port == null || port.storageBase(pos) != pos) return null;
        var target = new PortPage(carry, block, pos, face, port.storageKey(pos));
        // A bare coordinate cannot distinguish two successive placements of a stateless provider.
        if (target.entity == null && Long.valueOf(pos).equals(target.key)) return null;
        return target.isThere() ? target : null;
    }

    private PortPage(Carry carry, Vector3i block, long pos, Direction face, Object key) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage.ui");
        this.pos = pos;
        this.face = face;
        this.key = key;
        entity = BlockModule.getBlockEntity(world, x, y, z);
        type = Blocks.type(world, x, y, z);
        turn = Blocks.rotation(world, x, y, z);
        tag = carry.hand();
        ticket = tag.get();
        pack = carry.pack();
        shell = pack.get();
    }

    private ItemPort resolve() {
        var carry = Carry.of(world, playerRef);
        if (carry == null || !tag.equals(carry.hand()) || tag.get() != ticket || !pack.equals(carry.pack())
                || pack.get() != shell || carry.at().distanceSquared(x + .5, y + .5, z + .5) > 36
                || Blocks.type(world, x, y, z) != type || !turn.equals(Blocks.rotation(world, x, y, z))
                || BlockModule.getBlockEntity(world, x, y, z) != entity || entity != null && !entity.isValid()
                || !Wall.permitted(world, pos, face, playerRef.getUuid())) return null;
        var port = ItemLookup.find(world, x, y, z, face);
        return port != null && port.storageBase(pos) == pos && key.equals(port.storageKey(pos)) ? port : null;
    }

    @Override protected boolean isThere() { return resolve() != null; }
    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() { return List.of("Back", "Next", "Send"); }
    @Override protected List<String> previewGrids() { return List.of("Cargo", "List"); }

    @Override protected void show(View view) {
        var carry = Carry.of(world, playerRef);
        var bag = Pack.read(shell);
        if (carry == null || bag == null) return;
        StorePage.navigation(view, page, bag.pages());
        view.text("#Title", "Return Tag");
        view.text("#Summary", type.getId() + "   /   " + face);
        view.text("#Shelf", bag.name() + (bag.pages() == 1 ? "" : "    /    " + (page + 1) + " of " + bag.pages()));
        view.slots("#Cargo", StackSpace.display(bag.space(), bag.items(), page * 27));
        for (int i = 0; i < 27; i++) view.visible("#Guard" + i, bag.protectedSlot(page * 27 + i));
        view.slots("#Pockets", Cargo.grid(carry.pockets(), 0, 36));
        view.slots("#Belt", Cargo.grid(carry.bar(), 0, 9));
        view.text("#SideTitle", "Packing list");
        view.text("#Modules", (bag.fitted(Pack.DEPOSIT) ? "Deposit    " : "") + (bag.fitted(Pack.RESTOCK) ? "Restock" : ""));
        view.visible("#ListRow", true);
        StorePage.row(view, "#List", 9, Cargo.grid(bag.targets(), 0, 9));
        view.visible("#Single", true);
        view.visible("#Send", quote != null);
        view.text("#Offer", quote == null ? "Choose a stack to preview" : (quote.deposit ? "Stow " : "Restock ")
            + quote.stack.getQuantity() + "    " + Format.name(quote.stack.getItem(), playerRef.getLanguage()));
        view.text("#Notice", notice);
    }

    private Quote preview(ItemPort port, Pack bag, boolean deposit, short index) {
        if (port == null || bag == null || index < 0) return null;
        var tray = deposit ? bag.items() : bag.targets();
        if (index >= tray.getCapacity()) return null;
        var sample = tray.getItemStack(index);
        if (!Cargo.automatic(sample)) return null;
        int surplus = (int) Math.min(Integer.MAX_VALUE, bag.total(sample) - Cargo.count(bag.targets(), sample));
        var output = port.outputsOnly();
        if (!output.canExtract()) return null;
        if (deposit) {
            if (!bag.permits(Fitting.DEPOSIT, sample) || bag.protectedSlot(index) || surplus <= 0 || !port.canInsert()
                    || !Cargo.same(sample, output.extract(1, s -> Cargo.same(s, sample), true))) return null;
            var offer = sample.withQuantity(Math.min(surplus, sample.getQuantity()));
            int n = Disposal.preserve(() -> port.insert(offer, true));
            return n >= port.minimumInsert() && n > 0 && n <= offer.getQuantity()
                ? new Quote(true, index, offer.withQuantity(n)) : null;
        }
        if (!bag.permits(Fitting.RESTOCK, sample) || surplus >= 0) return null;
        var offer = output.extract(-surplus, s -> Cargo.same(s, sample), true);
        if (!Cargo.same(sample, offer) || offer.getQuantity() > -surplus) return null;
        int n = bag.restock(offer);
        return n > 0 ? new Quote(false, index, offer.withQuantity(n)) : null;
    }

    @Override protected void previewClick(String grid, int index, boolean right) {
        if (!stillViewing()) return;
        boolean deposit = "Cargo".equals(grid);
        if (index < 0 || index >= (deposit ? 27 : 9)) return;
        quote = preview(resolve(), Pack.read(shell), deposit, (short) (index + (deposit ? page * 27 : 0)));
        notice = quote != null ? "Preview only. Confirm once to move this stack." : deposit
            ? "Check Deposit, protection, your reserve and matching stock with free space."
            : "Check Restock, your target, pack space and available output on this face.";
    }

    @Override protected void click(String button) {
        if (!stillViewing()) return;
        var pending = quote;
        quote = null;
        var bag = Pack.read(shell);
        if (bag == null) return;
        if ("Back".equals(button)) { page = Math.max(0, page - 1); return; }
        if ("Next".equals(button)) { page = Math.min(page + 1, bag.pages() - 1); return; }
        if (!"Send".equals(button) || pending == null) { notice = "Select a stack first."; return; }
        var port = resolve();
        var carry = Carry.of(world, playerRef);
        notice = "The offer changed. Preview again.";
        if (carry == null || !pending.equals(preview(port, bag, pending.deposit, pending.index))) return;
        int n = pending.stack.getQuantity();
        if (pending.deposit) bag.debit(pending.index, n);
        // The restock simulation filled this detached pack already. Encode before touching the provider.
        var written = bag.write(shell);
        if (written == null || (port = resolve()) == null) return;
        if (pending.deposit) {
            if (!pack.replace(shell, written)) return;
            shell = written;
            var destination = resolve();
            int moved = destination == null ? 0 : Disposal.preserve(() -> destination.insert(pending.stack, false));
            if (moved < n) {
                var remainder = pending.stack.withQuantity(n - moved);
                StackSpace.refund(bag.space(), bag.items(), pending.index, remainder);
                var restored = bag.write(shell);
                if (pack.replace(shell, restored)) shell = restored;
                else carry.recover(remainder);
            }
            notice = "Stored " + moved + " of " + n + ".";
        } else {
            var paid = port.outputsOnly().extract(n, s -> Cargo.same(s, pending.stack), false);
            if (ItemStack.isEmpty(paid)) return;
            if (!pending.stack.equals(paid) || resolve() == null || !pack.replace(shell, written)) {
                carry.recover(paid);
                notice = "The transfer changed. Check your inventory and the ground nearby.";
                return;
            }
            shell = written;
            notice = "Restocked " + n + ".";
        }
    }
}
