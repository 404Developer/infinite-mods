package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

/** A one-use paid edit of two actual player slots. No crafting grid or detached item owns the inventory. */
final class Refit {
    private final Slot source, target;
    private final ItemStack payment, original, result;
    private final long policy;
    private boolean used;
    final String title, name;
    final int from, to, socket;
    private final Cabinet store;
    private final Pack bag;

    private Refit(Slot source, Slot target, ItemStack payment, ItemStack original, ItemStack result,
                  long policy, int from, int socket, Cabinet store, Pack bag) {
        this.source = source;
        this.target = target;
        this.payment = payment;
        this.original = original;
        this.result = result;
        this.policy = policy;
        this.from = from;
        this.socket = socket;
        this.store = store;
        this.bag = bag;
        title = store == null ? StoreKind.TIERS.get(PackCanvas.SHELLS.get(result.getItemId()).grade()) + " Pack"
            : store.spec().title();
        name = store == null ? bag.name() : store.name();
        to = store == null ? bag.items().getCapacity() : store.slots();
    }

    static int grade(ItemStack item) {
        if (ItemStack.isEmpty(item)) return -1;
        int grade = StoreKind.grade(item.getItemId());
        return grade >= 0 && Cargo.allowed(item) && Cargo.same(item,new ItemStack(item.getItemId())) ? grade : -1;
    }

    static boolean kit(ItemStack item) { return grade(item) > 0; }

    static boolean material(ItemStack item, Carry carry) {
        return kit(item) || FittingRule.read(item) != null && Supply.permitted(item,carry.player());
    }

    static boolean personal(Carry carry, Slot slot) {
        return carry != null && slot != null && slot.parent() == null
            && (slot.container() == carry.bar() || slot.container() == carry.pockets())
            && slot.index() >= 0 && slot.index() < slot.container().getCapacity();
    }

    private static Carry owner(Carry carry) {
        if (carry.player() == null) return carry.world() == null ? carry : null;
        var live = Carry.of(carry.world(),carry.player());
        return live != null && live.bar() == carry.bar() && live.pockets() == carry.pockets()
            && live.active() == carry.active() ? live : null;
    }

    static boolean current(Carry carry) { return owner(carry) != null; }

    static boolean near(Carry carry, long pos) {
        var live = owner(carry);
        return live != null && live.at() != null && live.at().distanceSquared(
            BlockPos.x(pos)+.5,BlockPos.y(pos)+.5,BlockPos.z(pos)+.5) <= 36;
    }

    String destination(Carry carry) {
        return (target.container() == carry.bar() ? "Belt " : "Pockets ") + (target.index()+1);
    }

    private static boolean standalone(Cabinet tray) {
        return tray != null && !tray.channel() && !tray.shared && tray.partner() == null && !tray.frozen()
            && tray.links().parent() == null && tray.links().size() == 0 && tray.intact();
    }

    /** Only the ordinary store envelope is writable. Leave recovery receipts and foreign payloads alone. */
    @SuppressWarnings("deprecation")
    private static Cabinet portable(ItemStack item) {
        var kind = StoreKind.of(item.getItemId());
        if (kind == null || !StoreKind.blocks().contains(kind.id()) || !kind.id().equals(item.getItemId())
                || kind.rack() || kind.family() == StoreKind.Family.CONTROLLER || kind.armoury() || kind.echo()) return null;
        var meta = item.getMetadata();
        if (meta == null || meta.isEmpty()) {
            if (!Cargo.same(item,new ItemStack(kind.id()))) return null;
            var empty = Cabinet.CODEC.decode(new BsonDocument("Kind",new BsonString(kind.id())));
            empty.id = UUID.randomUUID();
            return empty;
        }
        if (meta.size() != 1 || !meta.isDocument(Packed.KEY)
                || meta.getDocument(Packed.KEY).containsKey(RecoveryShell.RECOVERY)) return null;
        return Packed.read(item);
    }

