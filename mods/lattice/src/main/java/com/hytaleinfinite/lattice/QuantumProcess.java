package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A physical processing order is owned and saved by one CPU. The remote side can take its
 * delivery once and deposit matching returns, but never access that CPU or its inventory.
 * Only the machine world resolves ports. No callback schedules or awaits a task on another world.
 */
final class QuantumProcess {
    private static final ArrayCodec<ItemStack> GOODS=new ArrayCodec<>(ItemStack.CODEC,n->{
        if (n<0 || n>JobInventory.TYPES) throw new IllegalArgumentException("Invalid process shipment");
        return new ItemStack[n];
    });
    private static final BuilderCodec<QuantumProcess> SHIPMENT=BuilderCodec.builder(QuantumProcess.class,QuantumProcess::new)
        .append(new KeyedCodec<>("Recipe",Codec.STRING),(p,v)->p.recipe=v,p->p.recipe).add()
        .append(new KeyedCodec<>("Goods",GOODS),(p,v)->p.goods=List.of(v),p->p.goods.toArray(ItemStack[]::new)).add()
        .append(new KeyedCodec<>("Outstanding",JobInventory.CODEC),(p,v)->p.remaining=v,p->p.remaining).add()
        .append(new KeyedCodec<>("Received",JobInventory.CODEC),(p,v)->p.arrived=v,p->p.arrived).add()
        .append(new KeyedCodec<>("NetworkCredits",JobInventory.CODEC),(p,v)->p.credited=v,p->p.credited).add()
        .append(new KeyedCodec<>("World",Codec.STRING),(p,v)->p.world=v,p->p.world).add()
        .append(new KeyedCodec<>("Provider",Codec.STRING),(p,v)->p.source=v,p->p.source).add()
        .append(new KeyedCodec<>("Target",Codec.LONG),(p,v)->p.target=v,p->p.target).add()
        .append(new KeyedCodec<>("BeforeDispatch",Codec.UUID_STRING),(p,v)->p.beforeDispatch=v,p->p.beforeDispatch).add()
        .append(new KeyedCodec<>("Claim",Codec.UUID_STRING),(p,v)->p.claim=v,p->p.claim).add()
        .append(new KeyedCodec<>("Strict",Codec.BOOLEAN),(p,v)->p.strict=v,p->p.strict).add()
        .append(new KeyedCodec<>("AssemblyReceipt",Codec.STRING),(p,v)->p.assemblyReceipt=v,
            p->p.assemblyReceipt.isEmpty()?null:p.assemblyReceipt).add()
        .append(new KeyedCodec<>("LocalDelivery",Codec.BOOLEAN),(p,v)->p.local=v,p->p.local).add()
        .append(new KeyedCodec<>("Interrupted",Codec.BOOLEAN),(p,v)->p.failed=v,p->p.failed).add().build();

    // The original shipment remains at the top level for old saves. Each
    // additional delivery has its own claim, remaining goods and returns.
    static final BuilderCodec<QuantumProcess> CODEC=BuilderCodec.builder(QuantumProcess.class,QuantumProcess::new,SHIPMENT)
        .append(new KeyedCodec<>("ParallelDeliveries",new ArrayCodec<>(SHIPMENT,n->{
            if (n<0 || n>4095) throw new IllegalArgumentException("Invalid number of deliveries");
            return new QuantumProcess[n];
        })),(p,v)->p.others=List.of(v),p->p.others.isEmpty()?null:p.others.toArray(QuantumProcess[]::new)).add()
        .build();

    private final ReentrantLock lock=new ReentrantLock();
    private volatile boolean local;
    private volatile List<QuantumProcess> others=List.of();
    // Detached siblings on the current board. Rebuilt after a reload.
    private volatile QuantumProcess leader;
    private String recipe="",source="",status="",assemblyReceipt="";
    private List<ItemStack> goods=List.of();
    private JobInventory remaining=new JobInventory(),arrived=new JobInventory();
    private JobInventory credited;
    private volatile String world="";
    private volatile long target;
    private volatile boolean closed;
    private boolean strict,dirty;
    private volatile boolean failed;
    // A remote provider may finish before the CPU's next published board.
    // Publish immutable rows so signal reads never lock another world's order.
    private volatile List<Storage.Entry> afterDelivery;

    List<Storage.Entry> outstanding(List<Storage.Entry> beforeDelivery) {
        if (!others.isEmpty()) {
            var total=new JobInventory();
            for (var part:orders()) {
                var rows=part.afterDelivery;
                if (rows==null) return beforeDelivery;
                if (part.closed || part.failed) continue;
                for (var e:rows) total.change(e.sample(),(int)e.amount(),true);
            }
            return List.copyOf(total.entries);
        }
        var current=afterDelivery;
        return closed || failed ? List.of() : current==null ? beforeDelivery : current;
    }
    private volatile UUID claim;
    private UUID beforeDispatch;
    private final Object session=new Object();
    // An old CPU snapshot can predate a saved dispatch. Until the linked
    // grids have checked their receipt logs it cannot be rerouted locally.
    private java.util.Set<Long> checkedPeers;
    private boolean fresh;
    private long firstChoice;

