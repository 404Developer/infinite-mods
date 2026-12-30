package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.ColumnCase;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.StorePage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** The independent Trial mod owns its dock. Stowage only sees public ports and item stacks. */
final class PortablePartnerTests {
    private static final int X = 2054, Y = 247, Z = 2053;
    private static final int HUB = 3, HOST = 4, DRAWER = 6, TRUNK = 7, SAFE = 9, FLOOR = 11;
    private static final String POCKET = "Trial_Harness", TRAVEL = "Stowage_Iron_Travel_Trunk";
    private final World world;
    private final PretendPlayer player;
    private final BiConsumer<Boolean, String> check;
    private ItemStack nativeBag, sealed;
    private Registrations bridge;

    PortablePartnerTests(World world, PretendPlayer player, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.player = player;
        this.check = check;
    }

    private void test(boolean ok, String text) { check.accept(ok, "I09 / " + text); }
    private long at(int i) { return pack(X + i, Y, Z); }
    private ItemPort port(int i) { return ItemLookup.find(world, X+i, Y, Z, UP); }
    private ItemPort dock() { return ItemLookup.find(world, X, Y, Z, NORTH.toWorld(Blocks.rotation(world, X, Y, Z))); }
    private static ItemStack pearl(int count) {
        return new ItemStack("Trial_Pearl", count).withMetadata("TrialSerial", Codec.STRING, "West bank");
    }
    private static ItemStack marked() { return pearl(1).withMetadata("TrialLease", Codec.INTEGER, 17); }

    private static SimpleItemContainer holder(ItemStack stack) {
        var tray = new SimpleItemContainer((short) 1);
        tray.setItemStackForSlot((short) 0, stack, false);
        return tray;
    }

    private ItemStack pocket(ItemStack cargo) {
        var tray = holder(new ItemStack(POCKET).withDurability(43).withMetadata("Crew", Codec.STRING, "Finch"));
        var nativeSlots = ItemStackItemContainer.makeContainerWithCapacity(tray, (short) 0, (short) 3);
        if (cargo != null) test(nativeSlots.addItemStackToSlot((short) 0, cargo, true, true).succeeded(), "Fill native bag");
        return tray.getItemStack((short) 0);
    }

    private ItemStack paid(ItemStack item) {
        var plain = new ItemStack(Pack.IRON);
        var bag = Pack.read(plain);
        test(bag.fit(new ItemStack(Pack.DEPOSIT)), "Fit Deposit");
        bag.items().setItemStackForSlot((short) 0, item, false);
        var saved = bag.write(plain);
        test(saved != null, "Save original payment");
        return saved;
    }

    private void put(int i, String id) {
        test(Blocks.place(world,X+i,Y-1,Z,"Rock_Stone",UP)
            && (id == null || Blocks.place(world,X+i,Y,Z,id,UP)), "Support and place " + i);
    }

    private void place() {
        put(0, "Trial_Bench");
        put(HUB, Cabinet.CONTROLLER);
        put(HOST, Cabinet.CHEST);
        put(DRAWER, Cabinet.DRAWER);
        put(TRUNK, TRAVEL);
        put(SAFE, "Furniture_Crude_Chest_Small");
        put(FLOOR, null);
    }