    static Refit preview(Carry carry, Slot source, Slot target) {
        if (!personal(carry,source) || !personal(carry,target) || source.equals(target) || !current(carry)
                || !source.equals(carry.hand())) return null;
        long policy = FittingProviders.revision();
        var part = source.get();
        var item = target.get();
        if (!material(part,carry) || !Cargo.resolved(item) || item.getQuantity() != 1 || Channels.bound(item)
                || Containers.hasAttachedInventory(item) || !RecoveryShell.fits(item)) return null;
        boolean kit = kit(part);
        int socket = -1;
        if (Pack.isPack(item)) {
            if (Packed.sealed(item) || Cistern.sealed(item)) return null;
            var pack = Pack.read(item);
            if (pack == null) return null;
            int capacity = pack.items().getCapacity();
            if (kit) {
                if (!pack.upgrade(part.getItemId())) return null;
            } else {
                socket = free(pack.sockets());
                if (socket < 0 || !pack.fit(part,carry.player())) return null;
            }
            var written = pack.write(item);
            return written == null ? null : new Refit(source,target,part,item,written,policy,capacity,socket,null,pack);
        }
        var tray = portable(item);
        if (!standalone(tray)) return null;
        int capacity = tray.slots();
        if (kit) {
            tray = tray.resized(tray.spec().upgrade(part.getItemId()));
            if (tray == null) return null;
        } else {
            if (!tray.supportsGear()) return null;
            var gear = tray.gear();
            socket = free(gear);
            if (socket < 0 || !StoreGear.install(gear,part,carry) || !tray.gear(gear)) return null;
        }
        var shell = new ItemStack(tray.spec().id());
        boolean plain = kit && !Packed.sealed(item);
        var written = plain ? shell : Packed.write(tray,shell);
        if (written == null || !plain && !exact(tray,written)) return null;
        return new Refit(source,target,part,item,written,policy,capacity,socket,tray,null);
    }

    private static int free(com.hypixel.hytale.server.core.inventory.container.ItemContainer sockets) {
        for (short i = 0; i < sockets.getCapacity(); i++) if (ItemStack.isEmpty(sockets.getItemStack(i))) return i;
        return -1;
    }

    private static boolean exact(Cabinet tray, ItemStack written) {
        var check = Packed.read(written);
        return standalone(check) && Cabinet.CODEC.encode(tray,new ExtraInfo()).equals(Cabinet.CODEC.encode(check,new ExtraInfo()));
    }

    static List<ItemStack> display(Cabinet tray, int page) {
        var cargo = StackSpace.display(tray.space(),tray.items(),page*27);
        for (int i = 0; i < cargo.size() && page*27+i < tray.slots(); i++) {
            int cell = page*27+i;
            var linked = tray.linked(cell);
            if (linked != null) cargo.set(i,linked.display(cell));
        }
        return cargo;
    }

    List<ItemStack> display(int page) {
        return store == null ? StackSpace.display(bag.space(),bag.items(),page*27) : display(store,page);
    }

    private boolean valid(Carry carry) {
        if (!personal(carry,source) || !personal(carry,target) || !source.equals(carry.hand()) || !current(carry)
                || target.get() != original || Channels.bound(original) || Containers.hasAttachedInventory(original)
                || policy != FittingProviders.revision() || !material(payment,carry)) return false;
        if (bag != null) return Pack.read(original) != null && Pack.read(result) != null;
        return standalone(portable(original)) && (Packed.sealed(result) ? exact(store,result)
            : !Containers.hasAttachedInventory(result) && Cargo.resolved(result));
    }

    boolean pay(Carry carry) {
        if (used) return false;
        used = true;
        if (!valid(carry) || !Workshop.pay(source,payment,1)) return false;
        boolean committed = false;
        try {
            // Inventory listeners can replace either slot, revoke a provider or move the player.
            committed = valid(carry) && policy == FittingProviders.revision() && target.replace(original,result);
            return committed;
        } finally {
            if (!committed) carry.recover(payment.withQuantity(1));
        }
    }
}
