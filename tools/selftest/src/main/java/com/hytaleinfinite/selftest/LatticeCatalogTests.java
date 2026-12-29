package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.ItemBase;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateBlockTypes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.protocol.packets.assets.UpdateItems;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;
import com.hypixel.hytale.server.core.asset.common.CommonAssetModule;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketWatcher;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentHashMap;

record LatticeCatalogTests(SelfTest test) {
    private static boolean surface(String id) {
        return id.startsWith("Lattice_Facade_Tile_") || id.startsWith("*Lattice_Facade_Tile_")
            || id.startsWith("*Lattice_Index_Entry_State_");
    }

    private void surfaces(Map<String,ItemBase> received) {
        var required=new java.util.HashMap<String,String>();
        for (var asset:CommonAssetModule.get().getRequiredAssets()) required.put(asset.name,asset.hash);
        int total=0,aliases=0,wrong=0;
        String first="";
        for (var e:Item.getAssetMap().getAssetMap().entrySet()) {
            String id=e.getKey();
            if (!surface(id)) continue;
            var original=e.getValue().toPacket();
            var sent=received.get(id);
            total++;
            if (sent==null || sent.texture==null || original.texture==null) {
                if (wrong++==0) first=id+" missing item or texture";
                continue;
            }
            var block=CommonAssetRegistry.getByName(original.texture);
            var texture=CommonAssetRegistry.getByName(sent.texture);
            var expected=new ItemBase(original);
            if (!original.texture.equals(sent.texture)) aliases++;
            expected.texture=sent.texture;
            if (block==null || texture==null || !sent.texture.startsWith("Items/")
                    || !block.getHash().equals(texture.getHash()) || !texture.getHash().equals(required.get(sent.texture))
                    || !expected.equals(sent) || !e.getValue().getTexture().equals(original.texture)) {
                if (wrong++==0) first=id+" via "+sent.texture+" from "+original.texture;
            }
        }
        test.expect(total>500 && received.size()==total && aliases>0 && wrong==0,
            "Lattice display textures • "+received.size()+"/"+total+" states, "+aliases+" aliases, "+wrong+" faults "+first);
    }

    void run(PretendPlayer visitor,boolean visible,float pressSpeed,Runnable done) {
        var connection=visitor.ref().getPacketHandler();
        var map=BlockType.getAssetMap();
        var idle=map.getAsset("Lattice_Inscriber");
        var active=idle.getBlockForState("Pressing");
        int keyIdle=map.getIndex(idle.getId()),keyActive=map.getIndex(active.getId());
        var sentTypes=new AtomicReference<UpdateBlockTypes>();
        var catalog=new ConcurrentHashMap<String,ItemBase>();
        var displays=new ConcurrentHashMap<String,ItemBase>();
        var listener=PacketAdapters.registerOutbound((PacketWatcher)(handler,packet)->{
            if (handler==connection && packet instanceof UpdateBlockTypes types && types.blockTypes!=null
                    && types.blockTypes.containsKey(keyActive)) sentTypes.set(types);
            if (handler==connection && packet instanceof UpdateItems update && update.items!=null) {
                update.items.forEach((key,value)->{
                    if (key.startsWith("Lattice_Lab_") || key.equals("Lattice_Controller")) catalog.put(key,value);
                    if (surface(key)) displays.put(key,value);
                });
            }
        });
        try {
            // Simulated visitors skip the asset phase at login. Send the ordinary
            // item stream to this connection, through the same outbound adapters.
            var store=(HytaleAssetStore<?,?,?>)Item.getAssetStore();
            store.sendAssets(connection::write);
            connection.write(new UpdateBlockTypes(UpdateType.AddOrUpdate,
                Map.of(keyIdle,idle.toPacket(),keyActive,active.toPacket()),false,false,false,false));
            test.later(12,()->{
                PacketAdapters.deregisterOutbound(listener);
                surfaces(displays);
                var types=sentTypes.get();
                var moving=types==null ? null : types.blockTypes.get(keyActive);
                var target=new com.hypixel.hytale.protocol.BlockType(active.toPacket());
                target.modelAnimationSpeed=pressSpeed;
                test.expect(target.equals(moving) && idle.toPacket().equals(types.blockTypes.get(keyIdle))
                    && active.toPacket().modelAnimationSpeed==1f,
                    "Lattice press motion • client speed "+(moving==null ? "missing" : moving.modelAnimationSpeed)
                    +" cached "+active.toPacket().modelAnimationSpeed);
                test.expect(catalog.size()>=9,"Lattice lab catalog • received "+catalog.keySet());
                for (var id:new String[]{"Controller","Lab_Probe","Lab_Node","Lab_Builder","Lab_Supply","Lab_Dynamo",
                        "Lab_Meteor","Lab_Eraser","Lab_Copier"}) {
                    var key="Lattice_"+id;
                    var original=Item.getAssetMap().getAsset(key).toPacket();
                    var sent=catalog.get(key);
                    boolean list=visible || id.equals("Controller") || id.equals("Lab_Probe");
                    var expected=new ItemBase(original);
                    if (!list) { expected.categories=null; expected.subCategory=null; }
                    test.expect(original.categories!=null && original.categories.length>0 && expected.equals(sent),
                        "Lattice lab catalog • "+key+" "+(list?"listed":"unlisted")+" received "+
                        (sent==null?"no packet":Arrays.toString(sent.categories))+" / cached "+Arrays.toString(original.categories));
                }
                done.run();
            });
        } catch (RuntimeException | Error ex) {
            PacketAdapters.deregisterOutbound(listener);
            throw ex;
        }
    }
}
