package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** World-thread integration for machines that run their own processing orders.
 * The selected provider supplies exactly one batch from mounted cells. There is
 * no CPU reservation, recursion or automatic output collection. Deliver results
 * through the provider's item or fluid inlet. A CPU is needed for strict returns. */
public final class PatternDispatch {
    private PatternDispatch() {}

    public enum Lock { OPEN, OFFLINE, SIGNAL_LOW, SIGNAL_HIGH, START_PULSE, NEXT_PULSE, PRIMARY, STRICT_RETURN, DELIVERING }
    public enum Result { READY, SENT, LOCKED, NEED_CPU, NO_PATTERN, NO_ROUTE, NO_STOCK, NO_ENERGY, CHANGED, INTERRUPTED }

    /** The socket of a block or cable fitting. Null means every neighbour is eligible. */
    public static Direction outputSide(Device d) {
        if (d==null || !d.provider()) throw new IllegalArgumentException("Expected a Pattern Provider");
        return ProviderRules.all(d) ? null : d.face;
    }

    /** Wrench a standalone provider on the world thread. An end face switches
     * between both directions and All sides. A flank turns the existing axis. */
    public static boolean turn(Device d,Direction hit) {
        if (d==null || hit==null || !d.provider() || d.host!=null || d.grid==null
                || !d.grid.world.isInThread() || !d.attached()) return false;
        var old=outputSide(d);
        d.unfiltered=old==hit;
        if (old==null) d.face=hit.opposite();
        else if (old==hit.opposite()) d.face=hit;
        else if (old!=hit) d.face=BlockFrame.quarter(old,hit);
        d.changed();
        return true;
    }

    public static Lock lock(Device d) {
        if (d==null || !d.provider() || d.grid==null || !d.grid.world.isInThread() || !d.online() || !d.attached())
            return Lock.OFFLINE;
        return ProviderRules.lock(d);
    }

    /** Remaining primary count, or null. Fluid quantities are expressed in mB. */
    public static ItemStack remaining(Device d) {
        return lock(d)==Lock.PRIMARY ? d.waitProduct : null;
    }

    /** READY means a successful preview only. INTERRUPTED means the destination
     * changed during the transfer. Unsent inputs were returned or dropped and the
     * receiving machine must be inspected before retrying. */
    public static Result send(Device d,int bay,boolean simulate) {
        if (lock(d)!=Lock.OPEN || d.dispatching) return Result.LOCKED;
        if (d.setting==4) return Result.NEED_CPU;
        if (bay<0 || bay>=d.bays().getCapacity()
                || !(Crafting.pattern(d.bays().getItemStack((short)bay)) instanceof ProcessSheet recipe))
            return Result.NO_PATTERN;
        var grid=d.grid;
        d.dispatching=true;
        try (var payment=d.beginCellTransaction()) {
            long volume=0;
            for (var key:recipe.bill.materials) {
                String fluid=FluidParcel.fluid(key);
                int need=key.getQuantity();
                int paid=fluid==null ? payment.extract(key,need) : payment.drain(fluid,need);
                if (paid!=need) return Result.NO_STOCK;
                volume+=TransferPower.input(key,paid);
            }
            var route=new Processing.Search().find(grid,recipe,List.of(recipe.bill.materials),0,ProviderRules.identity(d));
            if (route==null || route.provider()!=d) return Result.NO_ROUTE;
            var bill=TransferPower.pattern(d,volume);
            long cost=bill.amount();
            if (simulate) return grid.draw(cost,true,false,null)==cost ? Result.READY : Result.NO_ENERGY;
            // Retire any published one-shot permission before consuming the local one.
            QuantumWorkshop.retire(d);
            if (lock(d)!=Lock.OPEN) return Result.LOCKED;
            var ticket=new Power.Ticket();
            if (!grid.pay(cost,ticket)) return Result.NO_ENERGY;
            boolean committed=false;
            try { committed=payment.commit(); }
            finally { ticket.settle(committed); }
            if (!committed) return Result.CHANGED;
            TransferPower.settle(d,bill);
            return route.send(recipe,null) ? Result.SENT : Result.INTERRUPTED;
        } finally {
            d.dispatching=false;
        }
    }
}
