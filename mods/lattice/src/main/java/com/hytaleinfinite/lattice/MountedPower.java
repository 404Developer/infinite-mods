package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;

/** The single acceptor in the cable bay owns the charge. The live port
 * is valid only for the occupied face and the specific buffer bound to it. */
record MountedPower(Device part,Power buffer) implements EnergyStorage {
    static boolean restore(Device part,ItemStack fitting) {
        if (!part.kind.equals("Energy_Acceptor") || part.socket==fitting) return false;
        part.socket=fitting;
        part.power=new Power();
        part.power.restore(fitting,ItemEnergy.get(fitting));
        return true;
    }

    static void save(Device part) {
        if (part.host==null || part.power==null || part.host.part(part.face)!=part) return;
        short slot=(short)part.face.ordinal();
        var bay=part.host.bays();
        var item=bay.getItemStack(slot);
        if (item!=part.socket || ItemStack.isEmpty(item) || ItemEnergy.get(item)==part.power.getAmount()
                && Power.fraction(item)==part.power.fraction()) return;
        part.socket=Power.balance(ItemEnergy.with(item,part.power.getAmount(),part.power.getCapacity()),part.power.fraction());
        bay.setItemStackForSlot(slot,part.socket,false);
    }

    @Override public boolean canInsert() {
        return part.power==buffer && part.attached()
            && part.socket==part.host.bays().getItemStack((short)part.face.ordinal());
    }
    @Override public long getAmount() { return canInsert() ? buffer.getAmount() : 0; }
    @Override public long getCapacity() { return canInsert() ? buffer.getCapacity() : 0; }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount,boolean simulate) { return 0; }
    @Override public long insert(long amount,boolean simulate) {
        if (!canInsert()) return 0;
        long n=buffer.insert(amount,simulate);
        if (n>0 && !simulate) part.changed();
        return n;
    }
}
