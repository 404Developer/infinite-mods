package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import java.util.BitSet;
import java.util.List;

/** A tunnel's physical housing and its configured transport are independent.
 * The sample identifies a medium and is never taken from the player. */
final class Tuning {
    private Tuning() {}
    static final List<String> MEDIA=List.of("Network_Tunnel","Item_Tunnel","Fluid_Tunnel",
        "Power_Tunnel","Light_Tunnel","Signal_Tunnel");

    static int unused(Device device) {
        // A fitting is usable as soon as it is installed. Its host knows the
        // existing frequency assignments until the next network rebuild.
        var grid=device.grid!=null ? device.grid : device.host!=null ? device.host.grid : null;
        if (grid==null) return 0;
        var used=new BitSet();
        if (device.host!=null && device.host.parts!=null) for (var part:device.host.parts)
            if (part!=null && part.tunnel() && part.setting>0 && part.setting<=65535) used.set(part.setting);
        for (var port:grid.tunnels) {
            if (port.setting>0 && port.setting<=65535) used.set(port.setting);
        }
        int start=java.util.concurrent.ThreadLocalRandom.current().nextInt(1,65536);
        int next=used.nextClearBit(start);
        if (next>65535) next=used.nextClearBit(1);
        return next>65535 ? 0 : next;
    }

    static String sample(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        String id=stack.getItemId();
        String custom=LatticeAddons.tuning(id);
        if (custom!=null) return custom;
        if (id.startsWith("Lattice_") && MEDIA.contains(id.substring(8))) return id.substring(8);
        if (id.startsWith("Lattice_") && id.endsWith("_Cable")) return "Network_Tunnel";
        if (id.equals(FluidContainers.EMPTY) || !FluidContainers.fluid(stack).isEmpty()
            || id.startsWith("Circuitry_") && (id.contains("Fluid_Pipe") || id.contains("Portable_Tank"))
            || id.startsWith("Kinetic_") && id.contains("Fluid_Pipe")) return "Fluid_Tunnel";
        if (id.startsWith("Circuitry_") && (id.endsWith("_Cable") || id.endsWith("_Cable_Duct") || id.endsWith("_Battery")))
            return "Power_Tunnel";
        if (com.hytaleinfinite.api.energy.Rechargeable.find(stack)!=null) return "Power_Tunnel";
        if (id.startsWith("Signals_") && !id.equals("Signals_Hopper")) return "Signal_Tunnel";
        if (id.startsWith("Circuitry_") && id.contains("Item_Pipe") || id.startsWith("Furniture_Chest_")) return "Item_Tunnel";
        if (id.startsWith("Furniture_Torch") || id.startsWith("Furniture_Lantern")) return "Light_Tunnel";
        return switch (id) {
            case "Lattice_Energy_Cell","Lattice_Dense_Energy_Cell","Lattice_Creative_Energy_Cell",
                "Lattice_Energy_Acceptor","Lattice_Power_Fibre" -> "Power_Tunnel";
            case "Lattice_Import_Bus","Lattice_Export_Bus","Lattice_Storage_Bus","Lattice_Interface",
                "Lattice_Sky_Stone_Chest","Lattice_Cell_Chest","Kinetic_Item_Vault","Kinetic_Funnel",
                "Kinetic_Filtered_Funnel","Kinetic_Chute","Kinetic_Smart_Chute","Signals_Hopper" -> "Item_Tunnel";
            case "Lattice_Fluid_Import_Bus","Lattice_Fluid_Export_Bus","Lattice_Sky_Stone_Tank",
                "Kinetic_Fluid_Tank","Kinetic_Creative_Fluid_Tank","Kinetic_Mobile_Tank","Circuitry_Fluid_Tank" -> "Fluid_Tunnel";
            case "Lattice_Radiant_Glass","Lattice_Prism_Fixture","Lattice_Bright_Panel","Lattice_Dark_Panel",
                "Lattice_Illuminated_Panel","Lattice_Light_Detector" -> "Light_Tunnel";
            case "Lattice_Level_Emitter","Lattice_Energy_Emitter","Kinetic_Pulse_Repeater","Kinetic_Analog_Lever" -> "Signal_Tunnel";
            default -> null;
        };
    }
}