    private void mount() {
        var ref = player.ref().getReference();
        var hot = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte) 0, ref, ref.getStore());
        hot.getInventory().clear();
        player.stand(X + FLOOR + .5, Y, Z + 2.5);
        var shell = paid(marked());
        for (var base : List.of(new ItemStack(Cabinet.CHEST),shell)) {
            hot.getInventory().setItemStackForSlot((short)0,base,false);
            var second = ItemStackItemContainer.makeContainerWithCapacity(hot.getInventory(),(short)0,(short)2);
            test(second.addItemStack(pearl(4)).succeeded(), "Prepare a second inventory on " + base.getItemId());
            var both = hot.getActiveItem();
            test(!PretendPlayer.placeHeld(ref,new Vector3i(X+FLOOR,Y,Z),RotationTuple.NONE)
                && both.equals(hot.getActiveItem()) && port(FLOOR)==null, "A dual owner cannot lose a bag on placement");
        }
        hot.getInventory().setItemStackForSlot((short) 0, shell, false);
        test(PretendPlayer.placeHeld(ref, new Vector3i(X+FLOOR,Y,Z),RotationTuple.NONE), "Place fitted pack");
        var trunk = port(TRUNK);
        var drops = new ArrayList<ItemStack>();
        test(trunk.insert(pearl(7), false) == 7 && ScatterOnBreak.collect(world, at(TRUNK),
            () -> Blocks.place(world,X+TRUNK,Y,Z,"air",UP), drops::add) && drops.size() == 1,
            "Pack one Travel Trunk");
        sealed = drops.getFirst();
        test(Packed.read(sealed).contents().equals(List.of(pearl(7))) && !trunk.canExtract(), "Retire the old trunk port");
        nativeBag = pocket(pearl(3));
        var config = nativeBag.getItem().getItemStackContainerConfig();
        test((config == null || config.getCapacity() == 0) && !Containers.holdsItems(new ItemStack(POCKET)), "No configured slots");
        test(Containers.holdsItems(nativeBag) && Containers.holdsItems(pocket(null)), "Unconfigured native inventory, even empty");
    }

    private void exchanges(ItemStack pack) {
        var original = pocket(pearl(2));
        var owner = holder(original);
        var pocket = ItemStackItemContainer.getContainer(owner, (short) 0);
        var spare = new SimpleItemContainer((short) 1);
        var joined = new CombinedItemContainer(spare, pocket);
        var carrier = holder(pack);
        var direct = ContainerPort.of(pocket);
        test(!Containers.isPortableSlot(joined, (short) 0) && Containers.isPortableSlot(joined, (short) 1)
            && !Containers.swap(carrier,(short)0,joined,(short)1) && !Containers.swap(joined,(short)1,carrier,(short)0)
            && Containers.move(carrier,(short)0,joined,(short)2,1)==0, "No occupied swap or empty slot bypass");
        test(direct.insert(pack,true)==0 && direct.insert(pack,false)==0 && !direct.canInsertAll(List.of(pearl(1),pack))
            && original.equals(owner.getItemStack((short)0)) && pack.equals(carrier.getItemStack((short)0)),
            "Neither owner changed, even with a batch quote");
        var mixed = ContainerPort.of(new CombinedItemContainer(pocket, spare));
        test(Containers.move(carrier,(short)0,mixed,1)==1 && carrier.isEmpty() && pack.equals(spare.getItemStack((short)0))
            && mixed.insert(pack,true)==0 && original.equals(owner.getItemStack((short)0)),
            "A combined inventory can still hold the pack in its ordinary section");
        var change = holder(new ItemStack("Trial_Pearl"));
        test(Containers.swap(change,(short)0,joined,(short)1) && pearl(2).equals(change.getItemStack((short)0))
            && pocket(new ItemStack("Trial_Pearl")).equals(owner.getItemStack((short)0)), "Ordinary native exchange");
    }

    private void bothWays() {
        var top = port(0);
        var pack = paid(pearl(5));
        exchanges(pack);
        test(top.insert(nativeBag, false) == 1, "Dock a filled native inventory");
        var view = dock();
        test(view != null && pearl(3).equals(view.extract(9, i -> true, true)), "Owner reads its own docked slots");
        for (var item : List.of(nativeBag, new ItemStack("Trial_Bag"), new ItemStack("Trial_Satchel"),
                new ItemStack(POCKET).withMetadata("TrialPocket", Codec.STRING, "opaque"),
                pack, sealed, new ItemStack(ColumnCase.ID), new ItemStack(Pack.FIELD))) {
            String name = item.getItemId();
            test(Containers.holdsItems(item) && view.insert(item,true) == 0 && view.insert(item,false) == 0,
                "Trial dock refuses " + name);
            for (int i : new int[]{HUB,HOST,DRAWER,FLOOR}) {
                var input = port(i);
                test(input != null && input.insert(item,true) == 0 && input.insert(item,false) == 0
                    && input.insertStock(item,1,false) == 0, "No insertion through " + i + " / " + name);
            }
            var blank = new ItemStack(Pack.IRON);
            var trial = Pack.read(blank);
            trial.items().setItemStackForSlot((short)0,item,false);
            test(trial.write(blank) == null && !trial.target(item,1), "No paid cargo or template " + name);
        }
        test(view.insert(pearl(2),true)==2 && view.insert(pearl(2),false)==2 && !view.canExtract(),
            "A native write replaces the outer item and retires the old view");
        var mounted = dock();
        var withdrawn = top.extract(1, i -> true, false);
        test(withdrawn.equals(pocket(pearl(5))) && !mounted.canInsert() && mounted.extract(1,i -> true,false)==null,
            "Undock with exact wear, label and cargo");
        nativeBag = withdrawn;
        var old = pocket(pack);
        var owner = holder(old);
        var inner = ItemStackItemContainer.getContainer(owner,(short)0);
        test(ReturnTrip.preview(world,at(HOST),player.ref().getUuid(),new ReturnTrip.Slot(inner,(short)0),null,
            ReturnTrip.Mode.STOW)==null && old.equals(owner.getItemStack((short)0)), "No Return Tag mount through a foreign bag");
        var joined = new CombinedItemContainer(new SimpleItemContainer((short)2), inner);
        test(ReturnTrip.preview(world,at(HOST),player.ref().getUuid(),new ReturnTrip.Slot(joined,(short)2),null,
            ReturnTrip.Mode.STOW)==null && old.equals(owner.getItemStack((short)0)), "A combined view is still a bag");
        test(top.insert(old,false)==1 && pack.equals(dock().extract(1,pack::equals,false)),
            "Recover one pre-existing nested pack through the owner");
        var emptied = top.extract(1,i -> true,false);
        test(emptied.getDurability()==43 && ItemStackItemContainer.getContainer(holder(emptied),(short)0).isEmpty(),
            "Only one withdrawal, native bag still present");
        test(port(SAFE).insert(pack,false)==1 && port(SAFE).insert(sealed,false)==1
            && port(SAFE).insert(nativeBag,false)==1, "Save the three carriers independently");
    }

    private void claim() {
        bridge = new Registrations();
        bridge.record(() -> Containers.registerPortable("Trial_Pearl","TrialLease"));
    }

    private void close() {
        bridge.close();
        bridge = null;
    }

    private void hidden(ItemPort source, String where) {
        var seen = new ArrayList<ItemStack>();
        source.visitStock((sample, n) -> seen.add(sample));
        test(!seen.contains(marked()) && source.extract(1,marked()::equals,true)==null
            && source.extract(1,marked()::equals,false)==null && source.extractStock(marked(),1,false)==0,
            "A newly portable item cannot be enumerated or debited / " + where);
    }

    private void changed() {
        var shelf = port(HOST);
        var drawer = port(DRAWER);
        var placed = port(FLOOR);
        var actor = player.ref().getUuid();
        var shell = paid(marked());
        var owner = holder(shell);
        var slot = new ReturnTrip.Slot(owner,(short)0);
        test(shelf.insert(marked(),false)==1 && drawer.insert(marked(),false)==1, "Two independently paid deposits");
        var trip = ReturnTrip.preview(world,at(HOST),actor,slot,null,ReturnTrip.Mode.STOW);
        test(trip != null && trip.stowed()==1 && trip.current(), "One ordinary offer in preview / "
            + (trip == null ? "not accessible" : trip.problem() + trip.lines()));
        // Replacing the actual owned stack invalidates the old quote even without a policy change.
        var changed = shell.withMetadata("TrialAttachment",Codec.INTEGER,43);
        owner.setItemStackForSlot((short)0,changed,false);
        test(!trip.confirm() && slot.get().equals(changed) && marked().equals(shelf.extract(3,i -> true,true)), "Keep changed payload");
        var fresh = ReturnTrip.preview(world,at(HOST),actor,slot,null,ReturnTrip.Mode.STOW);
        var stale = shelf.stockSources().getFirst();
        var input = shelf.stockInputs(marked()).getFirst();
        test(fresh.stowed()==1 && stale.extract(1,marked()::equals,true)!=null, "Both old views still active");
        var changing = new java.util.AbstractList<ItemStack>() {
            @Override public int size() { return 2; }
            @Override public ItemStack get(int index) {
                if (index == 0) return marked();
                if (bridge == null) claim();
                return pearl(1);
            }
        };
        test(shelf.canInsertAll(List.of(marked(),pearl(1))) && !shelf.canInsertAll(changing) && bridge!=null,
            "A bridge attached between two offers cancels the whole batch");
        close();
        test(stale.extract(1, item -> { claim(); return true; }, false)==null && bridge!=null,
            "Re-entrant declaration cancels extraction");
        try {
            hidden(stale,"held source");
            hidden(port(HUB),"controller");
            hidden(drawer,"drawer");
            hidden(placed,"placed pack");
            test(!input.canInsert() && input.insert(marked(),false)==0 && !fresh.current()
                && slot.get().equals(changed), "Old input and preview retire");
            test(!Cabinet.toggleLock(world,at(DRAWER),actor,marked()), "No new template from the occupied drawer");
            test(!Containers.holdsItems(pearl(1)) && shelf.insert(pearl(2),false)==2
                && pearl(2).equals(shelf.extract(9,pearl(2)::equals,false)), "Bare partner cargo remains usable");
            var restored = Pack.read(slot.get());
            test(restored != null && restored.total(marked())==1 && !restored.target(marked(),1)
                && restored.pickup(marked())==0, "Paid opaque item remains recoverable");
            restored.items().setItemStackForSlot((short)1,marked(),false);
            test(restored.write(slot.get())==null && slot.get().equals(changed), "No duplicated retained carrier");
        } finally { close(); }
        test(!fresh.confirm() && slot.get().equals(changed), "Reopening a bridge cannot revive the quote");
        test(placed.extract(1, item -> { claim(); return true; },false)==null && bridge!=null,
            "Re-entrant declaration cancels the placed pack debit");
        close();
        test(marked().equals(placed.extract(1,marked()::equals,true)) && marked().equals(shelf.extract(1,i->true,true))
            && marked().equals(drawer.extract(1,i->true,true)), "Exactly three real units retained");
        var last = ReturnTrip.preview(world,at(HOST),actor,slot,null,ReturnTrip.Mode.STOW);
        test(last.stowed()==1 && last.confirm() && !last.confirm() && Pack.read(slot.get()).total(marked())==0
            && marked().withQuantity(2).equals(shelf.extract(2,i->true,false)) && shelf.extract(1,i->true,true)==null,
            "One payment on a fresh quote");
    }

    private void recover() {
        var ref = player.ref().getReference();
        var belt = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var pockets = ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        belt.clear();
        pockets.clear();
        belt.setItemStackForSlot((short)0,paid(marked()),false);
        var withdrawn = port(SAFE).extract(1,nativeBag::equals,false);
        test(nativeBag.equals(withdrawn), "Retrieve the saved harness");
        belt.setItemStackForSlot((short)1,withdrawn,false);
        claim();
        var view = StorePage.carried(world,player.ref());
        test(view != null, "Open a saved pack after a provider attaches");
        player.open(view);
    }

    void play(int step) {
        switch (step) {
            case 0 -> place();
            case 5 -> mount();
            case 12 -> bothWays();
            case 18 -> changed();
            case 23 -> recover();
            case 28 -> player.click("Belt",1,false);
            case 32 -> player.click("Cargo",0,false);
            case 36 -> {
                var ref = player.ref().getReference();
                var belt = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
                var pockets = ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
                test(Pack.read(belt.getItemStack((short)0)).items().isEmpty() && nativeBag.equals(belt.getItemStack((short)1))
                    && Containers.stacks(pockets).equals(List.of(marked())), "Recover by hand without accepting a second bag");
                player.dismiss();
                close();
                test(Containers.move(belt,(short)1,port(SAFE),1)==1, "Store the same harness again");
                belt.clear();
                pockets.clear();
            }
            case 42 -> verify();
        }
    }

    void verify() {
        var archive = port(SAFE);
        var bag = archive.extract(1,s -> Pack.IRON.equals(s.getItemId()),true);
        var trunk = archive.extract(1,s -> TRAVEL.equals(s.getItemId()),true);
        var harness = archive.extract(1,s -> POCKET.equals(s.getItemId()),true);
        test(Pack.read(bag).total(pearl(1))==5 && Packed.read(trunk).contents().equals(List.of(pearl(7)))
            && harness.equals(pocket(pearl(5))) && Containers.holdsItems(harness),
            "Two independent owners, sealed trunk and exact wear across restart");
        test(port(HOST).insert(harness,false)==0 && port(FLOOR).insert(harness,false)==0,
            "Native metadata survives restart without a bridge");
        test(marked().equals(port(DRAWER).extract(1,i->true,true))
            && marked().equals(port(FLOOR).extract(1,i->true,true)), "Both conditional payloads before registration");
        claim();
        try {
            hidden(port(DRAWER),"restored drawer");
            hidden(port(FLOOR),"restored pack");
        } finally { close(); }
    }
}
