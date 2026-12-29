package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.Direction;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A signal can start a farm, but it cannot create its output. Only new deposits
 * can satisfy the receipt, never a count that was already in the drive. */
final class EmitterPattern extends CraftingRecipe {
    private static final String PREFIX="Lattice_Signal_";
    final ItemStack product;
    final String origin;
    private final String legacy;

    @SuppressWarnings("deprecation")
    private EmitterPattern(Device source,ItemStack sample) {
        product=sample;
        origin=source.grid.world.getName();
        input=new MaterialQuantity[0];
        outputs=new MaterialQuantity[]{new MaterialQuantity(sample.getItemId(),null,null,sample.getQuantity(),sample.getMetadata())};
        primaryOutput=outputs[0];
        benchRequirement=new BenchRequirement[]{new BenchRequirement(BenchType.Processing,"Level Emitter",new String[0],0,new String[0])};
        var key=ProviderRules.identity(source)+"/"+ItemStack.CODEC.encode(sample,new ExtraInfo()).asDocument().toJson();
        legacy=PREFIX+UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        id=legacy+"/"+origin;
    }

    static boolean request(String id) { return id!=null && id.startsWith(PREFIX); }
    boolean refers(String order) { return getId().equals(order) || legacy.equals(order); }

    // Pending local orders written before farms were world-specific have
    // only a position and sample. Never guess between two possible farms.
    static String restore(String order,java.util.Map<String,CraftingRecipe> choices) {
        if (!request(order) || order.indexOf('/')>=0) return order;
        String key=null;
        for (var value:choices.values()) {
            if (!(value instanceof EmitterPattern farm) || !farm.legacy.equals(order)) continue;
            if (key!=null) return order;
            key=farm.getId();
        }
        return key==null ? order : key;
    }

    static boolean enabled(Device d) { return d.kind.equals("Level_Emitter") && d.has("Crafting"); }

    static String fluid(Device d) {
        return d.unfiltered && d.kind.equals("Level_Emitter") ? "" : FluidContainers.fluid(d.filter);
    }

    static EmitterPattern of(Device source) {
        if (!enabled(source) || source.mode!=1 || !source.online() || ItemStack.isEmpty(source.filter)) return null;
        String liquid=fluid(source);
        var output=liquid.isEmpty() ? source.filter.withQuantity(1) : FluidParcel.measure(liquid,1000);
        if (!ProcessSheet.sample(output)) return null;
        var pattern=source.order;
        if (pattern==null || !pattern.product.equals(output) || !pattern.origin.equals(source.grid.world.getName()))
            source.order=pattern=new EmitterPattern(source,output);
        return pattern;
    }

    // A delivery watcher follows outstanding CPU receipts, including intermediate
    // products. It must never advertise a pattern or accept stock on another
    // farm's behalf. The supply mode still controls that separately.
    private static boolean waiting(Device d) {
        for (var cpu:d.grid.processors) {
            if (!cpu.online() || cpu.pending==0) continue;
            if (delivery(d,cpu,cpu.transit)) return true;
        }
        if (!d.grid.links.isEmpty()) for (var remote:QuantumJobs.processors(d)) {
            if (remote.pending()==0) continue;
            for (var row:remote.outstanding()) if (matches(d,row.sample())) return true;
        }
        return false;
    }

    // Avoid copying every planned step on each emitter update. These are
    // observations only. Shared work must never become a deposit target.
    private static boolean delivery(Device d,Device cpu,QuantumProcess transit) {
        if (cpu.expected!=null) {
            var rows=transit==null ? cpu.expected.entries : transit.outstanding(cpu.expected.entries);
            for (var row:rows) if (matches(d,row.sample())) return true;
        }
        for (var part:QuantumWorkshop.assigned(cpu))
            for (var row:part.results(cpu.grid)) if (matches(d,row.sample())) return true;
        return false;
    }