    /** Stop a previously published handle only if the captured claim and
     * receipts still match. The moved CPU resumes from that exact image.
     * This isn't a cancellation and cannot release or refund a shipment. */
    boolean transfer(java.util.function.BooleanSupplier unchanged) {
        var parts=orders();
        int acquired=0;
        try {
            for (var part:parts) {
                if (!part.lock.tryLock()) return false;
                acquired++;
            }
            if (closed || !unchanged.getAsBoolean()) return false;
            for (var part:parts) part.closed=true;
            return true;
        } finally {
            while (acquired>0) parts.get(--acquired).lock.unlock();
        }
    }

    QuantumProcess snapshot() {
        var copy=copyShipment();
        copy.others=others.stream().map(QuantumProcess::copyShipment).toList();
        return copy;
    }

    private QuantumProcess copyShipment() {
        lock.lock();
        try {
            var copy=new QuantumProcess();
            copy.local=local;
            copy.recipe=recipe;
            copy.assemblyReceipt=assemblyReceipt;
            copy.goods=goods;
            copy.remaining=remaining.copy();
            copy.arrived=arrived.copy();
            copy.credited=credited==null ? null : credited.copy();
            copy.world=world;
            copy.target=target;
            copy.source=source;
            copy.strict=strict;
            copy.claim=claim;
            copy.beforeDispatch=beforeDispatch;
            copy.failed=failed;
            return copy;
        } finally { lock.unlock(); }
    }

    static boolean queue(Device cpu,CraftingRecipe recipe,Crafting.Plan plan,long preferred) {
        var grid=cpu.grid;
        if (grid.links.isEmpty() || cpu.reserved==null || plan.delivery.isEmpty()
                || plan.delivery.size()>JobInventory.TYPES) return false;
        if (preferred==0) return false;
        var expected=Processing.expect(recipe,plan.delivery);
        if (expected==null) return false;
        var order=shipment(recipe,plan,preferred,expected.copy());
        var issue=Crafting.commit(grid,plan);
        if (!issue.isEmpty()) { cpu.status=issue; return true; }
        cpu.transit=order;
        cpu.expected=expected;
        cpu.process=order.recipe;
        cpu.progress=Processing.total(expected);
        cpu.status="Waiting for linked machine";
        cpu.changed();
        return true;
    }

    private static QuantumProcess shipment(CraftingRecipe recipe,Crafting.Plan plan,long preferred,JobInventory expected) {
        var order=new QuantumProcess();
        order.recipe=recipe.getId();
        order.fresh=true;
        order.firstChoice=preferred;
        order.goods=List.copyOf(plan.delivery);
        order.claim=UUID.randomUUID();
        order.remaining=expected;
        order.credited=new JobInventory();
        order.afterDelivery=List.copyOf(expected.entries);
        return order;
    }

    private static List<QuantumProcess> linked(Grid grid) {
        if (grid.links.isEmpty()) return List.of();
        return Interworld.boards(grid).stream().flatMap(board->board.processes().stream()).distinct().toList();
    }

    /** An emission request has no outbound shipment. Keep world empty so
     * ordinary machine ports cannot pay it and cancellation is always possible.
     * Only the emitter's own world may account for new production. */
    static void call(Device cpu,EmitterPattern emitter) {
        var order=new QuantumProcess();
        order.recipe=emitter.getId();
        order.source=emitter.origin;
        order.remaining=cpu.expected.copy();
        cpu.transit=order;
    }

    static boolean calling(Device emitter,EmitterPattern pattern) {
        for (var order:linked(emitter.grid)) {
            if (!pattern.refers(order.recipe) || !order.source.equals(pattern.origin)) continue;
            order.lock.lock();
            try {
                if (!order.closed && !order.failed && !order.remaining.entries.isEmpty()) return true;
            } finally { order.lock.unlock(); }
        }
        return false;
    }

