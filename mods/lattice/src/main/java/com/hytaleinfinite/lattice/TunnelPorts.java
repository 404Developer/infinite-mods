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
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntUnaryOperator;
import java.util.function.LongUnaryOperator;
import java.util.function.Predicate;

/** Native pipe, hand and machine access through one tunnel frequency. Endpoints
 * own no inventory. Each operation resolves the actual devices on this world
 * thread, including any further tunnels encountered on other carrier networks. */
final class TunnelPorts {
    private TunnelPorts() {}

    record End(World world,long position,Direction side,BridgePorts.Socket remote) {
        End(Device part) { this(part.grid.world,BlockPos.offset(part.pos,part.face),part.face.opposite(),null); }
        int x() { return BlockPos.x(position); }
        int y() { return BlockPos.y(position); }
        int z() { return BlockPos.z(position); }
        long base() { return remote!=null ? remote.base() : Blocks.base(world,x(),y(),z()); }
        ItemPort item() { return remote!=null ? remote.item(world) : ItemLookup.find(world,x(),y(),z(),side); }
        List<FluidPort> tanks() { return remote!=null ? remote.tanks(world) : FluidLookup.findAll(world,x(),y(),z(),side); }
        EnergyStorage power() { return remote!=null ? remote.energy(world) : EnergyLookup.find(world,x(),y(),z(),side); }
    }

    // Resolving the same frequency twice on one path would feed its source.
    // A separate call on a different network may legitimately reuse the number.
    private static final ThreadLocal<HashSet<Device>> PATH=ThreadLocal.withInitial(HashSet::new);

    private record Link(Device self,Direction face,int frequency,boolean input,String medium) {
        Link(Device self) { this(self,self.face,self.setting,self.mode==0,self.medium()); }

        boolean live() {
            return frequency>0 && self.medium().equals(medium) && self.setting==frequency && self.face==face && (self.mode==0)==input
                && self.online() && self.attached();
        }

        int moved(boolean preview,Function<List<End>,Integer> action) {
            int n=through(0,action);
            if (!preview) Tunnels.charge(self,n);
            return n;
        }

        long energy(boolean preview,Function<List<End>,Long> action) {
            long n=through(0L,action);
            if (!preview) Tunnels.charge(self,n);
            return n;
        }

        <T> T through(T fallback,Function<List<End>,T> action) {
            if (!live()) return fallback;
            var linked=BridgePorts.linked(self.grid);
            long order=Tunnels.newest(self,linked);
            if (order==0) return fallback;
            Device source=null;
            var ends=new ArrayList<End>();
            for (var port:self.grid.tunnels) {
                if (port.setting!=frequency || !port.medium().equals(medium) || !port.online() || !port.attached()) continue;
                if (port.mode==0) {
                    if (port.inputOrder()==order) source=port;
                } else if (input) ends.add(new End(port));
            }
            BridgePorts.Socket external=null;
            for (var socket:linked) {
                if (!socket.matches(self)) continue;
                if (socket.mode==0) {
                    if (socket.order==order) external=socket;
                } else if (input) ends.add(socket.end(self.grid.world));
            }
            if (source==null && external==null || input && (self!=source || ends.isEmpty())) return fallback;
            if (!input) ends.add(external==null ? new End(source) : external.end(self.grid.world));
            else if (ends.size()>1) java.util.Collections.rotate(ends,-source.cursor);
            if (source==null) source=self;
            var path=PATH.get();
            if (path.size()>=32 || !path.add(source)) return fallback;
            try { return action.apply(ends); }
            finally {
                path.remove(source);
                if (path.isEmpty()) PATH.remove();
            }
        }
    }

    /** Give small receivers their share first, then divide the rest among
     * receivers with room. Offers are bounded by the exact simulated amounts. */
    record Offer(long capacity,LongUnaryOperator move) {}

    /** Walk the same active receivers and split in the same order as a real
     * insert. Each leaf offer books space on a private copy of the shipment. */
    static Offer preview(Device sender,java.util.function.BiConsumer<End,List<Offer>> visit) {
        var link=new Link(sender);
        return link.through(null,ends->{
            var offers=new ArrayList<Offer>();
            for (var end:ends) {
                var next=end.remote!=null ? null : Device.facing(end.world,end.x(),end.y(),end.z(),end.side);
                if (next!=null && next.mode==0 && next.face==end.side && link.medium.equals(next.medium())) {
                    var nested=preview(next,visit);
                    if (nested!=null) offers.add(nested);
                } else visit.accept(end,offers);
            }
            if (offers.isEmpty()) return null;
            long capacity=offers.stream().mapToLong(Offer::capacity).sum();
            return new Offer(capacity,n->split(n,false,offers));
        });
    }
    private static long split(long total,boolean preview,List<Offer> offers) {
        offers.sort(Comparator.comparingLong(Offer::capacity));
        long left=total;
        int count=offers.size();
        for (var offer:offers) {
            if (left<=0) break;
            long n=Math.min(offer.capacity,1+(left-1)/count--);
            if (n>0) left-=preview ? n : offer.move.applyAsLong(n);
        }
        return total-left;
    }

