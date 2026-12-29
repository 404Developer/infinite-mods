package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** A paid shipment remains bound to its provider face until delivered or
 * dropped. A replacement inventory on that face may accept the balance. */
final class ProviderCargo {
    private static final BuilderCodec<ProviderCargo> CODEC=BuilderCodec.builder(ProviderCargo.class,ProviderCargo::new)
        .append(new KeyedCodec<>("Face",Codec.INTEGER),(p,v)->p.face=Direction.ALL[Math.clamp(v,0,5)],p->p.face.ordinal()).add()
        .append(new KeyedCodec<>("Collect",Codec.BOOLEAN),(p,v)->p.collect=v,p->null).add()
        .append(new KeyedCodec<>("Goods",JobInventory.CODEC),(p,v)->p.goods=v,p->p.goods).add().build();
    static final ArrayCodec<ProviderCargo> LIST=new ArrayCodec<>(CODEC,ProviderCargo[]::new);
    private Direction face=Direction.DOWN;
    // Older saves could contain a request for cancelled output. It does
    // not own any goods and must be discarded on load, never dropped.
    private boolean collect;
    boolean shipment() { return !collect; }
    private JobInventory goods=new JobInventory();

    private ProviderCargo() {}
    ProviderCargo(Processing.Route route) { face=route.face(); }

    ProviderCargo copy() {
        var p=new ProviderCargo();
        p.face=face;
        p.goods=goods.copy();
        return p;
    }
    void drops(List<ItemStack> out) { goods.drops(out); }
    static boolean sending(Device d) { return !d.cargo.isEmpty(); }

    // Send one counted input in physical stacks, both initially and on retry.
    // Stop at a partial insert so a full machine is never polled in a loop.
    static int insert(ItemPort port,ItemStack key,int count) {
        int max=Math.max(1,key.getItem().getMaxStack());
        int moved=0;
        while (moved<count) {
            int offer=Math.min(max,count-moved);
            int accepted=port.insert(key.withQuantity(offer),false);
            moved+=accepted;
            if (accepted<offer) break;
        }
        return moved;
    }

    // Preserve the existing save format and keep one balance per item input.
    // Identical keys can occur on both sides of another key.
    void keepItem(ItemStack sample,int n) {
        if (n>0) goods.entries.add(new Storage.Entry(sample.withQuantity(1),n));
    }
    void keepFluid(String id,int n) {
        // A single fluid can be split across several tanks by the inlet plan.
        if (n>0 && goods.change(FluidParcel.measure(id,1),n,true)!=n)
            throw new IllegalStateException("Shipment exceeds reserved amount");
    }
    void save(Device provider) {
        if (goods.entries.isEmpty()) return;
        provider.cargo.add(this);
        provider.changed();
    }

    static void flush(Device d) {
        if (d.cargo.isEmpty() || d.dispatching || !d.online() || !d.attached()) return;
        d.dispatching=true;
        try {
            for (var part:List.copyOf(d.cargo)) {
                long p=BlockPos.offset(d.pos,part.face);
                int x=BlockPos.x(p),y=BlockPos.y(p),z=BlockPos.z(p);
                var side=part.face.opposite();
                var world=d.grid.world;
                var neighbor=Device.facing(world,x,y,z,side);
                if (neighbor!=null && (neighbor.provider() || neighbor.grid==d.grid && neighbor.interfaceUnit()
                        && !neighbor.localInterface())) continue;
                for (var it=part.goods.entries.listIterator();it.hasNext();) {
                    var e=it.next();
                    var key=e.sample();
                    var id=FluidParcel.fluid(key);
                    int n=(int)e.amount(),moved=0;
                    if (id==null) {
                        var port=ItemLookup.find(world,x,y,z,side);
                        if (port==null) continue;
                        moved=insert(port,key,n);
                    } else {
                        for (var port:FluidLookup.findAll(world,x,y,z,side)) {
                            if (port.canInsert()) moved+=port.insert(id,n-moved,false);
                            if (moved==n) break;
                        }
                    }
                    if (moved<=0) continue;
                    if (moved==e.amount()) it.remove();
                    else it.set(new Storage.Entry(key,e.amount()-moved));
                    d.changed();
                }
                if (part.goods.entries.isEmpty()) d.cargo.remove(part);
            }
        } finally { d.dispatching=false; }
    }
}