    static int harvest(Grid grid,ItemStack sample,int amount,boolean simulate) {
        int left=amount;
        for (var order:linked(grid)) {
            if (!EmitterPattern.request(order.recipe) || !order.source.equals(grid.world.getName())) continue;
            var emitter=EmitterPattern.supplier(grid,order.recipe);
            if (emitter==null) continue;
            int moved;
            order.lock.lock();
            try {
                if (order.closed || order.failed) continue;
                int due=Math.min(left,order.remaining.count(sample));
                if (due<=0) continue;
                moved=(simulate ? order.arrived.copy() : order.arrived).change(sample,due,true);
                if (!simulate && moved>0) order.accept(sample,moved);
            } finally { order.lock.unlock(); }
            if (!simulate && moved>0) {
                if (!emitter.watchIncoming) EmitterPattern.measure(emitter);
                EmitterPattern.refreshDemand(grid);
            }
            left-=moved;
            if (left==0) break;
        }
        return amount-left;
    }

    static boolean busy(Grid grid,long pos,QuantumProcess replay) {
        for (var order:linked(grid)) if (order!=replay && !order.closed && order.world.equals(grid.world.getName()) && order.target==pos)
            return true;
        return false;
    }

    static boolean locked(Device provider) { return locked(provider,null); }

    private static boolean locked(Device provider,QuantumProcess replay) {
        if (provider.linkedDue!=null) return true;
        if (provider.grid.links.isEmpty()) return false;
        String origin=ProviderRules.identity(provider);
        for (var order:linked(provider.grid))
            if (order!=replay && !order.closed && order.world.equals(provider.grid.world.getName()) && order.strict
                && order.source.equals(origin)) return true;
        return false;
    }

    private boolean suspended;
    void suspend(boolean value) {
        lock.lock();
        try { suspended=value; }
        finally { lock.unlock(); }
        for (var part:others) part.suspend(value);
    }

    static void service(Grid grid) {
        if (!grid.live()) return;
        var orders=linked(grid);
        if (orders.isEmpty()) return;
        var patterns=Crafting.installed(grid);
        for (var order:orders) {
            if (!order.lock.tryLock()) continue;
            try {
                if (order.local || order.closed || order.failed || order.remaining.entries.isEmpty()) continue;
                if (!order.world.isEmpty() && !order.world.equals(grid.world.getName())) continue;
                // A queued processor may be older than the provider that took
                // its goods. Match the original ticket before looking for a route.
                if (order.claim!=null && order.world.isEmpty()) {
                    if (order.rejoin(grid)) continue;
                    if (!order.fresh) {
                        if (order.checkedPeers==null) order.checkedPeers=new java.util.HashSet<>();
                        order.checkedPeers.add(grid.orders.id);
                    }
                }
                // A preferred world gets one attempt. The next available
                // machine may claim the same ticket if that attempt fails.
                if (order.firstChoice!=0) {
                    if (order.firstChoice!=grid.orders.id) continue;
                    if (!order.suspended) order.firstChoice=0;
                }
                var recipe=patterns.get(order.recipe);
                boolean replay=false;
                if (!order.world.isEmpty()) {
                    if (order.strict) {
                        if (!order.needsDelivery(grid)) continue;
                        replay=true;
                    } else replay=order.restoreOrdinary(grid);
                    if (order.remaining.entries.isEmpty()) continue;
                }
                if (recipe==null || !Processing.external(recipe) || recipe instanceof EmitterPattern) continue;
                var search=new Processing.Search();
                var route=search.find(grid,recipe,order.world.isEmpty() || replay ? order.goods : null,
                    order.target,order.source,null,replay ? order : null);
                if (route==null) {
                    if (search.installed) order.status=search.issue;
                    continue;
                }
                if (!grid.live() || !linked(grid).contains(order)) continue;
                if (order.world.isEmpty() || replay) {
                    if (!order.suspended) order.send(grid,recipe,route);
                }
                else {
                    order.collect(grid,recipe,route);
                    order.collectOtherOutputs(grid,patterns);
                }
            } finally { order.lock.unlock(); }
        }
    }

    private void collect(Grid grid,CraftingRecipe pattern,Processing.Route route) {
        route.collect(pattern,remaining,arrived,(sample,n)->{
            accept(sample,n);
            noteReturn(grid);
        });
    }

    // A return through the network can pay the wrong receipt first. Record
    // only the credited amounts, never more items to store, pay or refund.
    private void fromNetwork(ItemStack sample,int amount) {
        if (!strict) {
            if (credited==null) credited=new JobInventory();
            credited.change(sample,amount,true);
        }
        accept(sample,amount);
    }

    // Only a paid port of this very order may supply a misplaced product.
    // A matching item in a neighbour is not enough. That machine must have
    // received credit for the same kind and quantity through a network inlet.
    private JobInventory sharedDebt(QuantumProcess other,CraftingRecipe pattern) {
        if (other.strict || other.closed || other.failed || pattern==null) return null;
        if (other.credited==null) {
            // Old saves recorded no origin for the first identical batches.
            return recipe.equals(other.recipe) && other.remaining.entries.isEmpty() ? remaining : null;
        }
        JobInventory debt=null;
        for (var receipt:other.credited.entries) {
            ItemStack item=receipt.sample();
            int count=Math.min(remaining.count(item),(int)receipt.amount());
            if (count==0 || other.remaining.count(item)>0 || pattern instanceof ProcessSheet sheet && sheet.returned(item)) continue;
            if (debt==null) debt=new JobInventory();
            debt.change(item,count,true);
        }
        return debt;
    }

