package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import java.util.function.Predicate;

/** A view of one neighbouring store, resolved for this request only. */
record ExternalStorage(Device bus,long base,ItemPort items,List<FluidPort> tanks,Storage remote,Device sender,Device machine) {
    private ExternalStorage(Device bus,long base,ItemPort items,List<FluidPort> tanks,Storage remote) {
        this(bus,base,items,tanks,remote,null,null);
    }

    static final KeyedCodec<String> LIQUID=new KeyedCodec<>("LatticeFluidKey",Codec.STRING);
    static final List<String> MODES=List.of("Both ways","Insert only","Extract only");

    static ItemStack sample(ItemStack held,boolean fluid) {
        var measure=fluid ? com.hytaleinfinite.api.fluid.LiquidMeasure.drain(held) : null;
        String id=measure==null ? "" : measure.liquid();
        return id.isEmpty() ? held : held.withQuantity(1).withMetadata(LIQUID,id);
    }

    static String fluidKey(ItemStack item) {
        return ItemStack.isEmpty(item) ? null : item.getFromMetadataOrNull(LIQUID);
    }

    static ExternalStorage plane(Device d) {
        return new ExternalStorage(d,BlockPos.offset(d.pos,d.face),null,List.of(),null);
    }

    static ExternalStorage at(Device bus,boolean liquid) {
        var grid=bus.grid;
        long target=BlockPos.offset(bus.pos,bus.face);
        int x=BlockPos.x(target),y=BlockPos.y(target),z=BlockPos.z(target);
        var side=bus.face.opposite();
        Device other=Device.facing(grid.world,x,y,z,side);
        if (other!=null && (other.fabricator() || other.assembler() || other.io() || other.spatial() || other.kind.equals("Vibration_Chamber"))) {
            if (liquid || other.inscriber() && other.mode!=0 && other.grid==null) return null;
            return new ExternalStorage(bus,target,other.port(side),List.of(),null,null,other);
        }
        if (other!=null && other.condenser()) {
            var port=new Condenser(other);
            return new ExternalStorage(bus,target,port,liquid ? List.of(port.fluids()) : List.of(),null);
        }
        // Keep the physical bays distinct from the contents of each cell.
        if (other!=null && other.rack() && !other.chest())
            return liquid ? null : new ExternalStorage(bus,target,other.port(side),List.of(),null);
        // Tag this deposit-only view so a flush cannot re-enter the
        // provider or pass its returns to a second provider indefinitely.
        if (other!=null && other.provider() && other.online()) {
            return new ExternalStorage(bus,target,other.port(side),liquid ? other.fluidPorts(side) : List.of(),null,null,other);
        }
        // Direct storage access is to the mounted cartridge only. It is
        // independent of the chest's terminal and automation scope.
        if (other!=null && other.chest()) {
            if (other.grid==grid || !other.online() || RackPort.front(other,side)) return null;
            var cell=Storage.cartridge(other);
            return new ExternalStorage(bus,target,cell,List.of(),cell);
        }
        if (other!=null && !other.tunnel()) {
            if (!other.interfaceUnit()) return null;
            // An unconfigured peer would mount this grid back on itself.
            // A configured Interface owns nine independent local slots.
            if (other.grid==grid && other.mode!=1 && (other.stocking==null || !other.stocking.configured())) return null;
            if (!other.sharesStorage()) return new ExternalStorage(bus,target,other.port(side),
                liquid ? other.fluidPorts(side) : List.of(),null);
            if (!other.online()) return null;
            return new ExternalStorage(bus,other.grid.id(),other.grid.storage,List.of(),other.grid.storage);
        }
        var sender=other!=null && other.mode==0 && other.face==side
            && other.medium().equals(liquid ? "Fluid_Tunnel" : "Item_Tunnel") ? other : null;
        long base=Blocks.base(grid.world,x,y,z);
        if (liquid) {
            var tanks=FluidLookup.findAll(grid.world,x,y,z,side);
            if (other!=null && !tanks.isEmpty()) base=TunnelPorts.fluidBase(other,base);
            return tanks.isEmpty() ? null : new ExternalStorage(bus,base,null,tanks,null,sender,null);
        }
        var port=ItemLookup.find(grid.world,x,y,z,side);
        if (port==null || port.storageBase(base)==grid.id()) return null;
        return new ExternalStorage(bus,port.storageBase(base),port,List.of(),null,sender,null);
    }

    Object source() {
        if (items!=null) return items.storageKey(base);
        return tanks.isEmpty() ? base : FluidLookup.storageKey(tanks.getFirst(),base);
    }

    // Detached preview of an ordinary, already accessible Hytale chest.
    // The live transfer always goes through the original port and its filters.
    ItemPort chestImage() {
        if (bus.grid==null || sender!=null || machine!=null || remote!=null || !source().equals(base)) return null;
        var chest=BlockModule.getComponent(ItemContainerBlock.getComponentType(),bus.grid.world,
            BlockPos.x(base),BlockPos.y(base),BlockPos.z(base));
        if (chest==null || chest.getDroplist()!=null && !chest.getDroplist().isBlank()) return null;
        var inventory=chest.getItemContainer();
        return inventory==null ? null : ContainerPort.of(inventory.clone());
    }

