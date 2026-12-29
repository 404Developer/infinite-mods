package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;

/** Nine shared return slots. They live in the provider's saved inventory, just
 * like interface buffers, and never expose patterns to pipes or storage buses. */
final class ProviderReturns {
    private ProviderReturns() {}

    static int occupied(Device d) {
        int slots=0;
        if (d.stocking!=null) for (var slot:d.stocking.slots) if (slot.count()>0) slots++;
        return slots;
    }

    static ItemStack display(Stocking.Slot slot) {
        return slot.volume>0 ? FluidParcel.seal(slot.fluid,slot.volume) : slot.held;
    }

    // A waiting job owns matching products before ordinary network storage.
    // Test again when draining a saved slot. Its processor may have been on
    // the other side of a disconnected bridge when the pipe made its delivery.
    private static int settle(Device provider,ItemStack key,String fluid,int amount,boolean simulate,boolean buffered) {
        var grid=provider.grid;
        // Strict deliveries still belong to their original CPU during a
        // disconnect, even when ordinary storage on this side has room.
        int dueRemote=provider.linkedDue==null ? 0 : Math.min(amount,provider.linkedDue.count(key));
        int remote=0;
        if (dueRemote>0) {
            remote=QuantumProcess.returned(grid,provider,key,dueRemote,simulate,true);
            if (!simulate && remote>0) {
                provider.linkedDue.change(key,remote,false);
                if (provider.linkedDue.entries.isEmpty()) {
                    SettledClaims.paid(provider);
                }
                provider.changed();
            }
        }
        int left=amount-dueRemote;
        left-=claim(grid,provider,key,left,simulate);
        // An unclaimed primary must cross the buffer before unlocking a
        // provider set to wait for its first output.
        if (left>0 && (buffered || !ProviderRules.awaiting(provider,key))) {
            left-=grid.storage.unclaimed(key,fluid,left,simulate);
        }
        int moved=amount-dueRemote-left+remote;
        if (!simulate) ProviderRules.returned(provider,key,moved);
        return moved;
    }

    // Process receipts are claims on newly arriving stock. Existing drive
    // contents and simulations cannot satisfy them. Explicit return locks
    // and adjacent assemblies still require the original physical port.
    static int claim(Grid grid,Device provider,ItemStack key,int amount,boolean simulate) {
        int left=amount;
        String source=provider==null ? null : ProviderRules.identity(provider);
        // A processor waiting for this exact port cannot use any other
        // receipt. Give it first refusal even if another CPU was placed first.
        for (int pass=source==null?1:0;pass<2 && left>0;pass++) for (var cpu:grid.processors) {
            if (left==0) break;
            if (source!=null && cpu.awaitingPort(source)!=(pass==0)) continue;
            if (!cpu.online() || EmitterPattern.request(cpu.process)
                    || cpu.progress<=0 || cpu.expected==null || cpu.reserved==null || !JobInventory.current(cpu)) continue;
            if (cpu.transit!=null) {
                left-=cpu.transit.claimLocal(provider,key,left,simulate);
                continue;
            }
            if (!cpu.receiptPort.isEmpty() && !cpu.receiptPort.equals(source)) continue;
            int due=Math.min(left,cpu.expected.count(key));
            if (due==0) continue;
            int accepted=(simulate ? cpu.reserved.copy() : cpu.reserved).change(key,due,true);
            if (accepted>0 && !simulate) Processing.received(cpu,key,accepted);
            left-=accepted;
        }
        if (left>0 && !grid.links.isEmpty()) left-=QuantumProcess.returned(grid,provider,key,left,simulate,false);
        return amount-left;
    }

    static int receive(Device provider,ItemStack key,String fluid,int amount,boolean simulate) {
        int moved=settle(provider,key,fluid,amount,simulate,false);
        if (moved<amount) moved+=keep(provider,key,fluid,amount-moved,simulate);
        return moved;
    }

