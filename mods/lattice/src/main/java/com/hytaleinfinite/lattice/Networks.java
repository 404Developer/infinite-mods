package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefChangeSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;

/** Index loaded blocks rather than searching terrain. Rebuild only on topology changes. */
final class Networks {
    private static final WorldCache<Networks> WORLDS = new WorldCache<>();
    private final List<Grid> grids = new ArrayList<>();
    private final SurfaceDisplays surfaces=new SurfaceDisplays();
    private final List<Device> chargers=new ArrayList<>();
    private final List<Device> directional=new ArrayList<>();
    private final List<Device> timedMachines=new ArrayList<>();
    long stockClock;
    final java.util.LinkedHashSet<Grid> bufferAlerts=new java.util.LinkedHashSet<>();
    private final List<Device> chambers=new ArrayList<>(),portals=new ArrayList<>();
    private final List<Device> quantumTiles=new ArrayList<>();
    private final List<Grid> supplies = new ArrayList<>();
    long powerSteps;
    final List<PowerWatch> powerWatches=new ArrayList<>();
    final GridTask.Queue tasks=new GridTask.Queue();
    final CraftingPreviews previews=new CraftingPreviews();
    final List<NetworkView> views=new ArrayList<>();
    final List<CableLink> links=new ArrayList<>();
    final HashMap<Long,DevicePlacement.Attempt> placements=new HashMap<>();
    final java.util.ArrayDeque<PlaneHarvest.Pending> planeDrops=new java.util.ArrayDeque<>();

    static Networks local(World world) { return WORLDS.computeIfAbsent(world,w->new Networks()); }

    private void notifyPower() {
        if (powerWatches.isEmpty()) return;
        // A callback may subscribe, disconnect itself, or rewire this network.
        int end=powerWatches.size();
        for (int i=0;i<end;i++) powerWatches.get(i).dispatch();
        powerWatches.removeIf(PowerWatch::closed);
    }
    private java.util.Map<Long,Device> indexed=java.util.Map.of();
    private final java.util.IdentityHashMap<Object,List<Grid>> groups=new java.util.IdentityHashMap<>();
    // Each active endpoint serves one connected downstream grid. Track the
    // previous route even if its block is already gone or has been retuned.
    // The neighbour slot on the branch is the exact virtual junction
    // connection, even with another tunnel on a different face of that block.
    private record SocketEdge(Device node,int slot) {}
    private record Carried(Grid branch,int node,int slot) {}
    private final java.util.Map<Device,Carried> carried=new HashMap<>();

    static int tunnelLoad(Device end) {
        if (!end.trunk() || !end.online()) return 0;
        var state=WORLDS.get(end.grid.world);
        var route=state==null ? null : state.carried.get(end);
        return route==null || !route.branch.current() ? 0 : route.branch.segment.load(route.node,route.slot);
    }
    long revision;
    private long built = -1;
    private final HashSet<Long> redraw=new HashSet<>();

    private void refreshCables(World world) {
        if (redraw.isEmpty()) return;
        var changed=new HashSet<Long>(redraw);
        for (long pos:redraw) for (var side:Direction.ALL) changed.add(BlockPos.offset(pos,side));
        redraw.clear();
        for (long pos:changed) CableShape.refresh(world,pos);
    }

    static List<Grid> inspect(World world) {
        var state=WORLDS.get(world);
        return state==null ? List.of() : state.grids;
    }

    static Handheld.Connection roam(World world,long pos,String key,double x,double y,double z,
                                    com.hypixel.hytale.server.core.universe.PlayerRef player) {
        var networks=WORLDS.get(world);
        if (networks==null || networks.chambers.isEmpty()) return null;
        for (var grid:networks.grids) {
            if (grid.plan.bridges().isEmpty() || !grid.live()) continue;
            var candidate=Handheld.nearest(grid,null,x,y,z,player);
            if (candidate!=null && Interworld.recognizes(grid,pos,key)) return candidate;
        }
        return null;
    }

