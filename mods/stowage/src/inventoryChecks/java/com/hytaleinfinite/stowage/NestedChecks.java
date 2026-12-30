package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.ArrayList;
import java.util.List;
import org.bson.BsonDocument;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class NestedChecks {
    private NestedChecks() {}

    private static Pack inside(Pack bag, int index) {
        return Pack.read(bag.items().getItemStack((short)index));
    }

    private static void policy(boolean active, boolean shared) {
        var rules = new BsonDocument();
        rules.put("NestedFittings", org.bson.BsonBoolean.valueOf(active));
        rules.put("ShareNestedCargo", org.bson.BsonBoolean.valueOf(shared));
        StowageSettings.use(StowageSettings.CODEC.decode(rules,new ExtraInfo()));
    }

    static void run(ItemStack torch) {
        var previous = StowageSettings.current();
        try {
            check(previous.nestedFittings() && previous.shareNestedCargo(), "Nested work and cargo sharing default on");
            testOrder(torch.withQuantity(5));
            for (boolean automation : List.of(true,false)) for (boolean sharing : List.of(true,false)) {
                policy(automation,sharing);
                testSharing(torch.withQuantity(5),automation,sharing);
            }
        } finally {
            StowageSettings.use(previous);
        }
    }

    private static Pack outer(ItemStack shell) {
        var bag = Pack.read(shell);
        check(bag.fit(new ItemStack(Fitting.NEST.id)),"Fit Nesting");
        var order = FittingRule.read(bag.sockets().getItemStack((short)0));
        order.childFirst = true;
        check(bag.configure((short)0,order),"Visit children first");
        return bag;
    }

    private static void testOrder(ItemStack torch) {
        var shell = new ItemStack(Pack.IRON);
        var parent = outer(shell);
        check(parent.manual(shell)==1 && parent.manual(shell)==1 && parent.manual(shell)==1 && parent.protect(1),
            "Three distinct children, middle protected");
        var hold = new SimpleItemContainer((short)1);
        var root = new Slot(hold,(short)0);
        hold.setItemStackForSlot((short)0,parent.write(shell),false);
        var stale = root.child(root.get(),(short)0);
        var visits = new ArrayList<Integer>();
        root.visit(slot -> {
            visits.add(root.equals(slot) ? -1 : (int)slot.index());
            var before = slot.get();
            var bag = Pack.read(before);
            check(slot.operational() && root.equals(slot.root()) && bag.manual(torch)==5
                && slot.replace(before,bag.write(before)),"Checked edit of each accessible sibling and the root");
        });
        var result = Pack.read(root.get());
        check(visits.equals(List.of(0,2,-1)) && stale.get()==null && result.total(torch)==5
            && inside(result,0).total(torch)==5 && inside(result,1).total(torch)==0 && inside(result,2).total(torch)==5,
            "Both siblings and root retain payments, protected child untouched, old handle expired");
        var order = FittingRule.read(result.sockets().getItemStack((short)0));
        order.childFirst = false;
        check(result.configure((short)0,order) && root.replace(root.get(),result.write(root.get())), "Change ordering");
        visits.clear();
        root.visit(slot -> {
            visits.add(root.equals(slot) ? -1 : (int)slot.index());
            var before = slot.get();
            var bag = Pack.read(before);
            check(bag.manual(torch)==5 && slot.replace(before,bag.write(before)), "Fresh child after parent's edit");
        });
        result = Pack.read(root.get());
        check(visits.equals(List.of(-1,0,2)) && result.total(torch)==10 && inside(result,0).total(torch)==10
            && inside(result,2).total(torch)==10, "Parent's edit and both children survive in parent-first mode");
        visits.clear();
        root.visit(slot -> {
            visits.add(root.equals(slot) ? -1 : (int)slot.index());
            if (root.equals(slot)) return;
            var before = slot.get();
            hold.setItemStackForSlot((short)0,new ItemStack(Pack.FIELD),false);
            check(!slot.operational() && !slot.replace(before,before), "Moved parent invalidates the detached editor");
        });
        check(visits.equals(List.of(-1,0)) && Pack.FIELD.equals(root.get().getItemId()),
            "A changed parent prevents later siblings writing");
    }

    private static void testSharing(ItemStack torch, boolean automation, boolean sharing) {
        var shell = new ItemStack("Stowage_Adamantite_Pack");
        var child = new ItemStack(Pack.IRON);
        var parent = outer(shell);
        check(parent.fit(new ItemStack(Pack.PICKUP)) && parent.fit(new ItemStack(Pack.REFILL))
            && parent.target(torch,16) && parent.manual(child)==1 && parent.pickup(torch)==5,
            "Let an empty child participate through an outer Pickup");
        int inside = sharing ? 5 : 0;
        check(inside(parent,0).total(torch)==inside && parent.total(torch)==5-inside && parent.refill(torch,13)==3,
            "Parent Refill draws exactly its missing quantity");
        check(inside(parent,0).total(torch)==(sharing?2:0) && parent.total(torch)==(sharing?0:2),
            "Two remain after Refill");
        check(parent.protect(0) && parent.collect(torch)==5 && parent.refill(torch,0)==(sharing?5:7)
            && inside(parent,0).total(torch)==(sharing?2:0), "Protect both directions of a shared child");
        var independent = outer(shell);
        var own = Pack.read(child);
        check(own.fit(new ItemStack(Pack.PICKUP)) && own.target(torch,10) && independent.manual(own.write(child))==1
            && independent.pickup(torch)==(automation?5:0), "Child fitting is independent of shared-cargo setting");
        var hold = new SimpleItemContainer((short)1);
        hold.setItemStackForSlot((short)0,independent.write(shell),false);
        var route = new ArrayList<Slot>();
        new Slot(hold,(short)0).visit(route::add);
        check(route.size()==(automation?2:1), "Fitting setting also controls automated visits");
    }
}
