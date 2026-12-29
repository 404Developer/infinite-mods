package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;

/** Resolve the target again on every transfer. A mixed filter may include
 * either a filled container as an item or the fluid inside it. */
final class TransferBus {
    static final List<String> ORDER=List.of("Round robin","First available","Random");
    private final Device bus;
    private final TransferPower power;
    private final ItemPort items;
    private final List<FluidPort> tanks;
    private final boolean dedicated;
    private final int amount,limit,passes;
    private final TransferBudget budget;
    private int remaining;
    private boolean worked;
    private final boolean inverted;

    static final List<String> IMPORTS=List.of("Items and fluids","Items only","Fluids only");
    static boolean importer(Device d) { return d.kind.equals("Import_Bus"); }
    static boolean mixed(Device d) { return d.kind.equals("Import_Bus") || d.kind.equals("Export_Bus"); }
    static boolean exporter(Device d) { return d.kind.equals("Export_Bus") || d.kind.equals("Fluid_Export_Bus"); }
    static boolean craftOnly(Device d) { return exporter(d) && d.eject && d.has("Crafting") && !d.has("Inverter"); }

    static boolean pooledChest(Device d) {
        if (!importer(d) || d.grid==null) return false;
        long p=BlockPos.offset(d.pos,d.face);
        var other=Device.facing(d.grid.world,BlockPos.x(p),BlockPos.y(p),BlockPos.z(p),d.face.opposite());
        return other!=null && other.grid==d.grid && other.chest() && !other.separateCell()
            && (other.mode==0 || other.inletOnly()) && !RackPort.front(other,d.face.opposite());
    }

    private TransferBus(Device d) {
        bus=d;
        power=exporter(d) ? new TransferPower(d) : null;
        dedicated=!mixed(d);
        inverted=d.has("Inverter");
        int speed=d.upgrades("Speed");
        remaining=d.transferLimit>0 ? d.transferLimit : Integer.MAX_VALUE;
        budget=d.adaptiveTransfers() ? new TransferBudget(operations(speed)) : null;
        amount=Math.min(remaining,budget!=null ? budget.available(true) : speed==0 ? 500 : 4000<<(speed-1));
        limit=budget!=null ? budget.available(false) : speed==0 ? 8 : 64;
        passes=speed<=1 ? 1 : 1<<(speed-1);
        long p=BlockPos.offset(d.pos,d.face);
        var world=d.grid.world;
        int x=BlockPos.x(p),y=BlockPos.y(p),z=BlockPos.z(p);
        Device other=Device.facing(world,x,y,z,d.face.opposite());
        boolean same=other!=null && other.grid==d.grid && !other.tunnel();
        // The backs of network-scoped chests and a provider return port
        // can route straight back into this grid. Machine inventories and
        // the nine real Interface slots are independent destinations.
        boolean loop=same && (other.provider() || other.chest() && !RackPort.front(other,d.face.opposite()) && other.mode==0 && !other.separateCell());
        boolean buffer=same && other.interfaceUnit();
        items=dedicated || loop || importer(d) && d.access==2 ? null : buffer ? Stocking.localItems(other)
            : ItemLookup.find(world,x,y,z,d.face.opposite());
        tanks=loop || importer(d) && d.access==1 ? List.of() : buffer ? Stocking.reservoirs(other) : FluidLookup.findAll(world,x,y,z,d.face.opposite());
    }

    // The 20 Hz clock is independent of the grid's five power updates per
    // second. Signal edges continue through MachineSignals even while idle.
    static void tick(Device d,int ticks) {
        if (!d.adaptive || d.mode==3 || !d.online() || !Machines.enabled(d)) {
            d.transferDelay=d.transferPeriod=0;
            return;
        }
        var polling=LatticeSettings.busPolling(exporter(d));
        if (d.transferPeriod==0) d.transferDelay=d.transferPeriod=polling.initial();
        d.transferDelay-=ticks;
        while (d.transferDelay<=0) {
            boolean worked=run(d);
            // Timed imports can finish a commissioned CPU order between
            // ordinary network steps. Deliver only after the source returns.
            if (worked && d.grid!=null) d.grid.publishReceipts();
            d.transferPeriod=polling.adjust(d.transferPeriod,worked);
            d.transferDelay+=d.transferPeriod;
            if (!d.online() || !d.adaptive || d.mode==3) break;
        }
    }

