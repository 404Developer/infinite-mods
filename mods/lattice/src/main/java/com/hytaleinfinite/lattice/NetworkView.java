package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.NetworkServices.Phase;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Stable handle for observing one physical network. Connections through a
 * quantum bridge in another world are served by separate world-thread views.
 * Retain this handle across rewiring, and reacquire after removal or a split. */
public final class NetworkView {
    private final World world;
    private Grid grid;
    private final Map<NetworkServices,Map<Class<?>,Object>> instances=new IdentityHashMap<>();
    private record Subscription(NetworkServices.Listener listener,java.util.Set<Phase> phases) {}
    private final List<Subscription> listeners=new ArrayList<>();
    private boolean constructing,booting,requested;

    NetworkView(Grid grid) {
        this.grid=grid;
        this.world=grid.world;
        grid.view=this;
    }

    public World world() { return world; }
    public boolean removed() { return grid==null; }
    public boolean online() { return grid!=null && grid.live(); }
    public boolean booting() { return booting; }
    public List<Device> members() { return grid==null ? List.of() : List.copyOf(grid.nodes); }

    /** The effective mode applies to the whole connected network. The local
     * override is null while this segment follows the server or a remote rule.
     * The count is network-wide, while the power reading covers this segment. */
    public record Channels(ChannelMode mode,ChannelMode localOverride,int assigned,
                           double energyPerTick,boolean overLimit,String fault) {}

    public Channels channels() {
        if (!world.isInThread() || removed() || !grid.attached())
            throw new IllegalStateException("Read an attached network on its world thread");
        return new Channels(grid.routing,grid.segment.override,grid.segment.allocated(),
            grid.channelPower()/20,grid.segment.overLimit(),grid.fault);
    }

    /** Set a persistent rule on this physical network or clear it with null.
     * Reallocation occurs at the next network step. Joined networks use the
     * largest explicit capacity, even if the server default is higher. */
    public void forceChannelMode(ChannelMode mode) {
        if (!world.isInThread() || removed() || !grid.attached())
            throw new IllegalStateException("Configure an attached network on its world thread");
        if (grid.saveChannelMode(mode)) requestRouting();
    }

    /** Atomic reading of local, shared and bridged supplies, in E. Counters
     * belong to the components, so start a new baseline after rewiring. */
    public Power.Reading power() {
        if (!world.isInThread() || removed()) throw new IllegalStateException("Use a live network on its world thread");
        return Power.read(grid.measuredSupply());
    }

    /** Withdraw at most the whole E within a fractional demand. The caller
     * retains its fractional balance. A sub-unit demand never touches a source. */
    public long draw(double requested,boolean simulate) {
        if (!world.isInThread()) throw new IllegalStateException("Withdraw on the owning world thread");
        if (grid==null || !grid.current() || !Double.isFinite(requested) || requested<1) return 0;
        return grid.draw((long)requested,simulate,true,null);
    }

    /** Physical liquid balances in mB with overlapping storage bus routes counted once. */
    public long volume(String fluid) {
        if (!world.isInThread()) throw new IllegalStateException("Read on the owning world thread");
        return grid == null || !grid.current() || !grid.live() || fluid == null ? 0 : grid.storage.fluids().getOrDefault(fluid,0L);
    }

    /** Exact exportable stock through currently available paths. A reading grants no reservation. */
    public long stored(com.hypixel.hytale.server.core.inventory.ItemStack sample) {
        if (!world.isInThread()) throw new IllegalStateException("Read on the owning world thread");
        if (grid == null || !grid.current() || !grid.live()
                || com.hypixel.hytale.server.core.inventory.ItemStack.isEmpty(sample)) return 0;
        return grid.storage.contents().stream().filter(row -> sample.isStackableWith(row.sample()))
            .mapToLong(Storage.Entry::amount).sum();
    }

    /** Insert or withdraw one exact key for a powered member of this
     * component. Quantities are items or mB, and the result is the actual
     * transfer. A preview never changes inventory or submits a craft. */
    public int transfer(Device member,ResourceStack key,boolean insert,boolean preview) {
        if (!world.isInThread()) throw new IllegalStateException("Transfer on the owning world thread");
        if (grid==null || !grid.current() || member==null || member.grid!=grid || !member.attached()
            || !member.online() || key==null || !key.available() || key.amount()<=0 || key.taggedFluid()) return 0;
        int amount=(int)Math.min(Integer.MAX_VALUE,key.amount());
        if (key.fluid()!=null) return grid.storage.transfer(key.fluid(),amount,insert,preview);
        var item=key.item();
        return insert ? grid.storage.fromCell(item,amount,preview) : grid.storage.reserve(item,amount,preview);
    }