    private static int keep(Device d,ItemStack sample,String fluid,int amount,boolean simulate) {
        if (d.returning || amount<=0) return 0;
        var stock=d.stocking!=null ? d.stocking : simulate ? new Stocking() : d.stock();
        int limit=fluid==null ? sample.getItem().getMaxStack() : Stocking.VOLUME;
        int left=amount;
        for (int pass=0;pass<2;pass++) for (var slot:stock.slots) {
            if ((slot.count()==0)!=(pass==1)) continue;
            if (pass==0 && (fluid==null ? ItemStack.isEmpty(slot.held) || !slot.held.isStackableWith(sample)
                    : !fluid.equals(slot.fluid))) continue;
            int moved=Math.min(left,limit-slot.count());
            if (moved<=0) continue;
            if (!simulate) {
                if (fluid==null) slot.add(sample,moved);
                else slot.change(fluid,moved);
            }
            left-=moved;
            if (left==0) break;
        }
        if (left<amount && !simulate) d.changed();
        return amount-left;
    }

    /** A recovered provider can still hold an earlier snapshot of an already
     * delivered product. Only retire the matching, previously owed quantity. */
    static void acknowledged(Device d,ItemStack key,int amount) {
        if (d.stocking==null) return;
        var liquid=FluidParcel.fluid(key);
        for (var slot:d.stocking.slots) {
            if (slot.count()==0) continue;
            int n=Math.min(amount,slot.count());
            if (liquid!=null && liquid.equals(slot.fluid)) slot.change(liquid,-n);
            else if (liquid==null && !ItemStack.isEmpty(slot.held) && key.isStackableWith(slot.held)) slot.add(key,-n);
            else continue;
            amount-=n;
            if (amount==0) return;
        }
    }

    static void flush(Device d) {
        ProviderCargo.flush(d);
        if (!d.dispatched.isEmpty() && d.online() && !d.grid.links.isEmpty()) {
            for (var board:Interworld.boards(d.grid)) DispatchRecord.retire(d,board);
        }
        if (d.linkedClaim!=null && d.online() && !d.grid.links.isEmpty()) {
            for (var board:Interworld.boards(d.grid)) {
                if (d.linkedDue!=null && board.settled().stream().anyMatch(keys->keys.contains(d.linkedClaim))) {
                    // A newer processor already owns these returns. Retire only
                    // its matching debt from the restored nine-slot inventory.
                    for (var part:d.linkedDue.entries) acknowledged(d,part.sample(),(int)part.amount());
                    SettledClaims.paid(d);
                    d.changed();
                    break;
                }
                if (board.released().take(d.linkedClaim)) {
                    d.linkedClaim=null;
                    d.linkedDue=null;
                    d.linkedSession=null;
                    d.changed();
                    break;
                }
                for (var order:board.processes()) order.reconcile(d);
                if (d.linkedClaim==null) break;
            }
        }
        if (d.stocking==null || d.returning) return;
        d.returning=true;
        boolean changed=false;
        try {
            for (var slot:d.stocking.slots) {
                if (slot.count()==0 || !d.online()) continue;
                boolean fluid=slot.volume>0;
                var key=fluid ? FluidParcel.measure(slot.fluid,1) : slot.held;
                int sent=settle(d,key,fluid ? slot.fluid : null,slot.count(),false,true);
                if (sent<=0) continue;
                if (fluid) slot.change(slot.fluid,-sent);
                else slot.add(slot.held,-sent);
                changed=true;
            }
        } finally {
            d.returning=false;
            if (changed) d.changed();
        }
    }

    static String take(Device d,int index,ItemStack seen,boolean single,ItemContainer pockets) {
        return take(d,index,seen,single,ContainerPort.of(pockets));
    }

    static String take(Device d,int index,ItemStack seen,boolean single,com.hytaleinfinite.api.item.ItemPort target) {
        if (d.stocking==null || d.returning || !d.attached() || index<0 || index>=Stocking.SLOTS) return "Check returns";
        var slot=d.stocking.slots[index];
        if (ItemStack.isEmpty(seen) || !seen.equals(display(slot))) return "Returns changed";
        var offered=single ? seen.withQuantity(1) : seen;
        d.returning=true;
        try {
            int moved=target.insert(offered,false);
            if (moved<=0) return "Make room in your pack";
            if (slot.volume>0) slot.change(slot.fluid,-slot.volume);
            else slot.add(slot.held,-moved);
            d.changed();
            return "Recovered "+moved;
        } finally {
            d.returning=false;
        }
    }
}