    private void collectShared(Grid grid,QuantumProcess other,CraftingRecipe origin,long pos,JobInventory debt) {
        if (origin==null || debt==null || debt.entries.isEmpty()) return;
        var route=new Processing.Search().find(grid,origin,null,pos,other.local?"":other.source);
        if (route==null) return;
        route.collect(origin,debt,arrived,(sample,n)->{
            if (other.credited!=null) {
                other.credited.change(sample,n,false);
                other.dirty=true;
                debt.change(sample,n,false);
            }
            accept(sample,n);
            if (!local) noteReturn(grid);
        });
    }

    private void collectOtherOutputs(Grid grid,java.util.Map<String,CraftingRecipe> patterns) {
        if (strict || remaining.entries.isEmpty()) return;
        var first=leader==null ? this : leader;
        if (first.others.isEmpty()) return;
        for (var part:first.orders()) {
            if (part==this || part.local || !world.equals(part.world) || part.target==target
                    || !part.lock.tryLock()) continue;
            try {
                var debt=sharedDebt(part,patterns.get(recipe));
                if (debt!=null) collectShared(grid,part,patterns.get(part.recipe),part.target,debt);
                if (remaining.entries.isEmpty()) break;
            } finally { part.lock.unlock(); }
        }
    }

    private boolean rejoin(Grid grid) {
        for (var provider:grid.providers) {
            var sent=DispatchRecord.find(provider,claim);
            if (sent!=null) {
                source=ProviderRules.identity(provider);
                target=sent.target;
                world=grid.world.getName();
                goods=List.of();
                dirty=true;
                restoreReturns(provider,sent);
                return true;
            }
            boolean paid=provider.settled.contains(claim);
            if (!paid && !claim.equals(provider.linkedClaim)) continue;
            source=ProviderRules.identity(provider);
            target=provider.linkedTarget;
            strict=true;
            world=grid.world.getName();
            goods=List.of();
            dirty=true;
            if (paid) completeReceipt();
            else reconcile(provider);
            return true;
        }
        return false;
    }

    private boolean restoreOrdinary(Grid grid) {
        if (claim==null) return false;
        for (var provider:grid.providers) {
            if (!source.equals(ProviderRules.identity(provider))) continue;
            if (provider.settled.contains(claim)) completeReceipt();
            else {
                var sent=DispatchRecord.find(provider,claim);
                if (sent!=null) restoreReturns(provider,sent);
                else return !goods.isEmpty() && beforeDispatch!=null && beforeDispatch.equals(provider.lastDispatch);
            }
            break;
        }
        return false;
    }

    private void restoreReturns(Device provider,DispatchRecord sent) {
        if (sent.target!=target || sent.due.entries.equals(remaining.entries)) return;
        for (var part:List.copyOf(remaining.entries)) {
            int n=(int)part.amount()-sent.due.count(part.sample());
            if (n<=0) continue;
            int taken=arrived.change(part.sample(),n,true);
            if (taken>0) accept(part.sample(),taken);
            if (taken!=n) return;
        }
        DispatchRecord.save(provider,claim,target,remaining);
    }

    private void noteReturn(Grid grid) {
        if (strict || claim==null) return;
        for (var original:grid.providers) if (DispatchRecord.find(original,claim)!=null) {
            DispatchRecord.save(original,claim,target,remaining);
            return;
        }
    }

    private boolean needsDelivery(Grid grid) {
        if (claim==null) return false;
        for (var provider:grid.providers) {
            if (!provider.online() || !source.equals(ProviderRules.identity(provider))) continue;
            if (provider.settled.contains(claim)) completeReceipt();
            else return canRestore(provider);
            break;
        }
        return false;
    }

    /** Only an earlier copy of this provider can have this exact predecessor.
     * Recheck pattern, destination, room and permissions before the retry.
     * An empty slot, a replacement block or a broken connection proves nothing. */
    boolean canRestore(Device provider) {
        return !goods.isEmpty() && beforeDispatch!=null && beforeDispatch.equals(provider.lastDispatch)
            && provider.online() && !locked(provider,this)
            && (strict ? provider.setting==4 : provider.setting!=4 && ProviderRules.open(provider))
            && provider.grid.nodes.stream().noneMatch(cpu->cpu.cpu() && cpu.progress>0
                && cpu.awaitingPort(source));
    }

