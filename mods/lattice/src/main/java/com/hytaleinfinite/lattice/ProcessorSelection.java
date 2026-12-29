package com.hytaleinfinite.lattice;

import java.util.ArrayList;
import java.util.Comparator;

/** Rank the entire connected set for a player's order. A linked CPU is an
 * immutable advertisement. Its world alone can reserve ingredients or start it. */
final class ProcessorSelection {
    private record Candidate(Device local,QuantumJobs.Board board,QuantumJobs.Cpu linked,
                             int policy,int threads,int bytes,long pos) {}
    private static final Comparator<Candidate> ORDER=Comparator
        .comparingInt((Candidate c)->c.policy==1 ? 0 : 1)
        .thenComparingInt(c->-c.threads)
        .thenComparingInt(Candidate::bytes)
        .thenComparingInt(c->c.local==null ? 1 : 0)
        .thenComparingLong(Candidate::pos);

    private int offline,busy,small,excluded;
    private final long needed;
    private final ArrayList<Candidate> ready=new ArrayList<>();

    private ProcessorSelection(long bytes) { needed=bytes; }

    private void consider(Candidate cpu,boolean selected,boolean manual,boolean online,boolean idle) {
        if (!selected || !manual && cpu.policy==2) excluded++;
        else if (!online) offline++;
        else if (!idle) busy++;
        else if (cpu.bytes<needed) small++;
        else ready.add(cpu);
    }

    private String problem() {
        if (offline+busy+small+excluded==0) return "No crafting CPU connected";
        return (small>0 ? "Needs "+needed+" B" : "No free CPU")+" / "+offline+" offline, "+busy+" busy, "
            +small+" too small, "+excluded+" excluded";
    }

    static String request(Grid grid,String id,int batches,Device local,QuantumJobs.Cpu remote,QuantumJobs.Receipt receipt) {
        if (local!=null && (local.grid!=grid || !local.cpu())) return "Choose a connected processor";
        var recipes=Crafting.available(grid);
        var pattern=recipes.get(id);
        if (pattern==null) return "Install the encoded pattern in a provider";
        if (batches<=0 || (long)batches*Crafting.output(pattern).getQuantity()>Integer.MAX_VALUE)
            return "Order exceeds item limit";
        boolean linked=Processing.external(pattern) || QuantumWorkshop.capacity(grid)>0;
        if (!linked && !AssemblyDelivery.reachable(grid,pattern)) return "Add an assembler";

        var quote=CraftingQuote.calculate(grid,recipes,id,batches);
        var search=new ProcessorSelection(quote.cost.bytes());
        boolean manual=local!=null || remote!=null;
        for (var cpu:grid.processors) {
            var choice=new Candidate(cpu,null,null,cpu.mode,cpu.craftingThreads(),cpu.craftingMemory(),cpu.pos);
            search.consider(choice,!manual || cpu==local,manual,cpu.online(),!cpu.occupied());
        }
        if (!grid.links.isEmpty()) for (var board:Interworld.boards(grid)) {
            search.offline+=board.offline();
            for (var cpu:board.cpus()) {
                var choice=new Candidate(null,board,cpu,cpu.policy(),cpu.threads(),cpu.memory(),cpu.pos());
                search.consider(choice,linked && (!manual || remote!=null && cpu.key().equals(remote.key())),
                    manual,true,cpu.idle());
            }
        }
        search.ready.sort(ORDER);
        for (var choice:search.ready) {
            if (choice.local!=null)
                return Crafting.enqueue(grid,id,batches,null,choice.local,receipt.player,quote,0,-1);
            if (QuantumJobs.submit(grid,choice.board,choice.linked,id,batches,receipt,manual))
                return "Sent "+batches+" batches to "+choice.linked.label();
            search.busy++;
        }
        return search.problem();
    }
}
