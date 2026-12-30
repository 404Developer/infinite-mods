package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class DisposalChecks {
    private DisposalChecks() {}

    private static String edit(GearPanel page, SimpleItemContainer tray, String action, ItemStack sample) {
        return page.edit(tray, action, sample, 0, true);
    }

    private static boolean armed(SimpleItemContainer tray) {
        return FittingRule.read(tray.getItemStack((short)0)).bin.armed();
    }

    private static void review(GearPanel page, SimpleItemContainer tray) {
        check(edit(page,tray,"RigOption5",null).contains("Check the rule") && !armed(tray), "Review never arms a bin");
        edit(page,tray,"RigOption4",null);
        check(armed(tray), "Separate confirm action arms an unchanged rule");
    }

    @SuppressWarnings("deprecation")
    static void run(String metal, String light) {
        var ore = new ItemStack(metal, 6);
        var changed = new ItemStack(metal, 3, new BsonDocument("Stamp", new BsonInt32(9)));
        var torch = new ItemStack(light, 5);
        for (var id : List.of(Fitting.DISPOSAL.id, Fitting.DISPOSAL.upgrade)) {
            var shell = new ItemStack(Pack.IRON);
            var bag = Pack.read(shell);
            check(bag.fit(new ItemStack(id)), "Mount " + id);
            var tray = bag.sockets();
            var page = new GearPanel();
            page.enter("");
            check(!armed(tray) && !Disposal.eligible(shell) && !Disposal.eligible(new ItemStack(LiquidMeasure.WATER)),
                "No portable container or filled bucket in a deletion rule");
            edit(page,tray,"RigConfig",null);
            edit(page,tray,"RigOption0",null);
            check(edit(page,tray,"RigOption5",null).contains("allow list") && !armed(tray), "Explicit allow list required");
            edit(page,tray,"RigConfig",null);
            edit(page,tray,"Sample",ore);
            edit(page,tray,"RigConfig",null);
            edit(page,tray,"RigOption5",null);
            edit(page,tray,"RigOption5",null);
            check(!armed(tray), "A repeated review click cancels");
            edit(page,tray,"RigOption5",null);
            edit(page,tray,"RigOption1",null);
            edit(page,tray,"RigOption4",null);
            check(!armed(tray), "A changed source invalidates review");
            review(page,tray);
            var paid = tray.getItemStack((short)0);
            var old = FittingRule.read(paid);
            var hardware = new ItemStack(DrawerFittings.PREFIX + "8");
            old.samples.setItemStackForSlot((short)0,hardware,false);
            tray.setItemStackForSlot((short)0,paid.withMetadata(FittingRule.DATA,old),false);
            var recovered = Pack.read(bag.write(shell));
            check(recovered != null && !armed(recovered.sockets())
                && recovered.manual(hardware)==1 && recovered.total(hardware)==1,
                "Old destructive hardware rule disarms without locking the pack");
            tray.setItemStackForSlot((short)0,paid,false);
            check(bag.manual(ore)==6 && Cargo.count(bag.items(),ore)==6, "Overflow mode keeps what fits");
            for (short i = 1; i < bag.items().getCapacity(); i++) bag.items().setItemStackForSlot(i,torch,false);
            bag.items().setItemStackForSlot((short)0,ore.withQuantity(ore.getItem().getMaxStack()-2),false);
            var receipt = new Disposal.Receipt();
            check(bag.manual(ore,receipt)==6 && receipt.message(6,"").contains("Discarded 4")
                && Cargo.count(bag.items(),ore)==ore.getItem().getMaxStack(), "Only four excess units discarded");
            check(bag.manual(changed)==0 && bag.insert(ore)==0 && bag.collect(ore)==6,
                "No variant, ordinary port or matching return fallback");
            check(bag.fromPort(ore,6)==0, "An existing manual or collector consent does not authorise pipes");
            edit(page,tray,"RigOption3",null);
            check(!armed(tray) && edit(page,tray,"RigOption5",null).contains("PERMANENT LOSS") && bag.fromPort(ore,6)==0,
                "New pipe scope needs its own review");
            edit(page,tray,"RigOption4",null);
            var placed = Pack.read(bag.write(shell));
            check(placed != null && placed.fromPort(ore,6)==6 && placed.fromPort(changed,3)==0
                && placed.insertAmount(ore,6)==0 && Disposal.preserve(() -> placed.fromPort(ore,6))==0
                && Cargo.count(placed.items(),ore)==ore.getItem().getMaxStack(),
                "Only paid, matching automatic overflow may be discarded in a placed pack");
            edit(page,tray,"RigOption2",null);
            check(!armed(tray), "More destructive scope disarms first");
            review(page,tray);
            bag.items().clear();
            check(bag.manual(ore)==6 && bag.collect(ore)==6 && bag.items().isEmpty()
                && bag.insert(ore)==6 && Cargo.count(bag.items(),ore)==6,
                "Whole-match mode acts on hand and collector only");
            var restored = Pack.read(bag.write(shell));
            check(restored != null && armed(restored.sockets()) && restored.manual(ore)==6 && Cargo.count(restored.items(),ore)==6,
                "Persist reviewed settings and real stock independently");
            var broad = FittingRule.read(tray.getItemStack((short)0));
            broad.mode = FittingRule.Mode.TYPE;
            check(Disposal.admit(broad,changed,true,() -> 1,null)==1
                && Disposal.admit(broad,changed,false,() -> 0,null)==0,
                "Broad manual and collector rules leave marked excess at source");
            check(broad.sample(changed,4) && Disposal.admit(broad,changed,false,() -> 0,null)==3,
                "An identical custom sample explicitly authorises that variant");
            var lifted = tray.getItemStack((short)0);
            var again = Pack.read(shell);
            check(again.fit(lifted) && !armed(again.sockets()) && again.manual(ore)==6 && Cargo.count(again.items(),ore)==6,
                "Transplanted fittings arrive disarmed");
            var store = NetworkChecks.create(Cabinet.CHEST);
            var gear = store.gear();
            check(StoreGear.install(gear,lifted) && !armed(gear) && store.gear(gear), "Store installation is disarmed");
            var ctrl = new GearPanel();
            ctrl.enter("");
            edit(ctrl,gear,"RigConfig",null);
            review(ctrl,gear);
            check(store.gear(gear) && store.intake(0,ore,true,true,null)==6 && store.intake(0,ore,true,false,null)==6
                && store.items().isEmpty(), "Local manual deletion");
            check(store.put(ore,false)==6 && Wall.distribute(List.of(store),ore,true,false)==6
                && store.acceptAmount(ore,6,false)==6 && Cargo.count(store.items(),ore)==18,
                "Public, matching-only, stock and bulk routes always store");
            edit(ctrl,gear,"RigOption3",null);
            check(!armed(gear) && edit(ctrl,gear,"RigOption5",null).contains("controllers"), "Controller warning");
            edit(ctrl,gear,"RigOption4",null);
            check(store.gear(gear) && store.portOverflow(ore) && !store.portOverflow(changed), "Confirmed ordinary overflow only");
            for (short i=0; i<store.slots(); i++) store.items().setItemStackForSlot(i,torch,false);
            store.items().setItemStackForSlot((short)0,ore.withQuantity(ore.getItem().getMaxStack()-2),false);
            var relay = new ItemPort() {
                @Override public int insert(ItemStack stack, boolean simulate) {
                    return Wall.portInsert(List.of(store),stack,simulate);
                }
                @Override public ItemStack extract(int max, java.util.function.Predicate<ItemStack> test, boolean simulate) {
                    throw new UnsupportedOperationException();
                }
            };
            check(StockTransfer.insert(relay,ore,true)==2 && relay.insert(ore,true)==6
                && StockTransfer.preserve(() -> StockTransfer.insert(relay,ore,true))==2,
                "Counted stock sees two real spaces through a relay, ordinary pipes can dispose");
            try {
                StockTransfer.extract(relay,1,item -> true,true);
                throw new AssertionError("Missing relay exception");
            } catch (UnsupportedOperationException expected) {
                check(!StockTransfer.preserving() && relay.insert(ore,true)==6,"An exception releases the receipt scope");
            }
            check(StockTransfer.insert(relay,ore,false)==2 && StockTransfer.insert(relay,ore,false)==0
                && Cargo.count(store.items(),ore)==ore.getItem().getMaxStack(), "A refund retains the four rejected items");
            store.items().setItemStackForSlot((short)0,ore.withQuantity(ore.getItem().getMaxStack()-2),false);
            check(Wall.portInsert(List.of(store),ore,false)==6 && Cargo.count(store.items(),ore)==ore.getItem().getMaxStack()
                && Wall.distribute(List.of(store),ore,false,false)==0, "Controller stores two first and only discards the surplus four");
            edit(ctrl,gear,"RigConfig",null);
            edit(ctrl,gear,"RigDeny",null);
            check(!armed(gear), "Editing the filter disables destruction");
            var forged = lifted.getMetadata().clone();
            forged.getDocument(FittingRule.KEY).put("Deny",org.bson.BsonBoolean.TRUE);
            check(FittingRule.read(new ItemStack(id,1,forged))==null, "Deny-list deletion cannot be smuggled in metadata");
        }
    }
}
