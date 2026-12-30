package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/** Per-shipment simulation. A tunnel is a route, not a second inventory. */
final class PortReservations {
    private final HashMap<Object,List<ItemStack>> inserted=new HashMap<>();
    private final HashSet<Object> tanks=new HashSet<>();

    boolean contains(Object base,ItemStack item) {
        return inserted.getOrDefault(base,List.of()).stream().anyMatch(item::isStackableWith);
    }

    int accept(ExternalStorage view,ItemStack item,String fluid,int amount,HashSet<Object> seen) {
        int moved=StockTransfer.preserve(()->reserve(view,item,fluid,amount,seen));
        return view.accepted(amount,moved);
    }

    private int reserve(ExternalStorage view,ItemStack item,String fluid,int amount,HashSet<Object> seen) {
        int moved=0;
        if (view.sender()!=null) {
            var destinations=new HashSet<Object>();
            var route=TunnelPorts.preview(view.sender(),(end,offers)->{
                if (fluid==null) {
                    var port=end.item();
                    if (port==null || !port.canInsert()) return;
                    Object base=port.storageKey(end.base());
                    if (seen.contains(base) || !destinations.add(base)) return;
                    var offer=items(port,base,item,amount,seen);
                    if (offer!=null && base instanceof PressPort.End socket
                            && !socket.compatible(item,item) && !destinations.add(socket.position())) return;
                    if (offer!=null) offers.add(offer);
                } else {
                    for (var tank:end.tanks()) {
                        if (!tank.canInsert() || !destinations.add(FluidLookup.identity(tank))) continue;
                        var offer=liquid(tank,fluid,amount);
                        if (offer!=null) offers.add(offer);
                    }
                }
            });
            if (route!=null) moved=(int)route.move().applyAsLong(amount);
        } else if (fluid==null) {
            var offer=items(view.items(),view.source(),item,amount,seen);
            if (offer!=null) moved=(int)offer.move().applyAsLong(offer.capacity());
        } else {
            for (var tank:view.tanks()) {
                var offer=liquid(tank,fluid,amount-moved);
                if (offer!=null) moved+=offer.move().applyAsLong(offer.capacity());
                if (moved==amount) break;
            }
        }
        return moved;
    }

    private TunnelPorts.Offer liquid(FluidPort tank,String fluid,int amount) {
        var key=FluidLookup.identity(tank);
        if (!tank.canInsert() || tanks.contains(key)) return null;
        int room=tank.insert(fluid,amount,true);
        return room<=0 ? null : new TunnelPorts.Offer(room,n->tanks.add(key) ? n : 0);
    }

    private TunnelPorts.Offer items(ItemPort port,Object base,ItemStack item,int wanted,HashSet<Object> seen) {
        if (!port.canInsert()) return null;
        if (base instanceof PressPort.End end && inserted.getOrDefault(end.opposite(),List.of()).stream()
                .anyMatch(other->!end.compatible(item,other))) return null;
        int high=Math.min(wanted,port.insertStock(item,wanted,true));
        if (high<1) return null;
        var prior=inserted.computeIfAbsent(base,k->new ArrayList<>());
        // A port may accept only part of this ingredient alongside the rest.
        // Its batch predicate sees physical stacks in their delivery order.
        int low=prior.isEmpty() ? high : 0;
        while (low<high) {
            int probe=low==0 && high==wanted ? high : low+(high-low+1)/2;
            prior.add(item.withQuantity(probe));
            boolean fits=port.canInsertAll(prior);
            prior.removeLast();
            if (fits) low=probe;
            else high=probe-1;
        }
        return low==0 ? null : new TunnelPorts.Offer(low,n->{
            seen.add(base);
            prior.add(item.withQuantity((int)n));
            return n;
        });
    }
}
