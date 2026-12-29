package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.InventorySection;
import com.hypixel.hytale.protocol.ItemWithAllMetadata;
import com.hypixel.hytale.protocol.packets.inventory.UpdatePlayerInventory;
import com.hypixel.hytale.protocol.packets.window.OpenWindow;
import com.hypixel.hytale.protocol.packets.window.UpdateWindow;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;

/** Personal views of a cell. Native stacks cache their network representation,
 * so copy both the affected section and item before replacing any text. */
final class CellTooltips {
    private CellTooltips() {}

    static Runnable start() {
        var custom=BlockScreen.registerItemTooltip(CellTooltips::describe);
        var nativeViews=PacketAdapters.registerOutbound((PlayerPacketWatcher)(viewer,packet)->{
            if (packet instanceof UpdatePlayerInventory update) {
                var id=viewer.getUuid();
                update.hotbar=display(id,update.hotbar);
                update.storage=display(id,update.storage);
                update.backpack=display(id,update.backpack);
                update.tools=display(id,update.tools);
                update.utility=display(id,update.utility);
                update.armor=display(id,update.armor);
                update.abilitySlots=display(id,update.abilitySlots);
                update.runeBag=display(id,update.runeBag);
            } else if (packet instanceof OpenWindow window)
                window.inventory=display(viewer.getUuid(),window.inventory);
            else if (packet instanceof UpdateWindow window)
                window.inventory=display(viewer.getUuid(),window.inventory);
        });
        return ()->{ PacketAdapters.deregisterOutbound(nativeViews); custom.run(); };
    }

    static void refresh(PlayerRef viewer) {
        var ref=viewer.getReference();
        if (ref==null || !ref.isValid()) return;
        for (var type:List.of(InventoryComponent.Hotbar.getComponentType(),InventoryComponent.Storage.getComponentType(),
                InventoryComponent.Backpack.getComponentType(),InventoryComponent.Tool.getComponentType(),
                InventoryComponent.Utility.getComponentType())) {
            var inventory=ref.getStore().getComponent(ref,type);
            if (inventory!=null) inventory.markDirty();
        }
    }

    static Message describe(UUID viewer,ItemStack icon) {
        if (!Cell.hasData(icon)) return null;
        try {
            var stack=icon.getQuantity()==1 ? icon : icon.withQuantity(1);
            var cell=Cell.read(stack);
            if (cell==null || cell.view) return null;
            var prefs=PanelTheme.options(viewer);
            int limit=prefs.contents ? prefs.entries : 0;
            var description=cell.creative ? ItemHint.supplies(cell,limit) : cell.description(stack,prefs.upgrades,limit);
            var old=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            var badge=old==null || old.getDescription()==null ? null : old.getDescription().getRawText();
            if (badge!=null && badge.endsWith(" ×")) return Message.raw(badge+"\n").insert(description);
            return description;
        } catch (RuntimeException unreadable) { return null; }
    }

    private static InventorySection display(UUID viewer,InventorySection section) {
        if (section==null || section.items==null || section.items.isEmpty()) return section;
        HashMap<Integer,ItemWithAllMetadata> copy=null;
        for (var slot:section.items.entrySet()) {
            var item=slot.getValue();
            if (item==null || item.metadata==null || !item.metadata.contains("\"LatticeCell\"")) continue;
            var icon=icon(viewer,item);
            if (icon==item) continue;
            if (copy==null) copy=new HashMap<>(section.items);
            copy.put(slot.getKey(),icon);
        }
        return copy==null ? section : new InventorySection(copy,section.capacity);
    }

    @SuppressWarnings("deprecation")
    private static ItemWithAllMetadata icon(UUID viewer,ItemWithAllMetadata item) {
        try {
            var stack=new ItemStack(item.itemId,1,BsonDocument.parse(item.metadata));
            var description=describe(viewer,stack);
            if (description==null) return item;
            var old=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            var icon=stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(old==null ? null : old.getName(),description));
            ItemMetadataValidation.requireValid(icon.getMetadata());
            var metadata=icon.toPacket().metadata;
            if (item.metadata.equals(metadata)) return item;
            var copy=new ItemWithAllMetadata(item);
            copy.metadata=metadata;
            return copy;
        } catch (RuntimeException unreadable) { return item; }
    }
}
