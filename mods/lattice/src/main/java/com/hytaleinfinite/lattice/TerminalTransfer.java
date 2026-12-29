package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.Predicate;

/** Powered terminal, chest and plane transfers. Portable cartridges update the
 * contents and energy together in Handheld.Handle instead. */
final class TerminalTransfer implements ItemPort {
    private final Storage storage;
    private final TransferPower power;

    TerminalTransfer(Device endpoint,Handheld.Handle radio) {
        this(endpoint,radio,endpoint.storage());
    }

    TerminalTransfer(Device endpoint,Handheld.Handle radio,Storage storage) {
        this.storage=storage;
        power=new TransferPower(endpoint,radio);
    }

    @Override public int insert(ItemStack stack,boolean simulate) {
        return deposit(storage,power,stack,simulate);
    }

    static int deposit(Storage storage,TransferPower power,ItemStack stack,boolean simulate) {
        int room=storage.insert(stack,true);
        return simulate ? power.preview(room,false)
            : power.move(room,false,n->storage.insert(stack.withQuantity(n),false));
    }

    @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
        var offer=storage.extract(max,filter,true);
        if (ItemStack.isEmpty(offer)) return null;
        if (simulate) {
            int amount=power.preview(offer.getQuantity(),false);
            return amount<=0 ? null : offer.withQuantity(amount);
        }
        ItemStack[] result={null};
        power.move(offer.getQuantity(),false,n->{
            var taken=storage.extract(n,offer::isStackableWith,false);
            if (ItemStack.isEmpty(taken)) return 0;
            result[0]=taken;
            return taken.getQuantity();
        });
        return result[0];
    }

    static FluidPort liquid(Device endpoint,Handheld.Handle radio,String selected) {
        return liquid(endpoint,radio,selected,endpoint.storage());
    }

    static FluidPort liquid(Device endpoint,Handheld.Handle radio,String selected,Storage storage) {
        return liquid(new TransferPower(endpoint,radio),new Device.Liquid(endpoint,selected,null,storage),true);
    }

    // Pipes pay the chest for incoming liquid. The optional automation
    // outlet, like the item outlet, exposes the stock directly.
    static FluidPort inlet(Device endpoint,Device.Liquid contents) {
        return liquid(new TransferPower(endpoint),contents,false);
    }

    private static FluidPort liquid(TransferPower power,Device.Liquid contents,boolean poweredDrain) {
        return new FluidPort() {
            @Override public boolean canExtract() { return poweredDrain || !contents.device().inletOnly(); }
            @Override public String fluid() { return contents.fluid(); }
            @Override public int amount() { return contents.amount(); }
            @Override public int capacity() { return contents.capacity(); }
            @Override public int insert(String id,int amount,boolean simulate) {
                int room=contents.insert(id,amount,true);
                return simulate ? power.preview(room,true) : power.move(room,true,n->contents.insert(id,n,false));
            }
            @Override public int extract(String id,int amount,boolean simulate) {
                if (!poweredDrain) return canExtract() ? contents.extract(id,amount,simulate) : 0;
                int stock=contents.extract(id,amount,true);
                return simulate ? power.preview(stock,true) : power.move(stock,true,n->contents.extract(id,n,false));
            }
        };
    }
}