    static void changed(World world) {
        var n=WORLDS.computeIfAbsent(world,w->new Networks());
        if (!n.chambers.isEmpty()) Interworld.close(world);
        n.revision++;
    }

    /** Switch contacts are sampled together on the next network step. Cutting
     * the supply inside the signal callback can drop the very emitter which
     * is closing the contact, before the topology has ever seen a high level.
     * Actual block and fitting changes still retire their old ports at once. */
    static void switchChanged(World world) {
        var state=WORLDS.get(world);
        if (state!=null && state.built==state.revision) state.built=-1;
    }

    /** Invalidate adjacent grids synchronously. The previous position index is
     * safe here even during chunk removal, when ECS reads can no longer resolve
     * the departing block. Unrelated ports remain live until the next step. */
    static void changed(World world,long pos) { changed(world,pos,true); }

    private static void changed(World world,long pos,boolean preview) {
        LatticeTrace.change(world,pos);
        var state=WORLDS.computeIfAbsent(world,w->new Networks());
        if (preview) state.redraw.add(pos);
        if (state.built!=state.revision && state.built!=-1) return;
        state.built=-1;
        if (state.indexed.isEmpty()) return;
        var groups=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object,Boolean>());
        var center=state.indexed.get(pos);
        if (center!=null && center.grid!=null) groups.add(center.grid.supplyGroup());
        for (var face:Direction.ALL) {
            var d=state.indexed.get(BlockPos.offset(pos,face));
            if (d!=null && d.grid!=null && !d.standalone()) groups.add(d.grid.supplyGroup());
        }
        state.retire(world,groups);
    }

    private void retire(World world,java.util.Set<Object> affected) {
        var segments=new HashSet<Object>();
        var pending=new ArrayDeque<>(affected);
        while (!pending.isEmpty()) {
            var group=pending.remove();
            for (var grid:groups.getOrDefault(group,List.of())) {
                for (Device end:grid.tunnels) {
                    var path=carried.get(end);
                    if (path!=null && affected.add(path.branch.supplyGroup())) pending.add(path.branch.supplyGroup());
                }
                if (!grid.links.isEmpty()) segments.add(grid.segment);
                grid.retire();
            }
        }
        if (!segments.isEmpty()) Interworld.close(world,segments);
        built=-1;
    }

    // A socket swap changes the old and new pairs and their shared power
    // supplies. Other terminals stay usable during this tick.
    static void socketChanged(Device link) {
        World w=link.grid.world;
        var n=WORLDS.get(w);
        if (n==null || n.built!=n.revision && n.built!=-1) { changed(w); return; }
        var from=Quantum.key(link.socket);
        var to=Quantum.key(link.bays().getItemStack((short)0));
        var groups=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object,Boolean>());
        groups.add(link.grid.supplyGroup());
        for (var other:n.chambers) {
            if (other.grid==null) continue;
            var key=Quantum.key(other.socket);
            if (!key.isEmpty() && (key.equals(from) || key.equals(to))
                    || key.isEmpty() && link.setting>0 && link.setting==other.setting)
                groups.add(other.grid.supplyGroup());
        }
        n.retire(w,groups);
    }

    /** A block can keep its Ref when a pack restores a component in place.
     * BlockTracker observes entity lifetime only. Retire cached sockets as
     * soon as the old component is replaced, including an isolated battery. */
    static class Replacement<T extends Component<ChunkStore>> extends RefChangeSystem<ChunkStore,T> {
        private final ComponentType<ChunkStore,T> type;
        Replacement(ComponentType<ChunkStore,T> type) { this.type=type; }
        @Override public ComponentType<ChunkStore,T> componentType() { return type; }
        @Override public Query<ChunkStore> getQuery() { return BlockModule.BlockStateInfo.getComponentType(); }

        @Override public void onComponentSet(Ref<ChunkStore> ref,T before,T after,Store<ChunkStore> store,
                                              CommandBuffer<ChunkStore> buffer) {
            if (before==after) return;
            var world=buffer.getExternalData().getWorld();
            var pos=BlockEntities.position(ref,buffer);
            if (pos==null) changed(world);
            else changed(world,BlockPos.pack(pos.x,pos.y,pos.z));
        }
        @Override public void onComponentAdded(Ref<ChunkStore> ref,T added,Store<ChunkStore> store,
                                                CommandBuffer<ChunkStore> buffer) {}
        @Override public void onComponentRemoved(Ref<ChunkStore> ref,T removed,Store<ChunkStore> store,
                                                  CommandBuffer<ChunkStore> buffer) {}
    }

    /** External generator and energy cable placement changes the mesh, never
     * the data graph. Queue the neighbouring sockets for the next world tick. */
    static final class Neighbours extends com.hypixel.hytale.component.system.RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() { return BlockModule.BlockStateInfo.getComponentType(); }
        private void queue(Ref<ChunkStore> ref,CommandBuffer<ChunkStore> buffer) {
            var n=WORLDS.get(buffer.getExternalData().getWorld());
            if (n==null || buffer.getComponent(ref,Device.type)!=null) return;
            var p=BlockEntities.position(ref,buffer);
            if (p!=null) n.redraw.add(BlockPos.pack(p.x,p.y,p.z));
        }
        @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason why,Store<ChunkStore> store,CommandBuffer<ChunkStore> buffer) {
            if (why==AddReason.SPAWN) queue(ref,buffer);
        }
        @Override public void onEntityRemove(Ref<ChunkStore> ref,RemoveReason why,Store<ChunkStore> store,CommandBuffer<ChunkStore> buffer) {
            if (why==RemoveReason.REMOVE) queue(ref,buffer);
        }
    }

    static final class Tracker extends BlockTracker {
        Tracker() { super(Device.type); }

        private void observe(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer, boolean removed, boolean preview) {
            var world=buffer.getExternalData().getWorld();
            var device=buffer.getComponent(ref,Device.type);
            // Independent tools have no edges. Retire only the removed device now.
            // A spent Pulse Charge must not interrupt a transaction on a distant grid.
            if (device!=null && device.standalone()) {
                if (removed) device.grid=null;
                WORLDS.computeIfAbsent(world,w->new Networks()).built=-1;
                return;
            }
            var pos=BlockEntities.position(ref,buffer);
            if (pos==null) changed(world);
            else changed(world,BlockPos.pack(pos.x,pos.y,pos.z),preview);
        }

        @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                             CommandBuffer<ChunkStore> buffer) {
            super.onEntityAdded(ref, reason, store, buffer);
            DevicePlacement.spawned(buffer.getExternalData().getWorld(),BlockEntities.position(ref,buffer),
                buffer.getComponent(ref,Device.type),reason);
            observe(ref,buffer,false,reason==AddReason.SPAWN);
        }

        @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason reason, Store<ChunkStore> store,
                                              CommandBuffer<ChunkStore> buffer) {
            if (reason==RemoveReason.REMOVE) {
                var d=buffer.getComponent(ref,Device.type);
                if (d!=null && (d.cable() || d.provider() || d.cpuPart())) {
                    var pos=BlockEntities.position(ref,buffer);
                    if (pos!=null) {
                        var world=buffer.getExternalData().getWorld();
                        long key=BlockPos.pack(pos.x,pos.y,pos.z);
                        if (d.cable()) CableShape.harvest(world,key,d);
                        else ProviderName.harvest(world,key,d);
                    }
                }
            }
            observe(ref,buffer,true,reason==RemoveReason.REMOVE);
            super.onEntityRemove(ref, reason, store, buffer);
        }

        void machines(World world) {
            int ticks=WorldTicks.steps(world.getTick(),world.getTps(),20);
            if (ticks==0) return;
            var networks=WORLDS.get(world);
            if (networks!=null) for (var d:networks.timedMachines) {
                if (d.inscriber()) InscriberCycle.tick(d,ticks);
                else if (d.kind.equals("Charger")) Machines.chargerTick(d,ticks);
                else if (d.kind.equals("Vibration_Chamber")) ChamberBurn.tick(d,ticks);
                else if (d.assembler()) Assembler.tick(d,ticks);
                else if (d.io()) CellIO.tick(d,ticks);
                else if (d.excavator()) Planes.tick(d,ticks);
                else if (d.storageBus()) PortObservation.storage(d,networks.stockClock);
                else if (d.trunk()) networks.pollTrunk(d);
                else if (d.tunnel()) {
                    Tunnels.sample(d);
                    if (d.lightSample!=null && d.online()) d.lightSample.tick(d,ticks);
                }
                else TransferBus.tick(d,ticks);
            }
        }

        void tick(World world) {
            var networks=WORLDS.get(world);
            if (networks==null || networks.views.isEmpty()) { advance(world,networks); return; }
            var frame=networks.views.toArray(NetworkView[]::new);
            for (var view:frame) view.notify(NetworkServices.Phase.WORLD_START);
            for (var view:frame) view.notify(NetworkServices.Phase.NETWORK_START);
            try { advance(world,networks); }
            finally {
                for (var view:frame) view.notify(NetworkServices.Phase.NETWORK_END);
                for (var view:frame) view.notify(NetworkServices.Phase.WORLD_END);
            }
        }

        private void advance(World world,Networks networks) {
            if (networks!=null) for (var d:networks.portals) {
                if (d.grid==null || d.grid.links.isEmpty()) continue;
                for (var rack:d.grid.racks) if (rack.cells().refresh() && rack.attached()) rack.changed();
                for (var provider:d.grid.providers) provider.refreshPatterns();
                d.grid.refreshPower();
            }
            if (networks!=null) {
                if (!networks.placements.isEmpty()) networks.placements.values().removeIf(p->p.tick()!=world.getTick());
                networks.notifyPower();
                networks.tasks.dispatch(world.getTick());
                int elapsed=WorldTicks.steps(world.getTick(),world.getTps(),20);
                networks.stockClock+=elapsed;
                if (elapsed>0) networks.previews.tick();
            }
            // Rewiring must never create extra production steps or idle power charges.
            if (WorldTicks.steps(world.getTick(), world.getTps(), 5) <= 0) {
                if (networks!=null) networks.refreshCables(world);
                // A drain or target edit can wake a whole priority group for
                // the next transfer tick without running production or idle
                // power costs a second time. Snapshot before crossing grids.
                if (networks!=null && !networks.bufferAlerts.isEmpty()
                        && WorldTicks.steps(world.getTick(),world.getTps(),20)>0) {
                    var pending=networks.bufferAlerts.toArray(Grid[]::new);
                    networks.bufferAlerts.clear();
                    for (var grid:pending) grid.tickInterfaces();
                }
                return;
            }
            if (networks!=null) networks.bufferAlerts.clear();
            var anchors=NetworkAnchors.begin(world);
            if (networks==null) { anchors.finish(world); return; }
            // External rotation tools may leave the original component in place.
            if (networks.built==networks.revision) for (Device d:networks.directional) {
                if (d.socketMask!=d.sockets(world)) { changed(world,d.pos); break; }
            }
            if (networks.built==networks.revision) for (Device d:networks.chambers) {
                if (d.socket!=d.bays().getItemStack((short)0)) { d.changed(); break; }
                if (d.localPair && Interworld.foreign(world,Quantum.key(d.socket))!=d.foreignConflict) {
                    changed(world);
                    break;
                }
            }
            if (networks.built != networks.revision) {
                if (networks.built==-1) networks.revision++;
                networks.rebuild(world, positions(world));
                networks.tasks.prune();
                NetworkView.rebind(networks.views);
            }
            for (Grid supply : networks.supplies) supply.generate();
            long session=GridDiagnostics.session;
            // Establish every grid's power before any bus or machine looks
            // through an Interface. A topology rebuild starts all grids cold.
            for (Grid grid : networks.grids) {
                long start=session==0 ? 0 : System.nanoTime();
                grid.updatePower();
                if (session!=0) grid.powerNanos=System.nanoTime()-start;
                // Carriers run before their outlets. Don't give a branch an
                // extra machine step when its carrier runs out of power or channels.
                for (Device d:grid.tunnels) {
                    if (d.trunk()) networks.pollTrunk(d);
                }
            }
            for (int i=networks.planeDrops.size();i>0;i--) networks.planeDrops.removeFirst().collect(world);
            // A service can now inspect its neighbours even across a bus.
            for (Grid grid:networks.grids) if (grid.view!=null) grid.view.ready();
            for (Grid grid : networks.grids) {
                long start=session==0 ? 0 : System.nanoTime();
                grid.step();
                if (session!=0) GridDiagnostics.sample(grid,session,grid.powerNanos+(System.nanoTime()-start));
            }
            if (!networks.portals.isEmpty()) Interworld.publish(world,networks.portals);
            for (var tile:networks.quantumTiles) Quantum.display(world,tile);
            networks.surfaces.show(world);
            Researcher.update(world,networks.chargers);
            for (Grid grid:networks.grids) anchors.claim(grid);
            anchors.finish(world);
            for (Grid supply : networks.supplies) supply.storeSurplus();
            networks.powerSteps++;
        }
    }

    // Resolve a newly built carrier and power loss synchronously. The idle
    // polling interval applies only to rechecking an unchanged live route.
    private void pollTrunk(Device d) {
        if (!d.trunk() || d.grid==null || !d.grid.attached()) return;
        boolean powered=d.setting>0 && d.online();
        if (!powered) d.observation=null;
        else {
            if (d.observation==null) d.observation=new PortObservation(LatticeSettings.trunkPolling());
            if (!d.observation.due(stockClock)) return;
        }
        boolean active=powered && (d.mode!=0 || d.inputOrder()==Tunnels.newest(d,BridgePorts.linked(d.grid)));
        List<String> keys=active ? BridgePorts.trunks(d) : List.of();
        boolean changed=active!=d.transmitting || !d.trunkKeys.equals(keys);
        if (powered) d.observation.sampled(stockClock,changed);
        if (!changed) return;
        boolean lost=!keys.containsAll(d.trunkKeys);
        d.trunkKeys=keys;
        d.transmitting=active;
        built=-1;
        var path=carried.get(d);
        if ((!active || lost) && path!=null) {
            var affected=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Object,Boolean>());
            affected.add(path.branch.supplyGroup());
            retire(d.grid.world,affected);
        }
    }

    /** Compute the physical carrier groups first. A socket can share its own
     * carrier but cannot use a second carrier as a recursive route.
     * One virtual junction per sender imposes a shared 32-channel limit,
     * even when its socket touches a controller with several free faces. */
    private static java.util.Map<Device,SocketEdge> linkCarriers(java.util.Map<Long,Device> devices, java.util.Map<Device,List<Device>> edges) {
        var sockets=new HashMap<Device,SocketEdge>();
        var carriers=new HashMap<Device,Device>();
        var groups=new ArrayList<List<Device>>();
        for (Device root:edges.keySet()) {
            if (!root.trunk() || carriers.putIfAbsent(root,root)!=null) continue;
            var queue=new ArrayDeque<Device>();
            queue.add(root);
            var lines=new LinkedHashMap<Integer,List<Device>>();
            while (!queue.isEmpty()) {
                var d=queue.remove();
                if (d.trunk() && d.transmitting && d.setting>0)
                    lines.computeIfAbsent(d.setting,k->new ArrayList<>()).add(d);
                for (var next:edges.get(d)) if (carriers.putIfAbsent(next,root)==null) queue.add(next);
            }
            groups.addAll(lines.values());
        }
        for (var group:groups) {
            var inputs=group.stream().filter(d->d.mode==0).toList();
            if (inputs.isEmpty()) {
                for (var outlet:group) {
                    if (outlet.trunkKeys.isEmpty()) continue;
                    var out=devices.get(BlockPos.offset(outlet.pos,outlet.face));
                    if (!socket(out,outlet,carriers)) continue;
                    sockets.put(outlet,new SocketEdge(out,edges.get(out).size()));
                    junction(edges,List.of(out),outlet.trunkKeys);
                }
                continue;
            }
            Device sender=inputs.stream().max(java.util.Comparator.comparingLong(Device::inputOrder)).orElseThrow();
            var from=devices.get(BlockPos.offset(sender.pos,sender.face));
            if (!socket(from,sender,carriers)) continue;
            var ends=new java.util.LinkedHashSet<Device>();
            for (Device d:group) {
                if (d.mode!=1) continue;
                var out=devices.get(BlockPos.offset(d.pos,d.face));
                if (out!=from && socket(out,sender,carriers)) {
                    ends.add(out);
                    sockets.put(d,new SocketEdge(out,edges.get(out).size()));
                }
            }
            if (ends.isEmpty() && sender.trunkKeys.isEmpty()) continue;
            sockets.put(sender,new SocketEdge(from,edges.get(from).size()));
            ends.add(from);
            junction(edges,ends,sender.trunkKeys);
        }
        return sockets;
    }

    private static void junction(java.util.Map<Device,List<Device>> edges,java.util.Collection<Device> ends,List<String> keys) {
        var hub=new Device();
        hub.kind="Network_Junction";
        hub.trunkKeys=keys;
        edges.put(hub,new ArrayList<>(ends));
        for (var end:ends) edges.get(end).add(hub);
    }

    private static boolean socket(Device d,Device sender,HashMap<Device,Device> carriers) {
        return d!=null && !d.closed && !d.standalone() && !d.fibre() && !d.trunk()
            && (!carriers.containsKey(d) || carriers.get(d)==carriers.get(sender));
    }

    private void rebuild(World world, long[] positions) {
        long started=LatticeTrace.DEBUG.enabled ? System.nanoTime() : 0;
        redraw.clear();
        grids.clear();
        bufferAlerts.clear();
        supplies.clear();
        var bridges = new HashMap<Device, List<Device>>();
        built = revision;
        Arrays.sort(positions);
        var devices = new LinkedHashMap<Long, Device>();
        var edges = new HashMap<Device, List<Device>>();
        chambers.clear();
        quantumTiles.clear();
        chargers.clear();
        directional.clear();
        timedMachines.clear();
        for (long p : positions) {
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            Device d = Device.at(world, x, y, z);
            if (d == null) continue;
            d.pos = p;
            d.isolatedFace=d.isolatedSide();
            int sockets=d.sockets(world);
            if (d.socketMask!=sockets) {
                // A turn keeps the same block entity. Tell external cables
                // to check both the newly opened and the newly closed faces.
                d.socketMask=sockets;
                EnergyNetworks.of(world).refresh(x,y,z);
            }
            if (d.directionalPower()) directional.add(d);
            if (d.dirtyBeforeLoad) {
                BlockEntities.markChanged(world,x,y,z);
                d.dirtyBeforeLoad=false;
            }
            d.power = BlockEntities.get(Power.type, world, x, y, z);
            d.closed = d.kind.equals("Lab_Node") ? !d.eject : d.toggle() && CableBus.disconnected(d,world);
            devices.put(p, d);
            edges.put(d, new ArrayList<>());
            if (d.chamber()) chambers.add(d);
            if (d.quantum()) quantumTiles.add(d);
            if (d.kind.equals("Charger")) chargers.add(d);
            if (d.fabricator() || d.assembler() || d.io() || d.kind.equals("Vibration_Chamber")) timedMachines.add(d);
            if (d.cable()) {
                CableBus.sync(d,world);
                d.mounted=d.fittings();
                if (d.parts!=null) for (var part:d.parts) if (part!=null && part.toggle())
                    part.closed=CableBus.disconnected(part,world);
            }
        }
        surfaces.index(world,devices.values());
        Quantum.connect(world,devices,edges);
        for (Device d : devices.values()) {
            if (d.panel()) d.selected=0;
            int mask = 0,leads=0;
            for (Direction side : Direction.ALL) {
                Device other = devices.get(BlockPos.offset(d.pos, side));
                if (other==null && (d.cable() || d.fibre())) {
                    if (GridInlet.wired(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),d,side))
                        mask|=1<<side.ordinal();
                    continue;
                }
                var path=CableBus.connection(d,side,other,false);
                if (path==CableBus.Path.NONE) continue;
                if (d.panel() && other.cable() && d.selected==0) d.selected=Math.clamp(other.setting,0,16);
                if (!d.connects(side) || !other.connects(side.opposite())) continue;
                mask |= 1 << side.ordinal();
                if (other.cable() || other.fibre()) leads |= 1 << side.ordinal();
                if (path==CableBus.Path.POWER) {
                    bridges.computeIfAbsent(d,k -> new ArrayList<>()).add(other);
                } else edges.get(d).add(other);
            }
            if (d.cable() || d.fibre())
                CableShape.draw(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),d,mask,d.mounted);
            else if (SurfaceDisplays.screen(d))
                CableShape.display(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),leads);
        }
        links.removeIf(link->!link.wire(devices,edges));
        CableBus.connect(devices.values(),edges);
        CraftingCpu.index(devices.values(),edges);
        SpatialField.index(devices);
        var sockets=linkCarriers(devices,edges);
        var seen = new HashSet<Device>();
        for (Device root : devices.values()) {
            if (!seen.add(root)) continue;
            var group = new ArrayList<Device>();
            var queue = new ArrayDeque<Device>();
            queue.add(root);
            while (!queue.isEmpty()) {
                Device d = queue.remove();
                if (!d.kind.equals("Network_Junction")) group.add(d);
                for (Device other : edges.get(d)) if (seen.add(other)) queue.add(other);
            }
            var grid=new Grid(world, this, group, edges);
            grids.add(grid);
            for (var bus:grid.buses) if (TransferBus.mixed(bus) || bus.excavator() || bus.storageBus()) timedMachines.add(bus);
            for (var d:grid.tunnels) if (d.trunk()) d.observation=null;
            // Any tunnel housing can become a light sender without rewiring.
            timedMachines.addAll(grid.tunnels);
        }
        var powered = new HashSet<Grid>();
        for (Grid root : grids) {
            if (!powered.add(root)) continue;
            var members=new ArrayList<Grid>();
            var queue = new ArrayDeque<Grid>();
            queue.add(root);
            while (!queue.isEmpty()) {
                Grid member=queue.remove();
                members.add(member);
                for (Device d : member.nodes) {
                    var adjacent = bridges.get(d);
                    if (adjacent == null) continue;
                    for (Device other : adjacent) if (powered.add(other.grid)) {
                        root.share(other.grid);
                        queue.add(other.grid);
                    }
                }
            }
            root.prepare(members);
            supplies.add(root);
        }
        portals.clear();
        portals.addAll(chambers);
        for (var grid:grids) for (var end:grid.links)
            if (!end.chamber()) portals.add(end);
        Interworld.retain(world,portals);
        for (var supply:supplies) supply.attachBank();
        carried.clear();
        sockets.forEach((end,edge)->{
            Grid branch=edge.node.grid;
            carried.put(end,new Carried(branch,branch.nodes.indexOf(edge.node),edge.slot));
        });
        if (!carried.isEmpty()) {
            var carriers=new HashSet<Grid>();
            for (var end:carried.keySet()) carriers.add(end.grid);
            grids.sort(java.util.Comparator.comparing(g->!carriers.contains(g)));
        }
        indexed=devices;
        groups.clear();
        for (var grid:grids) groups.computeIfAbsent(grid.supplyGroup(),k->new ArrayList<>()).add(grid);
        LatticeTrace.rebuilt(world,positions.length,grids.size(),started);
    }
}
