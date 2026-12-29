package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.HashMap;
import java.util.Map;

/** A selection points at the actual CPU owner. Never redirect a cancellation
 * to a replacement placed at the same coordinates. */
final class JobPanel {
    private final Device terminal;
    private final Map<String,Device> choices=new HashMap<>();
    private Device selected;
    private final Map<String,QuantumJobs.Cpu> linked=new HashMap<>();
    private QuantumJobs.Cpu foreign;
    private QuantumJobs.Receipt receipt;
    boolean inventory;
    int group;
    String title() { return group==0 ? "Held stock" : group==1 ? "In transit" : "Planned"; }
    String next() { return group==0 ? "Show in transit" : group==1 ? "Show planned" : "Show held stock"; }

    JobPanel(Device terminal) { this.terminal=terminal; }

    Device cpu() {
        if (!terminal.online() || foreign!=null) return null;
        if (terminal.processor!=null)
            return terminal.processor.formed() ? terminal.processor.owner() : null;
        if (selected==null) return Crafting.processor(terminal.grid);
        return selected.grid==terminal.grid && selected.online() && selected.cpu() ? selected : null;
    }
    long capacity() {
        if (!terminal.online()) return 0;
        if (foreign!=null) {
            var target=remote();
            return target==null ? 0 : target.memory();
        }
        if (selected!=null) return cpu()==null ? 0 : selected.craftingMemory();
        int bytes=0;
        for (var d:terminal.grid.processors) if (d.online() && d.processor.accepts(false))
            bytes=Math.max(bytes,d.craftingMemory());
        for (var cpu:QuantumJobs.processors(terminal)) if (cpu.free()) bytes=Math.max(bytes,cpu.memory());
        return bytes;
    }

    boolean manual() { return selected!=null || foreign!=null; }
    void automatic() { selected=null; foreign=null; inventory=false; }

    QuantumJobs.Cpu remote() {
        if (foreign==null) return null;
        for (var cpu:QuantumJobs.processors(terminal)) if (cpu.key().equals(foreign.key())) return foreign=cpu;
        return null;
    }

    Map<String,QuantumJobs.Cpu> linked() {
        linked.clear();
        for (var cpu:QuantumJobs.processors(terminal)) linked.put(cpu.key(),cpu);
        return linked;
    }

    boolean awaiting() { return receipt!=null && receipt.response()==null; }

    String response(String current) {
        if (receipt==null) return current;
        String reply=receipt.response();
        if (reply==null) return current;
        receipt=null;
        return reply;
    }
    String request(String recipe,int batches,java.util.UUID player) {
        var ack=new QuantumJobs.Receipt(player);
        var result=Crafting.request(terminal,recipe,batches,selected,foreign,ack);
        if (result.startsWith("Sent ")) receipt=ack;
        return result;
    }
    private QuantumJobs.Cpu activeRemote() {
        if (manual()) return remote();
        return QuantumJobs.processors(terminal).stream().filter(p->p.pending()>0).findFirst().orElse(null);
    }

    String control() {
        var local=cpu();
        if (local!=null) return local.pending==0 ? "" : local.suspended ? "Resume job" : "Suspend job";
        var peer=activeRemote();
        return peer==null || peer.pending()==0 ? "" : peer.suspended() ? "Resume job" : "Suspend job";
    }

    String toggle() {
        if (awaiting()) return "Waiting for job update";
        var local=cpu();
        if (local!=null) {
            boolean suspend=!local.suspended;
            return Crafting.suspendJob(local,suspend) ? suspend ? "Job suspended" : "Job resumed" : "No active job";
        }
        var peer=activeRemote();
        if (peer==null || peer.pending()==0) return "No active job";
        var ack=new QuantumJobs.Receipt();
        String reply=QuantumJobs.control(terminal.grid,peer,ack,peer.suspended() ? "Resume" : "Suspend");
        if (reply.equals("Job update sent")) receipt=ack;
        return reply;
    }

    String cancel() {
        var local=cpu();
        if (local!=null) return Crafting.cancelJob(local) ? "Cancellation requested" : "No active job";
        var target=foreign;
        if (target==null && !manual() && terminal.processor==null)
            target=QuantumJobs.processors(terminal).stream().filter(p->p.pending()>0).findFirst().orElse(null);
        if (target==null) return "No active job";
        var ack=new QuantumJobs.Receipt();
        var reply=QuantumJobs.cancel(terminal.grid,target,ack);
        if (reply.equals("Cancellation sent")) receipt=ack;
        return reply;
    }

    Map<String,Device> choices() {
        choices.clear();
        if (terminal.online()) for (var d:terminal.grid.nodes)
            if (d.cpu() && d.online()) choices.put(Long.toString(d.pos),d);
        return choices;
    }

    String choose(String key) {
        if (linked.containsKey(key)) {
            selected=null;
            foreign=linked.get(key);
            return remote()==null ? "CPU unavailable" : foreign.label();
        }
        Device d=choices.get(key);
        if (d==null || d.grid!=terminal.grid || !d.online() || !d.cpu()) return "CPU unavailable";
        foreign=null;
        selected=d;
        return location(d);
    }
    static String location(Device d) {
        String label=d.processor==null ? "" : d.processor.label();
        return label+d.craftingMemory()/1024+"K at "+BlockPos.x(d.pos)+", "+BlockPos.y(d.pos)+", "+BlockPos.z(d.pos);
    }

    String take(ItemStack key,boolean single,ItemContainer pockets) {
        return take(key,single,ContainerPort.of(pockets));
    }
    String take(ItemStack key,boolean single,com.hytaleinfinite.api.item.ItemPort destination) {
        if (foreign!=null) return "Reclaim at the remote CPU";
        Device cpu=cpu();
        if (cpu==null || cpu.reserved==null) return "No stock";
        if (cpu.pending!=0) return "Reserved for a job";
        int n=Math.min(single ? 1 : key.getItem().getMaxStack(),cpu.reserved.count(key));
        if (n<=0) return "Stock changed";
        var fluid=FluidParcel.fluid(key);
        int moved;
        if (fluid!=null) {
            n=Math.min(single ? 1000 : Integer.MAX_VALUE,cpu.reserved.count(key));
            moved=destination.insert(FluidParcel.seal(fluid,n),false)==1 ? n : 0;
        } else moved=destination.insert(key.withQuantity(n),false);
        if (moved>0) {
            cpu.reserved.change(key,moved,false);
            if (cpu.reserved.entries.isEmpty()) cpu.reserved=null;
            cpu.changed();
        }
        return moved==0 ? "Inventory full" : "Returned "+moved;
    }
}
