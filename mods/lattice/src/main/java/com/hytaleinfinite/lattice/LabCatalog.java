package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.ItemBase;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateItems;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketWatcher;
import java.util.HashMap;
import java.util.Set;

/** Only the Creative catalog changes. Existing items, named layouts, commands
 * and permissions are independent of the category sent to the client. */
final class LabCatalog {
    private static final Set<String> OPTIONAL=Set.of(
        "Lattice_Lab_Supply","Lattice_Lab_Node","Lattice_Lab_Builder","Lattice_Lab_Dynamo",
        "Lattice_Lab_Eraser","Lattice_Lab_Meteor","Lattice_Lab_Copier");

    private LabCatalog() {}

    static Runnable start() {
        if (LatticeSettings.developerTools()) return ()->{};
        var listener=PacketAdapters.registerOutbound((PacketWatcher)(handler,packet)->{
            if (packet instanceof UpdateItems update) display(update);
        });
        return ()->PacketAdapters.deregisterOutbound(listener);
    }

    private static void display(UpdateItems update) {
        if (update.type==UpdateType.Remove || update.items==null) return;
        HashMap<String,ItemBase> view=null;
        for (var key:OPTIONAL) {
            var original=update.items.get(key);
            if (original==null || original.categories==null && original.subCategory==null) continue;
            if (view==null) view=new HashMap<>(update.items);
            var copy=new ItemBase(original);
            copy.categories=null;
            copy.subCategory=null;
            view.put(key,copy);
        }
        if (view!=null) update.items=view;
    }
}
