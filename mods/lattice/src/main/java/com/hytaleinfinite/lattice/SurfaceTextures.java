package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.ItemBase;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateItems;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetModule;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketWatcher;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The client rejects block paths on item models. Give each referenced
 * surface an item name backed by the installed asset and its existing hash.
 * Keep the block paths in the server's material and direction lookups. */
final class SurfaceTextures extends CommonAsset {
    private static final String PACK="Infinite:Lattice";
    private final CommonAsset source;

    private SurfaceTextures(CommonAsset source) {
        super("Items/Infinite/Lattice/Surfaces/"+source.getName(),source.getHash(),null);
        this.source=source;
    }

    @Override protected CompletableFuture<byte[]> getBlob0() { return source.getBlob(); }
    @Override protected MemorySegment readBlobPrefix(int length) throws IOException { return source.getBlobPrefix(length); }

    private static boolean surface(String id) {
        return id.startsWith("Lattice_Facade_Tile_") || id.startsWith("*Lattice_Facade_Tile_")
            || id.startsWith("*Lattice_Index_Entry_State_");
    }

    static Runnable start() {
        var aliases=new HashMap<String,SurfaceTextures>();
        Item.getAssetMap().getAssetMap().forEach((id,item)->{
            if (!surface(id)) return;
            String path=item.getTexture();
            if (path==null || aliases.containsKey(path)
                    || !(path.startsWith("BlockTextures/") || path.startsWith("Blocks/"))) return;
            var source=CommonAssetRegistry.getByName(path);
            if (source==null) return;
            var alias=new SurfaceTextures(source);
            if (CommonAssetRegistry.getByName(alias.getName())!=null) return;
            CommonAssetModule.get().addCommonAsset(PACK,alias,false);
            aliases.put(path,alias);
        });
        var listener=PacketAdapters.registerOutbound((PacketWatcher)(handler,packet)->{
            if (packet instanceof UpdateItems update) display(update,aliases);
        });
        return ()->{
            PacketAdapters.deregisterOutbound(listener);
            for (var alias:aliases.values()) {
                if (CommonAssetRegistry.getByName(alias.getName())==alias)
                    CommonAssetRegistry.removeCommonAssetByName(PACK,alias.getName());
            }
        };
    }

    private static void display(UpdateItems update,Map<String,SurfaceTextures> aliases) {
        if (update.type==UpdateType.Remove || update.items==null) return;
        HashMap<String,ItemBase> view=null;
        for (var entry:update.items.entrySet()) {
            if (!surface(entry.getKey())) continue;
            var original=entry.getValue();
            var alias=aliases.get(original.texture);
            if (alias==null) continue;
            if (view==null) view=new HashMap<>(update.items);
            var copy=new ItemBase(original);
            copy.texture=alias.getName();
            view.put(entry.getKey(),copy);
        }
        if (view!=null) update.items=view;
    }
}
