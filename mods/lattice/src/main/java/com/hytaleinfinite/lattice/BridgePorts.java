package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;

/** Publish read-only port descriptions. Only the world owning a physical
 * endpoint may resolve it, validate its policy or mutate its inventory.
 * Caller-owned predicates run locally against immutable stack samples. */
record BridgePorts(List<Socket> ports) {
    private static final BridgePorts NONE=new BridgePorts(List.of());
    private static final Set<World> BUSY=ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> SERVICING=new ThreadLocal<>();
    // A world sleeps between simulation ticks. When a peer has requested
    // this port on consecutive ticks, listen for its next request during
    // the unused tail of our tick. Never defer ECS work or spin waiting.
    // The ordinary world executor still owns unscheduled or late requests.
    private static final class Window {
        long last,next,start,tick,sourceTick;
        String source;
        void arrival(String name,long frame,long sent,int step) {
            // A stalled first transfer can take most of a tick. The rest of
            // that same burst must not move the predicted start of the next.
            boolean same=name.equals(source);
            if (same && frame==sourceTick) return;
            next=same && frame==sourceTick+1 && sent-last<step*2L ? sent+step : 0;
            source=name;
            sourceTick=frame;
            last=sent;
        }
        void tail(World w) {
            if (next==0 || tick!=w.getTick() || !w.isAlive()) return;
            long interval=w.getTickStepNanos();
            long now=System.nanoTime();
            long deadline=start+Math.min(30_000_000L,interval*9/10);
            // Skip occupied frames, including frames that already had to
            // wait on a peer. Missed predictions expire after one tick.
            long expected=next;
            if (expected>deadline) return;
            next=0;
            if (now-start>interval/3 || now>=expected+2_000_000) return;
            long until=Math.min(deadline,expected+2_000_000);
            if (now>=until) return;
            new Batch().serve(w,null,until);
        }
    }
    private static final ThreadLocal<Window> WINDOW=ThreadLocal.withInitial(Window::new);