    private static boolean sameChunk(long a,long b) {
        return ChunkUtil.indexChunkFromBlock(BlockPos.x(a),BlockPos.z(a))
            ==ChunkUtil.indexChunkFromBlock(BlockPos.x(b),BlockPos.z(b));
    }

    private void send(Grid grid,CraftingRecipe recipe,Processing.Route route) {
        var provider=route.provider();
        // Assign before touching ports. A callback cannot send this twice.
        target=route.target();
        source=ProviderRules.identity(provider);
        strict=provider.setting==4;
        world=grid.world.getName();
        dirty=true;
        failed=true;
        if (claim==null) claim=UUID.randomUUID(); // older queued shipment
        // A different chunk can have its own later machine checkpoint.
        // Keep a retry only where the machine and provider save together.
        beforeDispatch=sameChunk(provider.pos,target) ? provider.lastDispatch : null;
        provider.lastDispatch=claim;
        if (strict) {
            provider.linkedDue=remaining.copy();
            provider.linkedClaim=claim;
            provider.linkedTarget=target;
            provider.linkedSession=session;
        }
        failed=!route.send(recipe,arrived);
        if (failed || beforeDispatch==null) goods=List.of();
        if (failed) {
            if (strict) {
                provider.linkedDue=null;
                provider.linkedClaim=null;
                provider.linkedSession=null;
            }
            claim=null;
        } else if (!strict) DispatchRecord.save(provider,claim,target,remaining);
        provider.changed();
        status="";
    }

    private void completeReceipt() {
        if (!lock.tryLock()) return;
        try {
            if (closed || failed) return;
            for (var part:List.copyOf(remaining.entries)) {
                int n=arrived.change(part.sample(),(int)part.amount(),true);
                if (n>0) accept(part.sample(),n);
            }
        } finally { lock.unlock(); }
    }

    private void accept(ItemStack sample,int quantity) {
        remaining.change(sample,quantity,false);
        afterDelivery=List.copyOf(remaining.entries);
        goods=List.of(); // Even a partial receipt proves that the machine got its inputs.
        dirty=true;
    }

    /** For the same active strict shipment both outstanding counts only ever
     * decrease. The lower count proves how much the later save has accepted.
     * Never infer a payment from a missing provider, outage or changed ticket. */
    void reconcile(Device provider) {
        if (provider.linkedSession==session || provider.linkedDue==null || provider.linkedClaim==null
                || !provider.linkedClaim.equals(claim)
                || !world.equals(provider.grid.world.getName()) || !source.equals(ProviderRules.identity(provider))
                || !lock.tryLock()) return;
        boolean changed=false;
        try {
            if (!strict || closed || failed) return;
            var recorded=provider.linkedDue;
            for (var part:List.copyOf(remaining.entries)) {
                int missing=(int)part.amount()-recorded.count(part.sample());
                if (missing<=0) continue;
                int n=arrived.change(part.sample(),missing,true);
                if (n>0) accept(part.sample(),n);
                if (n!=missing) return;
            }
            for (var part:List.copyOf(recorded.entries)) {
                int paid=(int)part.amount()-remaining.count(part.sample());
                if (paid<=0) continue;
                ProviderReturns.acknowledged(provider,part.sample(),paid);
                recorded.change(part.sample(),paid,false);
                changed=true;
            }
            if (recorded.entries.isEmpty()) {
                SettledClaims.paid(provider);
            } else provider.linkedSession=session;
        } finally { lock.unlock(); }
        if (changed) provider.changed();
    }

    // A pipe may return a product before the next scheduled grid step.
    // Consult both checkpoints even for a preview, without advancing either.
    private int payable(Grid grid,ItemStack sample,boolean preview) {
        int due=remaining.count(sample);
        if (due==0 || strict || claim==null) return due;
        for (var original:grid.providers) {
            if (!source.equals(ProviderRules.identity(original))) continue;
            if (original.settled.contains(claim)) return 0;
            var sent=DispatchRecord.find(original,claim);
            if (sent!=null) {
                if (!preview) restoreReturns(original,sent);
                return Math.min(due,sent.due.count(sample));
            }
            if (!goods.isEmpty() && beforeDispatch!=null && beforeDispatch.equals(original.lastDispatch)) return 0;
            break;
        }
        return due;
    }

