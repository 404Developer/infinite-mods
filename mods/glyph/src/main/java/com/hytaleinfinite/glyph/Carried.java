package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.WorldCache;
import java.util.Map;
import java.util.WeakHashMap;

/** Shared item visuals use small numeric values. No terminal contents or files are sent to observers. */
final class Carried {
    private record Cached(ItemStack stack,RoverItem item,int ink) {}
    private static final WorldCache<Map<PlayerRef,Cached>> CACHE=new WorldCache<>();

    static void refresh(World world,PlayerRef viewer,GlyphNode pocket) {
        var ref=viewer.getReference();
        if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) return;
        var store=ref.getStore();
        var stats=store.getComponent(ref,EntityStatMap.getComponentType());
        if (stats==null) return;
        int lamp=0;
        if (pocket!=null) {
            var open=pocket.machine==null?null:pocket.machine.channels.get("back");
            lamp=(open!=null && !open.isEmpty()?3:1)+(DisplayWall.cursor(world,pocket)>=0?1:0);
        }
        // Reset indicators even after world travel, logout or a direct slot swap.
        var bar=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        int slot=bar==null?-1:bar.getActiveSlot();
        var stack=slot<0 || slot>=bar.getInventory().getCapacity()?null:bar.getInventory().getItemStack((short)slot);
        var cached=CACHE.computeIfAbsent(world,w->new WeakHashMap<>());
        boolean handheld=!ItemStack.isEmpty(stack) && Handheld.pocket(stack.getItemId());
        if (!handheld && (ItemStack.isEmpty(stack) || !RoverItem.supports(stack.getItemId()))) {
            cached.remove(viewer);
            set(stats,"Glyph_Pocket",0);
            set(stats,"Glyph_Rig",0);
            return;
        }
        var entry=cached.get(viewer);
        if (entry==null || entry.stack!=stack) {
            var drive=!handheld?null:pocket!=null?pocket.drive:stack.getFromMetadataOrNull(Drive.KEY);
            entry=new Cached(stack,RoverItem.read(stack),drive==null?0:drive.coat);
            cached.put(viewer,entry);
        }
        set(stats,"Glyph_Pocket",entry.ink*5+lamp);
        if (handheld) {
            set(stats,"Glyph_Rig",0);
            return;
        }
        var item=entry.item;
        int rig=1+(item.inverted()?121:0)+11*Equipment.form(item.left())+Equipment.form(item.right());
        set(stats,"Glyph_Rig",242*item.enamel()+rig);
    }

    private static void set(EntityStatMap stats,String name,int value) {
        int key=EntityStatType.getAssetMap().getIndexOrDefault(name,-1);
        if (key>=0 && stats.get(key)!=null && stats.get(key).get()!=value) stats.setStatValue(key,value);
    }

    private Carried() {}
}
