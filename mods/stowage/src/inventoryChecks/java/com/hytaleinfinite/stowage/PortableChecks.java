package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.bson.BsonDocument;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class PortableChecks {
    private PortableChecks() {}

    private static Cabinet tray() { return NetworkChecks.create(Cabinet.CHEST); }

    private static ItemStack extra(String id) {
        return new ItemStack(id, 1, BsonDocument.parse("{Container:{Capacity:3,Items:[]}}"));
    }

    private static void unavailable(Map<String,Item> items) {
        var item = new ItemStack("Fixture_Other").withMetadata("Serial", Codec.STRING, "S-41");
        var store = tray();
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        check(store.put(item,false)==1 && bag.manual(item)==1, "Ordinary partner equipment before removal");
        var saved = bag.write(shell);
        var sealed = Packed.write(store, new ItemStack(Cabinet.CHEST));
        check(saved!=null && sealed!=null, "Paid originals saved");
        // Only change the local, synthetic item map installed by InventoryChecks.
        var removed = items.remove(item.getItemId());
        try {
            check(!Cargo.resolved(item) && !Cargo.allowed(item) && Pack.read(saved)==null && Packed.read(sealed)==null,
                "Uninstalled partners cannot be decoded as ordinary or empty");
            check(store.take(1,i -> true,false)==null && bag.write(saved)==null,
                "No old view can debit an unresolved item");
        } finally {
            items.put(item.getItemId(), removed);
        }
        check(Pack.read(saved).total(item)==1 && Packed.read(sealed).contents().equals(List.of(item))
            && item.equals(store.take(1,i -> true,false)), "Restoring the same item restores the exact saved cargo");
    }

    private static void replacement(ItemStack offer, ItemStack changed) {
        var source = new SimpleItemContainer((short)1);
        source.setItemStackForSlot((short)0, offer, false);
        var receiver = new ItemPort() {
            @Override public int insert(ItemStack item, boolean simulate) {
                check(simulate, "Do not pay the old quote");
                source.setItemStackForSlot((short)0, changed, false);
                return 1;
            }
            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
        };
        check(Containers.move(source,(short)0,receiver,1)==0 && changed.equals(source.getItemStack((short)0)),
            "Changing a source into a carrier during preview leaves it intact");
    }

    private static void services() {
        var pack = Pack.read(new ItemStack(Pack.IRON));
        check(pack.fit(new ItemStack(Fitting.CELL.id)) && pack.fit(new ItemStack(Fitting.TANK.id)), "Two paid units");
        var cell = PackUnit.of(pack, Fitting.CELL);
        var tank = PackUnit.of(pack, Fitting.TANK);
        var water = new ItemStack(LiquidMeasure.WATER);
        var body = new FluidStore(2000);
        check(CisternPage.quote(body,water,true)!=null, "Standard water measure");
        var bridge = new Registrations();
        var unit = new ItemStack("Fixture_Other").withMetadata("Case", Codec.STRING, "owner");
        cell.stored = 700;
        var charging = Rechargeable.register(item -> {
            if (!unit.getItemId().equals(item.getItemId())) return null;
            long n = java.util.Objects.requireNonNullElse(item.getFromMetadataOrNull("Units", Codec.LONG), 0L);
            return new Rechargeable(n, 1000, 100, true, paid -> {
                bridge.record(() -> Containers.registerPortable(unit.getItemId(), "Case"));
                return new ItemStack(unit.getItemId()).withMetadata("Units", Codec.LONG, paid);
            });
        });
        try {
            check(cell.service(unit,false)==null && cell.stored==700 && Containers.holdsItems(unit),
                "A charger cannot change the input contract and consume an attached case");
            bridge.record(() -> Containers.registerPortable(LiquidMeasure.BUCKET));
            check(CisternPage.quote(body,water,true)==null && tank.service(water,false)==null
                && body.amount()==0 && tank.stored==0, "A returned measure cannot be a new bag");
            bridge.record(() -> Containers.registerPortable(LiquidMeasure.WATER));
            check(CisternPage.quote(body,water,true)==null && tank.service(water,false)==null
                && body.amount()==0 && tank.stored==0, "No exchange with a declared bag");
        } finally {
            charging.run();
            bridge.close();
        }
        check(CisternPage.quote(body,water,true)!=null && tank.service(water,false)!=null && tank.stored==1000,
            "Restoring normal measures reopens service");
    }

    @SuppressWarnings("deprecation")
    private static void savedStores(ItemStack marker) {
        var other = marker.withMetadata("Serial",Codec.STRING,"second");
        var trunk = NetworkChecks.create("Stowage_Iron_Travel_Trunk");
        check(trunk.put(marker,false)==1 && trunk.put(other,false)==1, "Two distinct trunk deposits");
        var shell = Packed.write(trunk, new ItemStack(trunk.spec().id()));
        var planned = tray();
        planned.plan("Reserve", 0, marker);
        check(planned.put(marker,false)==1 && planned.reserved(0), "Old sample matches its paid slot");
        var plan = Cabinet.CODEC.encode(planned);
        var lot = tray();
        check(lot.put(marker.withQuantity(3), false)==3, "Ordinary stack before attachment");
        var drawer = NetworkChecks.create(StoreKind.COMPACT + 2);
        var low = new ItemStack(Compactor.FIBRE);
        check(drawer.acceptAmount(low,101,false)==101 && drawer.count(1)==25 && drawer.toggleLock(0,null),
            "A locked base, a partial bundle and more than one stack");
        var frozen = Cabinet.CODEC.encode(drawer);
        var bridge = new Registrations();
        try {
            bridge.record(() -> Containers.registerPortable(marker.getItemId(), "Trial"));
            bridge.record(() -> Containers.registerPortable(Compactor.FIBRE));
            var empty = new SimpleItemContainer((short)1);
            var receiver = ContainerPort.of(empty);
            check(lot.withdraw(0,1,receiver)==0 && empty.isEmpty() && lot.withdraw(0,3,receiver)==3
                && marker.withQuantity(3).equals(empty.getItemStack((short)0)), "Do not split an attached payload");
            var before = Packed.read(shell);
            before.debit((short)0,1);
            var partial = Packed.write(before,shell);
            check(partial!=null && Packed.read(partial).contents().equals(List.of(other)),
                "One retained stack may remain in its original slot");
            before.items().setItemStackForSlot((short)1,marker,false);
            check(Packed.write(before,partial)==null, "No replacement in the surviving slot");
            before = Packed.read(partial);
            before.debit((short)1,1);
            check(Packed.read(Packed.write(before,partial)).contents().isEmpty(), "Old trunk fully recoverable");
            var loaded = Cabinet.CODEC.decode(plan);
            check(loaded.available() && loaded.reserved(0) && loaded.take(1,i->true,false)==null,
                "A remembered sample is inert on load");
            loaded.plan("Reserve",0,null);
            loaded.plan("Remember",0,null);
            loaded.plan("Reserve",0,null);
            check(!loaded.reserved(0) && loaded.remembered(0)==null && Cabinet.CODEC.decode(Cabinet.CODEC.encode(loaded)).available(),
                "An unsafe slot can be cleared and cannot become an invalid reservation");
            var cold = Cabinet.CODEC.decode(frozen);
            var sink = new SimpleItemContainer((short)2);
            check(cold.available() && cold.count(0)==101 && cold.count(1)==0 && cold.take(1,i->true,false)==null
                && cold.withdraw(1,1,ContainerPort.of(sink))==0 && sink.isEmpty() && Packed.write(cold,new ItemStack(cold.spec().id()))==null,
                "No batch, derived form or fresh seal from a reclassified base");
            var broken = Packed.drops(cold);
            var restored = broken.size()==1 ? Packed.read(broken.getFirst()) : null;
            check(restored!=null && restored.count(0)==101 && restored.toggleLock(0,null) && !restored.toggleLock(0,null)
                && restored.withdraw(0,64,ContainerPort.of(sink))==64 && restored.withdraw(0,64,ContainerPort.of(sink))==37
                && restored.count(0)==0 && Cargo.count(sink,low)==101, "One safe break and exact base-unit recovery");
        } finally { bridge.close(); }
        check(drawer.count(0)==101 && drawer.count(1)==25,"Restoring the contract restores the derived form");
    }

    private static void machineAndPocket(ItemStack sample) {
        class Socket extends SimpleItemContainer implements Containers.Intake {
            Socket() { super((short) 1); }
            @Override public int roomFor(ItemStack item) { return isEmpty() ? 1 : 0; }
        }
        var holder = new SimpleItemContainer((short) 1);
        holder.setItemStackForSlot((short) 0, sample, false);
        var pocket = ItemStackItemContainer.makeContainerWithCapacity(holder, (short) 0, (short) 1);
        var socket = new Socket();
        var mixed = new CombinedItemContainer(pocket, socket);
        var port = ContainerPort.of(mixed);
        var carrier = extra(sample.getItemId()).withQuantity(3);
        check(port.insert(carrier, true) == 1 && pocket.isEmpty() && socket.isEmpty(),
            "One carrier fits the machine only, with no write during preview");
        check(port.insert(carrier, false) == 1 && socket.getItemStack((short) 0).equals(carrier.withQuantity(1))
            && port.insert(carrier, false) == 0 && pocket.isEmpty(), "No overflow to the native bag");
        socket.removeItemStackFromSlot((short) 0);
        var source = new SimpleItemContainer((short) 1);
        source.setItemStackForSlot((short) 0, sample.withQuantity(3), false);
        check(Containers.move(source, (short) 0, mixed, (short) 1, 3) == 1
            && source.getItemStack((short) 0).getQuantity() == 2 && socket.getItemStack((short) 0).equals(sample),
            "A direct transfer into a combined inventory respects the machine intake");
        var plain = ContainerPort.of(new CombinedItemContainer(new Socket()));
        check(plain.insert(sample.withQuantity(3), true) == 1 && plain.insert(sample.withQuantity(3), false) == 1
            && plain.insert(sample, false) == 0, "A combined tray limits ordinary ore too");
    }

    static void run(String ore, Map<String,Item> items) {
        unavailable(items);
        services();
        var pack = new ItemStack(Pack.IRON);
        var deposit = new ItemStack(Pack.DEPOSIT);
        var plain = new ItemStack(ore);
        machineAndPocket(plain);
        var other = plain.withMetadata("Container", Codec.STRING, "measured");
        var marker = plain.withMetadata("Trial", Codec.STRING, "external");
        savedStores(marker);
        var carrier = extra(ore);
        replacement(plain, carrier);
        var store = tray();
        var tag = new ItemStack(Pack.TAG);
        check(Cargo.allowed(other) && !Containers.holdsItems(other) && !Containers.holdsItems(plain),
            "A name or unrelated field is not an inventory");
        check(Pack.read(extra(Pack.IRON)) == null && !Pack.read(pack).fit(extra(Pack.DEPOSIT))
            && !StoreGear.install(new SimpleItemContainer((short)1),extra(Pack.DEPOSIT)) && !ReturnTrip.isTag(extra(Pack.TAG)) && ReturnTrip.isTag(tag),
            "No second inventory on a shell, built-in fitting or tag");
        for (var foreign : List.of(carrier, new ItemStack(ore,1,BsonDocument.parse("{Container:{Capacity:4}}")),
                new ItemStack(ore,1,BsonDocument.parse("{Container:{Items:[{malformed:false}]}}")),
                plain.withMetadata("KineticCartV1",Codec.STRING,"opaque"))) {
            var bag = Pack.read(pack);
            var filter = FittingRule.read(deposit);
            check(Containers.holdsItems(foreign) && !Cargo.allowed(foreign) && !Cargo.automatic(foreign)
                && !filter.sample(foreign,4) && !bag.target(foreign,1) && bag.manual(foreign)==0
                && store.put(foreign,true)==0 && store.put(foreign,false)==0, "Inventory cannot become a sample or ordinary cargo");
            bag.items().setItemStackForSlot((short)0, foreign, false);
            check(bag.write(pack)==null, "A direct slot edit cannot introduce another inventory");
        }
        check(store.put(marker,false)==1, "Opaque cargo is inert until deliberately registered");
        var taped = Packed.write(store,new ItemStack(Cabinet.CHEST));
        var bag = Pack.read(pack);
        check(bag.manual(marker)==1, "Store a bare partner item");
        var before = bag.write(pack);
        var plans = new WildsPlans();
        var shopping = Pack.read(pack);
        check(shopping.target(marker,1) && plans.save(0,"West",shopping), "Store a plain template");
        var child = Pack.read(pack);
        check(child.fit(new ItemStack(Fitting.NEST.id)) && child.manual(before)==1, "Deliberate nesting");
        var owner = new SimpleItemContainer((short)1);
        owner.setItemStackForSlot((short)0,child.write(pack),false);
        var parent = new ReturnTrip.Slot(owner,(short)0);
        var stale = parent.child(parent.get(), (short)0);
        check(stale != null && stale.get() != null,"Nested view before a provider change");
        var upgrading = Pack.read(pack);
        check(upgrading.upgrade(StoreKind.kit("Gold")), "Prepare an upgrade");
        var mount = new Registrations();
        try {
            mount.record(() -> Containers.registerPortable(Pack.IRON));
            check(upgrading.write(pack)==null, "Changing the shell ID cannot remove another provider's claim");
        } finally { mount.close(); }
        var port = new Registrations();
        try {
            port.record(() -> Containers.registerPortable(ore,"Trial"));
            check(stale.get()==null && !plans.apply(0,Pack.read(pack)) && !plans.save(1,"East",shopping),
                "Paid or opaque items cannot be copied by stale templates or nested views");
            check(Cargo.allowed(plain) && !Cargo.allowed(marker) && !Cargo.allowed(carrier), "Conditional registration");
            var original = Packed.read(taped);
            var sink = new SimpleItemContainer((short)1);
            check(original!=null && original.take(1,s -> true,false)==null
                && Packed.write(original,new ItemStack(Cabinet.CHEST))==null
                && original.withdraw(0,1,ContainerPort.of(sink))==1 && marker.equals(sink.getItemStack((short)0))
                && original.contents().isEmpty(), "An old seal is recoverable by hand only");
            var loaded = Pack.read(before);
            check(loaded!=null && loaded.write(pack)==null && loaded.write(before)!=null,
                "Keep the exact original pack, do not move a retained carrier into a new shell");
            var fresh = Pack.read(pack);
            check(fresh.fit(new ItemStack(Fitting.NEST.id)) && fresh.manual(before)==0, "No indirect insertion in a parent");
            fresh.items().setItemStackForSlot((short)0,before,false);
            check(fresh.write(pack)==null,"A nested slot edit cannot clone a retained carrier");
            loaded.items().setItemStackForSlot((short)0,marker.withMetadata("Trial",Codec.STRING,"changed"),false);
            check(loaded.write(before)==null,"Payload replacement refused");
            loaded.items().setItemStackForSlot((short)0,ItemStack.EMPTY,false);
            check(Pack.read(loaded.write(before)).items().isEmpty(),"Whole original can leave");
        } finally { port.close(); }
        check(stale.get()==null && Pack.read(before).total(marker)==1 && plans.apply(0,Pack.read(pack))
            && !Containers.holdsItems(marker) && Containers.holdsItems(carrier), "No revival, new views follow current declarations");
    }
}