    static int returned(Grid grid,Device provider,ItemStack sample,int amount,boolean preview,boolean strictOnly) {
        int left=amount;
        var candidates=linked(grid);
        for (var order:bySource(candidates,provider)) {
            if (left<=0) break;
            // The destination was pinned on this world. Wait only for a CPU-side
            // snapshot or receipt transfer, never for another machine's port call.
            if (order.local || strictOnly && !order.strict || !order.world.equals(grid.world.getName())
                    || order.strict && (provider==null || provider.linkedClaim!=null && provider.linkedSession!=order.session
                        || order.beforeDispatch!=null && order.beforeDispatch.equals(provider.lastDispatch)
                        || order.claim!=null && provider.settled.contains(order.claim))
                    || order.strict && !order.source.equals(ProviderRules.identity(provider))) continue;
            order.lock.lock();
            try {
                if (order.closed || order.failed) continue;
                if (order.local) continue;
                int due=Math.min(left,order.payable(grid,sample,preview));
                if (due<=0) continue;
                int n=(preview ? order.arrived.copy() : order.arrived).change(sample,due,true);
                if (!preview && n>0) {
                    order.fromNetwork(sample,n);
                    order.noteReturn(grid);
                }
                left-=n;
            } finally { order.lock.unlock(); }
        }
        if (!preview && left<amount) EmitterPattern.refreshDemand(grid);
        return amount-left;
    }

    // A provider may return a product through its own inlet while another
    // machine producing the same item relies on automatic collection. Honour
    // that exact source first, then accept ordinary network-wide returns.
    private static List<QuantumProcess> bySource(List<QuantumProcess> orders,Device provider) {
        if (provider==null || orders.size()<2) return orders;
        String source=ProviderRules.identity(provider);
        var matching=new java.util.ArrayList<QuantumProcess>();
        var remaining=new java.util.ArrayList<QuantumProcess>();
        for (var order:orders) (source.equals(order.source)?matching:remaining).add(order);
        if (matching.isEmpty() || remaining.isEmpty()) return orders;
        matching.addAll(remaining);
        return matching;
    }

    int additional() { return others.size(); }

    private List<QuantumProcess> orders() {
        var rest=others;
        if (rest.isEmpty()) return List.of(this);
        var result=new java.util.ArrayList<QuantumProcess>(rest.size()+1);
        result.add(this);
        result.addAll(rest);
        return result;
    }

    java.util.stream.Stream<QuantumProcess> advertised() {
        for (var part:others) part.leader=this;
        return orders().stream().filter(p->!p.local);
    }

    boolean uses(long pos) {
        if (local && target==pos) return true;
        for (var part:others) if (part.local && part.target==pos) return true;
        return false;
    }

    // Check only the owning world's receipts here. The peer handles its
    // own return locks against the published board and provider checkpoint.
    boolean waitingAt(String port) {
        if (requires(port)) return true;
        for (var part:others) if (part.requires(port)) return true;
        return false;
    }

    private boolean requires(String port) {
        return local && strict && !failed && !closed && source.equals(port) && !remaining.entries.isEmpty();
    }

    void shiftLocal(int dx,int dy,int dz) {
        for (var part:orders()) if (part.local) {
            part.target=BlockPos.offset(part.target,dx,dy,dz);
            part.source=SpatialCargo.movePort(part.source,dx,dy,dz);
        }
    }

    // Keep at most one shipment waiting for a destination. Once delivered,
    // any return lock belongs to that provider alone.
    boolean canExpand() {
        var rest=others;
        var last=rest.isEmpty()?this:rest.getLast();
        return !last.failed && !last.closed && (last.local || !last.world.isEmpty());
    }

    /** Called on the owning world after the additional batch has paid.
     * Existing local targets stay in their original array. They share only
     * the debt that existed before this group needed separate receipts. */
    static void append(Device cpu,CraftingRecipe recipe,Crafting.Plan plan,long preferred,
                       Processing.Route here,JobInventory due) {
        var next=shipment(recipe,plan,preferred,due);
        append(cpu,next);
        if (preferred==0) next.deliverLocal(cpu,recipe,here);
    }

    // A separately powered Assembler owns its inputs. Keep only the identity
    // of its paid operation and require its own port to return the products.
    static void appendAssembly(Device cpu,CraftingRecipe recipe,long target,String port,String receipt,JobInventory due) {
        var next=new QuantumProcess();
        next.recipe=recipe.getId();
        next.local=next.strict=true;
        next.source=port;
        next.target=target;
        next.assemblyReceipt=receipt;
        next.remaining=due.copy();
        next.afterDelivery=List.copyOf(due.entries);
        append(cpu,next);
    }

    private static void append(Device cpu,QuantumProcess next) {
        if (cpu.transit==null) {
            var first=new QuantumProcess();
            first.recipe=cpu.process;
            first.strict=!cpu.receiptPort.isEmpty();
            first.source=cpu.receiptPort;
            first.assemblyReceipt=cpu.assemblyReceipt;
            cpu.receiptPort=cpu.assemblyReceipt="";
            first.remaining=cpu.expected.copy();
            first.credited=new JobInventory();
            first.target=cpu.destination;
            first.local=true;
            cpu.transit=first;
        }
        var first=cpu.transit;
        if (first.afterDelivery==null && first.others.isEmpty()) first.afterDelivery=List.copyOf(cpu.expected.entries);
        var paired=new java.util.ArrayList<>(first.others);
        paired.add(next);
        first.others=List.copyOf(paired);
    }

