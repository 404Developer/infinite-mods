package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;

/** A handheld payment can be refused by the hotbar. Commit the container
 * replacement only if the charged transfer still goes through. */
final class TerminalExchange {
    private TerminalExchange() {}

    static boolean exchange(FluidPort tank,ItemContainer items,short slot,ItemStack held,ItemContainer pockets) {
        if (ItemStack.isEmpty(held) || slot<0 || slot>=items.getCapacity()) return false;
        var copy=TankExchange.unpack(held);
        boolean fill=copy==null ? LiquidMeasure.empty(held) : copy.contents().amount()==0 || !copy.contents().canExtract();
        var measure=plan(tank,held,fill,copy);
        if (measure==null || move(tank,measure,fill,true)!=measure.amount()) return false;
        var source=new SlotEdit(items);
        if (!held.equals(source.get(slot))) return false;
        var target=items==pockets || held.getQuantity()==1 ? source : new SlotEdit(pockets);
        if (held.getQuantity()==1) source.put(slot,measure.result());
        else {
            source.take(slot);
            if (!target.give(measure.result())) return false;
        }
        return SlotEdit.commitWith(()->move(tank,measure,fill,true)==measure.amount()
            && move(tank,measure,fill,false)==measure.amount(),
            source==target ? new SlotEdit[]{source} : new SlotEdit[]{source,target});
    }

    private static int move(FluidPort tank,LiquidMeasure amount,boolean fill,boolean simulate) {
        return fill ? tank.extract(amount.liquid(),amount.amount(),simulate) : tank.insert(amount.liquid(),amount.amount(),simulate);
    }

    private static LiquidMeasure plan(FluidPort tank,ItemStack held,boolean fill,TankExchange.Reservoir copy) {
        if (copy==null) return fill ? LiquidMeasure.fill(held,tank.fluid()) : LiquidMeasure.drain(held);
        var item=copy.contents();
        String id=fill ? tank.fluid() : item.fluid();
        if (id.isEmpty()) return null;
        int n=fill ? item.insert(id,tank.extract(id,item.capacity()-item.amount(),true),false)
                   : item.extract(id,tank.insert(id,item.amount(),true),false);
        return n>0 ? new LiquidMeasure(id,n,copy.pack().get()) : null;
    }
}
