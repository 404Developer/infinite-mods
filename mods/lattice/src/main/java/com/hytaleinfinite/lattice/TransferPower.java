package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.function.IntUnaryOperator;

/** Hold a payment before moving physical stock. A device prepays whole
 * energy units and keeps the fractional balance across world loads. */
final class TransferPower {
    static final int LIQUID=125;
    private final Device port;
    private final Handheld.Handle radio;
    private final Power.Usage rate=LatticeSettings.usage();
    boolean starved;

    TransferPower(Device port) { this(port,null); }
    TransferPower(Device port,Handheld.Handle radio) {
        this.port=port;
        this.radio=radio;
    }

    // Count withdrawals in mB equivalents. A filled vessel sent as an item
    // costs one item, even when the pattern also accepts measured liquid.
    static long input(ItemStack sample,int quantity) {
        return (long)quantity*(FluidParcel.parcel(sample) ? 1 : LIQUID);
    }

    static Power.Bill pattern(Device port,long volume) {
        return cost(LatticeSettings.usage(),volume,LIQUID,port.transferCredit);
    }

    static void settle(Device port,Power.Bill bill) {
        if (port.transferCredit!=bill.credit()) {
            port.transferCredit=bill.credit();
            port.persist();
        }
    }

    static Power.Bill cost(Power.Usage rate,long amount,int unit,int credit) {
        return rate.bill(amount/unit,credit,(amount%unit)/(double)unit);
    }

    static int affordable(Power.Usage rate,int max,int unit,int credit,long available) {
        if (max<=0 || available<0) return 0;
        if (cost(rate,max,unit,credit).amount()<=available) return max;
        int lo=0,hi=max-1;
        while (lo<hi) {
            int mid=hi-(hi-lo)/2;
            if (cost(rate,mid,unit,credit).amount()<=available) lo=mid;
            else hi=mid-1;
        }
        return lo;
    }

    private long reserve(long due,Power.Ticket held) {
        if (due==0) return 0;
        var grid=port.grid;
        // Private chest power cannot be spent through a neighbouring terminal.
        long local=0;
        if (port.ownSocket()) synchronized (Interworld.class) {
            var bank=port.power.reserve;
            local=held==null ? Math.min(bank.available(),due) : bank.take(due,held,true);
        }
        if (local==due) return due;
        long rest=due-local;
        // The exact request also permits an on-demand Creative source.
        long paid=grid.draw(rest,held==null,false,held);
        return local+(paid==rest ? paid : grid.draw(rest,held==null,true,held));
    }

    int preview(int max,boolean fluid) {
        if (max<=0 || !port.online()) return 0;
        if (radio!=null) return radio.affordable(max,fluid);
        int unit=fluid ? LIQUID : 1;
        int credit=port.transferCredit;
        long due=cost(rate,max,unit,credit).amount();
        return affordable(rate,max,unit,credit,reserve(due,null));
    }

    int move(int max,boolean fluid,IntUnaryOperator action) {
        starved=false;
        if (max<=0 || !port.online()) return 0;
        if (radio!=null) return radio.remoteTransfer(max,fluid,action);
        int unit=fluid ? LIQUID : 1;
        int credit=port.transferCredit;
        var held=new Power.Ticket();
        long payment=0;
        try {
            long due=cost(rate,max,unit,credit).amount();
            long paid=reserve(due,held);
            if (paid<due) {
                max=affordable(rate,max,unit,credit,paid);
                if (max==0) { starved=true; return 0; }
            }
            int moved=action.applyAsInt(max);
            if (moved<=0) return 0;
            var bill=cost(rate,moved,unit,credit);
            payment=bill.amount();
            settle(port,bill);
            return moved;
        } finally { held.spend(payment); }
    }
}