    private void deliverLocal(Device cpu,CraftingRecipe pattern,Processing.Route here) {
        local=true;
        source=ProviderRules.identity(here.provider());
        strict=here.provider().setting==4;
        target=here.target();
        claim=null;
        goods=List.of(); // The port owns this shipment before it can call back.
        failed=!here.send(pattern,cpu.reserved);
        dirty=true;
    }

    /** A normal insert can satisfy local work even while another world
     * is separately paying a receipt for the same product. */
    int claimLocal(Device provider,ItemStack key,int amount,boolean simulate) {
        if (others.isEmpty()) return 0;
        int left=amount;
        for (var part:bySource(orders(),provider)) {
            if (!part.local || part.closed || part.failed) continue;
            if (part.strict && (provider==null || !part.source.equals(ProviderRules.identity(provider)))) continue;
            int due=Math.min(left,part.remaining.count(key));
            if (due<=0) continue;
            int n=(simulate ? part.arrived.copy() : part.arrived).change(key,due,true);
            if (!simulate && n>0) part.fromNetwork(key,n);
            left-=n;
            if (left==0) break;
        }
        return amount-left;
    }

    private void collectLocal(Device cpu,CraftingRecipe pattern,long pos) {
        if (remaining.entries.isEmpty() || pattern==null) return;
        var route=new Processing.Search().find(cpu.grid,pattern,null,pos,"");
        if (route!=null) route.collect(pattern,remaining,arrived,this::accept);
    }

    private void receiveGroup(Device cpu) {
        var patterns=Crafting.installed(cpu.grid);
        var parts=orders();
        for (var part:parts) {
            if (!part.lock.tryLock()) continue;
            try {
                if (part.closed) continue;
                if (part.failed) { Crafting.cancel(cpu); cpu.status="Linked delivery stopped"; return; }
                if (!part.assemblyReceipt.isEmpty() && !part.remaining.entries.isEmpty()
                        && !AssemblyDelivery.follow(cpu,part.target,part.assemblyReceipt)) return;
                if (part.local && !part.strict) {
                    var pattern=patterns.get(part.recipe);
                    if (part==this && cpu.dispatchTargets!=null) {
                        var visited=new java.util.HashSet<Long>();
                        for (long pos:cpu.dispatchTargets) if (visited.add(pos)) part.collectLocal(cpu,pattern,pos);
                    } else part.collectLocal(cpu,pattern,part.target);
                    for (var peer:parts) {
                        if (part.remaining.entries.isEmpty()) break;
                        if (peer==part || !peer.local) continue;
                        var debt=part.sharedDebt(peer,pattern);
                        if (debt==null) continue;
                        var origin=patterns.get(peer.recipe);
                        if (peer==this && cpu.dispatchTargets!=null) {
                            for (long pos:cpu.dispatchTargets) part.collectShared(cpu.grid,peer,origin,pos,debt);
                        } else part.collectShared(cpu.grid,peer,origin,peer.target,debt);
                    }
                } else if (!part.local) part.tryLocal(cpu,true);
                if (!part.deposit(cpu)) return;
                if (part.dirty) { part.dirty=false; cpu.changed(); }
            } finally { part.lock.unlock(); }
        }
        if (cpu.progress==0) {
            for (var part:parts) {
                part.closed=true;
                if (part.claim!=null) SettledClaims.remember(cpu,part.claim);
            }
            cpu.transit=null;
            cpu.changed();
        } else cpu.status="Waiting for "+cpu.progress+" from machines";
    }

    /** Retire the receipt while serialized with dispatch. Only a queued order still owns its inputs. */
    void recall(Device cpu) {
        for (var part:others) part.withdraw(cpu);
        withdraw(cpu);
        cpu.transit=null;
    }

    private void withdraw(Device cpu) {
        lock.lock();
        try {
            if (closed) return;
            if (world.isEmpty()) {
                for (var key:goods) refund(cpu,key,key.getQuantity());
            } else if (claim!=null) {
                if (remaining.entries.isEmpty()) SettledClaims.remember(cpu,claim);
                else ReleasedOrders.of(cpu.grid.world).release(claim);
            }
            failed=true;
            dirty=true;
            goods=List.of();
            for (var part:arrived.entries) refund(cpu,part.sample(),(int)part.amount());
            arrived=new JobInventory();
            closed=true;
        } finally { lock.unlock(); }
    }