    private static int operations(int speed) {
        return switch (speed) {
            case 1 -> 8;
            case 2 -> 32;
            case 3 -> 64;
            case 4 -> 96;
            default -> 1;
        };
    }

    static String capacity(Device d) {
        int speed=d.upgrades("Speed");
        int items=d.adaptive ? operations(speed) : speed==0 ? 8 : 64<<(speed-1);
        int fluid=d.adaptive ? TransferPower.LIQUID*items : speed==0 ? 500 : 4000<<(speed-1);
        if (d.transferLimit>0) {
            items=Math.min(items,d.transferLimit);
            fluid=Math.min(fluid,d.transferLimit);
        }
        String count=items+(items==1 ? " item" : " items");
        if (importer(d) && d.access!=0) return d.access==1 ? count : fluid+" mB";
        return count+" or "+fluid+" mB";
    }

    private boolean room() { return remaining>0 && (budget==null || budget.available(true)>0) && bus.online(); }

    private int volume() {
        return Math.min(remaining,budget!=null ? budget.available(true) : amount);
    }

    private boolean pour(FluidPort from,FluidPort to) {
        if (!room()) return false;
        int moved;
        if (power==null) moved=FluidLookup.move(from,to,volume());
        else {
            if (!from.canExtract() || !to.canInsert() || FluidLookup.identity(from)==FluidLookup.identity(to)) return false;
            String id=from.fluid();
            int offer=from.extract(id,volume(),true);
            if (offer<=0) return false;
            int room=Math.min(offer,to.insert(id,offer,true));
            moved=power.move(room,true,n->{
                int taken=from.extract(id,n,false);
                if (taken<=0) return 0;
                int accepted=to.insert(id,taken,false);
                if (accepted<taken) from.insert(id,taken-accepted,false);
                return accepted;
            });
        }
        if (moved<=0) return false;
        if (budget!=null) {
            remaining-=moved;
            budget.spend(moved,true);
        }
        worked=true;
        return true;
    }

    private void importStock() {
        // A bus pointing at a mixed inventory alternates the first resource
        // examined. Both ports spend the same budget for this poll.
        boolean fluidsFirst=bus.cursor==1;
        if (fluidsFirst) while (room() && drain()) bus.cursor=0;
        if (items!=null) while (room() && move(items.outputsOnly(),bus.grid.storage,bus::matches)) bus.cursor=1;
        if (!fluidsFirst) while (room() && drain()) bus.cursor=0;
    }

    private void exportStock() {
        if (ItemStack.isEmpty(bus.filter)) return;
        if (inverted) {
            if (items!=null) while (room() && move(bus.grid.storage,items,bus::matches)) { }
            if (!tanks.isEmpty() && room()) for (var id:bus.grid.storage.fluids().keySet()) {
                if (!room()) break;
                if (accepts(id)) while (room() && transfer(id,-1)) { }
            }
            return;
        }
        int size=1+bus.activeExtras().size();
        int start=bus.access==0 ? Math.floorMod(bus.selected,size) : 0;
        for (int step=0;step<size && room();step++) {
            int index=bus.access==2 ? ThreadLocalRandom.current().nextInt(size) : (start+step)%size;
            var key=index==0 ? bus.filter : bus.extra.get(index-1);
            String fluid=liquid(bus,key);
            boolean sent=false;
            if (fluid!=null) {
                while (room() && transfer(fluid,sent ? -1 : index)) sent=true;
            } else if (items!=null) {
                Predicate<ItemStack> match=s->bus.sameKey(key,s);
                if (!craftOnly(bus)) while (room() && move(bus.grid.storage.matching(bus.has("Fuzzy")),items,match)) sent=true;
                if (!sent && room() && bus.has("Crafting")) sent=transfer(key,index);
            }
            if (sent && bus.access==0 && size>1) {
                bus.selected=(index+1)%size;
                bus.changed();
            }
        }
    }

