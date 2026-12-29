package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.PatternDispatch.Lock;
import java.util.HashSet;
import java.util.Set;
import java.util.List;

final class ProviderRules {
    private ProviderRules() {}
    static final int AFTER_PULSE=5, AFTER_PRODUCT=6;
    static final List<String> LOCK=List.of("Always","Signal high","Signal low","Pulse","Return to this provider",
        "Wait after sending","Wait for primary");

    static final List<String> BLOCKING=List.of("Block busy","Allow mixing","Block inputs");

    /** Check inputs of every installed pattern, even when sending a different recipe.
     * The key is the base material. A tagged stack of the same input also blocks dispatch. */
    record Inputs(Set<String> items,Set<String> fluids) {
        private static final Inputs NONE=new Inputs(Set.of(),Set.of());

        static Inputs of(Device provider,List<ItemStack> delivery) {
            if (provider.access!=2) return NONE;
            var inputs=new Inputs(new HashSet<>(),new HashSet<>());
            delivery.forEach(inputs::add);
            for (var stack:Containers.stacks(provider.bays())) {
                var recipe=Crafting.pattern(stack);
                if (recipe==null) continue;
                if (recipe instanceof ProcessSheet sheet) {
                    for (int i=0;i<sheet.bill.materials.length;i++) {
                        inputs.add(sheet.bill.materials[i]);
                        for (var option:sheet.options(i)) inputs.add(option);
                    }
                } else for (var material:recipe.getInput()) {
                    var fluid=recipe instanceof RecipePattern p ? p.measure(material) : null;
                    if (fluid!=null) inputs.add(fluid);
                    else if (material.getItemId()!=null && !Processing.press(material.getItemId()))
                        inputs.items.add(material.getItemId());
                }
            }
            return inputs;
        }

        private void add(ItemStack key) {
            var id=FluidParcel.fluid(key);
            if (id!=null) fluids.add(id);
            else items.add(key.getItemId());
        }

        boolean contains(ItemStack sample) { return !ItemStack.isEmpty(sample) && items.contains(sample.getItemId()); }
    }

    static void reset(Device d) {
        QuantumWorkshop.retire(d);
        d.waitPulse=false;
        d.waitProduct=null;
        d.linkedDue=null;
        d.linkedClaim=null;
        d.linkedSession=null;
        d.pulse=false;
        d.signalWasHigh=false;
    }

    static String status(Device d) {
        if (ProviderCargo.sending(d)) return "Sending remaining ingredients";
        if (d.setting==4 && d.linkedDue!=null) return d.returnSlotsUsed()>0
            ? "Holding returns for linked CPU" : "Waiting for linked returns";
        if (d.setting==1 || d.setting==2) return switch (PatternDispatch.lock(d)) {
            case SIGNAL_LOW -> "Waiting for a high signal";
            case SIGNAL_HIGH -> "Waiting for a low signal";
            case OFFLINE -> "Offline";
            default -> "Ready   /   Signal "+(d.setting==1 ? "high" : "low");
        };
        if (d.setting==AFTER_PULSE) return !d.waitPulse ? "Ready   /   Lock after sending"
            : d.signalWasHigh ? "Waiting for low, then high" : "Waiting for a rising edge";
        if (d.setting!=AFTER_PRODUCT) return d.status;
        if (ItemStack.isEmpty(d.waitProduct)) return "Ready   /   Lock until primary output";
        var key=d.waitProduct;
        var liquid=FluidParcel.fluid(key);
        return "Waiting for "+key.getQuantity()+(liquid!=null ? " mB "+liquid : " × "+key.getItemId().replace('_',' '));
    }

    // The first dispatch is free. A signal already high at that instant is not a new edge.
    static void sent(Device d,ItemStack primary) {
        d.pulse=false;
        if (d.setting==AFTER_PULSE) {
            d.waitPulse=true;
            d.signalWasHigh=Machines.signal(d.grid.world,d.pos);
        }
        // Internal assembler work returns to the CPU in the same commit.
        if (d.setting==AFTER_PRODUCT) d.waitProduct=primary;
        if (d.setting==AFTER_PULSE || d.setting==AFTER_PRODUCT || all(d)) d.changed();
    }

