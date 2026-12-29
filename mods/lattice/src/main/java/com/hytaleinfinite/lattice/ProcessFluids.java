package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** A plan uses each inlet for at most one fluid. All fills are simulated
 * before any ingredients leave the processor. Never put sample items in a machine. */
final class ProcessFluids {
    private record Fill(FluidPort tank,String id,int amount) {}
    private final List<Fill> fills=new ArrayList<>();

    static ProcessFluids plan(List<FluidPort> tanks,List<ItemStack> delivery) {
        var wanted=new LinkedHashMap<String,Integer>();
        for (var sample:delivery) {
            var id=FluidParcel.fluid(sample);
            if (id!=null) wanted.merge(id,sample.getQuantity(),Integer::sum);
        }
        var plan=new ProcessFluids();
        if (!wanted.isEmpty() && tanks.size()==1 && tanks.getFirst() instanceof Stocking.Tank port && port.index()<0) {
            var endpoint=port.owner();
            if (!endpoint.online() || !endpoint.attached() || endpoint.buffered()
                    || !endpoint.grid.storage.canInsertFluids(wanted) && wanted.entrySet().stream()
                        .anyMatch(e->port.insert(e.getKey(),e.getValue(),true)<=0)) return null;
            wanted.forEach((id,amount)->plan.fills.add(new Fill(port,id,amount)));
            return plan;
        }
        var available=new ArrayList<>(tanks);
        // Prefer a partially filled tank over an empty one. Leave empty
        // tanks available for the other fluids in this same batch.
        for (var entry:wanted.entrySet()) {
            String id=entry.getKey();
            int left=entry.getValue();
            for (int pass=0;pass<2 && left>0;pass++) {
                for (var it=available.iterator();it.hasNext() && left>0;) {
                    var tank=it.next();
                    if (!tank.canInsert() || (pass==0)!=id.equals(tank.fluid())) continue;
                    int n=tank.insert(id,left,true);
                    if (n<=0) continue;
                    plan.fills.add(new Fill(tank,id,n));
                    it.remove();
                    left-=n;
                }
            }
            if (left>0) {
                if (left==entry.getValue() && tanks.stream().noneMatch(t->t.canInsert() && t.insert(id,entry.getValue(),true)>0))
                    return null;
                plan.fills.add(new Fill(null,id,left));
            }
        }
        return plan;
    }

    void send(ProviderCargo pending) {
        for (var fill:fills) {
            int moved=fill.tank==null ? 0 : fill.tank.insert(fill.id,fill.amount,false);
            if (moved<fill.amount) pending.keepFluid(fill.id,fill.amount-moved);
        }
    }

    static boolean occupied(Device provider,List<FluidPort> tanks,List<ItemStack> products,ProviderRules.Inputs inputs) {
        for (var tank:tanks) {
            if (!tank.canExtract()) continue;
            if (tank instanceof Stocking.Tank port && port.index()<0) {
                if (!port.owner().online() || !port.owner().attached() || port.owner().buffered()) return true;
                for (var id:port.owner().grid.storage.fluids().keySet())
                    if (conflicts(provider,id,products,inputs)) return true;
            } else if (tank.amount()>0 && conflicts(provider,tank.fluid(),products,inputs)) return true;
        }
        return false;
    }

    private static boolean conflicts(Device provider,String id,List<ItemStack> products,ProviderRules.Inputs inputs) {
        return provider.access==0 || inputs.fluids().contains(id) || products.stream().anyMatch(s->id.equals(FluidParcel.fluid(s)));
    }

    static int receive(JobInventory held,List<FluidPort> tanks,ItemStack key,int due) {
        var id=FluidParcel.fluid(key);
        if (held==null || id==null) return 0;
        int left=due;
        for (var tank:tanks) {
            if (!tank.canExtract()) continue;
            if (tank instanceof Stocking.Tank port && port.index()<0) {
                if (!port.owner().online() || !port.owner().attached() || port.owner().buffered()) continue;
            } else if (!id.equals(tank.fluid())) continue;
            int room=held.copy().change(key,left,true);
            if (room<=0) break;
            int n=tank.extract(id,room,false);
            if (n>0) left-=held.change(key,n,true);
            if (left==0) break;
        }
        return due-left;
    }

    /** A delivery face is a sink. It never exports a CPU's private ingredients. */
    record Inlet(Device provider) implements FluidPort {
        @Override public boolean canExtract() { return false; }
        @Override public int extract(String id,int n,boolean simulate) { return 0; }
        @Override public String fluid() { return ""; }
        @Override public int amount() { return 0; }
        @Override public int capacity() { return provider.online() ? Integer.MAX_VALUE : 0; }
        @Override public int insert(String id,int n,boolean simulate) {
            if (provider.returning || !provider.online() || !provider.attached() || id==null || id.isBlank() || id.length()>128 || n<=0) return 0;
            var key=FluidParcel.measure(id,1);
            return ProviderReturns.receive(provider,key,id,n,simulate);
        }
    }
}
