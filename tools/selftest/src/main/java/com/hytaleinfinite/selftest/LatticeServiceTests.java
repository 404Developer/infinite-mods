package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkServices;
import com.hytaleinfinite.lattice.NetworkServices.Phase;
import com.hytaleinfinite.lattice.NetworkView;
import java.util.ArrayList;
import java.util.List;

/** Physical merge and split of three independent networks observed by a pack add-on. */
public record LatticeServiceTests(SelfTest test,World world,int x,int y,int z) {
    public interface Store {}
    public static class Memory implements Store { public Memory() {} }
    public static class Local {
        final NetworkView view;
        public Local(NetworkView view) { this.view=view; }
    }
    public static class Monitor implements NetworkServices.Listener {
        final Store memory;
        final Local local;
        final List<Phase> trace=new ArrayList<>();
        int removals,rebuilds;
        boolean duringBoot=true;
        public Monitor(Store memory,Local local) { this.memory=memory; this.local=local; }
        @Override public void onPhase(Phase phase) {
            if (phase==Phase.REMOVED) removals++;
            else if (phase==Phase.REBUILD) {
                rebuilds++;
                duringBoot&=local.view.booting() && !local.view.online();
            } else if (phase!=Phase.READY && trace.size()<8) trace.add(phase);
        }
    }
    public static class Boot implements NetworkServices.Listener {
        final NetworkView view;
        final Monitor parent;
        final List<Boolean> ready=new ArrayList<>();
        final List<Boolean> live=new ArrayList<>();
        public Boot(NetworkView view,Monitor parent) { this.view=view; this.parent=parent; }
        @Override public java.util.Set<Phase> phases() { return java.util.Set.of(Phase.REBUILD,Phase.READY); }
        @Override public void onPhase(Phase phase) {
            ready.add(!view.booting());
            live.add(view.online());
        }
    }
    public abstract static class Selected implements NetworkServices.Listener {
        private final Phase selected;
        final List<Phase> seen=new ArrayList<>();
        Selected(Phase selected) { this.selected=selected; }
        @Override public java.util.Set<Phase> phases() { return java.util.Set.of(selected); }
        @Override public void onPhase(Phase phase) { seen.add(phase); }
        boolean correct() { return !seen.isEmpty() && seen.stream().allMatch(p->p==selected); }
    }
    public static class WorldStart extends Selected { public WorldStart() { super(Phase.WORLD_START); } }
    public static class LocalStart extends Selected { public LocalStart() { super(Phase.NETWORK_START); } }
    public static class LocalEnd extends Selected { public LocalEnd() { super(Phase.NETWORK_END); } }
    public static class WorldEnd extends Selected { public WorldEnd() { super(Phase.WORLD_END); } }

    private void events() {
        var view=at(0,9).network();
        if (!check(view!=null && view.online() && !view.booting(),"ready energy source before route request")) return;
        var basic=view.services(new NetworkServices().register(Store.class,Memory.class));
        check(basic.size()==1 && basic.get(Store.class) instanceof Memory,"one default service under its public interface");
        var local=view.services(new NetworkServices().register(Local.class,Local.class));
        check(local.size()==1 && ((Local)local.get(Local.class)).view==view,"one service receives the exact view");
        var bindings=new NetworkServices().register(Store.class,Memory.class).register(Local.class,Local.class)
            .register(Monitor.class,Monitor.class).register(Boot.class,Boot.class);
        var boot=view.service(bindings,Boot.class);
        var monitor=view.service(bindings,Monitor.class);
        check(view.services(bindings).size()==4 && boot.view==view && boot.parent==monitor
            && monitor.local==view.service(bindings,Local.class) && monitor.memory==view.service(bindings,Store.class),
            "four services share exact transitive dependencies");
        var clock=new NetworkServices().register(WorldStart.class,WorldStart.class)
            .register(LocalStart.class,LocalStart.class).register(LocalEnd.class,LocalEnd.class).register(WorldEnd.class,WorldEnd.class);
        var listeners=view.services(clock).values().stream().map(Selected.class::cast).toList();
        view.requestRouting();
        view.requestRouting();
        test.later(16,()->{
            check(boot.ready.equals(List.of(false,true)) && boot.live.equals(boot.ready)
                && view==at(0,9).network() && view.online(),"two route requests yield one stopped and one ready callback");
            check(listeners.size()==4 && listeners.stream().allMatch(Selected::correct)
                && listeners.stream().map(s->s.seen.size()).distinct().count()==1,
                "four independent services each hear only their chosen tick phase");
            put(0,9,null);
        });
    }

    public static class Hidden { private Hidden() {} }
    public static class Ambiguous {
        public Ambiguous() {}
        public Ambiguous(NetworkView view) {}
    }
    private boolean check(boolean ok,String name) { return test.expect(ok,"Lattice services • "+name); }
    private Device at(int i,int j) { return Device.at(world,x+i,y,z+j); }
    private void put(int i,int j,String id) { test.place(x+i,y,z+j,id==null ? "air" : "Lattice_"+id,Direction.UP); }

