package com.hytaleinfinite.glyph;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hypixel.hytale.protocol.SerialInteraction;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.none.simple.ApplyEffectInteraction;
import java.util.ArrayDeque;
import java.util.HashSet;

/** Public tooltip fields only. An unattended device uses the server's default language. */
final class ItemLabels {
    private ItemLabels() {}

    static void read(JsonObject fields,ItemStack stack) {
        var item=stack.getItem();
        String label=plain(stack.getDisplayName(),256);
        if (!label.isBlank()) fields.addProperty("displayName",label);
        var groups=new JsonArray();
        if (item.getCategories()!=null) for (String category:item.getCategories()) groups.add(category);
        fields.add("itemGroups",groups);
        if (stack.isUnbreakable() && item.getMaxDurability()>0) fields.addProperty("unbreakable",true);
        String description=plain(stack.getDisplayDescription(),2048);
        if (!description.isBlank()) {
            var lines=new JsonArray();
            description.lines().forEach(lines::add);
            fields.add("lore",lines);
        }
        effects(fields,item);
    }

    private static String translation(String key) {
        return key==null || key.isBlank()?null:I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE,key);
    }

    static String plain(Message message,int limit) {
        if (message==null) return "";
        var text=new StringBuilder();
        var parts=new ArrayDeque<Message>();
        parts.push(message);
        for (int i=0;i<128 && !parts.isEmpty() && text.length()<limit;i++) {
            var part=parts.pop();
            String value=part.getRawText();
            if (value==null || value.isEmpty()) value=translation(part.getMessageId());
            if (value!=null) text.append(value,0,Math.min(value.length(),limit-text.length()));
            var children=part.getChildren();
            if (children!=null)
                for (int j=Math.min(children.size(),128)-1;j>=0;j--) parts.push(children.get(j));
        }
        return text.toString();
    }

    // Follow the item's Effect branch, including conditions and serial actions.
    // Only read loaded assets. A lookup cannot consume a potion or apply a buff.
    private static void effects(JsonObject fields,Item item) {
        var vars=item.getInteractionVars();
        if (vars==null || !vars.containsKey("Effect")) return;
        var root=RootInteraction.getAssetMap().getAsset(vars.get("Effect"));
        if (root==null || root.getInteractionIds()==null) return;
        var steps=Interaction.getAssetMap();
        var todo=new ArrayDeque<Interaction>();
        for (String id:root.getInteractionIds()) {
            var action=steps.getAsset(id);
            if (action!=null) todo.addLast(action);
        }
        var seen=new HashSet<String>();
        var effects=new JsonArray();
        while (!todo.isEmpty() && seen.size()<128 && effects.size()<32) {
            var step=todo.removeFirst();
            if (!seen.add(step.getId())) continue;
            if (step instanceof ApplyEffectInteraction apply && apply.getEffectId()!=null) {
                var effect=EntityEffect.getAssetMap().getAsset(apply.getEffectId());
                if (effect!=null) {
                    var info=new JsonObject();
                    info.addProperty("name",effect.getId());
                    var title=translation(effect.getName());
                    info.addProperty("displayName",title==null?effect.getId().replace('_',' '):title);
                    float seconds=effect.appliedDuration(apply.getDuration());
                    if (effect.isInfinite() || Float.isInfinite(seconds)) info.addProperty("duration","infinite");
                    else if (Float.isFinite(seconds)) info.addProperty("duration",seconds);
                    effects.add(info);
                }
            }
            var packet=step.toPacket();
            if (packet instanceof SerialInteraction chain && chain.serialInteractions!=null) {
                for (int child:chain.serialInteractions) {
                    var action=child<0?null:steps.getAsset(child);
                    if (action!=null) todo.addLast(action);
                }
            } else if (packet instanceof SimpleInteraction next && next.next>=0) {
                var action=steps.getAsset(next.next);
                if (action!=null) todo.addLast(action);
            }
        }
        if (!effects.isEmpty()) fields.add("potionEffects",effects);
    }
}
