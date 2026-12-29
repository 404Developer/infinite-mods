package com.hytaleinfinite.lattice;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockTypeTextures;
import com.hytaleinfinite.api.world.Direction;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** Lattice's five named finishes retain their small Workbench bills. On the
 * nine-slot grid a whole building block supplies four matching face plates.
 * Resolve texture references at startup, never from data on a carried item. */
final class FacadeFinishes extends CraftingRecipe {
    private static final HytaleLogger LOG=HytaleLogger.forEnclosingClass();
    private static final String PACK="Infinite:Lattice", BASE="Lattice_Facade", ANCHOR="Lattice_Cable_Anchor";
    private static final String TILE=BASE+"_Tile_";
    private static final GridLayout CROSS=GridLayout.shape(".1.121.1.");
    private static volatile Map<String,FacadeFinishes> recipes=Map.of();
    private final String material;

    private FacadeFinishes(String source,String cover) {
        super(new MaterialQuantity[]{new MaterialQuantity(ANCHOR,null,null,4,null),new MaterialQuantity(source,null,null,1,null)},
            new MaterialQuantity(cover,null,null,4,null),new MaterialQuantity[]{new MaterialQuantity(cover,null,null,4,null)},4,
            new BenchRequirement[]{new BenchRequirement(BenchType.Crafting,"Workbench",
                new String[]{"Workbench_Tinkering"},1,null)},0,false,1);
        material=source;
        id="Lattice_Cut_Facade_"+source;
    }

    static void addTo(Map<String,CraftingRecipe> catalogue) { catalogue.putAll(recipes); }

    static String material(String id) {
        if (!id.startsWith(TILE)) return null;
        String name=id.substring(TILE.length());
        return recipes.containsKey("Lattice_Cut_Facade_"+name) ? name : null;
    }

    boolean matches(List<ItemStack> slots) {
        if (slots.size()!=9 || ItemStack.isEmpty(slots.get(4))) return false;
        var centre=slots.get(4);
        if (!material.equals(centre.getItemId()) || !CROSS.matches(slots)
                || !centre.isStackableWith(new ItemStack(material))) return false;
        for (int i=1;i<9;i+=2) if (!ANCHOR.equals(slots.get(i).getItemId())) return false;
        return true;
    }

    static GridLayout layout() { return CROSS; }

    /** Use the native material for the outward face without changing the
     * stored stack. A plain block needs no extra display states. */
    static ItemStack display(ItemStack cover,Direction side) {
        if (!cover.getItemId().startsWith(TILE)) return cover;
        String id=cover.getItem().getItemIdForState(side.name());
        return id==null || Item.getAssetMap().getAsset(id)==null ? cover : new ItemStack(id);
    }

    private static void surfaces(BsonDocument data,BlockTypeTextures tile) {
        var states=new BsonDocument();
        for (var side:Direction.ALL) {
            String texture=switch (side) {
                case UP -> tile.getUp();
                case DOWN -> tile.getDown();
                case NORTH -> tile.getNorth();
                case SOUTH -> tile.getSouth();
                case WEST -> tile.getWest();
                case EAST -> tile.getEast();
            };
            if (texture!=null && !texture.isBlank() && !texture.equals(tile.getNorth()))
                states.put(side.name(),new BsonDocument("Texture",new BsonString(texture)));
        }
        data.put("Texture",new BsonString(tile.getNorth()));
        if (states.isEmpty()) data.remove("State");
        else data.put("State",states);
    }

    private static BlockTypeTextures texture(String id,Item item) {
        if (item.isState() || item.isVariant() || !item.hasBlockType() || !id.equals(item.getBlockId())
                || !id.matches("[A-Za-z0-9_]{1,96}")) return null;
        var block=BlockType.getAssetMap().getAsset(id);
        if (block==null || !id.equals(block.getId()) || block.isUnknown() || block.isState() || !block.isCubeDrawType()
                || block.getMaterial()!=BlockMaterial.Solid || block.getBlockEntity()!=null || block.getBench()!=null
                || block.getFarming()!=null || block.getTickProcedure()!=null || block.getTextures()==null
                || block.getExplosionConfig()!=null || block.getDamageToEntities()>0 || block.isTrigger()) return null;
        var hit=BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        if (hit==null || hit.protrudesUnitBox()) return null;
        var shape=hit.get(RotationTuple.NONE_INDEX);
        if (shape==null || shape.hasDetailBoxes() && shape.getDetailBoxes().length!=1) return null;
        var box=shape.hasDetailBoxes() ? shape.getDetailBoxes()[0] : shape.getBoundingBox();
        if (box==null || box.min.x!=0 || box.min.y!=0 || box.min.z!=0
                || box.max.x!=1 || box.max.y!=1 || box.max.z!=1) return null;
        for (var face:block.getTextures()) if (face!=null && face.getNorth()!=null && !face.getNorth().isBlank())
            return face;
        return null;
    }

    static void start() {
        var finishes=new TreeMap<String,String>();
        finishes.put("Lattice_Frame",BASE);
        for (String kind:List.of("Sky_Stone","Prism_Brick","Phase_Block","Smooth_Prism"))
            finishes.put("Lattice_"+kind,BASE+"_"+kind);
        var items=new ArrayList<Item>();
        try (var stream=FacadeFinishes.class.getResourceAsStream("/Server/Item/Items/Infinite/"+BASE+".json")) {
            if (stream==null) throw new IOException("Missing facade template");
            var data=BsonDocument.parse(new String(stream.readAllBytes(),StandardCharsets.UTF_8));
            data.remove("Recipe");
            data.remove("Categories");
            data.put("Model",new BsonString("Items/Infinite/Lattice/Facade_Tile.blockymodel"));
            data.put("MaxStack",new BsonInt32(64));
            data.put("Variant",BsonBoolean.TRUE);
            for (var entry:new TreeMap<>(Item.getAssetMap().getAssetMap()).entrySet()) {
                String source=entry.getKey(),cover=TILE+source;
                var item=entry.getValue();
                if (finishes.containsKey(source) || Item.getAssetMap().getAsset(cover)!=null) continue;
                var tile=texture(source,item);
                if (tile==null || item.getTranslationKey()==null || item.getIcon()==null) continue;
                surfaces(data,tile);
                data.put("Icon",new BsonString(item.getIcon()));
                data.getDocument("TranslationProperties").put("Description",new BsonString(item.getTranslationKey()));
                var info=new AssetExtraInfo<String>(new AssetExtraInfo.Data(Item.class,cover,null));
                try (var reader=new RawJsonReader(data.toJson().toCharArray())) {
                    items.add(Item.CODEC.decodeJsonAsset(reader,info));
                    finishes.put(source,cover);
                }
            }
            if (!items.isEmpty() && Item.getAssetStore().loadAssets(PACK,items).hasFailed())
                LOG.atWarning().log("Some optional facade materials are unavailable");
        } catch (IOException | RuntimeException e) {
            LOG.atWarning().withCause(e).log("Could not load extra facade materials");
        }
        var next=new LinkedHashMap<String,FacadeFinishes>();
        finishes.forEach((material,cover)->{
            var item=Item.getAssetMap().getAsset(cover);
            if (item==null || !PACK.equals(Item.getAssetMap().getAssetPack(cover)) || item.getMaxStack()<4) return;
            var recipe=new FacadeFinishes(material,cover);
            next.put(recipe.id,recipe);
        });
        recipes=Collections.unmodifiableMap(next);
        LOG.atInfo().log("Registered %d four-panel cable finishes",next.size());
    }
}