    boolean allows(ItemStack sample,String fluid,boolean add) {
        if (bus.formation()) return add && Planes.accepts(bus,sample,fluid);
        if (bus.access==(add ? 2 : 1)) return false;
        if (!add && bus.unfiltered || ItemStack.isEmpty(bus.filter)) return true;
        if (fluid==null) return bus.matches(sample);
        boolean hit=fluid.equals(fluidKey(bus.filter)) || bus.activeExtras().stream().anyMatch(key->fluid.equals(fluidKey(key)));
        return hit!=bus.has("Inverter");
    }

    boolean preferred(ItemStack sample,String fluid) {
        if (items instanceof Condenser) return false;
        if (!ItemStack.isEmpty(bus.filter) && !bus.has("Inverter")) return true;
        if (bus.formation()) return false;
        if (fluid==null) return items.designated(sample)
            || !ItemStack.isEmpty(StockTransfer.extract(items.outputsOnly(),1,sample::isStackableWith,true));
        if (remote!=null) return remote.volume(fluid)>0;
        for (var tank:tanks) if (fluid.equals(tank.fluid()) && StockTransfer.preserve(tank::amount)>0) return true;
        return false;
    }

    /** Read only a physical endpoint. ReadGraph visits Interfaces separately
     * so all paths to a shared network are considered before filtering. */
    void collect(ResourceCounter stock,boolean liquid,boolean all,boolean filtered) {
        if (liquid) {
            for (var tank:tanks) {
                var id=tank.fluid();
                if (id.isEmpty() || !all && (!tank.canExtract() || filtered && !allows(null,id,false))) continue;
                int amount=StockTransfer.preserve(tank::amount);
                if (amount>0) stock.addFluid(id,amount);
            }
        } else if (all && machine!=null && !machine.provider()) {
            // Inspect only the visible working slots on this face. Upgrade
            // cards, fitted assembler patterns and internal jobs stay private.
            int slot=items instanceof PressPort press ? press.slot() : -1;
            var input=machine.assembler() ? machine.craftingGrid() : machine.bays();
            if (machine.io() && !items.canInsert()) input=null;
            for (short i=0;input!=null && i<input.getCapacity();i++) {
                if (slot>=0 && slot!=i) continue;
                var held=input.getItemStack(i);
                if (!ItemStack.isEmpty(held)) stock.add(held,held.getQuantity());
            }
            if (slot==0 || slot==2 || machine.io() && !items.canExtract()) return;
            var output=machine.result();
            for (short i=0;i<output.getCapacity();i++) {
                var held=output.getItemStack(i);
                if (!ItemStack.isEmpty(held)) stock.add(held,held.getQuantity());
            }
        } else if (items.canExtract()) {
            // Targeted ports may also expose ingredients on a simulated
            // scan. Actual withdrawals always use the products-only port.
            var port=all ? items : items.outputsOnly();
            // Machine outlets can offer a Creative sample. A tunnel does not
            // change the storage bus into a machine.
            StockTransfer.preserve(()->{
                port.visitStock((s,n)->{
                    if (all || !filtered || allows(s,null,false)) stock.add(s,n);
                });
                return 0;
            });
        }
    }

    /** Obtain one candidate without consuming anything. A subnet chooses
     * according to its own priority tiers before competing with its peers. */
    ItemStack mostWorn(int max,Predicate<ItemStack> filter) {
        if (bus.access==1 || !items.canExtract()) return null;
        if (remote!=null) return remote.matching(true).extract(max,
            s->allows(s,null,false) && filter.test(s),true);
        ItemStack[] best={null};
        extract(max,s->{
            if ((best[0]==null || CellRules.condition(s)<CellRules.condition(best[0])) && filter.test(s))
                best[0]=s;
            return best[0]!=null && CellRules.condition(best[0])==0;
        },true);
        return best[0];
    }

    ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
        if (bus.access==1 || !items.canExtract()) return null;
        return StockTransfer.extract(items.outputsOnly(),max,s->IndexEntry.known(s) && allows(s,null,false) && filter.test(s),simulate);
    }

    int extractStock(ItemStack sample,int amount,boolean simulate) {
        if (bus.access==1 || !items.canExtract() || !IndexEntry.known(sample) || !allows(sample,null,false)) return 0;
        return StockTransfer.preserve(()->items.outputsOnly().extractStock(sample,amount,simulate));
    }

    int accepted(int amount,int moved) {
        return bus.voiding() && !StockTransfer.preserving() ? amount : moved;
    }

    int change(ItemStack sample,String id,int n,boolean fill,boolean simulate) {
        if (bus.formation()) return fill ? Planes.offer(bus,sample,id,n,simulate) : 0;
        // A mounted bank contributes real space. Its pipe-overflow setting
        // is independent of an explicitly enabled Void Card on this bus.
        int moved=StockTransfer.preserve(()->changePort(sample,id,n,fill,simulate));
        return fill ? accepted(n,moved) : moved;
    }

    private int changePort(ItemStack sample,String id,int n,boolean fill,boolean simulate) {
        int left=n;
        if (id==null) {
            if (!items.canInsert()) return 0;
            left-=items.insertStock(sample,n,simulate);
        } else {
            for (var tank:tanks) {
                if (fill && tank.canInsert()) left-=tank.insert(id,left,simulate);
                if (!fill && tank.canExtract()) left-=tank.extract(id,left,simulate);
                if (left==0) break;
            }
        }
        return n-left;
    }
}
