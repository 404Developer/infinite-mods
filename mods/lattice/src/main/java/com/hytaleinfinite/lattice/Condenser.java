package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.Predicate;

/** One unit per item or 125 mB. Save thousandths of a unit to preserve old credit exactly. */
record Condenser(Device device,boolean detached) implements ItemPort {
    Condenser(Device device) { this(device,false); }

    // A preview has its own bays, output and credit, with no world connection.
    // The transaction checks the original machine again at publication.
    static Condenser preview(Device copy) {
        if (copy.grid!=null) throw new IllegalArgumentException("Expected isolated condenser");
        return new Condenser(copy,true);
    }
    private static final int UNIT = FluidContainers.VOLUME;
    private static final int PER_MB = 8;
    enum Discard { OFF, ALL, EXCESS }

    static int volume(int items) { return Math.multiplyExact(items,UNIT)/PER_MB; }

    static int capacity(ItemStack memory) {
        return Cell.memoryTier(memory)*8192*UNIT;
    }

    private static int limit(Device d) { return capacity(d.bays().getItemStack((short)0)); }
    private static int price(Device d) { return LatticeSettings.unitCost(d.mode==0)*UNIT; }
    private static ItemStack product(Device d) {
        return new ItemStack(d.mode==0 ? "Lattice_Matter_Ball" : "Lattice_Singularity");
    }

    // The machine holds one 64-unit output batch. The rest of the pack can continue
    // carrying its larger existing stacks without truncating older inventories.
    private static int room(Device d) {
        var product=product(d);
        var slot=d.result().getItemStack((short)0);
        int size=Math.min(64,product.getItem().getMaxStack());
        if (ItemStack.isEmpty(slot)) return size;
        return slot.isStackableWith(product) ? Math.max(0,size-slot.getQuantity()) : 0;
    }

    record Gauge(String state,String balance,String hint,int percent,boolean stopped) {}

    static Gauge gauge(Device d) {
        int capacity=limit(d), goal=price(d);
        int scale=d.mode==2 ? capacity : Math.min(capacity,goal);
        // Credit can exceed a single recipe after an automated bulk deposit
        // or a change of product. The bar is bounded, the balance is exact.
        int percent=scale<=0 ? 0 : MachineMeters.fraction(d.progress,scale);
        String credit=java.math.BigDecimal.valueOf(d.progress,3).stripTrailingZeros().toPlainString();
        String balance=scale==0 ? credit+" units held" : credit+" / "+scale/UNIT+" units";
        if (d.mode==2) return switch (d.discard) {
            case OFF -> new Gauge("Discard paused",balance,"Choose what to discard before feeding",percent,true);
            case ALL -> new Gauge("Discarding all new input",balance,"New inputs are permanently lost",percent,true);
            case EXCESS -> new Gauge("Discarding excess",balance,"Fills Memory first. Excess is lost.",percent,true);
        };
        if (capacity==0) return new Gauge("Fit Memory",balance,"Place a Memory component in the left slot",0,true);
        if (capacity<goal) {
            int tier=1;
            while (tier<256 && tier*8192*UNIT<goal) tier*=4;
            return new Gauge("Requires "+tier+"K or larger",balance,"Memory is too small for this product",percent,true);
        }
        if (room(d)==0) return new Gauge("Output full",balance,"Clear the result slot to continue",percent,true);
        if (!d.online()) return new Gauge("Paused",balance,"Waiting for the machine",percent,true);
        int left=Math.max(0,goal-d.progress);
        int items=Math.ceilDiv(left,UNIT), liquid=Math.ceilDiv(left,PER_MB);
        String name=d.mode==0 ? "Matter Ball" : "Singularity";
        boolean tiny=d.progress>0 && 100L*d.progress<scale;
        String state=d.progress==0 && !d.result().isEmpty() ? "Ready" : name+"   "+(tiny ? "<1" : percent)+"%";
        String hint=left==0 ? "Making "+name : items+(items==1 ? " item" : " items")+" or "+liquid+" mB left";
        return new Gauge(state,balance,hint,percent,false);
    }

    private int space() {
        if (!detached && !device.online()) return 0;
        if (device.mode==2) return switch (device.discard) {
            case OFF -> 0;
            case ALL -> Integer.MAX_VALUE;
            case EXCESS -> limit(device)>0 ? Integer.MAX_VALUE : 0;
        };
        int cap = limit(device);
        return cap<price(device) || room(device)==0 ? 0 : Math.max(0,cap-device.progress);
    }

    private int receive(int amount, int unit, boolean simulate) {
        if (amount <= 0) return 0;
        int free=space();
        if (device.mode==2) {
            if (free==0) return 0;
            if (!simulate && device.discard==Discard.EXCESS) {
                // A pipe can offer Integer.MAX_VALUE mB. Keep any pre-existing
                // balance if a smaller component has since been fitted.
                int space=Math.max(0,limit(device)-device.progress);
                if (space>0) {
                    device.progress+=(int)Math.min(space,(long)amount*unit);
                    device.changed();
                }
            }
            return amount;
        }
        int n=Math.min(amount,free/unit);
        if (!simulate && n>0) {
            device.progress+=n*unit;
            if (!work(device)) device.changed();
        }
        return n;
    }

    static boolean work(Device d) {
        if (d.mode==2 || d.progress<price(d) || limit(d)<price(d)) return false;
        int n=Math.min(room(d),d.progress/price(d));
        if (n<=0) return false;
        var out=product(d).withQuantity(n);
        int made = ContainerPort.of(d.result()).insert(out,false);
        if (made > 0) {
            d.progress -= made * price(d);
            d.changed();
        }
        return made>0;
    }

    @Override public int insert(ItemStack stack, boolean simulate) {
        return IndexEntry.known(stack) && Cell.storable(stack) ? receive(stack.getQuantity(),UNIT,simulate) : 0;
    }

    @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
        if (!detached && !device.online()) return null;
        var items = ContainerPort.of(device.result()).extract(max,filter,simulate);
        if (!simulate && !ItemStack.isEmpty(items) && !work(device)) device.changed();
        return items;
    }

    FluidPort fluids() {
        return new FluidPort() {
            @Override public String fluid() { return ""; }
            @Override public int amount() { return 0; }
            @Override public int capacity() { return device.mode==2 ? space() : space()/PER_MB; }
            @Override public boolean canExtract() { return false; }
            @Override public int extract(String id, int amount, boolean simulate) { return 0; }
            @Override public int insert(String id, int amount, boolean simulate) {
                return IndexEntry.knownFluid(id) ? receive(amount,PER_MB,simulate) : 0;
            }
        };
    }
}