    static boolean awaiting(Device d,ItemStack key) {
        return d.setting==AFTER_PRODUCT && !ItemStack.isEmpty(d.waitProduct) && d.waitProduct.isStackableWith(key);
    }

    static void returned(Device d,ItemStack key,int accepted) {
        if (accepted<=0 || !awaiting(d,key)) return;
        int left=d.waitProduct.getQuantity()-accepted;
        d.waitProduct=left>0 ? d.waitProduct.withQuantity(left) : null;
        d.changed();
    }

    static void edge(Device d,boolean high) {
        if (d.offer!=null && d.setting!=0) QuantumWorkshop.retire(d);
        if (d.setting!=AFTER_PULSE || !d.waitPulse || high==d.signalWasHigh) return;
        d.signalWasHigh=high;
        if (high) d.waitPulse=false;
        d.changed();
    }

    static String identity(Device provider) {
        return provider.pos+"/"+(provider.host==null ? "block" : provider.face.name());
    }
    static boolean all(Device d) { return d.host==null && d.unfiltered; }
    static String face(Device d) { return all(d) ? "All sides" : d.face.toString(); }
    static void rotate(Device d,int direction) {
        if (d.host!=null) return;
        int n=Direction.ALL.length;
        int index=Math.floorMod((all(d) ? n : d.face.ordinal())+direction,n+1);
        d.unfiltered=index==n;
        if (!d.unfiltered) d.face=Direction.ALL[index];
    }

    static void observe(Device provider) {
        if (provider.lastDispatch==null) {
            // A replaced block must not inherit evidence that another provider
            // at these coordinates never sent the recorded shipment.
            provider.lastDispatch=java.util.UUID.randomUUID();
            provider.changed();
        }
        // A pulse cannot also authorize work on this world after a peer has spent it.
        QuantumWorkshop.retire(provider);
        if (!MachineSignals.sampled(provider)) { provider.pulse=false; return; }
        if (provider.setting==AFTER_PULSE && provider.waitPulse)
            edge(provider,Machines.signal(provider.grid.world,provider.pos));
        if (provider.setting!=3) { provider.pulse=false; return; }
        boolean high=Machines.signal(provider.grid.world,provider.pos);
        provider.pulse=high && !provider.signalWasHigh;
        if (high!=provider.signalWasHigh) {
            provider.signalWasHigh=high;
            provider.changed();
        }
    }
    static boolean open(Device d) { return lock(d)==Lock.OPEN; }

    static Lock lock(Device d) {
        if (ProviderCargo.sending(d)) return Lock.DELIVERING;
        if (!d.online() || ((d.setting>=1 && d.setting<=3 || d.setting==AFTER_PULSE) && !MachineSignals.sampled(d))) return Lock.OFFLINE;
        return switch (d.setting) {
            case 1 -> Machines.signal(d.grid.world,d.pos) ? Lock.OPEN : Lock.SIGNAL_LOW;
            case 2 -> Machines.signal(d.grid.world,d.pos) ? Lock.SIGNAL_HIGH : Lock.OPEN;
            case 3 -> d.pulse && (d.offer==null || d.offer.live()) ? Lock.OPEN : Lock.START_PULSE;
            case AFTER_PULSE -> d.waitPulse || d.offer!=null && d.offer.locked() ? Lock.NEXT_PULSE : Lock.OPEN;
            case AFTER_PRODUCT -> ItemStack.isEmpty(d.waitProduct) ? Lock.OPEN : Lock.PRIMARY;
            case 4 -> QuantumProcess.locked(d) || d.grid.nodes.stream().anyMatch(cpu->cpu.cpu() && cpu.progress>0
                && cpu.awaitingPort(identity(d))) ? Lock.STRICT_RETURN : Lock.OPEN;
            default -> Lock.OPEN;
        };
    }
}
