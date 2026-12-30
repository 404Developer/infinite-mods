package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BlockType;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.CraftingRecipe;
import com.hypixel.hytale.protocol.VariantRotation;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.protocol.ItemBase;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.stowage.Pack;
import java.util.Set;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Compare the decoded wire definitions, independent of how the native asset store batches them. */
final class AppearanceAssets {
    private final Map<String, ItemBase> items = new HashMap<>();
    private final Map<Integer, BlockType> blocks = new HashMap<>();
    private final Map<String,BlockType> fronts = new HashMap<>();
    private final Set<String> outputs = new HashSet<>();
    private static final String PANEL = "_State_Definitions_Default_Finish_Panels_";

    void item(String id, ItemBase asset) { if (pack(id)) items.put(id, asset); }
    void block(int index, BlockType asset) {
        String name = asset.name;
        if (pack(name)) blocks.put(index, asset);
        if (name != null && (name.startsWith("Stowage_") || name.startsWith("*Stowage_") && name.contains(PANEL)))
            fronts.put(name, asset);
    }

    void recipe(CraftingRecipe asset) {
        if (asset.primaryOutput != null && pack(asset.primaryOutput.itemId)) outputs.add(asset.primaryOutput.itemId);
        if (asset.outputs != null) for (var output : asset.outputs)
            if (pack(output.itemId)) outputs.add(output.itemId);
    }

    private static boolean pack(String id) {
        return id != null && (id.startsWith("*Stowage_") && id.contains("_Pack_State_Trim")
            || id.startsWith("Stowage_") && id.endsWith("_Pack"));
    }

    void verify(BiConsumer<Boolean, String> check) {
        var shades = List.of("Natural","Red","Yellow","Blue","Orange","Green","Violet");
        var skins = new HashSet<String>();
        var icons = new HashSet<String>();
        for (String tier : List.of("Field","Copper","Iron","Gold","Cobalt","Adamantite")) for (String body : shades) {
            String base = "Stowage_" + tier + (body.equals("Natural") ? "" : "_" + body) + "_Pack";
            var source = Item.getAssetMap().getAsset(base);
            for (String trim : shades) {
                boolean natural = trim.equals("Natural");
                String id = natural ? base : "*" + base + "_State_Trim" + trim;
                var item = items.get(id);
                var blank = new ItemStack(id);
                var bag = Pack.read(blank);
                check.accept(Containers.holdsItems(blank), "Portable storage tag on empty " + id);
                check.accept(item != null && bag != null && bag.shade().name().equals(body) && bag.trim().name().equals(trim)
                    && item.armor != null && item.armor.armorSlot == ItemArmorSlot.Chest && item.maxStack == 1
                    && item.model.equals(items.get(base).model) && item.texture != null && skins.add(item.texture)
                    && item.icon != null && icons.add(item.icon), "Native wearable, unique skin and icon for " + id);
                var block = blocks.get(item.blockId);
                var ordinary = blocks.get(items.get(base).blockId);
                check.accept(ordinary != null && block != null && block.material == BlockMaterial.Solid
                    && block.opacity == ordinary.opacity && block.drawType == ordinary.drawType
                    && block.variantRotation == VariantRotation.NESW && block.group == ordinary.group
                    && block.hitbox == ordinary.hitbox && block.interactionHitbox == ordinary.interactionHitbox
                    && block.blockSoundSetIndex == ordinary.blockSoundSetIndex && block.gathering != null
                    && block.interactions != null && block.interactions.containsKey(InteractionType.Use)
                    && "stowage.interactionHints.open".equals(block.interactionHint),
                    "Folded pack retains collision, rotation, gathering and open action for " + id);
                check.accept(block != null && id.equals(block.name) && id.equals(block.item)
                    && block.modelTexture != null && block.modelTexture.length == 1 && (natural || item.variant
                        && id.equals(source.getItemIdForState("Trim" + trim))
                        && block.modelTexture[0].texture.equals(item.texture)
                        && block.model.endsWith("/" + tier + "_Pack_Folded.blockymodel")),
                    "Same paid pack and trim when placed " + id);
            }
        }
        check.accept(items.size() == 294 && blocks.size() == 294, "42 originals plus 252 native trim states");
        check.accept(outputs.equals(Set.of(Pack.FIELD)), "Only the plain Field Pack has a crafting recipe " + outputs);

        int all = 0, horizontal = 0;
        for (var frame : fronts.values()) {
            int split = frame.name.indexOf(PANEL);
            if (split < 0) continue;
            String name = frame.name.substring(1,split);
            String pattern = frame.name.substring(split + PANEL.length());
            var plain = fronts.get(name);
            check.accept(plain != null && frame.variantRotation == plain.variantRotation && frame.hitbox == plain.hitbox
                && frame.interactionHitbox == plain.interactionHitbox && frame.rotationYawPlacementOffset == plain.rotationYawPlacementOffset
                && frame.model.endsWith("/" + name.substring("Stowage_".length()) + "_Default.blockymodel")
                && frame.modelTexture.length == 1 && frame.modelTexture[0].texture.endsWith("/Panels_" + pattern + ".png"),
                "Placed frame retains native hitbox, rotations and painted texture " + frame.name);
            if (frame.variantRotation == VariantRotation.All) all++;
            if (frame.variantRotation == VariantRotation.NESW) horizontal++;
        }
        check.accept(all == 34 * 27 && horizontal == 8 * 27, "All drawer orientations and horizontal control blocks");
    }
}
