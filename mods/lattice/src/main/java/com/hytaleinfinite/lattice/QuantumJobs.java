package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/** A route advertises recipes and CPU status but never a live processor. Only
 * the owning world's tick can debit ingredients or change a job. */
final class QuantumJobs {
    private static final AtomicLong NEXT=new AtomicLong();
    final long id=NEXT.incrementAndGet();
    final LinkedProviders providers=new LinkedProviders();
    private final Map<Long,Command> mailbox=new LinkedHashMap<>();

    record Cpu(String key,long pos,String worldName,String label,String detail,String summary,ItemStack icon,
               int memory,int pending,int threads,int policy,boolean suspended,boolean idle,boolean routed,Object run,JobProgress.Contents contents,List<ItemStack> requested,
               String progress,String order,QuantumProcess transit) {
        boolean free() { return idle && policy!=2; }
        List<Storage.Entry> stock() { return contents.held(); }
        List<Storage.Entry> outstanding() { return contents.incoming(transit); }
    }
    record Board(QuantumJobs address,Map<String,CraftingRecipe> patterns,Map<String,Integer> suppliers,
                 List<Cpu> cpus,int offline,List<QuantumWorkshop.Offer> offers,List<QuantumProcess> processes,ReleasedOrders released,
                 List<java.util.Set<java.util.UUID>> settled,NetworkMeter.Parts parts,BridgePorts ports) {}
    private record Command(ChannelGraph.Plan plan,Cpu target,String recipe,int batches,Receipt receipt,boolean manual) {}

    static final class Receipt {
        final java.util.UUID player;
        Receipt() { this(null); }
        Receipt(java.util.UUID player) { this.player=player; }
        private final long sent=System.nanoTime();
        private volatile String result;
        String response() {
            if (result!=null) return result;
            return expired() ? "Link changed. Check Jobs" : null;
        }
        boolean expired() { return System.nanoTime()-sent>3_000_000_000L; }
    }

    Board publish(Grid grid) {
        var suppliers=new java.util.HashMap<String,Integer>();
        var recipes=Crafting.installed(grid,suppliers);
        var cpus=new ArrayList<Cpu>();
        for (var d:grid.processors) {
            if (!d.online()) continue;
            var pattern=d.pending>0 ? recipes.get(d.job) : null;
            if (pattern==null && d.pending>0) pattern=Crafting.catalog(grid).get(d.job);
            var icon=pattern==null ? new ItemStack("Lattice_"+d.kind) : Crafting.output(pattern);
            var requested=new ArrayList<ItemStack>();
            if (pattern!=null) requested.addAll(Crafting.products(pattern));
            var contents=JobProgress.contents(d);
            for (var e:contents.machines()) requested.add(e.sample());
            for (var e:contents.assembling()) requested.add(e.sample());
            String label=grid.world.getName()+"   /   "+JobPanel.location(d);
            String detail=d.pending>0 ? d.pending+" batches   /   "+(d.suspended ? "Suspended" : d.status)
                : d.reserved!=null ? "Returning held stock" : "Idle   /   "+d.craftingThreads()+" threads";
            cpus.add(new Cpu("remote/"+id+"/"+d.pos,d.pos,grid.world.getName(),label,detail,d.processor.summary(),icon,
                d.craftingMemory(),d.pending,d.craftingThreads(),d.mode,d.jobSuspended(),!d.occupied(),
                d.reserved!=null && !ItemStack.isEmpty(d.reserved.shipment),d.runId,contents,List.copyOf(requested),
                JobProgress.line(d),d.schedule==null ? "" : d.schedule.order,d.transit));
        }
        cpus.sort(Comparator.<Cpu>comparingInt(c->c.policy==1 ? 0 : 1).thenComparingInt(c->-c.threads)
            .thenComparingInt(Cpu::memory).thenComparingLong(Cpu::pos));
        for (var d:grid.processors) if (d.transit!=null) d.transit.suspend(d.jobSuspended());
        return new Board(this,java.util.Collections.unmodifiableMap(recipes),Map.copyOf(suppliers),
            List.copyOf(cpus),grid.processors.size()-cpus.size(),QuantumWorkshop.publish(grid),
            grid.processors.stream().filter(d->d.online() && d.transit!=null).flatMap(d->d.transit.advertised()).toList(),ReleasedOrders.of(grid.world),
            grid.processors.stream().filter(d->d.online() && !d.settled.isEmpty()).map(d->d.settled).toList(),
            NetworkMeter.local(grid),BridgePorts.publish(grid));
    }

    static List<Cpu> processors(Device d) {
        if (!d.online() || d.grid.links.isEmpty()) return List.of();
        return Interworld.boards(d.grid).stream().flatMap(b->b.cpus.stream()).toList();
    }

    static boolean submit(Grid grid,Board target,Cpu cpu,String recipe,int batches,Receipt receipt,boolean manual) {
        // A snapshot advertises a processor. The mailbox arbitrates two grids
        // choosing it in the same tick. The owner rechecks the run on delivery.
        synchronized (Interworld.class) {
            if (Interworld.boards(grid).stream().noneMatch(b->b.address==target.address)) return false;
            var order=new Command(grid.plan,cpu,recipe,batches,receipt,manual);
            return target.address.mailbox.putIfAbsent(cpu.pos,order)==null;
        }
    }

    static String cancel(Grid grid,Cpu selected,Receipt receipt) {
        return control(grid,selected,receipt,"");
    }

    static String control(Grid grid,Cpu selected,Receipt receipt,String action) {
        if (selected.pending==0) return "No active job";
        synchronized (Interworld.class) {
            for (var board:Interworld.boards(grid)) for (var cpu:board.cpus) {
                if (!cpu.key.equals(selected.key) || cpu.run!=selected.run || cpu.pending==0) continue;
                var stop=new Command(grid.plan,cpu,action,0,receipt,true);
                if (board.address.mailbox.putIfAbsent(cpu.pos,stop)==null) return action.isEmpty() ? "Cancellation sent" : "Job update sent";
            }
        }
        return "Job or link changed";
    }

    void receive(Grid grid) {
        List<Command> orders;
        providers.receive(grid);
        QuantumProcess.service(grid);
        synchronized (Interworld.class) {
            if (mailbox.isEmpty()) return;
            orders=List.copyOf(mailbox.values());
            mailbox.clear();
        }
        for (var c:orders) {
            var cpu=grid.processors.stream().filter(d->d.pos==c.target.pos && d.online()).findFirst().orElse(null);
            if (cpu==null || c.receipt.expired() || !grid.plan.equals(c.plan) || Interworld.boards(grid).isEmpty()) {
                c.receipt.result="Link changed before delivery";
            } else if (c.batches==0) {
                if (cpu.runId!=c.target.run) c.receipt.result="Job changed";
                else if (c.recipe.isEmpty()) c.receipt.result=Crafting.cancelJob(cpu) ? "Cancellation requested" : "Job changed";
                else {
                    boolean hold=c.recipe.equals("Suspend");
                    c.receipt.result=Crafting.suspendJob(cpu,hold) ? hold ? "Job suspended" : "Job resumed" : "Job changed";
                }
            } else if (cpu.runId!=c.target.run || !c.manual && !cpu.processor.accepts(false) || !Crafting.available(grid).containsKey(c.recipe)) {
                c.receipt.result="Processor or pattern changed";
            } else c.receipt.result=Crafting.enqueue(grid,c.recipe,c.batches,null,cpu,c.receipt.player);
        }
    }
}
