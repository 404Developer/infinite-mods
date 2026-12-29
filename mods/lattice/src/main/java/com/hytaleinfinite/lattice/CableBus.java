package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.bson.BsonDocument;

/** The cable owns the real fitting in its numbered bay. Each electronic fitting
 * has its own settings and inventories, and a single edge to the central cable. */
final class CableBus {
    private CableBus() {}
    private static boolean supported(String kind) {
        return switch (kind) {
            case "Import_Bus","Export_Bus","Fluid_Import_Bus","Fluid_Export_Bus","Storage_Bus","Interface",
                "Annihilation_Plane","Formation_Plane","Terminal","Crafting_Terminal","Pattern_Terminal",
                "Pattern_Access_Terminal","Pattern_Provider","Storage_Monitor","Conversion_Monitor","Level_Emitter","Energy_Emitter",
                "Item_Tunnel","Fluid_Tunnel","Power_Tunnel","Network_Tunnel","Signal_Tunnel","Light_Tunnel",
                "Bright_Panel","Illuminated_Panel","Dark_Panel","Energy_Acceptor","Power_Fibre","Toggle_Bus","Inverted_Toggle_Bus" -> true;
            default -> false;
        };
    }

    static boolean accepts(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        String id=stack.getItemId();
        return id.startsWith("Lattice_") && supported(id.substring(8));
    }

    static BsonDocument save(Device host) {
        if (host.parts==null || host.host!=null) return null;
        var saved=new BsonDocument();
        for (Device part:host.parts) if (part!=null)
            saved.put(part.face.name(),Device.CODEC.encode(part,new ExtraInfo()));
        return saved.isEmpty() ? null : saved;
    }

    static void load(Device host,BsonDocument saved) {
        if (!host.cable() || saved==null || saved.isEmpty()) return;
        host.parts=new Device[6];
        for (var side:Direction.ALL) {
            var data=saved.getDocument(side.name(),null);
            if (data==null || data.containsKey("Parts")) continue;
            var part=Device.CODEC.decode(data,new ExtraInfo());
            if (part!=null && supported(part.kind)) attach(host,part,side);
        }
    }

    static void copy(Device host,Device to) {
        if (host.parts==null) return;
        to.parts=new Device[6];
        for (var part:host.parts) if (part!=null) attach(to,part.clone(),part.face);
    }

    private static void attach(Device host,Device part,Direction side) {
        part.host=host;
        part.face=side;
        part.pos=host.pos;
        host.parts[side.ordinal()]=part;
    }

    static boolean sync(Device host,World world) {
        if (!host.cable() || host.parts==null && host.fittings()==0) return false;
        boolean edited=false;
        for (var side:Direction.ALL) {
            short slot=(short)side.ordinal();
            var fitting=host.bays().getItemStack(slot);
            var existing=host.part(side);
            String kind=accepts(fitting) ? fitting.getItemId().substring(8) : "";
            if (existing!=null && kind.equals(existing.kind)) {
                existing.pos=host.pos;
                ProviderName.mount(existing,fitting);
                if (MountedPower.restore(existing,fitting)) edited=true;
                continue;
            }
            if (existing!=null) {
                existing.retireProvider();
                existing.grid=null;
                host.parts[slot]=null;
                var contents=existing.drops();
                if (!contents.isEmpty()) DroppedItems.scatter(world,BlockPos.x(host.pos),BlockPos.y(host.pos),BlockPos.z(host.pos),contents);
                edited=true;
            }
            if (!kind.isEmpty()) {
                if (host.parts==null) host.parts=new Device[6];
                var part=new Device();
                part.kind=kind;
                if (part.provider()) part.access=1;
                if (part.interfaceUnit()) part.mode=2;
                part.adaptive=TransferBus.mixed(part);
                attach(host,part,side);
                ProviderName.mount(part,fitting);
                MountedPower.restore(part,fitting);
                edited=true;
            }
        }
        return edited;
    }

    enum Path { NONE, POWER, DATA }

    static boolean disconnected(Device toggle,World world) {
        return Machines.signal(world,toggle.pos)==toggle.kind.startsWith("Inverted");
    }

    /** The local drawing and the network graph must agree about dyes,
     * anchors and power-only paths, even between two production steps. */
    static Path connection(Device device,Direction side,Device other,boolean preview) {
        if (other==null || device.closed || other.closed || device.standalone() || other.standalone()) return Path.NONE;
        var out=path(device,side,preview);
        var in=path(other,side.opposite(),preview);
        if (out==Path.NONE || in==Path.NONE || !Quantum.permits(device,other) || !Quantum.permits(other,device)) return Path.NONE;
        if (out==Path.POWER || in==Path.POWER || device.fibre()!=other.fibre()) return Path.POWER;
        if (device.cable() && other.cable() && device.setting>0 && other.setting>0 && device.setting!=other.setting)
            return Path.NONE;
        return Path.DATA;
    }

    private static Path path(Device device,Direction side,boolean preview) {
        int mounted=preview ? device.fittings() : device.mounted;
        if ((mounted & (1<<side.ordinal()))==0) return Path.DATA;
        var part=device.part(side);
        if (part==null) return Path.NONE;
        if (part.fibre()) return Path.POWER;
        return part.toggle() && !part.closed ? Path.DATA : Path.NONE;
    }

    static void connect(Iterable<Device> devices,Map<Device,List<Device>> edges) {
        for (Device d:devices) {
            if (d.parts==null) continue;
            for (Device part:d.parts) if (part!=null) {
                var link=new ArrayList<Device>(1);
                link.add(d);
                edges.put(part,link);
                edges.get(d).add(part);
            }
        }
    }
}
