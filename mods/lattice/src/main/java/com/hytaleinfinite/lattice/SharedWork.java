package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;

/** A head in the shared workshop earns one operation for one live CPU order.
 * Ingredients stay reserved by the CPU until it revalidates the current
 * pattern and commits the batch. The machine owns no duplicate inventory. */
final class SharedWork {
    // A shared Assembler has no input inventory of its own. This immutable
    // description identifies the component and the exact materials it needs.
    // Older orders without a component can still finish their existing step.
    static final class Component {
        static final BuilderCodec<Component> CODEC=BuilderCodec.builder(Component.class,Component::new)
            .append(new KeyedCodec<>("Recipe",Codec.STRING),(c,v)->c.recipe=v,c->c.recipe).add()
            .append(new KeyedCodec<>("Materials",JobInventory.CODEC),(c,v)->c.materials=v,c->c.materials).add()
            .append(new KeyedCodec<>("Outputs",JobInventory.CODEC),(c,v)->c.outputs=v,c->c.outputs).add().build();
        private String recipe="";
        private JobInventory materials=new JobInventory();
        private JobInventory outputs;
        private Component() {}
        Component(String recipe,JobInventory materials,JobInventory outputs) {
            this.recipe=recipe;
            this.materials=materials;
            this.outputs=outputs;
        }
        java.util.List<Storage.Entry> results(Grid grid) {
            if (outputs!=null) return outputs.entries;
            // Early component records had only the recipe and materials.
            var prior=Crafting.resolve(grid,recipe);
            if (prior==null) return java.util.List.of();
            var results=new JobInventory();
            for (var item:Crafting.products(prior)) results.change(item,item.getQuantity(),true);
            return results.entries;
        }
        void describe(Grid grid,JobInventory held,JobInventory working) {
            for (var e:materials.entries) held.change(e.sample(),(int)e.amount(),false);
            for (var e:results(grid)) working.change(e.sample(),(int)e.amount(),true);
        }
        boolean matches(String id) { return recipe.equals(id); }
        int required(ItemStack key) { return materials.count(key); }
    }
    static final BuilderCodec<SharedWork> CODEC=BuilderCodec.builder(SharedWork.class,SharedWork::new)
        .append(new KeyedCodec<>("Processor",Codec.LONG),(w,v)->w.processor=v,w->w.processor).add()
        .append(new KeyedCodec<>("ProcessorWorld",Codec.STRING),(w,v)->w.processorWorld=v,w->w.processorWorld).add()
        .append(new KeyedCodec<>("Order",Codec.STRING),(w,v)->w.order=v,w->w.order).add()
        .append(new KeyedCodec<>("Component",Component.CODEC),(w,v)->w.component=v,w->w.component).add()
        .append(new KeyedCodec<>("Remote",Codec.BOOLEAN),(w,v)->w.remote=v,w->w.remote).add()
        .append(new KeyedCodec<>("Progress",Codec.INTEGER),(w,v)->w.progress=Math.clamp(v,0,100),w->w.progress).add()
        .build();

    long processor;
    String processorWorld="";
    String order="";
    Component component;
    boolean remote;
    private int disconnected;

    static SharedWork peer(long processor,String processorWorld,String order,Component component) {
        var work=new SharedWork();
        work.processor=processor;
        work.processorWorld=processorWorld;
        work.component=component;
        work.order=order;
        work.remote=true;
        return work;
    }
    int progress;

    private SharedWork() {}
    private SharedWork(Device cpu) {
        processor=cpu.pos;
        order=cpu.schedule.order;
    }

    SharedWork copy() {
        var next=new SharedWork();
        next.processor=processor;
        next.processorWorld=processorWorld;
        next.component=component;
        next.order=order;
        next.progress=progress;
        next.remote=remote;
        next.disconnected=disconnected;
        return next;
    }

    boolean belongs(Device cpu) {
        return cpu!=null && cpu.pos==processor && cpu.pending>0 && cpu.schedule!=null && order.equals(cpu.schedule.order);
    }

    static void start(Device d,Device cpu,Component component) {
        d.sharedWork=new SharedWork(cpu);
        d.sharedWork.component=component;
        d.assemblyBlocked=false;
        d.status="Starting CPU batch";
        d.persist();
    }

    private boolean connected(Device d,int pulses) {
        if (remote) {
            boolean replaced=false;
            for (var cpu:QuantumJobs.processors(d)) {
                if (cpu.pos()!=processor || !processorWorld.isEmpty() && !processorWorld.equals(cpu.worldName())) continue;
                if (cpu.pending()>0 && order.equals(cpu.order())) {
                    // Old saves did not identify the world. Only the matching
                    // order can establish it when two CPUs share coordinates.
                    if (processorWorld.isEmpty()) {
                        processorWorld=cpu.worldName();
                        d.persist();
                    }
                    disconnected=0;
                    return true;
                }
                // A cancellation and a new request can share one tick. The
                // processor then publishes the new order without going idle.
                if (!processorWorld.isEmpty()) replaced=true;
            }
            // Allow one update for a fresh request to reach the other world.
            // Keep the reconnect grace period when its CPU is absent entirely.
            disconnected+=pulses;
            if (disconnected>=200 || replaced && disconnected>=2) clear(d);
            else { d.assemblyBlocked=true; d.status="Waiting for processor link"; }
            return false;
        }
        var world=d.grid.world;
        int x=BlockPos.x(processor),y=BlockPos.y(processor),z=BlockPos.z(processor);
        boolean loaded=Blocks.sectionRef(world,x,y,z)!=null;
        var cpu=loaded ? Device.at(world,x,y,z) : null;
        if (!belongs(cpu)) {
            // Older carried rooms saved only the assembler's absolute CPU
            // address. Rebind by the unique paid order, never by recipe.
            for (var candidate:d.grid.processors) {
                if (candidate.pending>0 && candidate.schedule!=null && order.equals(candidate.schedule.order)) {
                    processor=candidate.pos;
                    cpu=candidate;
                    d.persist();
                    break;
                }
            }
        }
        if (!loaded && cpu==null) {
            // Ingredients stay with the CPU. Release an orphaned work slot
            // after the same grace period used for a broken remote link.
            disconnected+=pulses;
            if (disconnected>=200) clear(d);
            else { d.assemblyBlocked=true; d.status="Waiting for processor area"; }
            return false;
        }
        disconnected=0;
        if (!belongs(cpu)) {
            clear(d);
            return false;
        }
        if (!cpu.online() || cpu.grid!=d.grid) {
            d.assemblyBlocked=true;
            d.status="Waiting for processor link";
            return false;
        }
        return true;
    }

    void tick(Device d,int pulses) {
        if (!Assembler.free(d)) { clear(d); return; }
        if (!connected(d,pulses)) return;
        if (progress==100) {
            d.status="Waiting for processor";
            return;
        }
        int speed=Assembler.advance(d);
        for (int i=0;i<pulses && progress<100;i++) {
            if (!d.grid.pay(Assembler.pulseCost(speed))) {
                d.assemblyBlocked=true;
                d.status="Waiting for power";
                return;
            }
            progress=Math.min(100,progress+speed);
            Assembler.ran(d);
            d.status="CPU batch   /   "+progress+"%";
            d.persist();
        }
    }

    static void clear(Device d) {
        d.sharedWork=null;
        d.assemblyBlocked=false;
        d.status="Available to crafting CPUs";
        d.persist();
    }
}