    // A completed order can still own the filter while its target is full.
    // Older saves identify the outlet only, so match those by product.
    private boolean incoming(int slot,Predicate<ItemStack> match) {
        if (bus.address.isEmpty()) return false;
        String outlet=address(bus),receiver=outlet+"/"+slot;
        for (var cpu:bus.grid.processors) {
            var held=cpu.reserved;
            if (held==null || ItemStack.isEmpty(held.shipment)) continue;
            if (receiver.equals(held.receiver) || outlet.equals(held.receiver) && match.test(held.shipment)) return true;
        }
        return false;
    }

    private boolean request(int slot,Predicate<ItemStack> match,int capacity) {
        if (capacity<=0 || incoming(slot,match) || !Crafting.restock(bus,match,bus.adaptive ? capacity : 0,slot)) return false;
        // The CPU owns this shipment. Do not commission it twice while
        // scanning the remaining filters.
        if (budget!=null) remaining=0;
        worked=true;
        return true;
    }

    static boolean run(Device d) {
        var ports=new TransferBus(d);
        if (d.adaptiveTransfers()) {
            if (exporter(d)) ports.exportStock();
            else ports.importStock();
        } else if (exporter(d)) ports.send();
        else ports.receive();
        return ports.worked;
    }

    static String liquid(Device d,ItemStack key) {
        return mixed(d) ? ExternalStorage.fluidKey(key) : FluidContainers.fluid(key);
    }

    private boolean accepts(String id) {
        if (ItemStack.isEmpty(bus.filter)) return true;
        boolean hit=id.equals(liquid(bus,bus.filter));
        if (!hit) for (var key:bus.activeExtras()) if (id.equals(liquid(bus,key))) { hit=true; break; }
        return hit!=inverted;
    }

    private boolean drain() {
        for (var tank:tanks) {
            var id=tank.fluid();
            if (!id.isEmpty() && accepts(id) && pour(tank,new Device.Liquid(bus,id))) return true;
        }
        return false;
    }

    private boolean move(ItemPort source,ItemPort target,Predicate<ItemStack> test) {
        int max=Math.min(remaining,budget!=null ? budget.available(false) : limit);
        if (max<1) return false;
        int moved=Machines.move(bus.grid.world,bus.pos,source,target,max,test,power);
        remaining-=moved;
        if (budget!=null) budget.spend(moved,false);
        worked|=moved>0;
        return moved>0;
    }

    private void receive() {
        if (items==null) { drain(); return; }
        if (bus.cursor==1 && drain()) { bus.cursor=0; return; }
        boolean moved=false;
        for (int i=0;i<passes && bus.online();i++) {
            if (!move(items.outputsOnly(),bus.grid.storage,bus::matches)) break;
            moved=true;
        }
        if (moved) bus.cursor=1;
        else if (bus.online() && drain()) bus.cursor=0;
    }

    private void send() {
        if (ItemStack.isEmpty(bus.filter)) {
            // Dedicated fluid outlets also support the original automatic drain mode.
            if (dedicated) transfer(bus.grid.storage.firstFluid(),-1);
            return;
        }
        if (inverted) {
            if (!dedicated && items!=null)
                for (int n=0;n<passes && remaining>0 && bus.online();n++)
                    if (!move(bus.grid.storage,items,bus::matches)) break;
            if (remaining>0 && bus.online() && !tanks.isEmpty()) for (var id:bus.grid.storage.fluids().keySet())
                if (accepts(id) && transfer(id,-1)) break;
            return;
        }
        int size=1+bus.activeExtras().size();
        for (int n=0;n<passes && remaining>0 && bus.online();n++) {
            int start=switch (bus.access) {
                case 1 -> 0;
                case 2 -> ThreadLocalRandom.current().nextInt(size);
                default -> Math.floorMod(bus.selected,size);
            };
            boolean moved=false;
            for (int step=0;step<size && bus.online();step++) {
                int index=(start+step)%size;
                var key=index==0 ? bus.filter : bus.extra.get(index-1);
                String fluid=liquid(bus,key);
                if (!(fluid!=null ? transfer(fluid,index) : transfer(key,index))) continue;
                if (bus.access==0 && size>1) {
                    bus.selected=(index+1)%size;
                    bus.changed();
                }
                if (fluid!=null || craftOnly(bus)) return;
                moved=true;
                break;
            }
            if (!moved) return;
        }
    }