    static void setup(com.hypixel.hytale.server.core.plugin.JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new com.hypixel.hytale.component.system.tick.TickingSystem<
                com.hypixel.hytale.server.core.universe.world.storage.EntityStore>() {
            @Override public void tick(float dt,int index,com.hypixel.hytale.component.Store<
                    com.hypixel.hytale.server.core.universe.world.storage.EntityStore> store) {
                var win=WINDOW.get();
                win.start=System.nanoTime();
                win.tick=store.getExternalData().getWorld().getTick();
            }
        });
        com.hytaleinfinite.api.tick.WorldTicks.register(w->{
            var win=WINDOW.get();
            if (win.next!=0 && win.tick==w.getTick()) w.execute(()->win.tail(w));
        });
    }

    // A transfer typically previews a port, commits it and reads back the
    // result. Let consecutive calls share the same world task instead of
    // paying a whole tick between each pair. Only the owning thread drains
    // a batch. Idle time and overall time are bounded independently.
    private static final class Batch {
        private static final ConcurrentHashMap<World,Batch> open=new ConcurrentHashMap<>();
        private final LinkedBlockingQueue<Runnable> requests=new LinkedBlockingQueue<>();
        private boolean closed;

        static void submit(World target,Runnable action) {
            var current=open.get(target);
            if (current!=null && current.offer(action)) return;
            target.execute(()->new Batch().serve(target,action,0));
        }

        private synchronized boolean offer(Runnable action) {
            return !closed && requests.offer(action);
        }

        private void serve(World target,Runnable first,long until) {
            open.put(target,this);
            try {
                if (first==null) {
                    first=requests.poll(Math.max(0,until-System.nanoTime()),TimeUnit.NANOSECONDS);
                    if (first==null) return;
                }
                long end=System.nanoTime()+5_000_000;
                first.run();
                while (System.nanoTime()<end) {
                    var next=requests.poll(500,TimeUnit.MICROSECONDS);
                    if (next==null) break;
                    next.run();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } finally {
                synchronized (this) { closed=true; }
                open.remove(target,this);
                // An admission racing the idle timeout is still ours.
                for (var next=requests.poll();next!=null;next=requests.poll()) next.run();
            }
        }
    }

    private record Key(String world,long position) {}
    private record Level(String id,int amount,int capacity,boolean input,boolean output) {
        static Level of(FluidPort tank) {
            return new Level(tank.fluid(),tank.amount(),tank.capacity(),tank.canInsert(),tank.canExtract());
        }
    }

    static BridgePorts publish(Grid grid) {
        if (!grid.live() || grid.plan.bridges().isEmpty()) return NONE;
        var result=new ArrayList<Socket>();
        for (var d:grid.buses) if (d.storageBus() && d.online() && Machines.enabled(d)) result.add(new Socket(d));
        for (var d:grid.tunnels) if (d.online() && d.setting>0) result.add(new Socket(d));
        return new BridgePorts(List.copyOf(result));
    }

    static List<Socket> linked(Grid grid) {
        if (grid.links.isEmpty() || grid.plan.bridges().isEmpty() || SERVICING.get()!=null) return List.of();
        var result=new ArrayList<Socket>();
        for (var board:Interworld.boards(grid)) result.addAll(board.ports().ports());
        return result;
    }

    // One key per outlet lets a single sender fan out across several worlds.
    // Derive it from both ends, so another carrier reusing a frequency cannot join.
    static List<String> trunks(Device d) {
        var ports=linked(d.grid);
        if (ports.isEmpty()) return List.of();
        long order=Tunnels.newest(d,ports);
        if (order==0 || d.mode==0 && d.inputOrder()!=order) return List.of();
        var local=address(d.grid.world,d.pos,d.face);
        var result=new ArrayList<String>();
        for (var p:ports) if (p.matches(d) && p.mode!=d.mode && (p.mode!=0 || p.order==order)) {
            String peer=address(p.world,p.pos,p.face);
            result.add("trunk/"+d.setting+"/"+(d.mode==0 ? local+peer : peer+local));
        }
        result.sort(null);
        return List.copyOf(result);
    }

    private static String address(World world,long pos,Direction face) {
        String name=world.getName();
        return name.length()+":"+name+"/"+pos+"/"+face.ordinal()+"/";
    }

    static final class Socket {
        private final World world;
        private final long pos,base;
        private final Direction face;
        private final boolean mounted;
        private final ChannelGraph segment;
        private final ChannelGraph.Plan plan;
        final String medium;
        final int frequency,mode,value;
        final Tunnels.Level signal;
        final byte[] extension;
        private final Device policy;
        private final Key key;
        private final boolean hasItems,hasPower;
        private volatile Snapshot<ItemStack> stock=new Snapshot<>(List.of(),List.of());
        private volatile Snapshot<Level> levels=new Snapshot<>(List.of(),List.of());
        final long order;
        private final long revision;

        private Socket(Device d) {
            world=d.grid.world;
            segment=d.grid.segment;
            plan=d.grid.plan;
            pos=d.pos;
            face=d.face;
            mounted=d.host!=null;
            medium=d.medium();
            extension=policySample(d);
            frequency=d.setting;
            mode=d.mode;
            order=d.tunnel() ? d.inputOrder() : 0;
            revision=d.inventoryRevision;
            policy=d.storageBus() ? d.clone() : null;
            long at=BlockPos.offset(pos,face);
            int x=BlockPos.x(at),y=BlockPos.y(at),z=BlockPos.z(at);
            key=new Key(world.getName(),Blocks.base(world,x,y,z));
            base=key.position() ^ (long)key.world().hashCode()*0x9e3779b97f4a7c15L;
            signal=mode==0 && medium.equals("Signal_Tunnel") ? Tunnels.publish(d) : null;
            value=mode!=0 ? 0 : switch(medium) {
                case "Light_Tunnel" -> Tunnels.light(world,at);
                case "Signal_Tunnel" -> signal.value;
                default -> 0;
            };
            var port=items(d);
            hasItems=port!=null;
            if (hasItems) sample(port);
            if (policy!=null || medium.equals("Fluid_Tunnel")) sampleLevels(fluids(d));
            hasPower=medium.equals("Power_Tunnel") && power(d)!=null;
        }

        private static byte[] policySample(Device d) {
            return d.tunnel() && d.mode==0 && d.setting>0 && d.online() ? LatticeAddons.sample(d) : null;
        }

        private ItemPort items(Device d) {
            if (policy!=null) {
                var view=ExternalStorage.at(d,false);
                if (view==null || view.remote()!=null || view.sender()!=null) return null;
                return view.items();
            }
            if (!medium.equals("Item_Tunnel")) return null;
            long p=BlockPos.offset(pos,face);
            return ItemLookup.find(world,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p),face.opposite());
        }

        private List<FluidPort> fluids(Device d) {
            if (policy!=null) {
                var view=ExternalStorage.at(d,true);
                return view==null || view.remote()!=null || view.sender()!=null ? List.of() : view.tanks();
            }
            long p=BlockPos.offset(pos,face);
            return FluidLookup.findAll(world,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p),face.opposite());
        }

        private EnergyStorage power(Device d) {
            long p=BlockPos.offset(pos,face);
            return EnergyLookup.find(world,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p),face.opposite());
        }

        // A physical tunnel can serve a Creative machine grant and a storage bus.
        // A counted request must never see the machine's synthetic output.
        private record Snapshot<T>(List<T> ordinary,List<T> counted) {
            List<T> read() { return StockTransfer.preserving()?counted:ordinary; }
        }
        private <T> Snapshot<T> snapshot(Supplier<List<T>> read) {
            var paid=StockTransfer.preserveResult(read);
            if (policy!=null || StockTransfer.preserving()) return new Snapshot<>(paid,paid);
            var ordinary=read.get();
            return new Snapshot<>(ordinary.equals(paid)?paid:ordinary,paid);
        }
        private void sample(ItemPort port) {
            stock=snapshot(()->{
                var result=new ArrayList<ItemStack>();
                if (port.canExtract()) port.outputsOnly().extract(Integer.MAX_VALUE,s->{ result.add(s); return false; },true);
                return List.copyOf(result);
            });
        }
        private void sampleLevels(List<FluidPort> ports) {
            levels=snapshot(()->ports.stream().map(Level::of).toList());
        }

        private Device resolve() {
            var host=Device.at(world,BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
            var d=mounted && host!=null ? host.part(face) : host;
            if (d==null || d.face!=face || d.mode!=mode || d.setting!=frequency || !medium.equals(d.medium())
                    || !d.online() || d.grid.segment!=segment || !plan.equals(d.grid.plan)
                    || !plan.equals(Interworld.plan(d.grid))) return null;
            if (policy==null && mode==0 && d.inputOrder()!=order) return null;
            if (policy!=null && (d.inventoryRevision!=revision || !Machines.enabled(d))) return null;
            return d;
        }

        // Only one exchange can involve either world at a time. A reverse
        // or nested call backs off without waiting on a second world. A
        // timeout revokes an unstarted delivery. Once admitted, the exact
        // result must be returned, even if the caller is interrupted.
        private <T> T call(World caller,T no,Function<Device,T> action) {
            return call(caller,no,action,null);
        }

        /** Keep the reserved debit on the source world. Only the waiting
         * receiver thread is allowed to execute its inventory callback. */
        private static final class Receipt {
            private final IntUnaryOperator receive;
            private final CompletableFuture<Integer> offer=new CompletableFuture<>();
            private final CompletableFuture<Integer> paid=new CompletableFuture<>();
            Receipt(IntUnaryOperator receive) { this.receive=receive; }
            int send(int n) { return offer.complete(n)?paid.join():0; }
            void answer() {
                try { paid.complete(receive.applyAsInt(offer.join())); }
                catch (Throwable failure) { paid.completeExceptionally(failure); }
            }
        }

        private <T> T call(World caller,T no,Function<Device,T> action,Receipt receipt) {
            if (SERVICING.get()!=null || Thread.holdsLock(Interworld.class) || !world.isAlive()) return no;
            // World queues do not inherit a request's scoped stock policy.
            boolean counted=policy!=null || StockTransfer.preserving();
            Function<Device,T> invoke=counted ? d->StockTransfer.preserveResult(()->action.apply(d)) : action;
            if (world==caller) {
                var d=resolve();
                return d==null ? no : invoke.apply(d);
            }
            if (!BUSY.add(caller)) return no;
            try {
                if (!BUSY.add(world)) return no;
                try {
                    var pending=new AtomicBoolean(true);
                    var reply=new CompletableFuture<T>();
                    String name=caller.getName();
                    int step=caller.getTickStepNanos();
                    long frame=caller.getTick(),sent=System.nanoTime();
                    Batch.submit(world,()->{
                        if (!pending.compareAndSet(true,false)) return;
                        WINDOW.get().arrival(name,frame,sent,step);
                        SERVICING.set(true);
                        try {
                            var d=resolve();
                            reply.complete(d==null ? no : invoke.apply(d));
                        } catch (Throwable ex) { reply.completeExceptionally(ex); }
                        finally { SERVICING.remove(); }
                    });
                    CompletableFuture<?> next=receipt==null?reply:CompletableFuture.anyOf(reply,receipt.offer);
                    try { next.get(80,TimeUnit.MILLISECONDS); }
                    catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                    catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException ex) {
                        // The atomic hand-off below decides who owns the request.
                    }
                    if (pending.compareAndSet(true,false)) return no;
                    if (receipt!=null) {
                        next.join();
                        if (receipt.offer.isDone()) receipt.answer();
                    }
                    return reply.join();
                } finally { BUSY.remove(world); }
            } finally { BUSY.remove(caller); }
        }

        ExternalStorage storage(World caller,boolean liquid) {
            if (policy==null || (liquid ? levels.read().isEmpty() : !hasItems)) return null;
            return new ExternalStorage(policy,base,new Goods(caller),liquid ? tanks(caller) : List.of(),null,null,null);
        }

        boolean matches(Device d) { return policy==null && frequency==d.setting && medium.equals(d.medium()); }

        TunnelPorts.End end(World caller) {
            return new TunnelPorts.End(caller,BlockPos.offset(pos,face),face.opposite(),this);
        }
        long base() { return base; }
        ItemPort item(World caller) { return hasItems ? new Goods(caller) : null; }
        List<FluidPort> tanks(World caller) {
            var result=new ArrayList<FluidPort>();
            for (int i=0;i<levels.read().size();i++) result.add(new Tank(caller,i));
            return result;
        }
        EnergyStorage energy(World caller) { return hasPower ? new Supply(caller) : null; }

        private final class Goods implements ItemPort {
            final World caller;
            Goods(World caller) { this.caller=caller; }
            @Override public Object storageKey(long ignored) { return key; }
            @Override public long storageBase(long ignored) { return base; }
            @Override public int insert(ItemStack stack,boolean preview) {
                if (ItemStack.isEmpty(stack)) return 0;
                return call(caller,0,d->{
                    var port=items(d);
                    if (port==null || !port.canInsert() || !allows(d,stack,null,true)) return 0;
                    int n=port.insert(stack,preview);
                    if (!preview && n>0) sample(port);
                    return n;
                });
            }
            @Override public boolean canInsertAll(List<ItemStack> stacks) {
                var copy=List.copyOf(stacks);
                return call(caller,false,d->{
                    var port=items(d);
                    return port!=null && port.canInsert() && copy.stream().allMatch(s->allows(d,s,null,true))
                        && port.canInsertAll(copy);
                });
            }
            @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean preview) {
                if (max<=0) return null;
                for (var sample:stock.read()) {
                    if (!filter.test(sample)) continue;
                    int n=Math.min(max,sample.getQuantity());
                    if (preview) return sample.withQuantity(n);
                    return call(caller,(ItemStack)null,d->{
                        var port=items(d);
                        if (port==null || !port.canExtract() || !allows(d,sample,null,false)) return null;
                        var got=port.outputsOnly().extract(n,sample::isStackableWith,false);
                        sample(port);
                        return got;
                    });
                }
                return null;
            }
        }
        private boolean allows(Device d,ItemStack stack,String id,boolean add) {
            if (policy==null) return true;
            var view=ExternalStorage.at(d,id!=null);
            return view!=null && view.allows(stack,id,add);
        }

        private final class Tank implements FluidPort {
            final World caller;
            final int index;
            Tank(World caller,int index) { this.caller=caller; this.index=index; }
            private Level level() { return levels.read().get(index); }
            @Override public boolean canInsert() { return level().input(); }
            @Override public boolean canExtract() { return level().output(); }
            @Override public String fluid() { return level().id(); }
            @Override public int amount() { return level().amount(); }
            @Override public int capacity() { return level().capacity(); }
            @Override public int insert(String id,int n,boolean preview) { return move(id,n,true,preview); }
            @Override public int extract(String id,int n,boolean preview) { return move(id,n,false,preview); }
            @Override public int sendFluid(String id,int n,IntUnaryOperator receive) {
                if (id==null || id.isBlank() || n<=0 || !canExtract()) return 0;
                var receipt=caller==world?null:new Receipt(receive);
                return call(caller,0,d->{
                    var ports=fluids(d);
                    if (ports.size()!=levels.read().size() || !allows(d,null,id,false)) return 0;
                    var tank=ports.get(index);
                    if (!tank.canExtract()) return 0;
                    int moved=TunnelPorts.deliver(tank,id,n,receipt==null?receive:receipt::send);
                    if (moved>0) sampleLevels(ports);
                    return moved;
                },receipt);
            }
            private int move(String id,int n,boolean add,boolean preview) {
                if (id==null || id.isBlank() || n<=0) return 0;
                if (!add && preview) return canExtract() && fluid().equals(id) ? Math.min(amount(),n) : 0;
                return call(caller,0,d->{
                    var ports=fluids(d);
                    if (ports.size()!=levels.read().size() || !allows(d,null,id,add)) return 0;
                    var tank=ports.get(index);
                    if (add ? !tank.canInsert() : !tank.canExtract()) return 0;
                    int moved=add ? tank.insert(id,n,preview) : tank.extract(id,n,preview);
                    if (!preview) sampleLevels(ports);
                    return moved;
                });
            }
        }

        private final class Supply implements EnergyStorage {
            final World caller;
            Supply(World caller) { this.caller=caller; }
            private long query(java.util.function.ToLongFunction<EnergyStorage> fn) {
                return call(caller,0L,d->{ var p=power(d); return p==null ? 0L : fn.applyAsLong(p); });
            }
            @Override public long getAmount() { return query(EnergyStorage::getAmount); }
            @Override public long getCapacity() { return query(EnergyStorage::getCapacity); }
            @Override public long insert(long n,boolean preview) { return query(p->p.canInsert() ? p.insert(n,preview) : 0); }
            @Override public long extract(long n,boolean preview) { return query(p->p.canExtract() ? p.extract(n,preview) : 0); }
        }
    }
}