    static void measure(Device d) {
        if (d.watchIncoming) {
            boolean high=waiting(d);
            d.emission=high ? SignalInputs.MAX : 0;
            d.status=high ? "Awaiting delivery" : "No matching deliveries";
            return;
        }
        var own=of(d);
        boolean high=false;
        for (var cpu:d.grid.processors) {
            if (!cpu.online() || cpu.pending==0) continue;
            if (d.mode==1) {
                high=own!=null && cpu.transit==null && cpu.progress>0 && own.getId().equals(cpu.process);
            } else {
                var target=Crafting.resolve(d.grid,cpu.job);
                high=target!=null && Crafting.products(target).stream().anyMatch(s->matches(d,s))
                    || delivery(d,cpu,null);
            }
            if (high) break;
        }
        if (!high && own!=null) high=QuantumProcess.calling(d,own);
        if (!high && d.mode!=1 && !d.grid.links.isEmpty()) {
            for (var remote:QuantumJobs.processors(d)) {
                if (remote.pending()>0 && remote.requested().stream().anyMatch(s->matches(d,s))) {
                    high=true;
                    break;
                }
            }
        }
        d.emission=high ? SignalInputs.MAX : 0;
        d.status=d.mode==1 ? own==null ? "Set a sample" : high ? "Calling for delivery" : "Ready for requests"
            : high ? "Crafting" : "No matching jobs";
    }

    private static boolean matches(Device d,ItemStack sample) {
        if (ItemStack.isEmpty(d.filter)) return true;
        var id=fluid(d);
        return id.isEmpty() ? d.matches(sample) : id.equals(FluidParcel.fluid(sample));
    }

    void start(Device cpu) {
        if (cpu.progress==0) {
            if (cpu.reserved==null || !cpu.grid.pay(Power.operatingCost(20))) { cpu.status="Waiting for power"; return; }
            int times=getId().equals(cpu.job) ? cpu.pending : 1;
            cpu.expected=new JobInventory();
            cpu.progress=cpu.expected.change(product,product.getQuantity()*times,true);
            cpu.process=getId();
            cpu.receiptPort="";
            if (!origin.equals(cpu.grid.world.getName())) QuantumProcess.call(cpu,this);
            cpu.changed();
        }
        awaiting(cpu,product);
    }

    static void awaiting(Device cpu,ItemStack product) {
        cpu.status="Awaiting farm   /   "+cpu.progress+(FluidParcel.parcel(product) ? " mB" : " items");
    }

    static Device supplier(Grid grid,String order) {
        if (grid==null || !request(order)) return null;
        for (var emitter:grid.emitters) {
            var pattern=of(emitter);
            if (pattern!=null && pattern.refers(order)) return emitter;
        }
        return null;
    }

    static int receive(Grid grid,ItemStack item,String fluid,int amount,boolean simulate) {
        if (grid.emitters.isEmpty() && grid.links.isEmpty()) return 0;
        int left=amount;
        var key=fluid==null ? item : FluidParcel.measure(fluid,1);
        for (var cpu:grid.processors) {
            if (!cpu.online() || cpu.transit!=null || cpu.progress<=0 || !request(cpu.process)
                || cpu.process.indexOf('/')<0 || cpu.expected==null || cpu.reserved==null
                || !JobInventory.current(cpu)) continue;
            int need=Math.min(left,cpu.expected.count(key));
            if (need<=0) continue;
            var source=supplier(grid,cpu.process);
            if (source==null) continue;
            int accepted=(simulate ? cpu.reserved.copy() : cpu.reserved).change(key,need,true);
            if (!simulate && accepted>0) {
                Processing.received(cpu,key,accepted);
                // A separately powered farm may run after this grid has sampled
                // its emitters. Release a completed call before its next cycle,
                // retaining the signal if another CPU still needs that farm.
                if (cpu.progress==0 && !source.watchIncoming) measure(source);
            }
            left-=accepted;
            if (left==0) break;
        }
        if (left>0 && !grid.links.isEmpty()) left-=QuantumProcess.harvest(grid,key,left,simulate);
        return amount-left;
    }

    static void refreshDemand(Grid grid) {
        if (grid==null) return;
        for (var watcher:grid.emitters)
            if (watcher.watchIncoming && watcher.online() && enabled(watcher)) measure(watcher);
    }

    static SignalOutputs.Output faces(Device cable) {
        int levels=0;
        if (cable!=null && cable.parts!=null) for (Direction side:Direction.ALL) {
            var part=cable.part(side);
            if (part!=null && part.online() && (part.emitter() || part.medium().equals("Signal_Tunnel") && part.mode==1))
                levels|=(part.signal()&15)<<(4*side.ordinal());
        }
        return SignalOutputs.Output.sided(levels);
    }
}
