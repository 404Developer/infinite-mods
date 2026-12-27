package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.rootstock.Absorption;
import com.hytaleinfinite.rootstock.ToolAim;
import com.hytaleinfinite.rootstock.ToolUse;
import com.hypixel.hytale.protocol.BlockFace;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hytaleinfinite.rootstock.Deposits;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.rootstock.Catalog;
import com.hytaleinfinite.rootstock.Fields;
import com.hytaleinfinite.rootstock.GrowingConditions;
import com.hytaleinfinite.rootstock.Frost;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.rootstock.EssenceUse;
import com.hytaleinfinite.rootstock.ExperienceBottle;
import com.hytaleinfinite.rootstock.Workbench;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import org.joml.Vector3d;
import org.joml.Vector3i;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.modules.entity.damage.*;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.DamageEntityInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hytaleinfinite.rootstock.WateringCan;
import com.hytaleinfinite.rootstock.GraftStation;
import com.hytaleinfinite.rootstock.Grafts;
import com.hytaleinfinite.rootstock.Souls;
import java.util.List;

/** A real crop and persistent machine trays in a disposable world, tested across two boots. */
record RootstockTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PLANT="Plant_Crop_Rootstock_Amethyst_Block";
    private static final String IRON="Plant_Seeds_Rootstock_Iron";
    private static final short ZERO=0;
    private void check(boolean ok,String label) { test.expect(ok,"Rootstock / "+label); }
    // The launcher ships Rootstock before the optional material providers.
    // Require all their bills on full installations and only skip genuinely absent inputs.
    private static boolean absentProviderItem(String id) {
        return (id.startsWith("Lattice_") || id.startsWith("Glyph_")) && Item.getAssetMap().getAsset(id)==null;
    }
    private static boolean unavailableSeed(String id) {
        if(!id.startsWith("Plant_Seeds_Rootstock_")) return false;
        var crop=Catalog.CROPS.get(id.replace("Plant_Seeds_","Plant_Crop_")+"_Block");
        return crop!=null && absentProviderItem(crop.material());
    }
    private static Catalog.Bill recipe(String page,String output) {
        return Catalog.page(page).stream().filter(b -> b.output().equals(output)).findFirst().orElseThrow();
    }
    private static SimpleItemContainer tray() { return new SimpleItemContainer((short)12); }
    private static void fill(SimpleItemContainer tray,Catalog.Bill bill) {
        bill.inputs().forEach((id,n)->{
            for(int i=0;i<n;i++) tray.addItemStack(new ItemStack(id));
        });
    }
    private static int count(SimpleItemContainer items,String id) {
        return Containers.stacks(items).stream().filter(s->s.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }
    private boolean fixedFortuneOne(ItemStack scroll) {
        if(ItemStack.isEmpty(scroll) || !scroll.getItemId().equals("Rootstock_Fortune_Scroll")) return false;
        var table=tray();
        table.addItemStack(new ItemStack("Tool_Pickaxe_Iron"));
        table.addItemStack(scroll);
        Grafts.tinker(table,tray(),false);
        var pick=table.getItemStack(ZERO);
        if(Grafts.rank(pick,"Fortune")!=1 || count(table,scroll.getItemId())!=0) return false;
        table.addItemStack(scroll);
        Grafts.tinker(table,tray(),false);
        return pick.equals(table.getItemStack(ZERO)) && scroll.equals(table.getItemStack((short)1));
    }
    private void jarRecipe(GraftStation bench) {
        var job=Catalog.page("Craft").stream().filter(Catalog.Bill::emptiesJar).findFirst().orElseThrow();
        var jar=new ItemStack("Rootstock_Soul_Jar");
        var input=tray();
        var output=tray();
        input.addItemStack(jar);
        check(Grafts.craft(input,output,job,1,false,false)==0 && output.isEmpty(),"empty jars cannot pay the draining recipe");
        var dagger=new ItemStack("Rootstock_Passive_Soulium_Dagger");
        Souls.capture(input,"Cow",dagger,null);
        var partly=input.getItemStack(ZERO);
        check(!partly.equals(jar) && Grafts.craft(input,input,job,1,false,false)==0 && partly.equals(input.getItemStack(ZERO)),
              "the tray action never drains a carried jar");
        var blocked=new SimpleItemContainer((short)1);
        blocked.addItemStack(new ItemStack("Ingredient_Stick"));
        check(Grafts.craft(input,blocked,job,1,false,false)==0 && partly.equals(input.getItemStack(ZERO)),
              "a blocked output preserves partial soul progress");
        var full=new ItemStack("Rootstock_Cow_Soul_Jar");
        input.addItemStack(full);
        check(Grafts.craft(input,output,job,1,false,false)==0 && output.isEmpty(),"two jars cannot be drained in one crafting grid");
        input.removeItemStackFromSlot((short)1);
        input.addItemStack(new ItemStack("Ingredient_Stick"));
        check(Grafts.craft(input,output,job,1,false,false)==0 && output.isEmpty(),"mixed input rejects draining");
        input.removeItemStackFromSlot((short)1);
        check(Grafts.craft(input,output,job,1,false,true)==1 && partly.equals(input.getItemStack(ZERO)) &&
              output.isEmpty() && Grafts.craft(input,output,job,512,false,false)==1 && input.isEmpty() &&
              jar.equals(output.getItemStack(ZERO)),"one partial jar returns exactly one blank without old metadata");
        int species=0,emptied=0;
        for(var crop:Catalog.CROPS.values()) if(crop.souls()>0) {
            species++;
            var product=tray();
            var payment=tray();
            payment.addItemStack(new ItemStack("Rootstock_"+crop.name()+"_Soul_Jar"));
            if(Grafts.craft(payment,product,job,1,false,false)==1 && payment.isEmpty() && jar.equals(product.getItemStack(ZERO))) emptied++;
        }
        check(species>0 && emptied==species,"charged jars emptied across "+emptied+" of "+species+" soul species");
        var port=bench.port(Direction.UP);
        check(bench.select(job) && port.insert(jar,true)==0 && port.insert(partly,true)==1 &&
              port.insert(full,true)==1 && !port.canInsertAll(List.of(partly,full)) && bench.inputs().isEmpty(),
              "locked jar operation accepts a single charged jar and does not mutate during simulation");
        var legacy=Catalog.recipe("Craft|Rootstock_Soul_Jar|Rootstock_Cow_Soul_Jar");
        check(legacy!=null && bench.select(legacy) && port.insert(full,true)==1 && port.insert(partly,true)==0 &&
              port.insert(new ItemStack("Rootstock_Pig_Soul_Jar"),true)==0 &&
              Catalog.page("Craft").stream().filter(b->b.output().equals("Rootstock_Soul_Jar")).count()==2,
              "saved Cow lock keeps its full-species filter and only one drain recipe is listed");
        var wrong=tray();
        wrong.addItemStack(new ItemStack("Rootstock_Pig_Soul_Jar"));
        check(Grafts.craft(wrong,tray(),legacy,1,false,false)==0 && !wrong.isEmpty(),
              "saved Cow lock cannot drain an already queued pig jar");
        bench.select(null);
    }
    private void areaOffsets() {
        var bench=tray();
        var recovered=tray();
        var plain=new ItemStack("Rootstock_Awakened_Supremium_Shovel");
        check(ToolAim.shift(plain,true,false)==plain,"plain tool ignores offset controls");
        bench.addItemStack(plain);
        for(var key:List.of("Pathing_AOE_I","Mining_AOE_IV")) {
            bench.addItemStack(new ItemStack("Rootstock_"+key+"_Augment"));
            check(Grafts.tinker(bench,recovered,false).equals("Installed"),"shovel accepts "+key);
        }
        var tool=bench.getItemStack(ZERO);
        for(int i=0;i<6;i++) tool=ToolAim.shift(tool,true,false);
        tool=ToolAim.shift(ToolAim.shift(tool,false,false),false,false);
        var p=new org.joml.Vector3i(12,60,20);
        check(ToolAim.center(tool,4,p,BlockFace.Up,0,-1).equals(16,60,18) &&
              ToolAim.center(tool,1,p,BlockFace.Up,0,-1).equals(13,60,19),
              "offset uses largest installed radius then clamps separately for pathing");
        check(ToolAim.center(tool,4,p,BlockFace.Down,0,1).equals(8,60,22) &&
              ToolAim.center(tool,4,p,BlockFace.Up,1,0).equals(14,60,24) &&
              ToolAim.center(tool,4,p,BlockFace.Up,-1,0).equals(10,60,16),
              "floor and ceiling selection follow the player");
        check(ToolAim.center(tool,4,p,BlockFace.West,0,0).equals(12,62,24) &&
              ToolAim.center(tool,4,p,BlockFace.East,0,0).equals(12,62,16) &&
              ToolAim.center(tool,4,p,BlockFace.North,0,0).equals(8,62,20) &&
              ToolAim.center(tool,4,p,BlockFace.South,0,0).equals(16,62,20),
              "all four wall faces shift across and upwards");
        for(int i=0;i<10;i++) tool=ToolAim.shift(ToolAim.shift(tool,true,true),false,true);
        check(ToolAim.center(tool,4,p,BlockFace.Up,0,-1).equals(8,60,24) &&
              ToolAim.center(tool,0,p,BlockFace.Up,0,-1).equals(p),"reverse shifts saturate and crouch stays on target");
        bench.setItemStackForSlot(ZERO,tool,false);
        Grafts.tinker(bench,recovered,true);
        tool=bench.getItemStack(ZERO);
        check(ToolAim.center(tool,1,p,BlockFace.Up,0,-1).equals(p) && Grafts.rank(tool,"Pathing_AOE")==1 &&
              count(recovered,"Rootstock_Mining_AOE_IV_Augment")==1,"socket removal clears the offset on a dual-purpose shovel");
    }
    private void enchanter() {
        areaOffsets();
        String book="Rootstock_Blank_Book",xp="Rootstock_Experience_Essence",gold="Ingredient_Bar_Gold";
        var target=new SimpleItemContainer((short)1);
        var fortune=recipe("Enchanter","Rootstock_Fortune_Scroll");
        var single=tray();
        var first=tray();
        fill(single,fortune);
        check(Grafts.enchant(single,first,target,fortune,1,false) && single.isEmpty() &&
            fixedFortuneOne(first.getItemStack(ZERO)),
            "a new Fortune I scroll grants level I and is retained if the pick already has it");
        var batch=tray();
        fill(single,fortune);
        check(Grafts.craft(single,batch,fortune,1,false,false)==1 && single.isEmpty() &&
            fixedFortuneOne(batch.getItemStack(ZERO)) && first.getItemStack(ZERO).equals(batch.getItemStack(ZERO)),
            "the default scroll recipe and the level selector produce the same fixed level I");
        for(var bill:Catalog.page("Enchanter")) {
            var cost=tray();
            var scroll=tray();
            int top=Grafts.limit(bill);
            bill.inputs().forEach((id,n)->{
                for(int i=0;i<(id.equals(book)?1:n*top);i++) cost.addItemStack(new ItemStack(id));
            });
            check(top>0 && !Grafts.enchant(cost,scroll,target,bill,top+1,false) &&
                Grafts.enchant(cost,scroll,target,bill,top,false) && cost.isEmpty() && count(scroll,bill.output())==1 &&
                Integer.valueOf(top).equals(scroll.getItemStack(ZERO).getFromMetadataOrNull("RootstockSpellLevel",Codec.INTEGER)),
                "one book and full ingredient count at maximum level for "+bill.output());
            if(bill.equals(fortune)) {
                var picked=tray();
                picked.addItemStack(new ItemStack("Rootstock_Inferium_Pickaxe"));
                picked.addItemStack(scroll.getItemStack(ZERO));
                Grafts.tinker(picked,tray(),false);
                check(Grafts.rank(picked.getItemStack(ZERO),"Fortune")==3 && count(picked,bill.output())==0,
                    "one high level scroll installs its complete level");
            }
        }
        var cost=tray();
        var output=tray();
        var pick=new ItemStack("Tool_Pickaxe_Iron").withDurability(13);
        target.addItemStack(pick);
        cost.addItemStack(new ItemStack(gold,36));
        for(int i=0;i<191;i++) cost.addItemStack(new ItemStack(xp));
        check(!Grafts.enchant(cost,output,target,fortune,3,false) && count(cost,xp)==191 && target.getItemStack(ZERO).equals(pick),
             "one experience essence short retains gear and all ingredients");
        cost.addItemStack(new ItemStack(xp));
        var blocked=new SimpleItemContainer((short)1);
        blocked.addItemStack(new ItemStack("Ingredient_Stick"));
        check(!Grafts.enchant(cost,blocked,target,fortune,3,false) && Grafts.enchant(cost,output,target,fortune,3,true) &&
            output.isEmpty() && count(cost,gold)==36 && count(cost,xp)==192 && target.getItemStack(ZERO).equals(pick),
            "full output and preview cannot spend native equipment");
        check(Grafts.enchant(cost,output,target,fortune,3,false) && Grafts.rank(output.getItemStack(ZERO),"Fortune")==3 &&
             output.getItemStack(ZERO).getDurability()==13 && target.isEmpty() && cost.isEmpty(),
             "Fortune III on a native iron pick preserves wear and skips the book");
        var silk=recipe("Enchanter","Rootstock_Silk_Touch_Scroll");
        target.addItemStack(output.getItemStack(ZERO));
        fill(cost,silk);
        check(!Grafts.enchant(cost,tray(),target,silk,1,false) && Grafts.rank(target.getItemStack(ZERO),"Fortune")==3 &&
            count(cost,xp)>0,"Silk Touch conflicts with Fortune on a native pick");
        for(String spell:List.of("Infinity","Quick_Charge","Multishot","Loyalty","Riptide","Lunge")) {
            String type=switch(spell) {
                case "Infinity" -> "Bow";
                case "Quick_Charge","Multishot" -> "Crossbow";
                default -> "Spear";
            };
            String source=switch(type) {
                case "Bow" -> "Weapon_Shortbow_Iron";
                case "Crossbow" -> "Weapon_Crossbow_Iron";
                default -> "Weapon_Spear_Thorium";
            };
            var bench=tray();
            var scroll=new ItemStack("Rootstock_"+spell+"_Scroll");
            bench.addItemStack(new ItemStack(source));
            bench.addItemStack(scroll);
            Grafts.tinker(bench,tray(),false);
            boolean saved=scroll.equals(bench.getItemStack((short)1)) && Grafts.rank(bench.getItemStack(ZERO),spell)==0;
            bench.setItemStackForSlot(ZERO,new ItemStack("Rootstock_Inferium_"+type),false);
            Grafts.tinker(bench,tray(),false);
            check(saved && Grafts.rank(bench.getItemStack(ZERO),spell)==1 && count(bench,scroll.getItemId())==0,
                spell+" only spends a scroll on a weapon with the matching attack");
        }
        var utility=tray();
        var bag=tray();
        String empty="Rootstock_Experience_Capsule",full="Rootstock_Full_Experience_Capsule";
        utility.setItemStackForSlot((short)2,new ItemStack(empty),false);
        bag.addItemStack(new ItemStack(empty));
        check(EssenceUse.collect(utility,(short)2,bag,1199,null)==0 && new ItemStack(empty).equals(bag.getItemStack(ZERO)) &&
            EssenceUse.collect(utility,(short)2,bag,1204,null)==3 && count(utility,full)==1 && count(bag,full)==1,
            "selected utility capsule first, carried capsule second, only surplus XP returned");
    }
    private int yieldAt(String table,String id,double roll) {
        String key="Drops_Rootstock_"+table;
        var drops=new java.util.ArrayList<com.hypixel.hytale.server.core.asset.type.item.config.ItemDrop>();
        var list=com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList.getAssetMap().getAsset(key);
        list.getContainer().populateDrops(drops,()->roll,"RootstockTests");
        return drops.stream().filter(d->id.equals(d.getItemId())).mapToInt(d->d.getQuantityMin()).sum();
    }
    private void workbenchOptions() {
        boolean optional=Boolean.getBoolean("infinite.test.rootstockOptions");
        var nativeSeeds=com.hypixel.hytale.builtin.crafting.CraftingPlugin.getBenchRecipes(
            com.hypixel.hytale.protocol.BenchType.Crafting,"Workbench","Workbench_Tinkering").stream()
            .filter(r->r.getPrimaryOutput()!=null && r.getPrimaryOutput().getItemId()!=null &&
                r.getPrimaryOutput().getItemId().startsWith("Plant_Seeds_Rootstock_")).toList();
        var expected=Catalog.page("Seeds").stream().filter(b->optional ||
            b.output().equals("Plant_Seeds_Rootstock_Inferium")).toList();
        var failed=new java.util.ArrayList<String>();
        for(var bill:expected) {
            var candidates=nativeSeeds.stream().filter(r->r.getPrimaryOutput().getItemId().equals(bill.output())).toList();
            if(candidates.size()!=1) { failed.add(bill.output()); continue; }
            var entry=candidates.getFirst();
            var costs=new java.util.HashMap<String,Integer>();
            for(var part:entry.getInput()) {
                String material="Wood_Trunk".equals(part.getResourceTypeId())?"Wood_Oak_Trunk":part.getItemId();
                costs.merge(material,part.getQuantity(),Integer::sum);
            }
            if(!costs.equals(bill.inputs()) || entry.getOutputs().length!=1 || entry.getOutputs()[0].getQuantity()!=1)
                failed.add(bill.output());
        }
        check(nativeSeeds.size()==expected.size() && failed.isEmpty(),"native Workbench seed costs and counts, found "+
            nativeSeeds.size()+" expected "+expected.size()+" mismatches "+failed.stream().limit(3).toList());
        for(String part:List.of("Helm","Cuirass","Gauntlets","Greaves")) {
            var suprem=new ItemStack("Rootstock_Supremium_"+part);
            check(suprem.isUnbreakable()==optional && new ItemStack("Rootstock_Awakened_Supremium_"+part).isUnbreakable() &&
                !new ItemStack("Rootstock_Imperium_"+part).isUnbreakable(),"Supremium armor option "+optional+" for "+part);
        }
    }
    private void catalogRoundTrips() {
        workbenchOptions();
        var npc=com.hypixel.hytale.server.npc.NPCPlugin.get();
        var dagger=new ItemStack("Rootstock_Creative_Soulium_Dagger");
        for(var crop:Catalog.CROPS.values()) {
            if(crop.role().isEmpty()) continue;
            var bag=tray();
            bag.addItemStack(new ItemStack("Rootstock_Soul_Jar"));
            check(npc.hasRoleName(crop.role()) && Souls.capture(bag,crop.role(),dagger,null)==crop.souls()*20 &&
                  count(bag,"Rootstock_"+crop.name()+"_Soul_Jar")==1,"registered role and unique jar for "+crop.name());
        }
        for(String group:List.of("Seeds","Seed_Reprocessor","Produce","Ore_Infuser","Furnace","Craft","Pack","Augments","Enchanter","Awaken")) {
            var failed=new java.util.ArrayList<String>();
            for(var b:Catalog.page(group)) {
                var source=tray();
                var dest=tray();
                b.inputs().forEach((id,n)->{
                    for(int i=0;i<n;i++) source.addItemStack(new ItemStack(b.emptiesJar()?"Rootstock_Cow_Soul_Jar":id));
                });
                if(Grafts.craft(source,dest,b,1,true,false)!=1 || count(dest,b.output())!=b.count() ||
                    (b.till()?count(source,"Tool_Hoe_Crude")!=1 || Containers.stacks(source).size()!=1:
                        !Containers.stacks(source).isEmpty()) || Grafts.limit(b)>0 &&
                    !Integer.valueOf(1).equals(dest.getItemStack(ZERO).getFromMetadataOrNull("RootstockSpellLevel",Codec.INTEGER)))
                    failed.add(b.key());
            }
            check(failed.isEmpty(),group+" complete costs and yields, failed "+failed.size()+" "+failed.stream().limit(4).toList());
        }
        var tilling=Catalog.page("Craft").stream().filter(Catalog.Bill::till).toList();
        check(tilling.size()==7,"one plain and six infused tilling bills");
        for(var job:tilling) {
            var in=tray();
            var dest=tray();
            job.inputs().forEach((id,n)->{ if(!job.usesHoe(id)) in.addItemStack(new ItemStack(id,n*3)); });
            check(Grafts.craft(in,dest,job,3,false,false)==0 && count(in,"Soil_Dirt")==3,"no free tilling "+job.output());
            in.addItemStack(new ItemStack("Tool_Hoe_Iron").withDurability(2));
            check(Grafts.craft(in,dest,job,3,false,true)==1 && count(in,"Soil_Dirt")==3 &&
                  Grafts.craft(in,dest,job,3,false,false)==2 && count(in,"Soil_Dirt")==1 && count(in,"Tool_Hoe_Iron")==0 &&
                  count(dest,job.output())==2,"two remaining hoe uses fund two of three "+job.output());
            var permanent=new ItemStack("Rootstock_Awakened_Supremium_Hoe");
            in.addItemStack(permanent);
            check(permanent.isUnbreakable() && Grafts.craft(in,dest,job,1,false,false)==1 &&
                  count(in,permanent.getItemId())==1 && count(dest,job.output())==3,"unbreakable hoe "+job.output());
        }
        for(var tool:List.of("Scythe","Sickle")) {
            var job=recipe("Craft","Rootstock_Adamantite_"+tool);
            var in=tray();
            var dest=tray();
            var base=new ItemStack("Rootstock_Diamond_"+tool).withMetadata("Inscription",Codec.STRING,"test");
            in.addItemStack(base.withDurability(base.getMaxDurability()/2));
            in.addItemStack(new ItemStack("Rootstock_Netherite_Ingot"));
            check(Grafts.craft(in,dest,job,1,false,false)==0 && count(in,base.getItemId())==1,
                "smithing needs upgrade base "+tool);
            in.addItemStack(new ItemStack("Rootstock_Upgrade_Base"));
            int crafted=Grafts.craft(in,dest,job,1,false,false);
            var upgradedTool=dest.getItemStack(ZERO);
            check(crafted==1 && upgradedTool.getMaxDurability()>0 && upgradedTool.getDurability()==upgradedTool.getMaxDurability()/2 &&
                "test".equals(upgradedTool.getFromMetadataOrNull("Inscription",Codec.STRING)) && Containers.stacks(in).isEmpty(),
                "smithing transfers inscription and damage "+tool);
        }
        int upgraded=0;
        for(var bill:Catalog.page("Augments")) {
            String previous=bill.inputs().keySet().stream().filter(id->id.endsWith("_Augment")).findFirst().orElseThrow();
            if(previous.equals("Rootstock_Blank_Augment")) continue;
            upgraded++;
            var source=tray();
            fill(source,bill);
            source.setItemStackForSlot(ZERO,new ItemStack("Rootstock_Blank_Augment"),false);
            check(Grafts.craft(source,tray(),bill,1,true,false)==0 && count(source,"Rootstock_Blank_Augment")==1,
                bill.output()+" requires "+previous);
        }
        check(upgraded==29,"all 29 advanced augment recipes charge their previous level");
        for(String kind:List.of("Passive","Hostile")) {
            var b=recipe("Craft","Rootstock_"+kind+"_Soulium_Dagger");
            var in=tray();
            var result=tray();
            var old=new ItemStack("Rootstock_Soulium_Dagger").withDurability(100).withMetadata("Inscription",Codec.STRING,"test");
            in.addItemStack(old);
            String missing="Rootstock_"+(kind.equals("Passive")?"Cow":"Creeper")+"_Soul_Jar";
            b.inputs().forEach((id,q)->{
                if(!id.equals(old.getItemId()) && !id.equals(missing)) in.addItemStack(new ItemStack(id,q));
            });
            check(Grafts.craft(in,result,b,1,false,false)==0 && old.equals(in.getItemStack(ZERO)) &&
                Containers.stacks(result).isEmpty(),kind+" dagger refuses a missing soul jar without consumption");
            in.addItemStack(new ItemStack(missing));
            int made=Grafts.craft(in,result,b,1,false,false);
            var item=result.getItemStack(ZERO);
            check(made==1 && item.getItemId().equals(b.output()) && item.getDurability()==item.getMaxDurability()/4 &&
                "test".equals(item.getFromMetadataOrNull("Inscription",Codec.STRING)) && Containers.stacks(in).isEmpty(),
                kind+" dagger carries damage and metadata through specialization");
        }
        for(String kind:List.of("Nausea","Poison")) {
            var b=recipe("Augments","Rootstock_"+kind+"_Resistance_Augment");
            var in=tray();
            fill(in,b);
            int expected=kind.equals("Nausea")?2:4;
            check(Grafts.craft(in,in,b,1,false,false)==1 && count(in,"Infinite_Canister")==expected &&
                count(in,b.output())==1 && count(in,"Infinite_Canister_Milk")==0,kind+" resistance returns "+expected+" empty canisters");
        }
        for(String type:List.of("Water","Fire")) {
            var b=recipe("Craft","Rootstock_"+type+"_Cluster");
            var in=tray();
            fill(in,b);
            var full=new SimpleItemContainer((short)1);
            check(Grafts.craft(in,full,b,1,false,false)==0 && count(in,"Soil_Clay")==1 && Containers.stacks(full).isEmpty(),
                type+" cluster requires room for the returned canister");
            check(Grafts.craft(in,in,b,1,false,false)==1 && count(in,b.output())==1 && count(in,"Infinite_Canister")==1,
                type+" cluster returns one empty canister");
        }
    }
    private static Interaction variable(String id,String key) {
        var item=Item.getAssetMap().getAsset(id);
        var root=RootInteraction.getAssetMap().getAsset(item.getInteractionVars().get(key));
        return Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
    }
    private static float projectile(String id,String key) {
        var attack=(DamageEntityInteraction)variable(id,key);
        return attack.getDamageCalculator().getBaseDamage().getFloat("Projectile");
    }
    private void rangedProgression() {
        float[] speeds={1.1f,1.2f,1.35f,1.55f,1.8f,2.1f},bonus={1,1.5f,2,2.5f,3,4};
        for(int i=0;i<speeds.length;i++) {
            String prefix="Rootstock_"+Catalog.TIERS.get(i)+"_";
            var draw=(com.hypixel.hytale.protocol.ChargingInteraction)variable(prefix+"Bow","Primary_Shoot_Charge").toPacket();
            var thresholds=draw.chargedNext.keySet().stream().sorted().toList();
            var times=new float[]{0,.1f,.3f,.6f,.9f,1.2f};
            boolean charge=thresholds.size()==times.length;
            for(int j=0;j<times.length && charge;j++) charge=Math.abs(thresholds.get(j)*speeds[i]-times[j])<.0001;
            check(charge,"five bow draw thresholds at "+speeds[i]+"x "+thresholds);
            var reload=variable(prefix+"Crossbow","Reload_Effects");
            boolean quick=true;
            for(int rank=3;rank>0;rank--) {
                var gate=(com.hypixel.hytale.protocol.SimpleInteraction)reload.toPacket();
                var fast=Interaction.getAssetMap().getAsset(gate.next);
                quick&=Math.abs(fast.getRunTime()*speeds[i]-(.3-.06*rank))<.0001;
                reload=Interaction.getAssetMap().getAsset(gate.failed);
            }
            check(quick && Math.abs(reload.getRunTime()*speeds[i]-.3)<.0001,"crossbow reload and all Quick Charge ranks "+prefix);
            check(projectile(prefix+"Bow","Primary_Shoot_Damage_Strength_0")==1+bonus[i] &&
                projectile(prefix+"Bow","Primary_Shoot_Damage_Strength_4")==23+bonus[i] &&
                projectile(prefix+"Crossbow","Standard_Projectile_Damage")==10+bonus[i] &&
                projectile(prefix+"Crossbow","Combo_Projectile_Damage")==13+bonus[i],"additive projectile bonus "+bonus[i]);
        }
    }

    private void gearProgression() {
        rangedProgression();
        int[] sword={8,10,13,17,24,29},scythe={9,11,14,18,25,30},axe={11,13,16,20,27,32},spear={5,7,10,14,21,26};
        String pi="Rootstock_Prosperity_Ingot",gem="Rootstock_Prosperity_Gemstone",fert="Rootstock_Mystical_Fertilizer";
        for(int i=0;i<6;i++) {
            String prefix="Rootstock_"+Catalog.TIERS.get(i)+"_";
            check(Math.abs(Grafts.meleeMultiplier(new ItemStack(prefix+"Sword"))*7-sword[i])<.001 &&
                  Math.abs(Grafts.meleeMultiplier(new ItemStack(prefix+"Scythe"))*8-scythe[i])<.001 &&
                  Math.abs(Grafts.meleeMultiplier(new ItemStack(prefix+"Axe"))*10-axe[i])<.001 &&
                  Math.abs(Grafts.meleeMultiplier(new ItemStack(prefix+"Spear"))*4-spear[i])<.001 &&
                  Grafts.meleeMultiplier(new ItemStack(prefix+"Bow"))==1 &&
                  Grafts.meleeMultiplier(new ItemStack(prefix+"Crossbow"))==1,"weapon-specific damage curves "+prefix);
        }
        int tested=0;
        for(var bill:Catalog.page("Gear")) {
            if(bill.tier()==6) continue;
            boolean can=bill.special().equals("Watering_Can");
            for(int paid=0;paid<bill.tier();paid++) {
                int gained=bill.tier()-paid;
                var in=tray();
                var out=tray();
                String old=paid==0?bill.inputs().keySet().iterator().next():
                    "Rootstock_"+Catalog.TIERS.get(paid-1)+"_"+bill.special();
                in.addItemStack(new ItemStack(old));
                for(int i=paid;i<bill.tier();i++)
                    in.addItemStack(new ItemStack("Rootstock_"+Catalog.TIERS.get(i)+"_Essence",8));
                int parts=gained*(can?4:2);
                in.addItemStack(new ItemStack(pi,parts-1));
                in.addItemStack(new ItemStack(can?fert:gem,parts-1));
                boolean ok=Grafts.craft(in,out,bill,1,false,false)==0 && count(in,old)==1 && count(in,pi)==parts-1;
                in.addItemStack(new ItemStack(pi));
                ok&=Grafts.craft(in,out,bill,1,false,false)==0 && count(in,pi)==parts && out.isEmpty();
                in.addItemStack(new ItemStack(can?fert:gem));
                ok&=Grafts.craft(in,out,bill,1,false,true)==1 && count(in,pi)==parts && out.isEmpty() &&
                    Grafts.craft(in,out,bill,1,false,false)==1 && in.isEmpty() && count(out,bill.output())==1;
                if(!ok) check(false,"gear step from "+old+" to "+bill.output()+" for "+gained+" tiers");
                else tested++;
            }
        }
        check(tested==270,"all "+tested+" base, single and skipped upgrades require full payment including fertilizer");
        var batch=tray();
        var product=tray();
        var bill=recipe("Gear","Rootstock_Supremium_Sword");
        batch.addItemStack(new ItemStack("Rootstock_Tertium_Sword"));
        batch.addItemStack(new ItemStack("Rootstock_Imperium_Sword"));
        batch.addItemStack(new ItemStack(pi,6));
        batch.addItemStack(new ItemStack(gem,6));
        batch.addItemStack(new ItemStack("Rootstock_Imperium_Essence",8));
        batch.addItemStack(new ItemStack("Rootstock_Supremium_Essence",16));
        check(Grafts.craft(batch,product,bill,8,false,false)==2 && batch.isEmpty() && count(product,bill.output())==2,
            "one bulk order charges three steps across two different source tiers");
    }

    private void costs() {
        gearProgression();
        catalogRoundTrips();
        String gem="Rootstock_Diamond_Essence",seeds="Plant_Seeds_Rootstock_Diamond",food="Rootstock_Fertilized_Essence";
        check(yieldAt("Diamond_Default",gem,.99)==1 && yieldAt("Diamond_Default",seeds,.01)==0 &&
            yieldAt("Diamond_Default_Break",seeds,.99)==1,"ordinary harvesting and breaking have different seed rules");
        check(yieldAt("Diamond_Enriched",seeds,.099)==1 && yieldAt("Diamond_Enriched",seeds,.101)==0 &&
            yieldAt("Diamond_Matched",seeds,.199)==1 && yieldAt("Diamond_Matched",seeds,.201)==0,
            "secondary seeds at 10 percent on enriched soil and 20 percent on matching soil");
        check(yieldAt("Diamond_Matched",gem,.199)==2 && yieldAt("Diamond_Matched",gem,.201)==1 &&
            yieldAt("Diamond_Matched",food,.099)==1 && yieldAt("Diamond_Matched",food,.101)==0,
            "matched essence bonus and independent fertilizer threshold");
        check(Catalog.CROPS.values().stream().filter(c->!c.name().equals("Inferium")).allMatch(c->Fields.group(c,6).equals("Matched")) &&
             yieldAt("Inferium_Yield6","Plant_Seeds_Rootstock_Inferium",.199)==1 &&
             yieldAt("Inferium_Yield6","Plant_Seeds_Rootstock_Inferium",.201)==0,
             "awakened soil matches all crops including the bonus Inferium seed");
        check(yieldAt("Inferium_Yield6","Rootstock_Inferium_Essence",.499)==4 &&
            yieldAt("Inferium_Yield6","Rootstock_Inferium_Essence",.501)==3,"top soil averages 3.5 Inferium");
        check(Catalog.page("Soulium_Spawner").size()==2+Catalog.CROPS.values().stream().filter(c->!c.role().isEmpty()).count() &&
            Catalog.page("Soulium_Spawner").stream().allMatch(b->b.spawns() &&
                Grafts.craft(tray(),tray(),b,1,true,true)==0),"spawner entries never craft their preview items");
        check(Item.getAssetMap().getAsset("Rootstock_Field_Guide")!=null,"held field guide registered");
        var language=com.hypixel.hytale.server.core.modules.i18n.I18nModule.get();
        check(java.util.stream.IntStream.range(0,11).allMatch(i->List.of("title","line1","line2","line3").stream()
            .allMatch(part->{
                var text=language.getMessage("en-US","rootstock.guide.lesson."+i+"."+part);
                return text!=null && !text.isBlank();
            })),"all eleven lessons resolved in the live guide");
        check(Catalog.page("Soulium_Spawner").stream().allMatch(b->{
            var input=tray();
            fill(input,b);
            return Grafts.craft(input,tray(),b,1,true,false)==0 && !Containers.stacks(input).isEmpty();
        }),"spawner inputs cannot be exchanged for real jars or seeds");
        var missing=Catalog.inactiveRecipes();
        var unexpected=missing.stream().filter(key->java.util.Arrays.stream(key.split("[|+]"))
            .noneMatch(id->absentProviderItem(id) || unavailableSeed(id))).toList();
        check(unexpected.isEmpty(),"all available bills active, missing "+unexpected.size()+" "+unexpected.stream().limit(8).toList());
        var outputs=Catalog.page("Produce").stream().map(Catalog.Bill::output).collect(java.util.stream.Collectors.toSet());
        for(String prefix:List.of("Ingredient_Bar_","Ingredient_Crystal_","Rock_Gem_","Wood_")) {
            var resources=Item.getAssetMap().getAssetMap().entrySet().stream()
                .filter(e->!e.getValue().isVariant()).map(e->e.getKey())
                .filter(id->id.startsWith(prefix) && (!prefix.equals("Wood_") || id.endsWith("_Trunk"))).toList();
            var uncovered=resources.stream().filter(id->!outputs.contains(id)).sorted().toList();
            check(!resources.isEmpty() && uncovered.isEmpty(),"Produce covers "+resources.size()+" "+prefix+
                " materials, missing "+uncovered);
        }
        for(String name:List.of("Calculation","Logic","Engineering","Silicon")) {
            if(absentProviderItem("Lattice_"+name+"_Press")) {
                check(Catalog.page("Produce").stream().noneMatch(b->b.output().equals("Lattice_"+name+"_Press")),
                      "absent provider cannot supply "+name+" press");
                continue;
            }
            var press=recipe("Produce","Lattice_"+name+"_Press");
            check(press.inputs().getOrDefault("Rootstock_Prism_Essence",0)==8 && press.inputs().size()==2,
                "Lattice "+name+" press needs eight Prism essence and one matching resource");
        }
        var ore=recipe("Ore_Infuser","Rootstock_Slate_Diamond_Ore");
        check(ore.inputs().getOrDefault("Rock_Slate",0)==1 && ore.inputs().getOrDefault("Rootstock_Diamond_Essence",0)==8 &&
            recipe("Ore_Infuser","Ore_Gold_Stone").inputs().getOrDefault("Rootstock_Gold_Essence",0)==6 &&
            recipe("Ore_Infuser","Ore_Gold_Volcanic").inputs().getOrDefault("Rootstock_Gold_Essence",0)==4 &&
            recipe("Ore_Infuser","Ore_Mithril_Stone").inputs().getOrDefault("Rootstock_Mithril_Essence",0)==8,
            "ore infuser respects host rock and high-tier costs");
        var suitCheck=tray();
        for(String part:List.of("Helm","Cuirass","Gauntlets"))
            suitCheck.addItemStack(new ItemStack("Rootstock_Awakened_Supremium_"+part));
        check(!Grafts.awakened(suitCheck),"three pieces cannot trigger field growth");
        suitCheck.addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Greaves"));
        check(Grafts.awakened(suitCheck),"all four awakened pieces enable field growth");
        var store=world.getEntityStore().getStore();
        for(String id:List.of("Rootstock_Witherproof_Bricks","Rootstock_Witherproof_Glass","Rootstock_Witherproof_Block","Rootstock_Soulstone")){
            var type=com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(id);
            var hit=new com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent(world.getChunkStore(),null,
                    new org.joml.Vector3i(x,y,z),type,1,1);
            store.invoke(hit);
            check(hit.isCancelled()==id.startsWith("Rootstock_Witherproof_"),"world blast response "+id);
        }
        for(String key:List.of("Zinc","Brass","Steel","Starsteel","Prism","Phase_Crystal","Diamond","Iron"))
            if(!unavailableSeed("Plant_Seeds_Rootstock_"+key))
                check(recipe("Seeds","Plant_Seeds_Rootstock_"+key).inputs().size()==3,"seed registered for "+key);
        var loot=Souls.extraLoot(List.of(new ItemStack("Food_Beef_Raw"),new ItemStack("Food_Beef_Raw"),
            new ItemStack("Rootstock_Inferium_Essence"),new ItemStack("Rootstock_Soulium_Dagger"),
            new ItemStack("Rootstock_Soul_Jar")),3,new java.util.Random(4));
        check(loot.size()==1 && loot.getFirst().getItemId().equals("Food_Beef_Raw") && loot.getFirst().getQuantity()==2,
            "Looting rolls a material once, independently from Inferium, gear and soul jars");
        var sockets=tray();
        var returnTray=tray();
        var daggers=List.of("Rootstock_Soulium_Dagger","Rootstock_Passive_Soulium_Dagger",
            "Rootstock_Hostile_Soulium_Dagger","Rootstock_Creative_Soulium_Dagger");
        var gearIds=new java.util.ArrayList<>(daggers);
        for(var gear:Catalog.page("Gear")) gearIds.add(gear.output());
        gearIds.addAll(List.of("Weapon_Daggers_Thorium","Weapon_Sword_Iron","Tool_Hatchet_Iron","Rootstock_Diamond_Scythe"));
        for(var augment:Catalog.page("Augments")) {
            String key=augment.output().replaceFirst("^Rootstock_","").replaceFirst("_Augment$","");
            String family=key.replaceFirst("_(I|II|III|IV|V)$","");
            var slots=switch(family) {
                case "Nausea_Resistance","Night_Vision","Water_Breathing","Blindness_Resistance","Hunger_Resistance" -> List.of("Helm");
                case "Flight","Haste","Weakness_Resistance" -> List.of("Cuirass");
                case "Jump_Boost","Speed","Step_Assist","No_Fall_Damage","Slow_Falling","Slowness_Resistance" -> List.of("Greaves");
                case "Strength","Attack_AOE" -> List.of("Sword");
                case "Mining_AOE" -> List.of("Pickaxe","Axe","Shovel");
                case "Tilling_AOE" -> List.of("Hoe");
                case "Pathing_AOE" -> List.of("Shovel");
                default -> List.of("Helm","Cuirass","Gauntlets","Greaves");
            };
            var mismatch=new java.util.ArrayList<String>();
            for(String id:gearIds) {
                var current=new ItemStack(id);
                String part=Grafts.kind(current);
                boolean fit=slots.contains(part) && Catalog.TIERS.subList(augment.tier()-1,6).stream()
                    .anyMatch(tier->id.equals("Rootstock_"+tier+"_"+part));
                sockets.setItemStackForSlot(ZERO,current,false);
                sockets.setItemStackForSlot((short)1,new ItemStack(augment.output()),false);
                Grafts.tinker(sockets,returnTray,false);
                if((Grafts.rank(sockets.getItemStack(ZERO),family)>0)!=fit ||
                        count(sockets,augment.output())!=(fit?0:1)) mismatch.add(id);
            }
            check(mismatch.isEmpty(),key+" socket, tier and payment mismatches "+mismatch);
        }
        var worn=tray();
        worn.addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Cuirass")
                .withMetadata("RootstockSockets",Codec.STRING,"Luck_III,Health_Boost_II"));
        worn.addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Helm")
                .withMetadata("RootstockSockets",Codec.STRING,"Luck_I,Health_Boost_V"));
        check(Grafts.worn(worn,"Luck")==3 && Grafts.worn(worn,"Health_Boost")==5,"strongest equipped rank per family");
        check(Grafts.strengthDamage(1)==5 && Grafts.strengthDamage(2)==10 && Grafts.strengthDamage(3)==20,"Strength amplifier progression");
        var shield=new Absorption();
        shield.advance(1,3,false);
        check(shield.absorb(5)==0,"first Absorption grant");
        shield.advance(1500,0,false);
        var saved=Absorption.CODEC.decode(Absorption.CODEC.encode(shield,new ExtraInfo()),new ExtraInfo());
        saved.advance(8099,5,false);
        check(saved.absorb(57)==2 && saved.absorb(2)==2,"reloading preserves 55 shield and the timer despite changing armor");
        saved.advance(1,5,false);
        check(saved.absorb(101)==1,"Absorption V replenishes at 9600 ticks");
        for(String key:List.of("Soul_Siphoning","Mystical_Enlightenment")) {
            var mismatch=new java.util.ArrayList<String>();
            var scroll=new ItemStack("Rootstock_"+key+"_Scroll");
            for(String id:gearIds) {
                boolean eligible=key.equals("Soul_Siphoning")?daggers.contains(id):
                    Catalog.TIERS.stream().anyMatch(tier->java.util.Set.of("Rootstock_"+tier+"_Sword",
                        "Rootstock_"+tier+"_Axe","Rootstock_"+tier+"_Scythe").contains(id));
                sockets.setItemStackForSlot(ZERO,new ItemStack(id),false);
                sockets.setItemStackForSlot((short)1,scroll,false);
                Grafts.tinker(sockets,returnTray,false);
                if(Grafts.rank(sockets.getItemStack(ZERO),key)!=(eligible?1:0) ||
                    count(sockets,scroll.getItemId())!=(eligible?0:1)) mismatch.add(id);
            }
            check(mismatch.isEmpty(),key+" reference equipment restrictions, mismatches "+mismatch);
        }
        sockets.setItemStackForSlot(ZERO,new ItemStack("Rootstock_Passive_Soulium_Dagger"),false);
        sockets.setItemStackForSlot((short)1,new ItemStack("Rootstock_Soul_Siphoning_Scroll")
            .withMetadata("RootstockSpellLevel",Codec.INTEGER,5),false);
        Grafts.tinker(sockets,returnTray,false);
        var capture=tray();
        capture.addItemStack(new ItemStack("Rootstock_Soul_Jar"));
        var wrong=new ItemStack("Rootstock_Inferium_Sword")
            .withMetadata("RootstockEnchantments",Codec.STRING,"Soul_Siphoning=5");
        check(Souls.capture(capture,"Cow",wrong,null)==0 && Souls.capture(capture,"Cow",sockets.getItemStack(ZERO),null)==45,
            "an old sword cannot bypass dagger progression, matching dagger with Siphoning V stores 2.25 souls");
        var jars=tray();
        for(int i=0;i<2;i++) jars.addItemStack(new ItemStack("Rootstock_Soul_Jar"));
        var dagger=new ItemStack("Rootstock_Passive_Soulium_Dagger");
        for(int i=0;i<6;i++) com.hytaleinfinite.rootstock.Souls.capture(jars,"Cow",dagger,null);
        check(count(jars,"Rootstock_Cow_Soul_Jar")==1 && count(jars,"Rootstock_Soul_Jar")==1,"specialized dagger fills matching jar");
        check(com.hytaleinfinite.rootstock.Souls.capture(jars,"Pig",dagger,null)==0,"remaining charge belongs to same species");
        var iron=recipe("Seeds",IRON);
        var in=tray();
        var out=tray();
        fill(in,iron);
        in.removeItemStackFromSlot((short)1,1);
        check(Grafts.craft(in,out,iron,8,false,false)==0 && count(in,"Ingredient_Bar_Iron")==3,"short bill is atomic");
        in.addItemStack(new ItemStack("Ingredient_Bar_Iron"));
        check(Grafts.craft(in,out,iron,8,false,true)==1 && count(in,"Ingredient_Bar_Iron")==4,"preview leaves ingredients alone");
        var blocked=new SimpleItemContainer((short)1);
        blocked.addItemStack(new ItemStack("Ingredient_Stick"));
        check(Grafts.craft(in,blocked,iron,1,false,false)==0 && count(in,"Ingredient_Bar_Iron")==4,"blocked output retains input");
        fill(in,iron);
        check(Grafts.craft(in,out,iron,8,false,false)==2 && count(out,IRON)==2 && Containers.stacks(in).isEmpty(),"batch pays twice");
        var logs=tray();
        var woodland=recipe("Seeds","Plant_Seeds_Rootstock_Wood");
        fill(logs,woodland);
        logs.removeItemStackFromSlot((short)1,2);
        logs.addItemStack(new ItemStack("Wood_Ash_Trunk",2));
        check(Grafts.craft(logs,tray(),woodland,1,false,false)==1 && logs.isEmpty(),"wood seeds accept mixed logs");
        for(var combine:Catalog.page("Refine")) {
            if(!combine.masterOnly()) continue;
            var pile=tray();
            fill(pile,combine);
            var basic=new ItemStack("Rootstock_Infusion_Crystal");
            var master=new ItemStack("Rootstock_Master_Infusion_Crystal");
            pile.addItemStack(basic);
            check(Grafts.craft(pile,tray(),combine,1,false,false)==0 && pile.getItemStack((short)1).equals(basic),
                "ordinary crystal cannot combine "+combine.output());
            pile.addItemStack(master);
            check(Grafts.craft(pile,tray(),combine,1,false,false)==1 && count(pile,master.getItemId())==1 &&
                count(pile,basic.getItemId())==1,"only Master crystal combines "+combine.output()+" and stays in tray");
        }
        var refine=recipe("Refine","Rootstock_Prudentium_Essence");
        fill(in,refine);
        check(Grafts.craft(in,out,refine,1,false,false)==0,"refining needs its catalyst");
        in.addItemStack(new ItemStack("Rootstock_Infusion_Crystal").withDurability(1));
        check(Grafts.craft(in,out,refine,1,false,false)==1 && Containers.stacks(in).isEmpty(),"last crystal charge spent once");
        check(Catalog.page("Enchanter").stream().map(Catalog.Bill::output).filter(i->i.endsWith("_Scroll")).distinct().count()==43,
            "43 live scroll recipes, found "+Catalog.page("Enchanter").size());
        check(EssenceUse.transfer(0,1200,true)==-7 && EssenceUse.transfer(7,0,false)==7 &&
            EssenceUse.transfer(8,1199,false)==1 && EssenceUse.transfer(16,1198,false)==2 &&
            EssenceUse.transfer(0,0,false)==0,"capsule level boundaries, capacity and empty transfer");
        var enchanted=tray();
        enchanted.addItemStack(new ItemStack("Rootstock_Inferium_Pickaxe"));
        enchanted.addItemStack(new ItemStack("Rootstock_Fortune_Scroll",4));
        for(int i=0;i<4;i++) Grafts.tinker(enchanted,out,false);
        check(Grafts.rank(enchanted.getItemStack(ZERO),"Fortune")==3 && count(enchanted,"Rootstock_Fortune_Scroll")==1,
            "legacy untagged scrolls still add one rank each and retain the fourth at the cap");
        enchanted.setItemStackForSlot((short)1,new ItemStack("Rootstock_Silk_Touch_Scroll"),false);
        Grafts.tinker(enchanted,out,false);
        check(count(enchanted,"Rootstock_Silk_Touch_Scroll")==1,"incompatible enchantment remains in tray");
        enchanted.setItemStackForSlot((short)1,new ItemStack("Rootstock_Unbreaking_Scroll"),false);
        Grafts.tinker(enchanted,out,false);
        enchanted.addItemStack(new ItemStack("Rootstock_Prudentium_Essence",8));
        enchanted.addItemStack(new ItemStack("Rootstock_Prosperity_Ingot",2));
        enchanted.addItemStack(new ItemStack("Rootstock_Prosperity_Gemstone",2));
        var next=tray();
        check(Grafts.craft(enchanted,next,recipe("Gear","Rootstock_Prudentium_Pickaxe"),1,false,false)==1 &&
               Grafts.rank(next.getItemStack(ZERO),"Fortune")==3 && next.getItemStack(ZERO).getMaxDurability()==5600,
               "upgrade preserves enchantment ranks and durability bonus");
        var legacy=tray();
        legacy.addItemStack(new ItemStack("Rootstock_Inferium_Pickaxe").withMetadata("RootstockSockets",Codec.STRING,"Luck_I"));
        Grafts.tinker(legacy,returnTray,true);
        check(count(returnTray,"Rootstock_Luck_I_Augment")==1 && Grafts.rank(legacy.getItemStack(ZERO),"Luck")==0,"old tool Luck can be recovered");
        var gear=tray();
        gear.addItemStack(new ItemStack("Rootstock_Inferium_Helm"));
        gear.addItemStack(new ItemStack("Rootstock_Luck_I_Augment"));
        Grafts.tinker(gear,out,false);
        gear.addItemStack(new ItemStack("Rootstock_Prudentium_Essence",8));
        gear.addItemStack(new ItemStack("Rootstock_Prosperity_Ingot",2));
        gear.addItemStack(new ItemStack("Rootstock_Prosperity_Gemstone",2));
        var upgraded=tray();
        check(Grafts.craft(gear,upgraded,recipe("Gear","Rootstock_Prudentium_Helm"),1,false,false)==1 &&
            Grafts.rank(upgraded.getItemStack(ZERO),"Luck")==1,"paid tiers and sockets survive upgrade");
        Grafts.tinker(upgraded,out,true);
        check(count(out,"Rootstock_Luck_I_Augment")==1 && Grafts.rank(upgraded.getItemStack(ZERO),"Luck")==0,"socket recovered");
        var awaken=recipe("Gear","Rootstock_Awakened_Supremium_Sword");
        fill(in,awaken);
        check(Grafts.craft(in,out,awaken,1,false,false)==0 && Grafts.craft(in,out,awaken,1,true,false)==1 &&
              Containers.stacks(in).isEmpty(),"core required and all four elements consumed");
        var suit=new SimpleItemContainer((short)4);
        for(String slot:List.of("Head","Chest","Hands","Legs")) suit.addItemStack(new ItemStack("Armor_Thorium_"+slot));
        for(String part:List.of("Prosperity_Ingot","Prosperity_Gemstone","Inferium_Essence"))
            in.addItemStack(new ItemStack("Rootstock_"+part,part.endsWith("Essence")?31:8));
        check(Grafts.set(in,suit,1,false,false)==0 && count(in,"Rootstock_Inferium_Essence")==31,"no partial set payment");
        in.addItemStack(new ItemStack("Rootstock_Inferium_Essence"));
        check(Grafts.set(in,suit,1,false,false)==4 && Containers.stacks(in).isEmpty(),"all four armor slots upgraded");
    }

    private void fillLiquid(String empty,String liquid,String crop) {
        var unit=LiquidMeasure.fill(new ItemStack(empty),liquid);
        var bill=recipe("Produce",unit.result().getItemId());
        var in=tray();
        var out=tray();
        in.addItemStack(new ItemStack(empty));
        String essence="Rootstock_"+crop+"_Essence";
        in.addItemStack(new ItemStack(essence,3));
        check(Grafts.craft(in,out,bill,1,false,false)==0 && count(in,empty)==1 && count(in,essence)==3,
            "three "+crop+" essence cannot fill "+empty);
        in.addItemStack(new ItemStack(essence));
        int made=Grafts.craft(in,out,bill,8,false,false);
        var drain=LiquidMeasure.drain(out.getItemStack(ZERO));
        check(made==1 && in.isEmpty() && drain!=null && drain.amount()==FluidContainers.VOLUME &&
            drain.liquid().equals(liquid) && drain.result().getItemId().equals(empty),
            "one paid bucket of "+liquid+" in "+empty+" drains to the original container");
    }

    private void mechanicalHand() {
        int row=z+5;
        var fertilizer=new ItemStack("Rootstock_Mystical_Fertilizer");
        var essence=new ItemStack("Rootstock_Fertilized_Essence");
        var emptyCan=new ItemStack("Rootstock_Awakened_Supremium_Watering_Can");
        var source=new org.joml.Vector3i(x+21,y-1,z+4);
        var can=WateringCan.fill(world,source,emptyCan);
        var base=WateringCan.fill(world,source,new ItemStack("Rootstock_Watering_Can"));
        check(WateringCan.mode(can)==1 && WateringCan.mode(WateringCan.toggle(base))==1 &&
            WateringCan.mode(WateringCan.toggle(can))==2 && WateringCan.mode(WateringCan.toggle(WateringCan.toggle(can)))==1 &&
            Fluids.level(world,source.x,source.y,source.z)==8 && WateringCan.fill(world,new org.joml.Vector3i(x,y,z),emptyCan)==emptyCan,
            "fill once at water, manual base can, tiered auto mode, no fluid loss");
        var bill=recipe("Gear","Rootstock_Inferium_Watering_Can");
        var parts=tray();
        fill(parts,bill);
        for(short i=0;i<parts.getCapacity();i++) {
            var stack=parts.getItemStack(i);
            if(!ItemStack.isEmpty(stack) && stack.getItemId().equals(base.getItemId())) parts.setItemStackForSlot(i,base,false);
        }
        var improved=tray();
        check(Grafts.craft(parts,improved,bill,1,false,false)==1 && WateringCan.mode(improved.getItemStack(ZERO))==1,
             "upgrading a filled can preserves the water");
        var owner=java.util.UUID.randomUUID();
        var face=Direction.DOWN;
        var plant=Blocks.type(world,x,y,row);
        check(MachineUse.find(world,x,y,row,face,plant,emptyCan)==null,"mechanical hand declines an empty can");
        var watering=MachineUse.find(world,x,y,row,face,plant,can);
        var feeding=MachineUse.find(world,x,y,row,face,plant,essence);
        check(watering!=null && watering.offer().cost()==MachineUse.Cost.KEEP && feeding!=null &&
            feeding.offer().cost()==MachineUse.Cost.CONSUME && Blocks.type(world,x,y,row)==plant,
            "mechanical hand previews watering and fertilizer without spending");
        var neighbor=Blocks.type(world,x+1,y,row);
        int[] consulted={0};
        var protect=MachinePermissions.register(c->{
            if(c.world()==world && c.x()==x+1 && c.z()==row && owner.equals(c.builder())) {
                consulted[0]++;
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        try {
            check(watering!=null && watering.use(world,x,y,row,face,plant,owner) && consulted[0]==1 &&
                Blocks.type(world,x+1,y,row)==neighbor,"automatic watering checks each protected neighbor");
        } finally { protect.close(); }
        var again=MachineUse.find(world,x,y,row,face,Blocks.type(world,x,y,row),can);
        check(again!=null && !again.use(world,x,y,row,face,Blocks.type(world,x,y,row),owner),
              "repeated deployer spray on the same tick is throttled");
        var above=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+2,y+3,row);
        var edge=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+2,y-6,row);
        var beyond=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+3,y-7,row);
        check(above!=null && above.getWateredUntil()!=null && edge!=null && edge.getWateredUntil()!=null &&
              beyond!=null && beyond.getWateredUntil()==null,
              "deployer hydrates stacked rows at six blocks and stops at seven");
        var watered=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x,y-1,row);
        var dry=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+1,y-1,row);
        check(watered!=null && watered.getWateredUntil()!=null && dry!=null && dry.getWateredUntil()==null,
            "the deployer waters infused farmland and respects a protected bed");
        plant=Blocks.type(world,x,y,row);
        var finish=MachineUse.find(world,x,y,row,face,plant,fertilizer);
        check(finish!=null && finish.use(world,x,y,row,face,plant,owner) && "RipeMatched".equals(Blocks.state(world,x,y,row)),
            "hand uses a single fertilizer on a growing crop");
        check(feeding!=null && !feeding.use(world,x,y,row,face,plant,owner)
            && MachineUse.find(world,x,y,row,face,Blocks.type(world,x,y,row),fertilizer)==null,
            "a ripe crop rejects pending and fresh fertilizer strokes");
        var dispenser=tray();
        long dest=BlockPos.pack(x+1,y,row);
        dispenser.setItemStackForSlot(ZERO,essence.withQuantity(2),false);
        var denied=MachinePermissions.register(contact->contact.x()==x+1 && contact.z()==row?
            MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
        try {
            check(DispensedItems.use(world,dest,face,dispenser,ZERO)==DispensedItems.Result.BLOCKED &&
                dispenser.getItemStack(ZERO).getQuantity()==2 && Blocks.type(world,x+1,y,row)==neighbor,
                "dispenser cannot fertilize through a protection or spend the stack");
        } finally { denied.close(); }
        check(DispensedItems.apply(world,dest,face,dispenser,ZERO)==DispensedItems.Result.USED &&
              dispenser.getItemStack(ZERO).getQuantity()==1 && Blocks.state(world,x+1,y,row).matches("Stage[2-5]"),
              "a fertilizer at an occupied drop outlet feeds two to five stages for one essence");
        dispenser.setItemStackForSlot(ZERO,fertilizer.withQuantity(2),false);
        check(DispensedItems.use(world,dest,face,dispenser,ZERO)==DispensedItems.Result.USED &&
              "RipeMatched".equals(Blocks.state(world,x+1,y,row)) &&
              DispensedItems.use(world,dest,face,dispenser,ZERO)==DispensedItems.Result.BLOCKED &&
              dispenser.getItemStack(ZERO).getQuantity()==1,
              "dispenser Use ripens once and retains fertilizer on a ripe crop");
        dispenser.setItemStackForSlot(ZERO,can,false);
        check(DispensedItems.use(world,dest,face,dispenser,ZERO)==DispensedItems.Result.USED &&
              can.equals(dispenser.getItemStack(ZERO)) && dry.getWateredUntil()!=null &&
              DispensedItems.use(world,dest,face,dispenser,ZERO)==DispensedItems.Result.BLOCKED,
              "dispenser Use waters with a filled can, keeps it and respects the pulse rate");
    }

    private void veins() {
        var blocks=BlockType.getAssetMap();
        int rock=blocks.getIndex("Rock_Stone");
        var observed=new java.util.HashMap<String,java.util.IntSummaryStatistics>();
        int basalt=blocks.getIndex("Rock_Basalt");
        boolean repeat=true,band=true;
        for(int host:new int[]{rock,basalt}) for(int sx=-2;sx<3;sx++) for(int sy=0;sy<6;sy++) {
            var a=new BlockSection();
            var b=new BlockSection();
            for(int i=0;i<ChunkUtil.SIZE_BLOCKS;i++) { a.set(i,host,0,0); b.set(i,host,0,0); }
            int expected=Deposits.generate(42,sx,sy,8,a,null,null);
            repeat&=Deposits.generate(42,sx,sy,8,b,null,null)==expected;
            int seen=0;
            for(int i=0;i<ChunkUtil.SIZE_BLOCKS;i++) {
                repeat&=a.get(i)==b.get(i);
                if(a.get(i)==host) continue;
                seen++;
                int h=sy*ChunkUtil.SIZE+ChunkUtil.yFromIndex(i);
                var id=blocks.getAsset(a.get(i)).getId();
                observed.computeIfAbsent(id,key->new java.util.IntSummaryStatistics()).accept(h);
                band&=switch(id) {
                    case "Rootstock_Deepslate_Prosperity_Ore" -> host==rock && h>=4 && h<=63;
                    case "Rootstock_Deepslate_Inferium_Ore" -> host==rock && h>=32 && h<=63;
                    case "Rootstock_Prosperity_Ore" -> host==rock && h>=64 && h<=88;
                    case "Rootstock_Inferium_Ore" -> host==rock && h>=64 && h<=128;
                    case "Rootstock_Soulstone","Rootstock_Soulium_Ore" -> host==basalt && h>=0 && h<=128;
                    default -> false;
                };
            }
            repeat&=seen==expected;
        }
        check(repeat && observed.size()==6,"repeatable deposits across section boundaries and negative columns");
        check(band,"six ore forms respect native host rock and height ranges "+observed);
        long soulium=observed.getOrDefault("Rootstock_Soulium_Ore",new java.util.IntSummaryStatistics()).getCount();
        long stone=observed.getOrDefault("Rootstock_Soulstone",new java.util.IntSummaryStatistics()).getCount();
        check(soulium*100>3*(soulium+stone) && soulium*100<7*(soulium+stone),
            "volcanic Soulstone has the configured five percent Soulium, got "+soulium+" of "+(stone+soulium));
        var rng=new java.util.Random(75);
        for(String variant:List.of("Inferium","Prosperity","Soulium","Deepslate_Inferium","Deepslate_Prosperity")) {
            String id="Rootstock_"+variant+"_Ore";
            var sample=new java.util.IntSummaryStatistics();
            var experience=new java.util.IntSummaryStatistics();
            for(int i=0;i<160;i++) {
                sample.accept(com.hytaleinfinite.api.world.BlockBreaking.drops(blocks.getAsset(id),id).getFirst().getQuantity());
                experience.accept(Deposits.experience(id,rng));
            }
            boolean soul=variant.equals("Soulium");
            check(sample.getMin()==(variant.endsWith("Inferium")?2:1) && sample.getMax()==(soul?3:4) &&
                experience.getMin()==(soul?3:2) && experience.getMax()==(soul?7:5),
                "ore quantity and XP range for "+id+" "+sample.getMin()+".."+sample.getMax());
        }
        var fortune=new int[5];
        for(int i=0;i<10000;i++) fortune[Deposits.multiplier(3,rng)]++;
        check(fortune[0]==0 && fortune[1]>3700 && fortune[1]<4300 && fortune[4]>1800 && fortune[4]<2200,
            "Fortune III keeps the original roll twice in five and quadruples it once in five");
        var protectedCells=new BlockSection();
        var fluids=new FluidSection();
        for(int i=0;i<ChunkUtil.SIZE_BLOCKS;i++) {
            protectedCells.set(i,i%4==3?blocks.getIndex("Rock_Stone_Cobble"):rock,i%4==1?1:0,i%4==2?1:0);
            if(i%4==0) fluids.setFluid(i,1,(byte)1);
        }
        check(Deposits.generate(42,0,1,8,protectedCells,fluids,null)==0 &&
            Deposits.generate(42,0,6,8,protectedCells,null,null)==0,
            "no deposits in wet, rotated, filler, dressed or high cells");
    }

    private void areaMining(PretendPlayer visitor,Runnable finish) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte)1,actor,store);
        short slot=1;
        var hand=bar.getInventory();
        var point=new org.joml.Vector3i(x+23,y,z+17);
        visitor.stand(x+20.5,y,z+17.5);
        for(int i=-1;i<=2;i++) for(int k=0;k<=2;k++)
            test.place(point.x,point.y+k,point.z+i,"Rootstock_Soulstone",Direction.UP);
        var tool=new ItemStack("Rootstock_Imperium_Pickaxe")
            .withMetadata("RootstockSockets",Codec.STRING,"Mining_AOE_I")
            .withMetadata("RootstockEnchantments",Codec.STRING,"Silk_Touch=1");
        var pick=ToolAim.shift(ToolAim.shift(tool,true,false),false,false);
        hand.setItemStackForSlot(slot,pick,false);
        java.util.function.IntSupplier left=()->{
            int count=0;
            for(int i=0;i<=2;i++) for(int k=0;k<=2;k++)
                if(Blocks.type(world,point.x,point.y+k,point.z+i)!=BlockType.EMPTY) count++;
            return count;
        };
        Runnable click=()->ToolUse.activate(world,visitor.ref(),hand,slot,hand.getItemStack(slot),point,false,BlockFace.West);
        click.run();
        test.later(2,()->{
            double wear=pick.getDurability()-hand.getItemStack(slot).getDurability();
            check(left.getAsInt()==0 && wear==9,"Silk Touch breaks the shifted 3x3 together, remaining "+
                    left.getAsInt()+", wear "+wear);
            boolean intact=true;
            for(int k=0;k<=2;k++) intact&=Blocks.type(world,point.x,point.y+k,point.z-1).getId().equals("Rootstock_Soulstone");
            check(intact,"shifted area protects the excluded column");
            finish.run();
        });
    }
    private void handTools(PretendPlayer visitor,Runnable finish) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        short slot=bar.getActiveSlot();
        var hand=bar.getInventory();
        int bx=x+16,h=y+6,bz=z+19;
        visitor.stand(bx+.5,h+1,bz-2.5);
        for(boolean till:new boolean[]{true,false}) {
            var tool=new ItemStack(till?"Rootstock_Imperium_Hoe":"Rootstock_Imperium_Shovel")
                .withMetadata("RootstockSockets",Codec.STRING,till?"Tilling_AOE_I":"Pathing_AOE_I");
            hand.setItemStackForSlot(slot,tool,false);
            String target=till?"Soil_Dirt_Tilled":"Soil_Pathway";
            for(boolean crouch:new boolean[]{false,true}) {
                int px=bx+(crouch?2:-2),pz=bz+(till?-2:2);
                for(int i=-1;i<=1;i++) for(int k=-1;k<=1;k++)
                    test.place(px+i,h,pz+k,"Soil_Dirt",Direction.UP);
                ToolUse.activate(world,visitor.ref(),hand,slot,hand.getItemStack(slot),new Vector3i(px,h,pz),crouch,BlockFace.Up);
                int count=0;
                for(int i=-1;i<=1;i++) for(int k=-1;k<=1;k++)
                    if(Blocks.withoutState(Blocks.type(world,px+i,h,pz+k)).getId().equals(target)) count++;
                check(count==(crouch?9:1),target+" one action, crouch="+crouch+", changed "+count);
            }
        }
        // Two hits are needed for the first stone. Neighbours should remain untouched until then.
        var point=new Vector3i(bx,h+1,bz);
        var pick=new ItemStack("Rootstock_Inferium_Pickaxe").withMetadata("RootstockSockets",Codec.STRING,"Mining_AOE_I");
        hand.setItemStackForSlot(slot,pick,false);
        for(int a=-1;a<=1;a++) for(int b=-1;b<=1;b++)
            test.place(bx+a,h+1+b,bz,a==-1 && b==1?"Ore_Adamantite_Magma":a==1 && b==1?"Soil_Dirt":"Rock_Stone",Direction.UP);
        test.place(bx+2,h+1,bz,"Rock_Stone",Direction.UP);
        test.place(bx,h+1,bz+1,"Rock_Stone",Direction.UP);
        var side=new Vector3i(bx+1,h+1,bz);
        var hard=Blocks.type(world,bx-1,h+2,bz);
        var wrong=Blocks.type(world,bx+1,h+2,bz);
        var stone=Blocks.type(world,bx,h+1,bz);
        check(BlockBreaking.effective(hard,pick) && BlockBreaking.hardness(hard)>BlockBreaking.hardness(stone)+5 &&
            !BlockBreaking.effective(wrong,pick),"mining filter fixture hardness "+BlockBreaking.hardness(hard)+
            " over "+BlockBreaking.hardness(stone)+", ignored tool type "+wrong.getId());
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        head.setRotation(new Rotation3f());
        check(BlockBreaking.strike(world,point.x,point.y,point.z,pick,actor) &&
                Blocks.type(world,bx,h+1,bz)!=BlockType.EMPTY && Blocks.type(world,bx+1,h+1,bz)!=BlockType.EMPTY,
                "a non-breaking primary hit leaves the plane intact");
        check(BlockBreaking.strike(world,point.x,point.y,point.z,pick,actor),"second native mining strike");
        test.later(3,()->{
            check(Blocks.type(world,bx,h+1,bz)==BlockType.EMPTY && Blocks.type(world,side.x,side.y,side.z)==BlockType.EMPTY &&
                    Blocks.type(world,bx-1,h,bz)==BlockType.EMPTY,"the finishing primary strike breaks neighbours in one operation, "+
                    Blocks.type(world,bx,h+1,bz).getId()+" / "+Blocks.type(world,side.x,side.y,side.z).getId()+
                    " / "+Blocks.type(world,bx-1,h,bz).getId()+" wear="+(pick.getDurability()-hand.getItemStack(slot).getDurability()));
            check(Blocks.type(world,bx+2,h+1,bz)!=BlockType.EMPTY && Blocks.type(world,bx,h+1,bz+1)!=BlockType.EMPTY,
                    "secondary hits never fan out into the next plane or column");
            check(Blocks.type(world,bx-1,h+2,bz)==hard && Blocks.type(world,bx+1,h+2,bz)==wrong,
                    "too-hard and wrong-tool neighbours survive: "+Blocks.type(world,bx-1,h+2,bz).getId()+
                    " and "+Blocks.type(world,bx+1,h+2,bz).getId());
            var single=new ItemStack("Rootstock_Imperium_Pickaxe").withMetadata("RootstockSockets",Codec.STRING,"Mining_AOE_I");
            hand.setItemStackForSlot(slot,single,false);
            ToolUse.activate(world,visitor.ref(),hand,slot,single,new Vector3i(bx,h+1,bz+1),true,BlockFace.Up);
            check(Blocks.type(world,bx,h+1,bz+1)==BlockType.EMPTY &&
                single.getDurability()-hand.getItemStack(slot).getDurability()==1,"crouched mining performs a single strike, "+
                    Blocks.type(world,bx,h+1,bz+1).getId()+", wear="+(single.getDurability()-hand.getItemStack(slot).getDurability()));
            plantTools(visitor,finish);
        });
    }

    private void plantTools(PretendPlayer visitor,Runnable finish) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        short slot=bar.getActiveSlot();
        var hand=bar.getInventory();
        int bx=x+9,h=y+5,bz=z+19;
        visitor.stand(bx+.5,h,bz-2.5);
        var point=new Vector3i(bx,h,bz);
        var offsets=List.of(new Vector3i(0,0,0),new Vector3i(-3,-3,-3),new Vector3i(3,3,3),
            new Vector3i(0,3,0),new Vector3i(-2,0,0),new Vector3i(1,0,0),new Vector3i(-1,0,0),new Vector3i(3,-3,0));
        var plants=List.of("Plant_Fern","Plant_Leaves_Oak","Plant_Coral_Block_Blue","Plant_Grass_Arid",
            "Plant_Sapling_Oak",PLANT,"Plant_Flower_Bushy_Blue","Plant_Crop_Mushroom_Block");
        for(int i=0;i<plants.size();i++) {
            var p=new Vector3i(point).add(offsets.get(i));
            test.place(p.x,p.y-1,p.z,plants.get(i).startsWith("Plant_Crop")?"Rootstock_Prudentium_Farmland":"Soil_Dirt",Direction.UP);
            test.place(p.x,p.y,p.z,plants.get(i),Direction.UP);
        }
        test.place(bx+4,h-1,bz,"Soil_Dirt",Direction.UP);
        test.place(bx+4,h,bz,"Plant_Fern",Direction.UP);
        test.place(bx,h,bz+1,"Rock_Stone",Direction.UP);
        var sickle=new ItemStack("Rootstock_Diamond_Sickle");
        hand.setItemStackForSlot(slot,sickle,false);
        check("Hatchet_Attack".equals(sickle.getItem().getInteractions().get(InteractionType.Primary)) &&
            sickle.getItem().getTool()!=null,"basic sickle uses a native tool attack");
        var section=Blocks.sectionRef(world,bx,h,bz);
        BlockHarvestUtils.performBlockDamage(actor,actor,new Vector3i(point),sickle,sickle.getItem().getTool(),
                null,false,1f,0,false,section,store,world.getChunkStore().getStore());
        test.later(3,()->{
            var missed=new java.util.ArrayList<String>();
            for(int i=0;i<plants.size();i++) {
                var p=new Vector3i(point).add(offsets.get(i));
                if(Blocks.type(world,p.x,p.y,p.z)!=BlockType.EMPTY) missed.add(plants.get(i));
            }
            check(missed.isEmpty(),"diamond sickle clears all ages and elevations in a 7x7x7 cube, missed "+missed);
            check(Blocks.type(world,bx+4,h,bz).getId().equals("Plant_Fern") &&
                  Blocks.type(world,bx,h,bz+1).getId().equals("Rock_Stone"),"sickle excludes stone and plants beyond range");
            var scythe=new ItemStack("Rootstock_Wood_Scythe");
            hand.setItemStackForSlot(slot,scythe,false);
            check("Root_Weapon_Sword_Primary".equals(scythe.getItem().getInteractions().get(InteractionType.Primary)),
                    "basic scythe retains its attack");
            for(int i=-1;i<=1;i++) {
                test.place(bx+i,h+1,bz+2,"Rootstock_Prudentium_Farmland",Direction.UP);
                test.place(bx+i,h+2,bz+2,PLANT,Direction.UP);
            }
            test.later(3,()->{
                boolean ripe=Fields.advance(world,bx-1,h+2,bz+2,true) && Fields.advance(world,bx,h+2,bz+2,true);
                ToolUse.activate(world,visitor.ref(),hand,slot,scythe,new Vector3i(bx,h+2,bz+2),false,BlockFace.Up);
                boolean planted=true;
                for(int i=-1;i<=1;i++) {
                    var type=Blocks.type(world,bx+i,h+2,bz+2);
                    planted&=PLANT.equals(Blocks.withoutState(type).getId()) && !type.getGathering().isHarvestable();
                }
                check(ripe && planted && scythe.getDurability()-hand.getItemStack(slot).getDurability()==2,
                        "one scythe action regrows two ripe crops and leaves the young one alone, ripe="+ripe+
                        ", planted="+planted+", state="+Blocks.state(world,bx,h+2,bz+2)+", wear="+(scythe.getDurability()-hand.getItemStack(slot).getDurability()));
                var used=hand.getItemStack(slot);
                ToolUse.activate(world,visitor.ref(),hand,slot,used,new Vector3i(bx,h+2,bz+2),true,BlockFace.Up);
                check(used.equals(hand.getItemStack(slot)) && Fields.advance(world,bx,h+2,bz+2,false),
                      "no repeat harvest before regrowth and the cut plant can grow again");
                scytheSweep(visitor,()->automatedGear(visitor,finish));
            });
        });
    }

    private void scytheSweep(PretendPlayer visitor,Runnable finish) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        int bx=x+18,h=y+11,bz=z+20;
        for(int dx=-2;dx<=4;dx++) for(int dz=-2;dz<=2;dz++) test.place(bx+dx,h-1,bz+dz,"Rock_Stone",Direction.UP);
        var birds=new java.util.ArrayList<Ref<EntityStore>>();
        for(double dx:new double[]{0,1.35,2.8}) {
            var bird=NPCPlugin.get().spawnNPC(store,"Chicken",null,new Vector3d(bx+.5+dx,h+.01,bz+.5),new Rotation3f());
            if(bird!=null) birds.add(bird.first());
        }
        check(birds.size()==3,"spawn one scythe target and two bystanders");
        if(birds.size()!=3) { finish.run(); return; }
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(),new ItemStack("Rootstock_Diamond_Scythe"),false);
        test.later(3,()->{
            visitor.stand(bx+.5,h,bz-1.5);
            var near=store.getComponent(birds.get(1),EntityStatMap.getComponentType());
            var far=store.getComponent(birds.get(2),EntityStatMap.getComponentType());
            int hp=DefaultEntityStatTypes.getHealth();
            float before=near.get(hp).get(),outside=far.get(hp).get();
            var cause=DamageCause.getAssetMap().getAsset("Physical");
            // A second hit in the same swing is not another fully recovered attack.
            for(int i=0;i<2;i++) DamageSystems.executeDamage(birds.getFirst(),store,new Damage(new Damage.EntitySource(actor),cause,3));
            test.later(3,()->{
                float lost=before-near.get(hp).get();
                check(Math.abs(lost-3*.67f)<.01,"fully charged basic scythe hits a neighbour once at 67%, lost "+lost);
                check(far.get(hp).get()==outside,"no recursive sweep into a second neighbour beyond the target box");
                for(var bird:birds) if(bird.isValid()) store.removeEntity(bird,RemoveReason.REMOVE);
                finish.run();
            });
        });
    }

    private void automatedGear(PretendPlayer visitor,Runnable finish) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        var worn=store.getComponent(actor,InventoryComponent.Armor.getComponentType()).getInventory();
        var helm=new ItemStack("Rootstock_Supremium_Helm").withMetadata("RootstockSockets",Codec.STRING,"Health_Boost_V");
        worn.setItemStackForSlot(ZERO,helm,false);
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var pick=new ItemStack("Tool_Pickaxe_Thorium").withMetadata("RootstockEnchantments",Codec.STRING,"Fortune=3");
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(),pick,false);
        int bx=x+7,h=y+9,bz=z+8;
        visitor.stand(bx+.5,h,bz-3.5);
        test.place(bx,h,bz,"Ore_Iron_Stone",Direction.UP);
        var event=new com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent(world.getChunkStore(),pick,
            new Vector3i(bx,h,bz),Blocks.type(world,bx,h,bz));
        store.invoke(actor,event);
        check(event.isCancelled(),"native Fortune III ore routed through the same single drop roll as deposits");
        test.place(bx+2,h,bz,"Rootstock_Grafting_Bench",Direction.UP);
        test.later(Math.max(6,world.getTps()/3),()->{
            check(Blocks.type(world,bx,h,bz)==BlockType.EMPTY,"native Fortune finishes the ore break");
            var stats=store.getComponent(actor,EntityStatMap.getComponentType());
            var boost=stats.getModifier(DefaultEntityStatTypes.getHealth(),"Rootstock_Health");
            check(boost instanceof com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier health &&
                  health.getAmount()==100,"Health Boost V grants 100 bonus maximum health to the wearer");
            worn.removeItemStackFromSlot(ZERO);
            var station=GraftStation.at(world,bx+2,h,bz);
            var plan=recipe("Gear","Rootstock_Supremium_Watering_Can");
            var port=station.port(Direction.UP);
            var fertilizer=new ItemStack("Rootstock_Mystical_Fertilizer");
            check(station.select(plan) && port.insert(new ItemStack("Rootstock_Prosperity_Gemstone"),true)==0 &&
                port.insert(new ItemStack("Rootstock_Tertium_Watering_Can"),false)==1 &&
                port.insert(new ItemStack("Rootstock_Prosperity_Ingot",8),false)==8 &&
                port.insert(fertilizer.withQuantity(7),false)==7 &&
                port.insert(new ItemStack("Rootstock_Imperium_Essence",8),false)==8 &&
                port.insert(new ItemStack("Rootstock_Supremium_Essence",8),false)==8,"locked watering can accepts a paid tier and no gems");
            test.later(8,()->{
                check(station.outputs().isEmpty() && count(station.inputs(),fertilizer.getItemId())==7,
                    "automatic skipped upgrade waits for the last fertilizer without spending");
                port.insert(fertilizer,false);
                test.when(()->!station.outputs().isEmpty(),world.getTps(),()->{
                    check(count(station.outputs(),plan.output())==1 && station.inputs().isEmpty(),
                          "automatic watering can pays for exactly two gained tiers");
                    finish.run();
                });
            });
        });
    }

    private void autoWater(PretendPlayer visitor,Runnable finish) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        visitor.stand(x+20.5,y,z+14.5);
        store.getComponent(actor,HeadRotation.getComponentType()).setRotation(new Rotation3f());
        var view=TargetUtil.getLook(actor,store);
        var aimed=new Vector3d(view.getPosition()).fma(3,view.getDirection());
        int px=(int)Math.floor(aimed.x),py=(int)Math.floor(aimed.y),pz=(int)Math.floor(aimed.z);
        for(int offset:new int[]{0,6,7}) {
            test.place(px-offset,py-1,pz,"Soil_Dirt",Direction.UP);
            test.place(px-offset,py,pz,offset==0?"Soil_Dirt_Tilled":"Rootstock_Prudentium_Farmland",Direction.UP);
        }
        var hotbar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte)0,actor,store);
        var water=new org.joml.Vector3i(x+26,y,z+14);
        Fluids.set(world,water.x,water.y,water.z,"Water_Source",8);
        var can=WateringCan.fill(world,water,new ItemStack("Rootstock_Awakened_Supremium_Watering_Can"));
        hotbar.getInventory().setItemStackForSlot(ZERO,WateringCan.toggle(can),false);
        java.util.function.BooleanSupplier wet=()->{
            var soil=BlockEntities.get(TilledSoilBlock.getComponentType(),world,px,py,pz);
            return soil!=null && soil.getWateredUntil()!=null;
        };
        test.when(wet,world.getTps()*3,()->{
            var soil=BlockEntities.get(TilledSoilBlock.getComponentType(),world,px,py,pz);
            check(wet.getAsBoolean(),"selected automatic can waters the aimed bed");
            var edge=BlockEntities.get(TilledSoilBlock.getComponentType(),world,px-6,py,pz);
            var outside=BlockEntities.get(TilledSoilBlock.getComponentType(),world,px-7,py,pz);
            check(edge!=null && edge.getWateredUntil()!=null && outside!=null && outside.getWateredUntil()==null,
                "Awakened watering reaches six blocks out and stops before seven");
            hotbar.setActiveSlot((byte)1,actor,store);
            if(soil!=null) soil.setWateredUntil(null);
            test.later(world.getTps(),()->{
                check(!wet.getAsBoolean(),"putting the can away stops automatic watering");
                areaMining(visitor,()->handTools(visitor,finish));
            });
        });
    }
    private void visit(Runnable finish) {
        var visitor=new PretendPlayer(287);
        visitor.join();
        test.when(visitor::hasJoined,40*world.getTps(),()->{
            if(!visitor.hasJoined()) {
                check(false,"test player can enter the farm");
                finish.run();
                return;
            }
            visitor.keepUp(true);
            test.place(x+7,y,z+3,"Rootstock_Enchanter",Direction.UP);
            test.later(15,()->{
                var actor=visitor.ref().getReference();
                var store=actor.getStore();
                visitor.stand(x+7.5,y,z+1.5);
                var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType()).getInventory();
                bar.setItemStackForSlot(ZERO,new ItemStack("Rootstock_Experience_Capsule"),false);
                boolean[] launched={false};
                store.forEachChunk(PlayerRef.getComponentType(),(chunk,buffer)->{
                    for(int i=0;i<chunk.size();i++) if(actor.equals(chunk.getReferenceTo(i)))
                        launched[0]=ExperienceBottle.launch(actor,buffer,new Vector3d(x+7.5,y+1.5,z+1.5),new Vector3d(1,-1,0));
                });
                check(launched[0],"launch native XP projectile at the test plot");
                test.when(()->EssenceUse.capsule(bar.getItemStack(ZERO))>0,world.getTps()*5,()->{
                    int total=EssenceUse.capsule(bar.getItemStack(ZERO));
                    check(total>=3 && total<=11,"one bottle impact puts 3 to 11 XP in the capsule, got "+total);
                    var station=GraftStation.at(world,x+7,y,z+3);
                    var fortune=recipe("Enchanter","Rootstock_Fortune_Scroll");
                    station.select(fortune);
                    station.module().addItemStack(new ItemStack("Tool_Pickaxe_Iron").withDurability(17));
                    bar.addItemStack(new ItemStack("Ingredient_Bar_Gold",36));
                    for(int i=0;i<192;i++) bar.addItemStack(new ItemStack("Rootstock_Experience_Essence"));
                    visitor.open(Workbench.open(visitor.ref(),BlockModule.getBlockEntity(world,x+7,y,z+3)));
                    test.later(5,()->visitor.click("Tier"));
                    test.later(10,()->visitor.click("Tier"));
                    test.later(15,()->{
                        check("Level 3".equals(visitor.text("TierText")) && "Enchant".equals(visitor.text("OneText")),
                            "player selects Fortune III through the Enchanter page, "+visitor.text("TierText"));
                        visitor.click("One");
                    });
                    test.later(20,()->{
                        var result=station.outputs().getItemStack(ZERO);
                        check(Grafts.rank(result,"Fortune")==3 && result.getDurability()==17 && station.module().isEmpty() &&
                            Containers.stacks(bar).stream().noneMatch(s->fortune.inputs().containsKey(s.getItemId())),
                            "Enchanter button preserves pick wear and takes the exact level III payment");
                        check(EssenceUse.capsule(bar.getItemStack(ZERO))==total,"bottle cannot pay twice");
                        visitor.click("Next");
                        test.later(4,()->{
                            check(visitor.text("Page").contains("2 of 2") && !visitor.text("Choice").contains("Fortune") &&
                                "Level 1".equals(visitor.text("TierText")),"changing recipe pages clears the previous spell and level");
                            visitor.dismiss();
                            test.later(4,()->autoWater(visitor,finish));
                        });
                    });
                });
            });
        });
    }

    // One actual field of machines with just enough energy for a single cycle each.
    // Durations are the reference tick counts, including truncation before the final step.
    private static final String[] LINES={"Furnace","Seed_Reprocessor","Ore_Infuser","Soul_Extractor"};
    private void cycles(Runnable finish) {
        int h=y+2,b=z+7;
        test.place(x+8,h,b+1,"Rootstock_Furnace",Direction.UP);
        for(int row=0;row<LINES.length;row++) for(int tier=0;tier<=6;tier++)
            test.place(x+tier,h,b+row,"Rootstock_"+LINES[row],Direction.UP);
        for(int i=0;i<3;i++) test.place(x+8+i,h,b,"Rootstock_Seed_Reprocessor",Direction.UP);
        test.later(4,()->{
            // Hytale's 14-second iron smelt at 62.5% duration needs 175 paid steps.
            // Supply two ores to detect both early and late completion.
            var nativeSmelt=GraftStation.at(world,x+8,h,b+1);
            nativeSmelt.module().addItemStack(new ItemStack("Rootstock_Prudentium_Upgrade"));
            var battery=EnergyLookup.find(world,x+8,h,b+1,null);
            check(nativeSmelt.port(Direction.UP).insert(new ItemStack("Ore_Iron",2),false)==2 &&
                battery.insert(175*80,false)==175*80,"native timed smelting setup");
            int[] normal={200,166,125,80,25,5,1};
            int[] shortCycle={100,83,62,40,12,2,1};
            int[] price={20,40,80,120,320,960,1920};
            for(int row=0;row<LINES.length;row++) for(int tier=0;tier<=6;tier++) {
                var device=GraftStation.at(world,x+tier,h,b+row);
                if(tier>0) device.module().addItemStack(new ItemStack("Rootstock_"+Catalog.TIERS.get(tier-1)+"_Upgrade"));
                var top=device.port(Direction.UP);
                var side=device.port(Direction.EAST);
                boolean accepted=switch(row) {
                    case 0 -> top.insert(new ItemStack("Rootstock_Soulstone_Cobble"),false)==1;
                    case 1 -> top.insert(new ItemStack(IRON),false)==1;
                    case 2 -> top.insert(new ItemStack("Rock_Basalt"),false)==1 &&
                        side.insert(new ItemStack("Rootstock_Iron_Essence",4),false)==4;
                    default -> side.insert(new ItemStack("Rootstock_Soul_Jar"),false)==1 &&
                        top.insert(new ItemStack("Food_Beef_Raw"),false)==1;
                };
                int budget=price[tier]*(row==3?2*shortCycle[tier]:normal[tier]);
                long paid=EnergyLookup.find(world,x+tier,h,b+row,null).insert(budget,false);
                check(accepted && paid==budget,LINES[row]+" tier "+tier+" fills through its own ports");
            }
            for(int i=0;i<3;i++) {
                GraftStation.at(world,x+8+i,h,b).inputs().addItemStack(new ItemStack(IRON));
                EnergyLookup.find(world,x+8+i,h,b,null).insert(60,false);
            }
            test.later(world.getTps(),()->{
                for(int i=0;i<3;i++) {
                    var device=GraftStation.at(world,x+8+i,h,b);
                    check(device.workTicks()==3,"starved reprocessor "+i+" holds three paid ticks");
                    if(i<2) device.inputs().removeItemStackFromSlot(ZERO);
                    else device.module().addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Upgrade"));
                }
                EnergyLookup.find(world,x+9,h,b,null).insert(20,false);
                EnergyLookup.find(world,x+10,h,b,null).insert(1920,false);
            });
            test.later(2*world.getTps(),()->{
                var empty=GraftStation.at(world,x+8,h,b);
                check(empty.workTicks()==3,"removing feed while unpowered does not discard paid work");
                empty.inputs().addItemStack(new ItemStack(IRON));
                EnergyLookup.find(world,x+8,h,b,null).insert(3940,false);
                check(GraftStation.at(world,x+9,h,b).workTicks()==0 && EnergyLookup.find(world,x+9,h,b,null).getAmount()==20,
                    "powered empty feed clears the timer without spending energy");
                check(count(GraftStation.at(world,x+10,h,b).outputs(),"Rootstock_Iron_Essence")==2 &&
                    EnergyLookup.find(world,x+10,h,b,null).getAmount()==0,
                    "mid-cycle upgrade still pays its finishing step");
            });
            test.later(13*world.getTps(),()->{
                check(nativeSmelt.workTicks()==0 && battery.getAmount()==0 &&
                      count(nativeSmelt.outputs(),"Ingredient_Bar_Iron")==1 && count(nativeSmelt.inputs(),"Ore_Iron")==1,
                      "native iron smelt at Prudentium takes 175 steps, got "+nativeSmelt.workTicks()+" pending, "+battery.getAmount()+" E");
                String[] result={"Rootstock_Soulstone","Rootstock_Iron_Essence","Ore_Iron_Basalt","Rootstock_Cow_Soul_Jar"};
                for(int row=0;row<LINES.length;row++) for(int tier=0;tier<=6;tier++) {
                    var device=GraftStation.at(world,x+tier,h,b+row);
                    var energy=EnergyLookup.find(world,x+tier,h,b+row,null);
                    boolean complete=device.workTicks()==0 && energy.getAmount()==0 &&
                        energy.getCapacity()==80000L*(1+tier);
                    if(row==3) {
                        // A partial jar must be removable but not available to item pipes.
                        complete&=device.port(Direction.DOWN).extract(1,it->true,true)==null &&
                            count(device.inputs(),"Food_Beef_Raw")==0 && count(device.inputs(),"Rootstock_Soul_Jar")==1;
                        device.inputs().addItemStack(new ItemStack("Food_Beef_Raw",15));
                        var beef=recipe("Soul_Extractor","Rootstock_Cow_Soul_Jar");
                        for(int n=1;n<=15;n++) complete&=Souls.extract(device,beef,false);
                    }
                    check(complete && device.inputs().isEmpty() && count(device.outputs(),result[row])==(row==1?2:1),
                        LINES[row]+" tier "+tier+" settles exactly once, remaining "+energy.getAmount()+
                        " progress "+device.workTicks()+" status "+device.status());
                }
                check(count(GraftStation.at(world,x+8,h,b).outputs(),"Rootstock_Iron_Essence")==2 &&
                    EnergyLookup.find(world,x+8,h,b,null).getAmount()==0,"restored power completes the remaining 197 ticks");
                finish.run();
            });
        });
    }

    private void spawnCow(Runnable finish) {
        var config=world.getWorldConfig();
        boolean before=config.isSpawningNPC();
        var energy=EnergyLookup.find(world,x+10,y,z,null);
        config.setSpawningNPC(true);
        energy.insert(1920,false);
        test.later(10,()->{
            config.setSpawningNPC(before);
            var cowPen=GraftStation.at(world,x+10,y,z);
            var low=new org.joml.Vector3d(x+5,y-1,z-5);
            var high=new org.joml.Vector3d(x+16,y+4,z+6);
            int cows=0;
            for(var ref:com.hytaleinfinite.api.entity.Creatures.touching(world,low,high)) {
                var npc=ref.getStore().getComponent(ref,com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType());
                if(npc!=null && "Cow".equals(npc.getRoleName())) cows++;
            }
            check(cows==1 && cowPen.inputs().isEmpty() && energy.getAmount()==0,
                "one paid cycle summons one cow, "+cows+" in range, "+cowPen.status());
            finish.run();
        });
    }

    private void frost() {
        var owner=java.util.UUID.randomUUID();
        for(int n=17;n<=25;n++) check(Fluids.set(world,x+n,y-1,z+4,"Water_Source",8),"water source "+n);
        test.place(x+18,y,z+4,"Rock_Stone",Direction.UP);
        var denial=MachinePermissions.register(c -> c.world()==world && c.x()==x+23 && c.kind()==MachinePermissions.Kind.PLACE
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            Frost.walk(world,owner,x+21,y,z+4,1,false);
            check(ice(21) && ice(24) && !ice(25),"Frost Walker I covers three blocks");
            Frost.walk(world,owner,x+21,y,z+4,2,false);
            check(ice(25) && !ice(23) && Blocks.type(world,x+18,y,z+4).getId().equals("Rock_Stone"),
                "Frost Walker II covers four, preserves occupied and denied cells");
            Frost.walk(world,owner,x+21,y,z+4,2,true);
            check(!ice(21) && ice(24) && Fluids.level(world,x+21,y-1,z+4)==8,"crouch opens a dive hole with intact water");
            Fluids.set(world,x+24,y-1,z+4,null,0);
        } finally { denial.close(); }
    }
    private boolean ice(int dx) { return Frost.ICE.equals(Blocks.type(world,x+dx,y,z+4).getId()); }

    private void garden(boolean resume) {
        int a=x+6,h=y-6,b=z+21;
        var soil=TilledSoilBlock.getComponentType();
        if(resume) {
            var bed=BlockEntities.get(soil,world,a,h,b);
            check(bed!=null && bed.hasExternalWater() && GrowingConditions.moisture(world,a,h,b)==5,
                "five moisture levels survive restart, level "+GrowingConditions.moisture(world,a,h,b)+
                " external "+(bed!=null && bed.hasExternalWater())+" state "+Blocks.state(world,a,h,b));
            int score=GrowingConditions.growthDenominator(world,a,h+1,b);
            check(score==6,"the irrigated diagonal field retains its one-in-six growth rate after reload, got "+score);
            return;
        }
        var store=world.getEntityStore().getStore();
        var climate=store.getResource(com.hypixel.hytale.builtin.weather.resources.WeatherResource.getResourceType());
        int forced=climate.getForcedWeatherIndex();
        String before=forced==0?null:com.hypixel.hytale.server.core.asset.type.weather.config.Weather.getAssetMap().getAsset(forced).getId();
        var clock=store.getResource(com.hypixel.hytale.server.core.modules.time.WorldTimeResource.getResourceType());
        var original=clock.getGameTime();
        try {
            climate.setForcedWeather("Zone2_Sand_Storm");
            check(!GrowingConditions.irrigated(world,a,h,b),"sand storms leave a dry bed dry");
            var bed=BlockEntities.get(soil,world,a,h,b);
            check(bed!=null && GrowingConditions.growthDenominator(world,a,h+1,b)==13,"isolated dry plant grows on one in thirteen checks");
            test.place(a,h+3,b,"Rock_Stone",Direction.UP);
            climate.setForcedWeather("Zone1_Rain");
            check(!GrowingConditions.irrigated(world,a,h,b),"a roof shields the plant from rain");
            test.place(a,h+3,b,"air",Direction.UP);
            check(GrowingConditions.irrigated(world,a,h,b),"rain reaches a planted bed");
            GrowingConditions.soilTick(world,a,h,b);
            check(bed.hasExternalWater() && GrowingConditions.moisture(world,a,h,b)==7,"rain charges all seven moisture levels");
            climate.setForcedWeather("Zone3_Snow_Storm");
            for(int i=6;i>=0;i--) {
                GrowingConditions.soilTick(world,a,h,b);
                check(GrowingConditions.moisture(world,a,h,b)==i && bed.hasExternalWater()==(i>0),
                    "dry soil loses one moisture level, now "+i);
            }
            boolean water=Fluids.set(world,a+4,h-1,b+4,"Water_Source",8) &&
                Fluids.set(world,a+5,h,b+4,"Water_Source",8);
            check(water && !GrowingConditions.irrigated(world,a,h,b),"water below or five blocks away is out of reach");
            check(Fluids.set(world,a+4,h+1,b+4,"Water",3) && GrowingConditions.irrigated(world,a,h,b),
                "flowing water one block up reaches four diagonally");
            check(Fluids.set(world,a+4,h+1,b+4,null,0) && Fluids.set(world,a+4,h,b+4,"Water_Source",8)
                && GrowingConditions.irrigated(world,a,h,b),"a same-height water source reaches four diagonally");
            GrowingConditions.soilTick(world,a,h,b);
            check(GrowingConditions.growthDenominator(world,a,h+1,b)==7,"one hydrated square has a one in seven growth chance");
            bed.setExternalWater(false);
            check(GrowingConditions.growthDenominator(world,a,h+1,b)==7,
                "stored moisture counts even before the native water flag refreshes");
            GrowingConditions.soilTick(world,a,h,b);
            check(bed.hasExternalWater(),"irrigation restores a cleared flag even at full moisture");
            check(Fluids.set(world,a+4,h,b+4,null,0),"remove test water");
            for(int i=0;i<2;i++) GrowingConditions.soilTick(world,a,h,b);
            var held=tray();
            held.addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Essence"));
            check(Fields.convert(world,a,h,b,held,ZERO,held.getItemStack(ZERO)) && GrowingConditions.moisture(world,a,h,b)==5,
                "five levels carried into upgraded soil");
            // Hydrate all eight neighbors using permanent moisture levels, independent of
            // how much in-game time elapses during the two server boots.
            check(Fluids.set(world,a+2,h,b,"Water_Source",8),
                "set the neighboring irrigation source");
            for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) if(dx!=0 || dz!=0) {
                test.place(a+dx,h,b+dz,"Rootstock_Prudentium_Farmland",Direction.UP);
                GrowingConditions.soilTick(world,a+dx,h,b+dz);
            }
            check(Fluids.set(world,a+2,h,b,null,0),"remove the neighboring irrigation source");
            test.place(a+1,h+1,b,PLANT,Direction.UP);
            test.place(a-1,h+1,b,PLANT,Direction.UP);
            test.place(a+1,h+1,b+1,"Plant_Crop_Rootstock_Inferium_Block",Direction.UP);
            check(GrowingConditions.growthDenominator(world,a,h+1,b)==3,"a watered row beside a different species grows one in three");
            test.place(a,h+1,b-1,PLANT,Direction.UP);
            check(GrowingConditions.growthDenominator(world,a,h+1,b)==6,"identical species across both axes halve the growth score");
            test.place(a,h+1,b-1,"air",Direction.UP);
            test.place(a-1,h+1,b+1,PLANT,Direction.UP);
            check(GrowingConditions.growthDenominator(world,a,h+1,b)==6,"a single identical diagonal halves the growth score");
            clock.setDayTime(.5,world,store);
            check(GrowingConditions.lit(world,a,h+1,b),"a midday field has enough light, sun "+clock.getSunlightFactor());
            check(GrowingConditions.lit(0,0,9) && !GrowingConditions.lit(15,0,8) && !GrowingConditions.lit(8,1,8)
                && GrowingConditions.lit(15,.6,0) && !GrowingConditions.lit(15,.59,0),
                "a lamp lights an underground crop at nine and dim light sources do not add together");
            clock.setDayTime(0,world,store);
            check(!GrowingConditions.lit(world,a,h+1,b),"a midnight field without artificial light rests, sun "+clock.getSunlightFactor());
            var gate=com.hytaleinfinite.api.world.CropGrowth.register(List.of("Plant_Crop_Wheat_Block"),(w,l,m,n,c)->null);
            try {
                check(com.hytaleinfinite.api.world.CropGrowth.stageSet(world,a,h+1,b,"Plant_Crop_Wheat_Block","Default")==null &&
                    "Matched".equals(com.hytaleinfinite.api.world.CropGrowth.stageSet(world,a,h+1,b,PLANT,"Default")),
                    "external machines consult the correct crop and live tier before advancing");
            } finally { gate.run(); }
        } finally {
            climate.setForcedWeather(before);
            clock.setGameTime(original,world,store);
        }
    }
    void run(boolean resume,Runnable finish) {
        if(resume) {
            garden(true);
            var bench=GraftStation.at(world,x,y,z);
            check(bench!=null && count(bench.outputs(),IRON)==1,"seed survives reload");
            var carried=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+22,y-1,z);
            check(carried!=null && carried.isFertilized() && carried.getWateredUntil()!=null &&
                "Fertilized_Watered".equals(Blocks.state(world,x+22,y-1,z)),
                "a converted empty bed keeps its water, fertilizer and surface across restart");
            var enchanter=GraftStation.at(world,x+20,y,z);
            check(enchanter!=null && fixedFortuneOne(enchanter.outputs().getItemStack(ZERO)),
                "the stored level I scroll still rejects a duplicate after reload");
            check(EnergyLookup.find(world,x+2,y,z,null).getAmount()==1234,"energy survives reload");
            check(PLANT.equals(Blocks.withoutState(Blocks.type(world,x+4,y,z)).getId()),"plant survives reload");
            var kiln=GraftStation.at(world,x+8,y,z);
            var stored=EnergyLookup.find(world,x+8,y,z,null);
            check(kiln.remainingFuel()>0 && kiln.remainingFuel()+stored.getAmount()==32000,"stored energy and partial fuel survive reload");
            check(EnergyLookup.find(world,x+2,y,z,null).getCapacity()==560000,"upgraded capacity survives reload");
            test.when(()->!ice(25),world.getTps()*7,()->{
                check(!ice(25) && Fluids.level(world,x+25,y-1,z+4)==8,"frost melts across restart, keeping its water source");
                test.when(()->Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+18,y,z)),24*world.getTps(),()->{
                    var deck=ItemLookup.find(world,x+18,y,z,Direction.DOWN);
                    var signal=com.hytaleinfinite.api.signal.SignalOutputs.source(Blocks.type(world,x+18,y,z));
                    var stopped=signal.sample(world,x+18,y,z);
                    var disc=new ItemStack("Rootstock_Gecko_Record");
                    check(stopped.level()==0 && stopped.comparator()==12 && disc.equals(deck.extract(1,s->true,true)) &&
                        disc.equals(deck.extract(1,s->true,false)) && deck.extract(1,s->true,false)==null &&
                        signal.sample(world,x+18,y,z).comparator()==0,"record survives reload, stops and ejects exactly once");
                    visit(finish);
                });
            });
            return;
        }
        costs();
        enchanter();
        veins();
        for(String empty:List.of(FluidContainers.EMPTY,LiquidMeasure.BUCKET)) {
            fillLiquid(empty,"Water","Water");
            fillLiquid(empty,"Milk","Cow");
        }
        fillLiquid(FluidContainers.EMPTY,"Lava","Fire");
        check(Catalog.page("Furnace").size()>18,"loaded native furnace recipes, "+Catalog.page("Furnace").size()+" total");
        check(Catalog.page("Furnace").stream().anyMatch(b -> b.output().equals("Ingredient_Bar_Iron") &&
            b.inputs().equals(java.util.Map.of("Ore_Iron",1)) && b.cookTicks()==280) &&
            Catalog.page("Furnace").stream().anyMatch(b -> b.output().equals("Rock_Basalt") &&
            b.inputs().equals(java.util.Map.of("Rock_Basalt_Cobble",2)) && b.cookTicks()==200),
            "native smelts use positive cook time or the 200 tick default");
        var bottles=Catalog.page("Furnace").stream().filter(b->"Potion_Empty".equals(b.output()) && b.count()==1).toList();
        check(bottles.size()>1 && bottles.stream().anyMatch(b->b.inputs().equals(java.util.Map.of("Soil_Sand",1))),
            "native sand family supplies "+bottles.size()+" bottle recipes");
        check(Catalog.page("Furnace").stream().anyMatch(b->"Rock_Basalt".equals(b.output()) && b.count()==1 &&
            b.inputs().equals(java.util.Map.of("Rock_Basalt_Cobble",2))),"native rock bills preserve two-to-one ratio");
        var available=Catalog.CROPS.values().stream().filter(c->!absentProviderItem(c.material())).toList();
        for(var crop:Catalog.CROPS.values()) if(absentProviderItem(crop.material())) {
            String seed="Plant_Seeds_Rootstock_"+crop.name();
            check(Catalog.page("Seeds").stream().noneMatch(b->b.output().equals(seed)) &&
                  Catalog.page("Seed_Reprocessor").stream().noneMatch(b->b.inputs().containsKey(seed)),
                  "no seed or reprocessing for absent "+crop.material());
        }
        check(available.stream().map(c -> Item.getAssetMap().getAsset(c.material()))
            .allMatch(item -> item!=null && !item.isVariant()),"all crop materials are player items");
        check(recipe("Seeds","Plant_Seeds_Rootstock_Chocolate").inputs().getOrDefault("Kinetic_Chocolate_Bar",0)==4,
            "the explicitly registered chocolate crop uses real bars");
        check(Catalog.page("Seeds").size()==available.size(),"all pack crops have live seeds");
        check(Catalog.page("Seed_Reprocessor").size()==available.size() &&
            recipe("Seed_Reprocessor","Rootstock_Inferium_Essence").inputs().equals(java.util.Map.of("Plant_Seeds_Rootstock_Inferium",1)),
            "all crop seeds including Inferium can be reprocessed");
        check(Catalog.page("Seeds").stream().allMatch(b -> com.hytaleinfinite.kinetic.farm.FarmUse.crop(b.result())!=null),
              "Kinetic Seed Wheel recognizes the entire crop catalog");
        check(com.hytaleinfinite.api.recipe.MachineRecipes.automatic(com.hypixel.hytale.protocol.BenchType.Crafting)
            .stream().noneMatch(r -> r.getPrimaryOutput()!=null && "Rootstock_Supremium_Pickaxe".equals(r.getPrimaryOutput().getItemId())),
            "inherited pickaxe cannot bypass grafting costs");
        test.place(x+6,y-6,z+21,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(x+6,y-5,z+21,PLANT,Direction.UP);
        test.place(x,y,z,"Rootstock_Grafting_Bench",Direction.UP);
        test.place(x+2,y,z,"Rootstock_Seed_Reprocessor",Direction.UP);
        test.place(x+6,y,z,"Rootstock_Soul_Extractor",Direction.UP);
        test.place(x+8,y,z,"Rootstock_Furnace",Direction.UP);
        test.place(x+9,y,z+2,"Rootstock_Ore_Infuser",Direction.UP);
        for(int dx=6;dx<=14;dx++) for(int dz=-2;dz<=4;dz++) test.place(x+dx,y-1,z+dz,"Soil_Grass",Direction.UP);
        test.place(x+10,y,z,"Rootstock_Soulium_Spawner",Direction.UP);
        test.place(x+12,y,z,"Rootstock_Seed_Reprocessor",Direction.UP);
        test.place(x+14,y,z,"Rootstock_Soul_Extractor",Direction.UP);
        test.place(x+16,y,z,"Rootstock_Furnace",Direction.UP);
        test.place(x+18,y,z,"Rootstock_Record_Player",Direction.UP);
        test.place(x+20,y,z,"Rootstock_Enchanter",Direction.UP);
        test.place(x+22,y-1,z,"Soil_Dirt_Tilled",Direction.UP);
        test.place(x+4,y-1,z,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(x+4,y,z,PLANT,Direction.UP);
        for(int dx=0;dx<=1;dx++) {
            test.place(x+dx,y-1,z+5,"Rootstock_Prudentium_Farmland",Direction.UP);
            test.place(x+dx,y,z+5,PLANT,Direction.UP);
        }
        test.place(x+2,y+3,z+5,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(x+2,y-6,z+5,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(x+3,y-7,z+5,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(x+3,y-1,z+2,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(x+3,y,z+2,PLANT,Direction.UP);
        for(int i=14;i<=24;i++) for(int k=14;k<=24;k++) test.place(x+i,y-10,z+k,"Soil_Dirt",Direction.UP);
        test.place(x+19,y-9,z+19,"Plant_Sapling_Oak",Direction.UP);
        test.place(x+19,y-8,z+19,"Rock_Stone",Direction.UP);
        test.place(x+11,y,z+11,"Rootstock_Harvester",Direction.UP);
        var dir=Direction.SOUTH.toWorld(Blocks.rotation(world,x+11,y,z+11));
        int fx=x+11+dir.dx+dir.dz*7,fz=z+11+dir.dz-dir.dx*7;
        test.place(fx,y-1,fz,"Rootstock_Prudentium_Farmland",Direction.UP);
        test.place(fx,y,fz,PLANT,Direction.UP);
        int x2=fx-dir.dz,z2=fz+dir.dx;
        test.place(x2,y-1,z2,"Rootstock_Inferium_Farmland",Direction.UP);
        test.place(x2,y,z2,"Plant_Crop_Rootstock_Inferium_Block",Direction.UP);
        test.later(5,()->{
            garden(false);
            frost();
            var enchanter=GraftStation.at(world,x+20,y,z);
            var fortune=recipe("Enchanter","Rootstock_Fortune_Scroll");
            enchanter.select(fortune);
            fill(enchanter.inputs(),fortune);
            var deck=ItemLookup.find(world,x+18,y,z,Direction.UP);
            var disc=new ItemStack("Rootstock_Gecko_Record");
            var signal=com.hytaleinfinite.api.signal.SignalOutputs.source(Blocks.type(world,x+18,y,z));
            check(deck!=null && signal!=null && deck.insert(new ItemStack("Rootstock_Blank_Record"),false)==0 &&
                deck.insert(disc,true)==1 && signal.sample(world,x+18,y,z).comparator()==0 &&
                deck.insert(disc,false)==1 && deck.insert(disc,false)==0 && deck.extract(1,s->true,true)==null,
                "record player takes only one playable record and locks it during playback");
            var compost=new ItemStack("Rootstock_Fertilized_Essence");
            var fertilizer=new ItemStack("Rootstock_Mystical_Fertilizer");
            check(!Fields.fertilize(world,x+19,y-9,z+19,fertilizer) && !Fields.fertilize(world,x+19,y-9,z+19,compost),
                "a blocked tree rejects both fertilizers");
            test.place(x+19,y-8,z+19,"air",Direction.UP);
            var sapling=Blocks.type(world,x+19,y-9,z+19);
            var feed=MachineUse.find(world,x+19,y-9,z+19,Direction.DOWN,sapling,compost);
            var root=BlockEntities.get(com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock.getComponentType(),world,x+19,y-9,z+19);
            boolean accepted=feed!=null && feed.offer().cost()==MachineUse.Cost.CONSUME;
            for(int i=0;accepted && i<64 && root.getGrowthProgress()<.5f;i++)
                accepted=feed.use(world,x+19,y-9,z+19,Direction.DOWN,sapling,java.util.UUID.randomUUID());
            check(accepted && root.getGrowthProgress()>=.5f && root.getGrowthProgress()<1,"a normal sapling feed advances half a native growth cycle");
            check(Fields.fertilize(world,x+19,y-9,z+19,fertilizer) &&
                !Fields.fertilize(world,x+19,y-9,z+19,fertilizer),"one fertilizer starts one native oak");
            check(Fields.fertilize(world,x+3,y,z+2,compost) && Blocks.state(world,x+3,y,z+2).matches("Stage[2-5]"),
                "fertilized essence advances two to five stages");
            check(Fields.fertilize(world,x+3,y,z+2,fertilizer) && "RipeMatched".equals(Blocks.state(world,x+3,y,z+2)) &&
                !Fields.fertilize(world,x+3,y,z+2,compost),"mystical fertilizer ripens once");
            var ordinary=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+22,y-1,z);
            var expires=world.getEntityStore().getStore().getResource(
                com.hypixel.hytale.server.core.modules.time.WorldTimeResource.getResourceType()).getGameTime().plusSeconds(86400);
            ordinary.setWateredUntil(expires);
            ordinary.setFertilized(true);
            var conversion=tray();
            for(String tier:Catalog.TIERS) {
                conversion.setItemStackForSlot(ZERO,new ItemStack("Rootstock_"+tier+"_Essence"),false);
                boolean ok=Fields.convert(world,x+22,y-1,z,conversion,ZERO,conversion.getItemStack(ZERO));
                var bed=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+22,y-1,z);
                check(ok && conversion.isEmpty() && bed!=null && bed.isFertilized() && expires.equals(bed.getWateredUntil()) &&
                    bed.getDecayTime()==null,"conversion keeps the exact watering deadline on permanent "+tier+" soil");
            }
            var soilChange=tray();
            soilChange.addItemStack(new ItemStack("Rootstock_Tertium_Essence",2));
            check(Fields.convert(world,x+3,y-1,z+2,soilChange,ZERO,soilChange.getItemStack(ZERO)) &&
                !Fields.convert(world,x+3,y-1,z+2,soilChange,ZERO,soilChange.getItemStack(ZERO)) &&
                count(soilChange,"Rootstock_Tertium_Essence")==1 &&
                "Rootstock_Tertium_Farmland".equals(Blocks.type(world,x+3,y-1,z+2).getId()),
                "replace soil beneath a ripe plant once, same tier does not spend an essence");
            var extractor=GraftStation.at(world,x+6,y,z);
            var beef=recipe("Soul_Extractor","Rootstock_Cow_Soul_Jar");
            var pork=recipe("Soul_Extractor","Rootstock_Pig_Soul_Jar");
            var input=extractor.inputs();
            input.addItemStack(new ItemStack("Rootstock_Soul_Jar"));
            input.addItemStack(new ItemStack("Food_Beef_Raw",16));
            input.addItemStack(new ItemStack("Food_Pork_Raw"));
            check(Souls.extract(extractor,beef,true) && count(input,"Food_Beef_Raw")==16,"extractor preview spends nothing");
            check(Souls.extract(extractor,beef,false) && !Souls.extract(extractor,pork,false)
                && count(input,"Food_Pork_Raw")==1,"one drop starts a species-specific jar");
            for(int i=0;i<14;i++) Souls.extract(extractor,beef,false);
            var output=extractor.outputs();
            for(short i=0;i<output.getCapacity();i++) output.setItemStackForSlot(i,new ItemStack("Ingredient_Stick"),false);
            check(!Souls.extract(extractor,beef,false) && count(input,"Food_Beef_Raw")==1 &&
                count(input,"Rootstock_Soul_Jar")==1,"blocked output retains the final ingredient and partial charge");
            output.removeItemStackFromSlot(ZERO);
            check(Souls.extract(extractor,beef,false) && count(output,"Rootstock_Cow_Soul_Jar")==1 &&
                count(input,"Food_Beef_Raw")==0 && count(input,"Rootstock_Soul_Jar")==0,"sixteen half souls fill one jar");
            var glass=GraftStation.at(world,x+16,y,z);
            glass.module().addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Upgrade"));
            var sandPort=ItemLookup.find(world,x+16,y,z,Direction.UP);
            check(sandPort.insert(new ItemStack("Soil_Sand"),false)==1,"pipe accepts native sand for glass");
            var glassPower=EnergyLookup.find(world,x+16,y,z,null);
            glassPower.insert(2000,false);
            var kiln=GraftStation.at(world,x+8,y,z);
            kiln.fuelSlot().addItemStack(new ItemStack("Ingredient_Charcoal"));
            var burner=GraftStation.at(world,x+14,y,z);
            var pipe=ItemLookup.find(world,x+14,y,z,Direction.UP);
            var jar=new ItemStack("Rootstock_Soul_Jar");
            var coal=new ItemStack("Ingredient_Charcoal");
            var fibre=new ItemStack("Ingredient_Fibre");
            var sideFeed=burner.port(Direction.WEST);
            check(!pipe.canInsertAll(List.of(jar,coal,fibre)) && pipe.insert(coal,false)==1 && pipe.insert(jar,true)==0 &&
                pipe.insert(fibre,true)==0 && sideFeed.canInsertAll(List.of(jar,coal)) && sideFeed.insert(jar,false)==1 &&
                sideFeed.insert(coal,true)==1 && count(burner.inputs(),"Ingredient_Charcoal")==1 && burner.fuelSlot().isEmpty(),
                "extractor receives charcoal for souls on top, fuel and jars on sides");
            var infuser=GraftStation.at(world,x+9,y,z+2);
            var stone=new ItemStack("Rock_Slate");
            var diamond=new ItemStack("Rootstock_Diamond_Essence",8);
            check(!infuser.port(Direction.NORTH).canInsertAll(List.of(stone,diamond)) &&
                !infuser.port(Direction.UP).canInsertAll(List.of(diamond,stone)) && infuser.inputs().isEmpty(),
                "ore infuser routes the entire side group and top to independent slots");
            check(extractor.port(Direction.WEST).insert(jar,true)==0 &&
                extractor.port(Direction.DOWN).extract(1,it->true,true)!=null,
                "full soul jar must be collected before replacing it");
            check(infuser.port(Direction.UP).insert(stone,false)==1 && infuser.port(Direction.NORTH).insert(diamond,false)==8 &&
                infuser.port(Direction.DOWN).insert(diamond,true)==0 && infuser.port(Direction.SOUTH).insert(fibre,true)==1,
                "ore infuser accepts separate feeds, never an ingredient from below");
            check(diamond.equals(infuser.inputs().getItemStack(ZERO)) &&
                stone.equals(infuser.inputs().getItemStack((short)1)),
                "ore infuser horizontal feed is slot one and top feed is slot two");
            check(List.of(kiln,glass,burner,infuser,extractor).stream().allMatch(device->device.outputs().getCapacity()==1) &&
                glass.port(Direction.SOUTH).insert(new ItemStack("Soil_Sand"),true)==0 && sandPort.insert(coal,true)==0 &&
                glass.port(Direction.SOUTH).insert(coal,true)==1 && !glass.port(Direction.DOWN).canInsert(),
                "single product tray, furnace input on top, fuel on sides, no insertion below");
            var spawner=GraftStation.at(world,x+10,y,z);
            spawner.module().addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Upgrade"));
            spawner.inputs().addItemStack(new ItemStack("Rootstock_Cow_Essence",12));
            var spawnPower=EnergyLookup.find(world,x+10,y,z,null);
            spawnPower.insert(3840,false);
            var busy=GraftStation.at(world,x+12,y,z);
            var supply=EnergyLookup.find(world,x+12,y,z,null);
            busy.inputs().addItemStack(new ItemStack("Plant_Seeds_Rootstock_Amethyst"));
            supply.insert(4000,false);
            int[] hold={-1};
            test.later(10,()->{
                hold[0]=busy.workTicks();
                for(short i=0;i<busy.outputs().getCapacity();i++) busy.outputs().setItemStackForSlot(i,new ItemStack("Ingredient_Stick",1),false);
                check(hold[0]>0 && supply.getAmount()==4000-20*hold[0],"slow reprocessor pays per work step");
            });
            var harvester=GraftStation.at(world,x+11,y,z+11);
            check(harvester.outputs().getCapacity()==15 && harvester.port(Direction.DOWN).insert(coal,true)==1 &&
                busy.port(Direction.UP).insert(coal,true)==0 && busy.port(Direction.WEST).insert(coal,true)==1 &&
                busy.port(Direction.WEST).insert(new ItemStack("Plant_Seeds_Rootstock_Amethyst"),true)==0 &&
                busy.port(Direction.UP).insert(new ItemStack("Plant_Seeds_Rootstock_Amethyst"),true)==1 &&
                GraftStation.at(world,x+2,y,z).port(Direction.UP).insert(new ItemStack(IRON),true)==1 &&
                spawner.port(Direction.EAST).insert(coal,true)==1 && spawner.port(Direction.UP).insert(coal,true)==0,
                "harvester takes fuel on any face, reprocessor and spawner separate top and side feeds");
            check(spawner.signalMode()==2 && harvester.signalMode()==2,"new spawner and harvester pause on high signal");
            check(glass.inputSlots()==1 && busy.inputSlots()==1 && spawner.inputSlots()==1 &&
                infuser.inputSlots()==2 && burner.inputSlots()==2 && harvester.inputSlots()==0,
                "reference station feed counts, including fuel-only harvester");
            check(count(burner.inputs(),"Rootstock_Soul_Jar")==1 &&
                burner.inputs().getItemStack((short)1).getItemId().equals("Rootstock_Soul_Jar") &&
                "Ingredient_Charcoal".equals(burner.inputs().getItemStack(ZERO).getItemId()) &&
                sideFeed.insert(jar,true)==0 && !sideFeed.canInsertAll(List.of(jar,coal)),
                "extractor keeps one drop and one jar, rejects a second jar without changing fuel");
            check(!extractor.port(Direction.WEST).canInsertAll(List.of(jar,jar)) &&
                extractor.port(Direction.UP).insert(new ItemStack("Food_Beef_Raw"),true)==1 &&
                count(extractor.inputs(),"Food_Beef_Raw")==0,
                "extractor checks batches against a shared jar slot and simulation leaves input untouched");
            var fullFeed=busy.port(Direction.UP);
            var otherSeed=new ItemStack("Plant_Seeds_Rootstock_Iron");
            check(fullFeed.insert(otherSeed,true)==0 && fullFeed.insert(otherSeed,false)==0 &&
                count(busy.inputs(),otherSeed.getItemId())==0 && count(busy.inputs(),"Plant_Seeds_Rootstock_Amethyst")==1,
                "a second seed type cannot enter an occupied reprocessor");
            var legacy=busy.clone();
            legacy.inputs().setItemStackForSlot((short)11,new ItemStack("Ingredient_Stick",3),false);
            check(legacy.clone().drops().stream().anyMatch(item->item.getItemId().equals("Ingredient_Stick") &&
                    item.getQuantity()==3) && legacy.port(Direction.UP).insert(otherSeed,true)==0,
                "legacy overflow survives copying and removal without reopening hidden inputs");
            check(sandPort.insert(new ItemStack("Food_Beef_Raw"),false)==0 &&
                spawner.port(Direction.UP).insert(new ItemStack("Rootstock_Pig_Essence"),true)==0 &&
                infuser.port(Direction.NORTH).insert(new ItemStack("Rootstock_Iron_Essence"),true)==0,
                "furnace, spawner and infuser cannot silently buffer unrelated recipes");
            harvester.module().addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Upgrade"));
            check(Fields.advance(world,fx,y,fz,true),"second amethyst for native harvester");
            check(Fields.advance(world,x2,y,z2,true),"ripe Inferium beside the first scan target");
            String amethyst="Rootstock_Amethyst_Essence";
            int max=new ItemStack(amethyst).getItem().getMaxStack();
            harvester.outputs().setItemStackForSlot(ZERO,new ItemStack(amethyst,max-1),false);
            for(short i=1;i<harvester.outputs().getCapacity();i++)
                harvester.outputs().setItemStackForSlot(i,new ItemStack("Ingredient_Stick"),false);
            EnergyLookup.find(world,x+11,y,z+11,null).insert(7680,false);
            var bench=GraftStation.at(world,x,y,z);
            jarRecipe(bench);
            var iron=recipe("Seeds",IRON);
            var top=ItemLookup.find(world,x,y,z,Direction.UP);
            check(bench!=null && bench.select(iron) && top!=null,"bench ports and selection");
            check(top.insert(new ItemStack("Ingredient_Stick"),false)==0,"recipe rejects foreign input");
            iron.inputs().forEach((id,n)->check(top.insert(new ItemStack(id,n),false)==n,"automation input "+id));
            BlockEntities.markChanged(world,x,y,z);
            var power=EnergyLookup.find(world,x+2,y,z,null);
            var mill=GraftStation.at(world,x+2,y,z);
            mill.module().addItemStack(new ItemStack("Rootstock_Awakened_Supremium_Upgrade"));
            mill.inputs().addItemStack(new ItemStack("Plant_Seeds_Rootstock_Amethyst"));
            check(power!=null && power.insert(3154,false)==3154,"machine takes network energy");
            BlockEntities.markChanged(world,x+2,y,z);
            check(HarvestCrops.choices().stream().anyMatch(c->c.id().equals(PLANT)),"Circuitry crop filter");
            check(com.hytaleinfinite.kinetic.farm.FarmSupplies.canFertilize(world,x+4,y,z),"Kinetic can tend permanent farmland");
            check(Fields.advance(world,x+4,y,z,false),"single stage growth");
            check(Fields.advance(world,x+4,y,z,true),"mature on matching soil");
            check("RipeMatched".equals(Blocks.state(world,x+4,y,z)),"amethyst on matching soil reaches "+Blocks.state(world,x+4,y,z));
            var readout=com.hytaleinfinite.api.inspect.Inspector.inspect(world,x+4,y,z);
            check(readout.stream().anyMatch(s->s.contains("Amethyst") && s.contains("Ripe")) &&
                  readout.stream().filter(s->s.contains("20%")).count()==2,"probe reports ripe crop and both bonuses");
            mechanicalHand();
            test.later(20,()->{
                check(enchanter.inputs().isEmpty() && fixedFortuneOne(enchanter.outputs().getItemStack(ZERO)),
                    "the locked Enchanter pays once and stores a fixed level I scroll");
                var irrigated=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+6,y-6,z+21);
                check(GrowingConditions.moisture(world,x+6,y-6,z+21)==5 && irrigated!=null && irrigated.hasExternalWater(),
                    "five moisture levels survive native field update, level "+GrowingConditions.moisture(world,x+6,y-6,z+21)+
                    " external "+(irrigated!=null && irrigated.hasExternalWater())+" state "+Blocks.state(world,x+6,y-6,z+21));
                var play=signal.sample(world,x+18,y,z);
                check("Playing12".equals(Blocks.state(world,x+18,y,z)) && play.level()==15 && play.comparator()==12,
                    "Gecko spins, powers the network and reports its own comparator value");
                check(count(glass.outputs(),"Potion_Empty")==1 && glassPower.getAmount()==80 && glass.inputs().isEmpty(),
                    "automatic furnace smelts sand once and charges a single cycle");
                check(!ice(24) && ice(25),"frost over removed water thaws first");
                check("RipeEnriched".equals(Blocks.state(world,x+3,y,z+2)),
                    "ripe drop table follows the new soil, "+Blocks.state(world,x+3,y,z+2));
                var charges=EnergyLookup.find(world,x+8,y,z,null);
                check(kiln.fuelSlot().isEmpty() && kiln.remainingFuel()>0 && charges.getAmount()>0 &&
                    kiln.remainingFuel()+charges.getAmount()==32000,"one charcoal charges incrementally and conserves energy");
                check(count(burner.inputs(),"Ingredient_Charcoal")==1 && burner.remainingFuel()==0 &&
                    EnergyLookup.find(world,x+14,y,z,null).getAmount()==0,"recipe charcoal is never burned");
                check(sideFeed.insert(fibre,false)==1 && count(burner.fuelSlot(),"Ingredient_Fibre")==1,
                    "registered Hytale fuel enters separate slot");
                check(busy.workTicks()==hold[0] && supply.getAmount()==4000-20*hold[0],"blocked output preserves paid work and consumes no energy");
                check(spawnPower.getAmount()==0 && spawner.workTicks()==0 && count(spawner.inputs(),"Rootstock_Cow_Essence")==12,
                    "disabled NPCs cost two attempts and retain all essence");
                var harv=GraftStation.at(world,x+11,y,z+11);
                check(count(harv.outputs(),amethyst)==max && count(harv.outputs(),"Ingredient_Stick")==14,
                    "all fifteen slots occupied, harvester tops up a compatible stack");
                var loose=tray();
                com.hytaleinfinite.api.item.DroppedItems.collect(world,new Vector3d(x2-3,y-2,z2-3),
                    new Vector3d(x2+4,y+4,z2+4),com.hytaleinfinite.api.item.ContainerPort.of(loose));
                check(count(loose,"Rootstock_Inferium_Essence")==1 && count(harv.outputs(),"Rootstock_Inferium_Essence")==0 &&
                    EnergyLookup.find(world,x+11,y,z+11,null).getAmount()==0 && Fields.advance(world,x2,y,z2,false),
                    "full harvester leaves the exact excess at the crop, replants and pays for both harvests");
                check(Fields.advance(world,fx,y,fz,false),"native harvest leaves a growing plant");
                var reprocessor=GraftStation.at(world,x+2,y,z);
                check(count(reprocessor.outputs(),"Rootstock_Amethyst_Essence")==2 && power.getAmount()==1234,"seed reprocessor consumes one paid cycle");
                var current=GraftStation.at(world,x,y,z);
                check(current!=null && count(current.outputs(),IRON)==1 && Containers.stacks(current.inputs()).isEmpty(),
                    "automatic graft pays once through animated state");
                var state=Blocks.state(world,x+4,y,z);
                check("RipeMatched".equals(state),"mature plant stable at "+state);
                var crop=CropHarvest.inspect(world,BlockPos.pack(x+4,y,z),CropHarvest.Mode.PICK,0,List.of());
                var harvest=tray();
                check(crop!=null,"Circuitry recognizes ripe amethyst");
                check(crop!=null && crop.collect(world,harvest),"Circuitry harvests amethyst");
                check(count(harvest,"Rootstock_Amethyst_Essence")>=1,"Circuitry yield "+Containers.stacks(harvest));
                check(Fields.advance(world,x+4,y,z,false),"regrowth after harvesting");
                test.when(()->"Wood_Oak_Trunk".equals(Blocks.type(world,x+19,y-9,z+19).getId()),6*world.getTps(),()->{
                    var oak=Blocks.type(world,x+19,y-9,z+19);
                    check(oak!=null && "Wood_Oak_Trunk".equals(oak.getId()),"native oak matured, "+(oak==null?"?":oak.getId()));
                    spawnCow(()->cycles(finish));
                });
            });
        });
    }
}