    // A group can return multiple variants while a different shipment
    // still owns ingredients. Preserve even a refund above the CPU's type cap.
    private static void refund(Device cpu,ItemStack sample,int quantity) {
        if (cpu.reserved==null) cpu.reserved=new JobInventory();
        int left=quantity-cpu.reserved.change(sample,quantity,true);
        if (left==0) return;
        var excess=new JobInventory();
        excess.change(sample,left,true);
        var drops=new java.util.ArrayList<ItemStack>();
        excess.drops(drops);
        com.hytaleinfinite.api.item.DroppedItems.scatter(cpu.grid.world,BlockPos.x(cpu.pos),BlockPos.y(cpu.pos),BlockPos.z(cpu.pos),drops);
    }

    void receive(Device cpu) {
        if (!others.isEmpty()) { receiveGroup(cpu); return; }
        if (!lock.tryLock()) return;
        try {
            if (!closed && !tryLocal(cpu,false)) finish(cpu);
        } finally { lock.unlock(); }
    }

    /** A second provider can become free on the CPU's world while every
     * linked destination is busy. Retire the shared ticket under the same
     * lock that peers use to take it. No new reservation or debit is needed. */
    private boolean tryLocal(Device cpu,boolean parallel) {
        if (!world.isEmpty() || goods.isEmpty() || failed || suspended || cpu.suspended
                || cpu.reserved==null || cpu.expected==null || !arrived.entries.isEmpty()) return false;
        if (!fresh) {
            var boards=Interworld.boards(cpu.grid);
            if (checkedPeers==null || boards.isEmpty()
                    || boards.stream().anyMatch(b->!checkedPeers.contains(b.address().id))) return false;
            checkedPeers=null;
            fresh=true;
        }
        if (firstChoice!=0) {
            if (Interworld.boards(cpu.grid).stream().anyMatch(b->b.address().id==firstChoice)) return false;
            firstChoice=0;
        }
        var pattern=Crafting.installed(cpu.grid).get(recipe);
        if (pattern==null || !Processing.external(pattern) || pattern instanceof EmitterPattern) return false;
        var route=new Processing.Search().find(cpu.grid,pattern,goods,0,"",parallel?cpu:null);
        if (route==null || !cpu.grid.live()) return false;
        if (parallel) {
            deliverLocal(cpu,pattern,route);
            return true;
        }
        closed=true;
        cpu.transit=null;
        Processing.dispatch(cpu,pattern,route,cpu.expected);
        return true;
    }

    private boolean deposit(Device cpu) {
        if (!arrived.entries.isEmpty()) {
            var held=cpu.reserved.copy();
            for (var part:arrived.entries) {
                int n=(int)part.amount();
                if (held.change(part.sample(),n,true)!=n) {
                    cpu.status="Clear processor space for returns";
                    return false;
                }
            }
            cpu.reserved=held;
            if (!failed) for (var part:arrived.entries) Processing.received(cpu,part.sample(),(int)part.amount());
            arrived=new JobInventory();
            dirty=true;
        }
        return true;
    }

    private void finish(Device cpu) {
        if (cpu.reserved==null || cpu.expected==null) { cpu.status="Check linked order"; return; }
        if (!deposit(cpu)) return;
        if (failed || cpu.progress==0) {
            closed=true;
            cpu.transit=null;
            if (!failed) SettledClaims.remember(cpu,claim);
            if (failed) {
                cpu.progress=0;
                cpu.expected=null;
                cpu.process="";
                cpu.pending=0;
                cpu.schedule=null;
                cpu.notice=null;
                cpu.job="";
                cpu.reserved.shipment=null;
                cpu.status="Linked delivery stopped";
            }
            dirty=true;
        } else if (EmitterPattern.request(recipe)) {
            cpu.status="Waiting for "+cpu.progress+" from farm in "+source;
        } else {
            cpu.status=world.isEmpty() ? status.isEmpty() ? "Waiting for linked machine" : status
                : world+"   /   Waiting for "+cpu.progress+(strict ? " at provider" : " from machine");
        }
        if (dirty) {
            dirty=false;
            cpu.changed();
        }
    }

    void drops(List<ItemStack> output,World removedFrom) {
        for (var part:others) part.drops(output,removedFrom);
        lock.lock();
        try {
            if (closed) return;
            closed=true;
            if (removedFrom!=null && claim!=null && !remaining.entries.isEmpty()) {
                ReleasedOrders.of(removedFrom).release(claim);
            }
            var held=new JobInventory();
            // Sent goods are evidence of a dispatch, never a second refund.
            if (world.isEmpty()) for (var key:goods) held.change(key,key.getQuantity(),true);
            held.drops(output);
            arrived.drops(output);
        } finally { lock.unlock(); }
    }
}
