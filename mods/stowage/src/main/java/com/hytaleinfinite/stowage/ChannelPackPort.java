package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** A carried shell is never a port. A placed shell retains its own live permission check. */
final class ChannelPackPort implements ItemPort {
    private final PlacedPack pack;
    private final ItemStack shell;
    private final UUID id;
    private final World world;
    private final long pos;
    private final Direction face;

    private ChannelPackPort(PlacedPack pack, World world, long pos, Direction face, UUID id) {
        this.pack = pack;
        this.world = world;
        this.pos = pos;
        this.face = face;
        this.id = id;
        shell = pack.slot().get();
    }

    static ItemPort open(PlacedPack pack, World world, long pos, Direction face) {
        var shell = pack.slot().get();
        if (!Channels.validBag(shell)) return null;
        var ledger = Channels.resolve(shell.getItemId(), Channels.token(shell));
        return ledger == null ? null : new ChannelPackPort(pack, world, pos, face, ledger.id());
    }
    private Cabinet view() {
        if (!pack.live(world, pos, face, null) || shell != pack.slot().get()) return null;
        var current = Channels.resolve(shell.getItemId(), Channels.token(shell));
        // The live bank preserves its key object through edits. A reopened bank expires this handle.
        return current == null || current.id() != id ? null : current.tray();
    }
    @Override public Object storageKey(long adjacent) { return new Wall.Group(Set.of(id)); }
    @Override public long storageBase(long adjacent) { return pos; }
    @Override public boolean canInsert() { return view() != null; }
    @Override public boolean canExtract() { return view() != null; }
    @Override public List<ItemPort> stockSources() { return canExtract() ? List.of(this) : List.of(); }
    @Override public List<ItemPort> stockInputs(ItemStack sample) {
        return canInsert() && Cargo.automatic(sample) ? List.of(this) : List.of();
    }
    @Override public boolean designated(ItemStack sample) {
        var current = view();
        return current != null && Cargo.automatic(sample) && current.quantity(sample) > 0;
    }
    @Override public void visitStock(BiConsumer<ItemStack, Long> sink) {
        var current = view();
        if (current != null) current.report((sample, n) -> { if (Cargo.automatic(sample)) sink.accept(sample, n); });
    }
    @Override public int previewInsertFrom(ItemPort source, ItemStack offer) {
        if (source.storageKey(Long.MIN_VALUE) instanceof Wall.Group g && g.ids().contains(id)) return 0;
        return insert(offer, true);
    }
    @Override public boolean canInsertAll(List<ItemStack> offers) {
        var current = view();
        if (current == null || offers.isEmpty()) return false;
        var copy = current.clone();
        for (var stack : offers) if (!Cargo.automatic(stack) || copy.put(stack, false) != stack.getQuantity()) return false;
        return view() == current;
    }
    @Override public int insert(ItemStack offer, boolean simulate) {
        return !Cargo.automatic(offer) ? 0 : insertStock(offer.withQuantity(1), offer.getQuantity(), simulate);
    }
    @Override public boolean bulkStock() { return true; }
    @Override public int insertStock(ItemStack sample, int amount, boolean simulate) {
        return move(sample, amount, true, simulate);
    }
    @Override public int extractStock(ItemStack sample, int amount, boolean simulate) {
        return move(sample, amount, false, simulate);
    }
    private int move(ItemStack sample, int amount, boolean add, boolean simulate) {
        var current = view();
        if (current == null || !Cargo.automatic(sample)) return 0;
        var copy = simulate ? current : current.clone();
        int n = add ? copy.acceptAmount(sample, amount, simulate) : copy.withdrawAmount(sample, amount, simulate);
        return n > 0 && (simulate || Channels.replace(current, copy)) ? n : 0;
    }
    @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
        var current = view();
        if (current == null) return null;
        var copy = simulate ? current : current.clone();
        var item = copy.take(max, s -> Cargo.automatic(s) && filter.test(s) && view() == current, simulate);
        return item == null || simulate || Channels.replace(current, copy) ? item : null;
    }
}
