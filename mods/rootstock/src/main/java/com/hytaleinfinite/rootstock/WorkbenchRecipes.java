package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.bson.BsonDocument;
import org.bson.BsonInt32;

/** Register against the installed materials only. The Grafting Bench remains available on every server. */
final class WorkbenchRecipes {
    private static final String PACK="Infinite:Rootstock";
    private WorkbenchRecipes() {}

    static void register() {
        if(Settings.live.unbreakableSupremiumArmor) armor();
        var seeds=new ArrayList<CraftingRecipe>();
        for(var bill:Catalog.page("Seeds")) {
            if(Settings.live.seedCraftingRecipes || bill.output().equals("Plant_Seeds_Rootstock_Inferium"))
                seeds.add(new Seed(bill));
        }
        if(!seeds.isEmpty() && CraftingRecipe.getAssetStore().loadAssets(PACK,seeds).hasFailed())
            throw new IllegalStateException("Failed to register Rootstock seed recipes");
    }

    private static final class Seed extends CraftingRecipe {
        Seed(Catalog.Bill bill) {
            super(bill.inputs().entrySet().stream().map(entry->bill.acceptsTrunk(entry.getKey())
                    ? new MaterialQuantity(null,"Wood_Trunk",null,entry.getValue(),null)
                    : new MaterialQuantity(entry.getKey(),null,null,entry.getValue(),null)).toArray(MaterialQuantity[]::new),
                new MaterialQuantity(bill.output(),null,null,bill.count(),null),
                new MaterialQuantity[]{new MaterialQuantity(bill.output(),null,null,bill.count(),null)},bill.count(),
                new BenchRequirement[]{new BenchRequirement(BenchType.Crafting,"Workbench",
                    new String[]{"Workbench_Tinkering"},1,null)},0,false,1);
            id="Rootstock_Workbench_"+bill.output();
        }
    }

    // The Awakened set is already unbreakable. Update only our own four Supremium assets.
    private static void armor() {
        var items=new ArrayList<Item>();
        for(String slot:Catalog.ARMOR) {
            String id="Rootstock_Supremium_"+slot;
            if(!PACK.equals(Item.getAssetMap().getAssetPack(id))) continue;
            String path="/Server/Item/Items/Infinite/Rootstock/"+id+".json";
            try(var stream=WorkbenchRecipes.class.getResourceAsStream(path)) {
                if(stream==null) throw new IOException("Missing "+path);
                var data=BsonDocument.parse(new String(stream.readAllBytes(),StandardCharsets.UTF_8));
                data.put("MaxDurability",new BsonInt32(0));
                data.put("DurabilityLossOnHit",new BsonInt32(0));
                var info=new AssetExtraInfo<String>(new AssetExtraInfo.Data(Item.class,id,null));
                try(var reader=new RawJsonReader(data.toJson().toCharArray())) {
                    items.add(Item.CODEC.decodeJsonAsset(reader,info));
                }
            } catch(IOException ex) {
                throw new IllegalStateException("Failed to configure "+id,ex);
            }
        }
        if(!items.isEmpty() && Item.getAssetStore().loadAssets(PACK,items).hasFailed())
            throw new IllegalStateException("Failed to register unbreakable Supremium armor");
    }
}