    void run(boolean resume) {
        if (resume) return;
        put(0,9,"Creative_Energy_Cell");
        // The three rows differ only by where the two available power cells are installed.
        for (int row:new int[]{0,3,6}) {
            put(0,row,row==0 ? "Interface" : "Creative_Energy_Cell");
            put(1,row,"Smart_Cable");
            put(2,row,"Interface");
            put(4,row,"Smart_Cable");
            put(5,row,row==3 ? "Interface" : "Creative_Energy_Cell");
        }
        test.later(18,()->test.when(()->at(5,0)!=null && at(5,0).online() && at(2,6).online(),75,this::start));
    }

    private void start() {
        events();
        NetworkView[] left=new NetworkView[3],right=new NetworkView[3];
        Monitor[] lwatch=new Monitor[3],rwatch=new Monitor[3];
        var registry=new NetworkServices();
        int errors=0;
        try { registry.register(Monitor.class,Monitor.class); } catch (IllegalArgumentException expected) { if (expected.getMessage().contains("Store")) errors++; }
        try { registry.register(Hidden.class,Hidden.class); } catch (IllegalArgumentException expected) { if (expected.getMessage().contains("0 public constructors")) errors++; }
        try { registry.register(Ambiguous.class,Ambiguous.class); } catch (IllegalArgumentException expected) { if (expected.getMessage().contains("2 public constructors")) errors++; }
        check(errors==3,"missing dependency, inaccessible and ambiguous constructors");
        registry.register(Store.class,Memory.class).register(Local.class,Local.class).register(Monitor.class,Monitor.class);
        for (int i=0;i<3;i++) {
            int row=i*3;
            var l=left[i]=at(2,row).network();
            var r=right[i]=at(4,row).network();
            if (!check(l!=null && r!=null && l!=r && l.members().size()==3 && r.members().size()==2
                && l.online()==(i!=0) && r.online()==(i!=1),"isolated pair "+i)) return;
            var m=lwatch[i]=l.service(registry,Monitor.class);
            rwatch[i]=r.service(registry,Monitor.class);
            check(m.memory==l.service(registry,Store.class) && m.local.view==l
                && m.local==l.service(registry,Local.class) && m.memory!=rwatch[i].memory
                && m==at(0,row).network().service(registry,Monitor.class),"network-local dependency chain "+i);
        }
        check(left[0].services(new NetworkServices()).isEmpty(),"empty registry");
        boolean frozen=false;
        try { registry.register(Memory.class,Memory.class); } catch (IllegalStateException expected) { frozen=true; }
        check(frozen,"live registry immutable");
        for (int row:new int[]{0,3,6}) put(3,row,"Smart_Cable");
        test.later(20,()->{
            for (int i=0;i<3;i++) {
                int row=3*i;
                var kept=i==0 ? right[i] : left[i];
                var lost=i==0 ? left[i] : right[i];
                var watcher=i==0 ? rwatch[i] : lwatch[i];
                var retired=i==0 ? lwatch[i] : rwatch[i];
                if (!check(at(0,row).network()==kept && at(4,row).network()==kept && kept.online()
                    && kept.members().size()==6 && kept.service(registry,Monitor.class)==watcher
                    && lost.removed() && retired.removals==1,"powered first, then larger population "+i)) return;
                check(watcher.rebuilds==1 && watcher.duringBoot && !kept.booting(),"notification during boot "+i);
                var ticks=List.of(Phase.WORLD_START,Phase.NETWORK_START,Phase.NETWORK_END,Phase.WORLD_END);
                check(watcher.trace.size()==8 && watcher.trace.subList(0,4).equals(ticks)
                    && watcher.trace.subList(4,8).equals(ticks),"ordered world and grid lifecycle "+i);
                check(kept.neighbors(at(3,row)).size()==2 && kept.neighbors(at(3,row)).containsAll(List.of(at(2,row),at(4,row)))
                    && kept.neighbors(at(2,row)).contains(at(3,row)),"symmetric wiring "+i);
            }
            for (int row:new int[]{0,3,6}) put(3,row,null);
            test.later(20,()->{
                for (int i=0;i<3;i++) {
                    int row=i*3;
                    var kept=i==0 ? right[i] : left[i];
                    var watcher=i==0 ? rwatch[i] : lwatch[i];
                    var detached=at(4,row).network();
                    if (!check(at(0,row).network()==kept && kept.members().size()==3 && kept.service(registry,Monitor.class)==watcher
                        && detached!=null && detached!=kept && detached.service(registry,Monitor.class)!=watcher
                        && watcher.rebuilds==2 && watcher.duringBoot,"largest side retains state after split "+i)) return;
                }
                for (int row:new int[]{0,3,6}) for (int i:new int[]{0,1,2,4,5}) put(i,row,null);
                test.later(19,()->check(rwatch[0].removals==1 && lwatch[1].removals==1 && lwatch[2].removals==1
                    && right[0].removed() && left[1].removed() && left[2].removed(),"last removal closes each service once"));
            });
        });
    }
}
