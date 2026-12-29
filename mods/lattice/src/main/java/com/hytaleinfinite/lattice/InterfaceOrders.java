package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.UUID;

/** Match a paid stock request to its original interface and request slot.
 * A reused position or a replacement fitting cannot claim the old receipt. */
final class InterfaceOrders {
    private static final String PREFIX="interface/";
    private InterfaceOrders() {}

    private static String identity(Device d) {
        return PREFIX+d.address+"/"+d.pos+"/"+(d.host==null ? "block" : d.face.name())+"/";
    }

    private static boolean wants(Device d,int i,ItemStack item) {
        if (d.mode==1 || d.stocking==null || !d.has("Crafting")) return false;
        var s=d.stocking.slots[i];
        if (s.amount<=s.count()) return false;
        String liquid=FluidParcel.fluid(item);
        if (liquid!=null) return liquid.equals(s.liquid()) && ItemStack.isEmpty(s.held)
            && (s.volume==0 || liquid.equals(s.fluid));
        return s.volume==0 && s.matches(item,d.has("Fuzzy") ? d.durability : -1)
            && (ItemStack.isEmpty(s.held) || item.isStackableWith(s.held));
    }

    // A completed process may still be between its last receipt and release.
    // The reserved destination owns that slot until the shipment is cleared,
    // even after the CPU no longer advertises a pending recipe.
    static boolean incoming(Device d,int index) {
        if (d.address.isEmpty()) return false;
        String destination=null;
        for (var cpu:d.grid.processors) {
            var job=cpu.reserved;
            if (!order(job)) continue;
            if (destination==null) destination=identity(d)+index;
            if (job.receiver.equals(destination) && wants(d,index,job.shipment)) return true;
        }
        return false;
    }

    static void commission(Device cpu,Device d,ItemStack product,int index) {
        for (int i=0;i<Stocking.SLOTS;i++) if ((index<0 || index==i) && wants(d,i,product) && !incoming(d,i)) {
            if (d.address.isEmpty()) {
                d.address=UUID.randomUUID().toString();
                d.changed();
            }
            cpu.reserved.receiver=identity(d)+i;
            cpu.reserved.shipment=product;
            return;
        }
    }

    static boolean order(JobInventory job) {
        return job!=null && !ItemStack.isEmpty(job.shipment) && job.receiver.startsWith(PREFIX);
    }

    private record Destination(Device owner,int index) {}

    private static Destination locate(Device cpu,JobInventory job) {
        int i=job.receiver.charAt(job.receiver.length()-1)-'0';
        if (i<0 || i>=Stocking.SLOTS) return null;
        for (var d:cpu.grid.interfaces)
            if (!d.address.isEmpty() && job.receiver.equals(identity(d)+i) && d.attached() && wants(d,i,job.shipment))
                return new Destination(d,i);
        return null;
    }

    static boolean current(Device cpu) {
        return !order(cpu.reserved) || locate(cpu,cpu.reserved)!=null;
    }

    static void changed(Device owner) {
        if (owner.mode==1 || owner.stocking==null || !owner.stocking.active() || !owner.has("Crafting"))
            owner.status="";
        if (owner.address.isEmpty() || !owner.grid.live()) return;
        for (var cpu:owner.grid.processors) if (cpu.pending>0 && order(cpu.reserved)
                && cpu.reserved.receiver.startsWith(identity(owner)) && !current(cpu)) Crafting.cancel(cpu);
    }

    /** Pay at most the unmet amount. Leave surplus and byproducts to the
     * normal CPU release path, including when the destination disappeared. */
    static boolean deliver(Device cpu,JobInventory job) {
        if (!order(job)) return false;
        var target=locate(cpu,job);
        var item=job.shipment;
        job.shipment=null;
        cpu.changed();
        if (target==null || !target.owner.online()) return true;
        var slot=target.owner.stocking.slots[target.index];
        int n=Math.min(Math.min(job.count(item),item.getQuantity()),slot.amount-slot.count());
        if (n<=0) return true;
        var liquid=FluidParcel.fluid(item);
        int moved=liquid==null ? target.owner.stockSlot(target.index).insert(item.withQuantity(n),false)
            : new Stocking.Tank(target.owner,target.index).insert(liquid,n,false);
        if (moved>0) {
            job.change(item,moved,false);
            target.owner.status="";
        }
        return true;
    }
}
