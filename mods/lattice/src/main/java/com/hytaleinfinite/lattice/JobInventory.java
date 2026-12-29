package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;
import java.util.Map;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Private stock of one CPU. No synthetic results or ghost samples are stored
 * here. Unused inputs and completed intermediates are returned on cancellation. */
final class JobInventory implements ItemPort {
    // One entry per variant, independently capped by the processor byte budget.
    static final int TYPES=65536;
    private static final class Part {
        static final BuilderCodec<Part> CODEC=BuilderCodec.builder(Part.class,Part::new)
            .append(new KeyedCodec<>("Stack",ItemStack.CODEC),(p,v)->p.item=v,p->p.item).add()
            .append(new KeyedCodec<>("Count",Codec.INTEGER),(p,v)->p.count=v,p->p.count).add().build();
        ItemStack item;
        int count;
        Part() {}
        Part(Storage.Entry e) { item=e.sample(); count=Math.toIntExact(e.amount()); }
    }

    static final BuilderCodec<JobInventory> CODEC=BuilderCodec.builder(JobInventory.class,JobInventory::new)
        .append(new KeyedCodec<>("Receiver",Codec.STRING),(j,v)->j.receiver=v,j->j.receiver).add()
        .append(new KeyedCodec<>("Shipment",ItemStack.CODEC),(j,v)->j.shipment=v,j->j.shipment).add()
        .append(new KeyedCodec<>("Routes",new MapCodec<>(Codec.STRING,java.util.HashMap::new)),
            (j,v)->j.routes=Map.copyOf(v),j->j.routes).add()
        .append(new KeyedCodec<>("Parts",new ArrayCodec<>(Part.CODEC,n->{
            if (n>TYPES) throw new IllegalArgumentException("Crafting inventory exceeds capacity");
            return new Part[n];
        })),(j,v)->{
            for (var p:v) {
                if (ItemStack.isEmpty(p.item) || p.count<=0) throw new IllegalArgumentException("Invalid reserved ingredient");
                j.entries.add(new Storage.Entry(p.item.withQuantity(1),p.count));
            }
        },j->j.entries.stream().map(Part::new).toArray(Part[]::new)).add().build();
    String receiver="";
    ItemStack shipment;
    boolean justReceived;
    Map<String,String> routes=Map.of();
    final List<Storage.Entry> entries=new ArrayList<>();

    JobInventory copy() {
        var copy=new JobInventory();
        copy.entries.addAll(entries);
        copy.routes=routes;
        copy.receiver=receiver;
        copy.shipment=shipment;
        return copy;
    }
    int index(ItemStack sample) {
        for (int i=0;i<entries.size();i++) if (entries.get(i).sample().isStackableWith(sample)) return i;
        return -1;
    }
    int count(ItemStack sample) {
        int i=index(sample);
        return i<0 ? 0 : Math.toIntExact(entries.get(i).amount());
    }
    int change(ItemStack sample,int amount,boolean add) {
        if (amount<=0) return 0;
        int i=index(sample);
        int old=i<0 ? 0 : Math.toIntExact(entries.get(i).amount());
        int moved=add ? Math.min(Integer.MAX_VALUE-old,amount) : Math.min(old,amount);
        if (moved==0) return 0;
        int after=add ? old+moved : old-moved;
        var next=new Storage.Entry(sample.withQuantity(1),after);
        if (i<0) {
            if (entries.size()>=TYPES) return 0;
            entries.add(next);
        } else if (after==0) entries.remove(i);
        else entries.set(i,next);
        return moved;
    }
    @Override public int insert(ItemStack stack,boolean simulate) {
        if (ItemStack.isEmpty(stack) || FluidParcel.fluid(stack)!=null) return 0;
        if (!simulate) return change(stack,stack.getQuantity(),true);
        int n=count(stack);
        return n==0 && entries.size()>=TYPES ? 0 : Math.min(stack.getQuantity(),Integer.MAX_VALUE-n);
    }
    @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
        if (max<=0) return null;
        for (var e:entries) {
            if (FluidParcel.fluid(e.sample())!=null) continue;
            var held=e.sample().withQuantity(Math.clamp(e.amount(),1,Math.min(max,e.sample().getItem().getMaxStack())));
            if (!filter.test(held)) continue;
            if (!simulate) change(held,held.getQuantity(),false);
            return held;
        }
        return null;
    }
    void drops(List<ItemStack> out) {
        for (var e:entries) {
            var fluid=FluidParcel.fluid(e.sample());
            if (fluid!=null) {
                out.add(FluidParcel.seal(fluid,(int)e.amount()));
                continue;
            }
            int size=Math.max(1,e.sample().getItem().getMaxStack());
            for (long left=e.amount();left>0;left-=size) out.add(e.sample().withQuantity((int)Math.min(left,size)));
        }
    }

    static boolean current(Device cpu) {
        var held=cpu.reserved;
        if (held==null || ItemStack.isEmpty(held.shipment)) return true;
        if (InterfaceOrders.order(held)) return InterfaceOrders.current(cpu);
        // A farm can be stopped without making anything. Paid recipes must
        // finish and return to storage if the requesting face has changed.
        return !EmitterPattern.request(cpu.job) && !EmitterPattern.request(cpu.process)
            || TransferBus.destination(cpu,held)!=null;
    }

    static void release(Device cpu) {
        var held=cpu.reserved;
        if (held==null || !cpu.online()) return;
        held.justReceived=false;
        if (cpu.pending==0 && held.shipment!=null && !InterfaceOrders.deliver(cpu,held)) {
            TransferBus.deliver(cpu,held);
            if (held.shipment!=null) {
                cpu.status="Waiting for export space";
                return;
            }
        }
        int budget=32;
        boolean dirty=false;
        for (var e:List.copyOf(held.entries)) {
            int left=(int)e.amount();
            while (left>0 && budget>0) {
                budget--;
                int offer=Math.min(left,Math.max(1,e.sample().getItem().getMaxStack()));
                String id=FluidParcel.fluid(e.sample());
                int moved=cpu.grid.storage.release(e.sample(),id,id==null ? offer : left);
                if (moved<=0) break;
                held.change(e.sample(),moved,false);
                left-=moved;
                dirty=true;
            }
            if (budget==0) break;
        }
        if (held.entries.isEmpty()) {
            cpu.reserved=null;
            cpu.status="";
            dirty=true;
        } else cpu.status="Returning stock   /   "+held.entries.size()+" types";
        if (dirty) cpu.changed();
    }
}