    /** Snapshot of the direct neighbors on a network, excluding virtual routing junctions. */
    public List<Device> neighbors(Device member) {
        if (grid==null || member==null || member.grid!=grid) return List.of();
        return grid.segment.neighbors(grid.nodes,member);
    }

    /** A snapshot of pack-supplied cable links. Both endpoints see the
     * same handle. Physical neighbours are listed by neighbors instead. */
    public List<CableLink> links(Device member) {
        if (!world.isInThread()) throw new IllegalStateException("Inspect links on the world thread");
        if (grid==null || member==null || member.grid!=grid || !grid.current()) return List.of();
        return Networks.local(world).links.stream()
            .filter(link->(link.first()==member || link.second()==member) && link.connected()).toList();
    }

    public Map<Class<?>,Object> services(NetworkServices registry) {
        if (!world.isInThread() || removed()) throw new IllegalStateException("Use a live network on its world thread");
        var group=instances.get(Objects.requireNonNull(registry));
        if (group!=null) return group;
        if (constructing) throw new IllegalStateException("Recursive service creation");
        constructing=true;
        try {
            group=registry.create(this);
            var subscriptions=new ArrayList<Subscription>();
            for (var instance:group.values()) if (instance instanceof NetworkServices.Listener listener)
                subscriptions.add(new Subscription(listener,java.util.Set.copyOf(listener.phases())));
            instances.put(registry,group);
            listeners.addAll(subscriptions);
            return group;
        } finally { constructing=false; }
    }

    public <T> T service(NetworkServices registry,Class<T> type) {
        return type.cast(services(registry).get(type));
    }

    void notify(Phase phase) {
        if (removed() && phase!=Phase.REMOVED) return;
        int end=listeners.size();
        for (int i=0;i<end;i++) {
            var subscription=listeners.get(i);
            if (!subscription.phases.contains(phase)) continue;
            try { subscription.listener.onPhase(phase); }
            catch (RuntimeException failure) {
                listeners.remove(i--);
                end--;
                System.getLogger(NetworkView.class.getName()).log(System.Logger.Level.WARNING,
                    "Stopped a failing Lattice network service",failure);
            }
        }
    }

    /** Request a fresh route at the next scheduled network step. Multiple
     * requests coalesce. REBUILD observes booting=true, READY observes false
     * after the power step. A removed network only reports REMOVED. */
    public void requestRouting() {
        if (!world.isInThread() || removed()) throw new IllegalStateException("Route an attached network on its world thread");
        requested=true;
        Networks.switchChanged(world);
    }

    void ready() {
        if (!booting) return;
        booting=false;
        notify(Phase.READY);
    }

    /** Preserve a view on the largest surviving piece of a split. When previously
     * separate networks merge, prefer a powered network, then its member count.
     * Rebind every handle before invoking any callbacks. */
    static void rebind(List<NetworkView> active) {
        if (active.isEmpty()) return;
        var winners=new IdentityHashMap<Grid,NetworkView>();
        for (var view:active) {
            var overlap=new IdentityHashMap<Grid,Integer>();
            Grid target=null;
            int best=0;
            for (var member:view.grid.nodes) {
                var next=member.grid;
                if (next==null || next==view.grid) continue;
                int count=overlap.merge(next,1,Integer::sum);
                if (count>best) { best=count; target=next; }
            }
            if (target==null) continue;
            var prior=winners.get(target);
            if (prior==null || view.preferred(prior)) winners.put(target,view);
        }
        var updated=new ArrayList<NetworkView>();
        var lost=new ArrayList<NetworkView>();
        for (var entry:winners.entrySet()) {
            var view=entry.getValue();
            var next=entry.getKey();
            if (view.requested || !view.grid.nodes.equals(next.nodes) || !view.grid.segment.sameLinks(next.segment)) {
                view.requested=false;
                view.booting=true;
                updated.add(view);
            }
            view.grid.view=null;
            view.grid=next;
            next.view=view;
        }
        active.removeIf(view->{
            if (winners.get(view.grid)==view) return false;
            view.grid.view=null;
            view.grid=null;
            view.booting=false;
            lost.add(view);
            return true;
        });
        for (var view:lost) {
            view.notify(Phase.REMOVED);
            view.listeners.clear();
            view.instances.clear();
        }
        for (var view:updated) view.notify(Phase.REBUILD);
    }

    private boolean preferred(NetworkView other) {
        if (grid.wasPowered()!=other.grid.wasPowered()) return grid.wasPowered();
        if (grid.nodes.size()!=other.grid.nodes.size()) return grid.nodes.size()>other.grid.nodes.size();
        return grid.id()<other.grid.id();
    }
}