    private boolean transfer(ItemStack key,int slot) {
        if (items==null) return false;
        Predicate<ItemStack> match=s->bus.sameKey(key,s);
        if (!craftOnly(bus) && move(bus.grid.storage.matching(bus.has("Fuzzy")),items,match)) return true;
        if (!bus.online() || !bus.has("Crafting")) return false;
        if (!craftOnly(bus) && !ItemStack.isEmpty(bus.grid.storage.extract(1,match,true))) return false;
        int offer=budget!=null ? Math.min(budget.available(false),remaining) : 1;
        return offer>0 && request(slot,match,Math.min(offer,items.insert(key.withQuantity(offer),true)));
    }

    private boolean transfer(String id,int slot) {
        if (id==null || id.isEmpty()) return false;
        var source=new Device.Liquid(bus,id);
        for (var port:tanks) {
            if (!craftOnly(bus) && pour(source,port)) return true;
            if (slot>=0 && bus.online() && bus.has("Crafting") && (craftOnly(bus) || source.amount()==0)) {
                int offer=bus.adaptive ? volume() : 1;
                int space=Math.min(offer,port.insert(id,offer,true));
                if (space>0) return request(slot,s->id.equals(FluidParcel.fluid(s)),space);
            }
        }
        return false;
    }

    private static String address(Device bus) {
        return bus.address+"/"+bus.pos+"/"+bus.face.name();
    }

    static void commission(Device cpu,Device bus,ItemStack product,int slot) {
        if (bus.address.isEmpty()) {
            bus.address=UUID.randomUUID().toString();
            bus.changed();
        }
        cpu.reserved.receiver=address(bus)+"/"+slot;
        cpu.reserved.shipment=product;
    }

    /** Bind an order to its original fitting. A changed filter, removed card
     * or replacement bus cannot claim a different player's paid shipment. */
    static Device destination(Device cpu,JobInventory order) {
        var requested=order.shipment;
        if (ItemStack.isEmpty(requested)) return null;
        String id=FluidParcel.fluid(requested);
        for (var d:cpu.grid.buses) {
            if (!exporter(d) || d.address.isEmpty() || !d.attached() || !d.has("Crafting")
                    || d.has("Inverter") || ItemStack.isEmpty(d.filter)) continue;
            String outlet=address(d);
            boolean legacy=order.receiver.equals(outlet);
            if (!legacy && !order.receiver.startsWith(outlet+"/")) continue;
            int size=1+d.activeExtras().size();
            for (int i=0;i<size;i++) {
                if (!legacy && !order.receiver.equals(outlet+"/"+i)) continue;
                var key=i==0 ? d.filter : d.extra.get(i-1);
                if (id==null ? mixed(d) && d.sameKey(key,requested) : id.equals(liquid(d,key))) return d;
            }
        }
        return null;
    }

    /** Stock first and craft only differ when starting an order. Both receive
     * the new primary result directly. If the destination filled during work,
     * keep the unpaid remainder on the CPU until space returns or cancellation. */
    static void deliver(Device cpu,JobInventory held) {
        var requested=held.shipment;
        var d=destination(cpu,held);
        int n=Math.min(held.count(requested),requested.getQuantity());
        if (d==null || n<=0) {
            held.shipment=null;
            cpu.changed();
            return;
        }
        if (!d.online()) return;
        var target=new TransferBus(d);
        String id=FluidParcel.fluid(requested);
        int moved=0;
        if (id==null && target.items!=null) {
            int max=Math.max(1,requested.getItem().getMaxStack());
            int offer=Math.min(target.remaining,Math.min(n,Math.min(max,target.limit)));
            moved=target.items.insert(requested.withQuantity(offer),false);
        } else if (id!=null) {
            int amount=Math.min(n,target.amount);
            for (var port:target.tanks) {
                if (port.canInsert()) moved+=port.insert(id,amount-moved,false);
                if (moved>=amount || !d.online()) break;
            }
        }
        if (moved<=0) return;
        held.change(requested,moved,false);
        held.shipment=moved>=n ? null : requested.withQuantity(n-moved);
        cpu.changed();
    }
}