    static ItemPort items(Device d,Direction side) {
        return side==null || side==d.face ? new Items(new Link(d),false) : null;
    }

    private record Items(Link link,boolean products) implements ItemPort {
        @Override public boolean canInsert() { return link.input && link.live(); }
        @Override public boolean canExtract() { return !link.input && link.live(); }
        @Override public ItemPort outputsOnly() { return products ? this : new Items(link,true); }
        @Override public Object storageKey(long adjacentBase) {
            if (link.input) return adjacentBase;
            return link.through((Object)adjacentBase,ends->{
                var end=ends.getFirst();
                var port=end.item();
                return port==null ? adjacentBase : port.storageKey(end.base());
            });
        }
        @Override public long storageBase(long adjacentBase) {
            if (link.input) return adjacentBase;
            return link.through(adjacentBase,ends->{
                var endpoint=ends.getFirst();
                var port=endpoint.item();
                return port==null ? adjacentBase : port.storageBase(endpoint.base());
            });
        }
        @Override public int insert(ItemStack stack,boolean preview) {
            if (!link.input || ItemStack.isEmpty(stack)) return 0;
            return link.moved(preview,ends->{
                var offers=new ArrayList<Offer>();
                var seen=new HashSet<Object>();
                for (var end:ends) {
                    var port=end.item();
                    if (port==null || !port.canInsert() || !seen.add(port.storageKey(end.base()))) continue;
                    if (ends.size()==1) return port.insert(stack,preview);
                    int room=port.insert(stack,true);
                    if (room>0 && port.storageKey(end.base()) instanceof PressPort.End socket
                            && !socket.compatible(stack,stack) && !seen.add(socket.position())) continue;
                    if (room>0) offers.add(new Offer(room,n->port.insert(stack.withQuantity((int)n),false)));
                }
                return (int)split(stack.getQuantity(),preview,offers);
            });
        }
        @Override public boolean canInsertAll(List<ItemStack> stacks) {
            if (!link.input) return false;
            if (stacks.size()==1) return ItemPort.super.canInsertAll(stacks);
            return link.through(false,ends->{
                if (ends.size()!=1) return false;
                var port=ends.getFirst().item();
                return port!=null && port.canInsertAll(stacks);
            });
        }
        @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean preview) {
            if (link.input || max<=0) return null;
            ItemStack result=link.through(null,ends->{
                var port=ends.getFirst().item();
                if (port==null || !port.canExtract()) return null;
                return (products ? port.outputsOnly() : port).extract(max,filter,preview);
            });
            if (!preview && !ItemStack.isEmpty(result)) Tunnels.charge(link.self,result.getQuantity());
            return result;
        }
    }

    static FluidPort fluids(Device d,Direction side) {
        return side==null || side==d.face ? new Liquids(new Link(d)) : null;
    }

    /** Two receivers of one fluid source expose a single reservoir to a storage network. */
    static long fluidBase(Device port,long fallback) {
        if (port.mode==0) return fallback;
        return new Link(port).through(fallback,ends->{
            var from=ends.getFirst();
            var other=from.remote!=null ? null : Device.facing(from.world,from.x(),from.y(),from.z(),from.side);
            if (other!=null && other.face==from.side && other.medium().equals("Fluid_Tunnel"))
                return fluidBase(other,from.base());
            return from.base();
        });
    }

    /** Tanks without reservations take the offer first. Return any refusal to
     * the tank itself, since the outlet of a tunnel cannot accept it. A tank
     * that cannot be refilled keeps the caller's ordinary fallback. */
    static int deliver(FluidPort tank,String id,int max,IntUnaryOperator receive) {
        int sent=tank.sendFluid(id,max,receive);
        if (sent!=-1 || !tank.canInsert()) return sent;
        int taken=tank.extract(id,max,false);
        if (taken<=0) return 0;
        int paid=0;
        try { paid=Math.clamp(receive.applyAsInt(taken),0,taken); }
        finally {
            int rest=taken-paid;
            int returned=rest>0 ? StockTransfer.preserve(()->tank.insert(id,rest,false)) : 0;
            if (returned!=rest) System.getLogger(TunnelPorts.class.getName()).log(System.Logger.Level.ERROR,
                "Unreturned tunnel delivery of "+(rest-returned)+" mB of "+id);
        }
        return paid;
    }

    private record Liquids(Link link) implements FluidPort {
        @Override public boolean canInsert() { return link.input && link.live(); }
        @Override public boolean canExtract() { return !link.input && link.live(); }
        private <T> T read(T empty,Function<FluidPort,T> action) {
            if (link.input) return empty;
            return link.through(empty,ends->{
                var tanks=ends.getFirst().tanks();
                for (var tank:tanks)
                    if (tank.canExtract() && (tanks.size()==1 || !tank.fluid().isEmpty())) return action.apply(tank);
                return empty;
            });
        }
        @Override public String fluid() { return read("",FluidPort::fluid); }
        @Override public int amount() { return read(0,FluidPort::amount); }
        @Override public int capacity() {
            if (!link.input) return read(0,FluidPort::capacity);
            return link.through(0,ends->{
                long room=0;
                var seen=new HashSet<>();
                for (var end:ends) for (var tank:end.tanks()) {
                    if (tank.canInsert() && seen.add(FluidLookup.identity(tank)))
                        room+=Math.max(0,tank.capacity()-tank.amount());
                }
                return Math.clamp(room,0,Integer.MAX_VALUE);
            });
        }
        @Override public int insert(String id,int amount,boolean preview) {
            if (!link.input || amount<=0 || id==null || id.isBlank()) return 0;
            return link.moved(preview,ends->{
                var offers=new ArrayList<Offer>();
                var seen=new HashSet<>();
                for (var end:ends) {
                    var tanks=end.tanks();
                    for (var tank:tanks) {
                        if (!tank.canInsert() || !seen.add(FluidLookup.identity(tank))) continue;
                        if (ends.size()==1 && tanks.size()==1) return tank.insert(id,amount,preview);
                        int room=tank.insert(id,amount,true);
                        if (room>0) offers.add(new Offer(room,n->tank.insert(id,(int)n,false)));
                    }
                }
                return (int)split(amount,preview,offers);
            });
        }
        /** The outlet cannot accept a refund. Settle one physical tank per call
         * through the original output face, then charge only the paid quantity. */
        @Override public int sendFluid(String id,int max,IntUnaryOperator receive) {
            if (link.input || max<=0 || id==null || id.isBlank()) return 0;
            return link.moved(false,ends->{
                for (var tank:ends.getFirst().tanks()) {
                    if (!tank.canExtract()) continue;
                    int offer=tank.extract(id,max,true);
                    if (offer>0 && offer<=max) return deliver(tank,id,offer,receive);
                }
                return 0;
            });
        }

        @Override public int extract(String id,int amount,boolean preview) {
            if (link.input || amount<=0 || id==null || id.isBlank()) return 0;
            return link.moved(preview,ends->{
                int left=amount;
                var seen=new HashSet<>();
                for (var tank:ends.getFirst().tanks()) {
                    if (tank.canExtract() && seen.add(FluidLookup.identity(tank))) left-=tank.extract(id,left,preview);
                    if (left<=0) break;
                }
                return amount-left;
            });
        }
    }

    static EnergyStorage energy(World world,int x,int y,int z,Direction side) {
        var host=Device.at(world,x,y,z);
        if (host==null) return null;
        if (host.medium().equals("Power_Tunnel") && (side==null || side==host.face)) return new Current(new Link(host));
        if (host.parts==null) return null;
        for (var part:host.parts) if (part!=null && (side==null || side==part.face)) {
            if (part.medium().equals("Power_Tunnel")) return new Current(new Link(part));
            if (part.power!=null) {
                var port=new MountedPower(part,part.power);
                if (port.canInsert()) return port;
            }
        }
        return null;
    }

    private record Current(Link link) implements EnergyStorage {
        @Override public boolean canInsert() { return link.input && link.live(); }
        @Override public boolean canExtract() { return !link.input && link.live(); }
        @Override public long getAmount() { return sum(EnergyStorage::getAmount); }
        @Override public long getCapacity() { return sum(EnergyStorage::getCapacity); }
        private long sum(java.util.function.ToLongFunction<EnergyStorage> read) {
            return link.through(0L,ends->{
                long total=0;
                var seen=new HashSet<Long>();
                for (var end:ends) {
                    var target=end.power();
                    if (target==null || !seen.add(end.base())) continue;
                    total+=Math.min(Long.MAX_VALUE-total,Math.max(0,read.applyAsLong(target)));
                }
                return total;
            });
        }
        @Override public long insert(long amount,boolean preview) { return send(amount,preview,null); }
        @Override public long receive(long amount,Delivery payment) { return send(amount,false,payment); }

        private long send(long amount,boolean preview,Delivery payment) {
            if (!link.input || amount<=0) return 0;
            return link.energy(preview,ends->{
                var seen=new HashSet<Long>();
                var offers=new ArrayList<Offer>();
                for (var end:ends) {
                    var target=end.power();
                    if (target==null || !target.canInsert() || !seen.add(end.base())) continue;
                    if (ends.size()==1) return payment==null ? target.insert(amount,preview) : target.receive(amount,payment);
                    long room=target.insert(amount,true);
                    if (room>0) offers.add(new Offer(room,n->payment==null ? target.insert(n,false) : target.receive(n,payment)));
                }
                return split(amount,preview,offers);
            });
        }

        @Override public long extract(long amount,boolean preview) {
            if (link.input || amount<=0) return 0;
            return link.energy(preview,ends->{
                var source=ends.getFirst().power();
                return source==null || !source.canExtract() ? 0L : source.extract(amount,preview);
            });
        }
    }
}
