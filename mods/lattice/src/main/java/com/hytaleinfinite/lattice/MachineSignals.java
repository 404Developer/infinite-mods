package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;

/** The wiring clock can run faster than the inventory clock. Latch the rising
 * edges, but never call a port from a signal callback. */
final class MachineSignals {
    private MachineSignals() {}
    static final int MAX=64;

    static void inventories() {
        for (String kind:java.util.List.of("Drive","Cell_Chest","IO_Port","Spatial_IO_Port","Interface",
                "Pattern_Provider","Assembler","Charger","Inscriber","Pattern_Terminal","Cell_Workbench",
                "Vibration_Chamber","Condenser","Quantum_Link","Wireless_Access_Point","Annihilation_Plane",
                "Terminal","Crafting_Terminal")) {
            SignalReadings.register("Lattice_"+kind,MachineSignals::inventory);
        }
    }

    /** Count physical slots only. Reading a machine must never enumerate network stock. */
    private static Reading inventory(World world,int x,int y,int z,Kind kind) {
        if (kind!=Kind.ITEMS) return null;
        var d=Device.at(world,x,y,z);
        if (d==null) return null;
        int slots=d.bayCount();
        double filled=slots>0 ? SignalReadings.filledSlots(d.bays(),slots) : 0;
        if (d.interfaceUnit() || d.provider()) {
            slots+=Stocking.SLOTS;
            if (d.stocking!=null) for (var slot:d.stocking.slots) {
                if (!ItemStack.isEmpty(slot.held)) filled+=Math.min(1.0,(double)slot.held.getQuantity()
                        /Math.max(1,slot.held.getItem().getMaxStack()));
            }
        }
        if (d.assembler() || d.kind.equals("Crafting_Terminal")) {
            filled+=SignalReadings.filledSlots(d.craftingGrid(),9);
            slots+=9;
        }
        if (d.io() || d.assembler() || d.fabricator() || d.condenser()
                || d.kind.equals("Pattern_Terminal") || d.kind.equals("Spatial_IO_Port")) {
            var result=d.result();
            filled+=SignalReadings.filledSlots(result,result.getCapacity());
            slots+=result.getCapacity();
        }
        return slots>0 ? new Reading(kind,filled,slots) : null;
    }

    static boolean armed(Device d) {
        return (d.bus() && d.mode==3 || d.io() && d.setting==3) && d.has("Signal");
    }

    static void configured(Device d) {
        if (!armed(d)) {
            d.pendingPulses=0;
            d.pulse=d.pulsePrimed=false;
            return;
        }
        // A newly fitted part can be configured before the grid rebuild.
        // Read the cable's level in that window. Later edits must not resample
        // a live latch or discard a short pulse waiting for the inventory tick.
        var port=d.host==null ? d : d.host;
        if (d.bus() && !d.pulsePrimed && port.grid!=null && sampled(port))
            prime(d,Machines.signal(port.grid.world,port.pos));
    }

    private static void prime(Device d,boolean high) {
        d.signalWasHigh=high;
        d.pulsePrimed=true;
    }

    static void signal(World world,int x,int y,int z,int before,int after) {
        boolean edge=(before==0)!=(after==0);
        var host=Device.at(world,x,y,z);
        if (host==null) return;
        observe(host,after>0,edge);
        if (host.parts==null) return;
        boolean reroute=false;
        for (var part:host.parts) if (part!=null) {
            observe(part,after>0,edge);
            if (edge && part.toggle()) reroute=true;
        }
        if (reroute) Networks.switchChanged(world);
    }

    private static void observe(Device d,boolean high,boolean edge) {
        if (d.provider()) { if (edge) ProviderRules.edge(d,high); return; }
        if (!armed(d)) return;
        // The first settled reading after loading (including 0 -> 0) gives
        // the starting level. Real pulses already queued in the save survive.
        if (d.bus() && !d.pulsePrimed) { prime(d,high); return; }
        if (!edge || d.signalWasHigh==high) return;
        d.signalWasHigh=high;
        if (high && d.pendingPulses<MAX) {
            d.pendingPulses++;
            // The normal inventory step can be several ticks away. Wake
            // just this port and let both paths consume the same counter.
            if (d.bus() && !d.plane() && !d.storageBus() && d.attached()) {
                if (d.pulseWake==null || d.pulseWake.status().closed())
                    d.pulseWake=d.schedule(1,1,false,MachineSignals::transfer);
                else d.pulseWake.wake();
            }
        }
        d.changed();
    }

    private static GridTask.Rate transfer(Device d,long elapsed) {
        if (d.pendingPulses>0 && d.online() && take(d) && TransferBus.run(d) && d.grid!=null) d.grid.publishReceipts();
        return d.pendingPulses>0 && armed(d) && d.online() ? GridTask.Rate.SAME : GridTask.Rate.SLEEP;
    }

    static boolean sampled(Device d) {
        return com.hytaleinfinite.api.signal.SignalInputs.sampled(d.grid.world,d.pos);
    }

    static boolean take(Device d) {
        if (!armed(d)) return false;
        // Also support a driver that exposes a level without a callback.
        if (sampled(d)) observe(d,Machines.signal(d.grid.world,d.pos),true);
        if (!d.online() || d.pendingPulses==0) return false;
        d.pendingPulses--;
        d.changed();
        return true;
    }
}
