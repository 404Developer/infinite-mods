package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.*;
import org.joml.Vector3i;
import static com.hytaleinfinite.rootstock.Catalog.*;

/** Portable, read-only view over the same recipes the stations currently offer. */
public final class FieldGuide extends SimpleInstantInteraction {
    static final BuilderCodec<FieldGuide> CODEC=BuilderCodec.builder(FieldGuide.class,FieldGuide::new,SimpleInstantInteraction.CODEC).build();
    private static final String ID="Rootstock_Field_Guide";
    private static final String[][] ART={
        {"Prosperity_Ore","Prosperity_Shard","Prosperity_Seed_Base","Grafting_Bench","@Stone"},
        {"Prudentium_Growth_Accelerator","Prudentium_Farmland","@Amethyst","Amethyst_Essence","Fertilized_Essence"},
        {"Watering_Can","Mystical_Fertilizer","Diamond_Sickle","Diamond_Scythe","Fishing_Rod"},
        {"Prosperity_Seed_Base","Supremium_Essence","@Diamond","Diamond_Essence","Grafting_Bench"},
        {"Inferium_Essence","Infusion_Crystal","Prudentium_Essence","Master_Infusion_Crystal","Supremium_Essence"},
        {"Soulium_Dagger","Soul_Jar","Soul_Extractor","Cow_Soul_Jar","@Cow"},
        {"Machine_Frame","Harvester","Seed_Reprocessor","Ore_Infuser","Furnace"},
        {"Prosperity_Ingot","Prosperity_Gemstone","Inferium_Sword","Imperium_Sword","Supremium_Cuirass"},
        {"Blank_Augment","Luck_I_Augment","Tinkering_Table","Supremium_Cuirass","Luck_III_Augment"},
        {"Experience_Capsule","@Experience","Experience_Essence","Enchanter","Fortune_Scroll"},
        {"Awakening_Core","Cognizant_Dust","Awakened_Supremium_Block","Awakened_Supremium_Ingot","Awakened_Supremium_Helm"}
    };
    static String translated(PlayerRef player,String suffix) {
        var text=I18nModule.get();
        String key="rootstock."+suffix;
        var value=text.getMessage(player.getLanguage(),key);
        if(value==null) value=text.getMessage(I18nModule.DEFAULT_LANGUAGE,key);
        return value==null?"":value;
    }
    private static final List<String> PAGES=List.of("Seeds","Produce","Craft","Refine","Pack","Gear","Augments","Awaken",
        "Enchanter","Seed_Reprocessor","Furnace","Ore_Infuser","Soul_Extractor","Soulium_Spawner");
    private static final int[] SECTION={0,1,2,0,3,12,11,5,6,8,7};
    private static boolean held(InventoryComponent.Hotbar bar) {
        if(bar==null || bar.getActiveSlot()<0) return false;
        var item=bar.getInventory().getItemStack(bar.getActiveSlot());
        return !ItemStack.isEmpty(item) && ID.equals(item.getItemId());
    }
    @Override protected void firstRun(InteractionType type,InteractionContext ctx,CooldownHandler cd) {
        ctx.getState().state=InteractionState.Failed;
        var actor=ctx.getEntity();
        var buffer=ctx.getCommandBuffer();
        if(actor==null || !actor.isValid() || buffer==null || !held(buffer.getComponent(actor,InventoryComponent.Hotbar.getComponentType()))) return;
        var player=buffer.getComponent(actor,Player.getComponentType());
        var ref=buffer.getComponent(actor,PlayerRef.getComponentType());
        if(player==null || ref==null || !actor.equals(ref.getReference()) || player.getPageManager().getCustomPage()!=null) return;
        player.getPageManager().openCustomPage(actor,actor.getStore(),new Reader(ref,buffer.getExternalData().getWorld()));
        ctx.getState().state=InteractionState.Finished;
    }
    private static final class Reader extends BlockScreen {
        private int lesson,section,offset,selected;
        private String term="";
        private final Map<String,String> names=new HashMap<>();
        private List<Bill> visible=List.of();
        Reader(PlayerRef player,World world) { super(player,world,new Vector3i(),"Pages/Infinite/RootstockGuide.ui"); }
        @Override protected boolean isThere() {
            var ref=playerRef.getReference();
            return ref!=null && ref.isValid() && ref.getStore()==world.getEntityStore().getStore() &&
                   held(ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()));
        }
        @Override protected List<String> buttons() {
            return List.of("Read0","Read1","Read2","Read3","Read4","Read5","Read6","Read7","Read8","Read9","Read10","Back","Next","Section");
        }
        @Override protected List<String> previewGrids(){ return List.of("Products"); }
        @Override protected List<String> textFields(){ return List.of("Search"); }
        @Override protected void input(String k,String v){
            term=v.substring(0,Math.min(64,v.length())).strip().toLowerCase(Locale.ROOT);
            offset=selected=0;
        }
        @Override protected void click(String k) {
            if(k.equals("Next")) offset++;
            else if(k.equals("Back")) offset--;
            else {
                if(k.equals("Section")) section=(section+1)%PAGES.size();
                else if(k.startsWith("Read")) {
                    lesson=Integer.parseInt(k.substring(4));
                    section=SECTION[lesson];
                }
                offset=0;
            }
            selected=0;
        }
        @Override protected void previewClick(String grid,int slot,boolean right){ if(slot<visible.size()) selected=slot; }
        private String name(String id) {
            return names.computeIfAbsent(id,k->{
                if(rootstockItem(k)) return title(k,playerRef.getLanguage());
                var item=Item.getAssetMap().getAsset(k);
                return item==null ? title(k) : Format.name(item,playerRef.getLanguage());
            });
        }
        private String line(int index,String part) {
            return translated(playerRef,"guide.lesson."+index+"."+part);
        }
        private boolean matches(String id) {
            return id.toLowerCase(Locale.ROOT).contains(term) || name(id).toLowerCase(Locale.ROOT).contains(term);
        }
        @Override protected void show(View v) {
            v.text("#Book",name(ID));
            for(int i=0;i<ART.length;i++)
                v.text("#ReadText"+i,(i==lesson?"•  ":"")+(i+1)+"   "+line(i,"title"));
            v.text("#Title",line(lesson,"title"));
            for(int i=1;i<=3;i++) v.text("#Line"+i,line(lesson,"line"+i));
            v.slots("#Illustration",Arrays.stream(ART[lesson]).map(s->new ItemStack(
                s.startsWith("@")?PACKET+s.substring(1):PREFIX+s)).toList());
            String tab=PAGES.get(section);
            var bills=page(tab);
            if(!term.isEmpty()) bills=bills.stream().filter(b->matches(b.output()) ||
                    b.spawns() && b.spawnName(playerRef.getLanguage()).toLowerCase(Locale.ROOT).contains(term) ||
                    b.emptiesJar() && translated(playerRef,"jar.empty").toLowerCase(Locale.ROOT).contains(term) ||
                    b.inputs().keySet().stream().anyMatch(this::matches)).toList();
            int pages=Math.max(1,(bills.size()+19)/20);
            offset=Math.floorMod(offset,pages);
            visible=bills.subList(20*offset,Math.min(bills.size(),20*offset+20));
            v.text("#SectionText",title(tab));
            v.text("#Count",(offset+1)+" / "+pages);
            var icons=new ArrayList<>(visible.stream().map(Bill::result).toList());
            while(icons.size()<20) icons.add(ItemStack.EMPTY);
            v.slots("#Products",icons);
            var costs=new ArrayList<ItemStack>();
            String result="";
            if(selected<visible.size()){
                Bill bill=visible.get(selected);
                result=bill.count()+" × "+name(bill.output());
                if(bill.spawns()) result=bill.spawnName(playerRef.getLanguage());
                if(bill.soulUnits()>0) result+="   +"+bill.soulUnits()/20.0+" / "+Souls.byJar(bill.output()).souls();
                if(bill.special().equals("crystal")) result+="   + "+name(bill.masterOnly()?"Rootstock_Master_Infusion_Crystal":"Rootstock_Infusion_Crystal");
                if(bill.tier()==6) result+="   + "+name("Rootstock_Awakening_Core");
                if(bill.emptiesJar()) result=translated(playerRef,"jar.input");
                else if(bill.page().equals("Gear")) {
                    var ref=playerRef.getReference();
                    var carried=InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
                    short slot=Grafts.find(carried,bill);
                    var old=slot<0?null:carried.getItemStack(slot);
                    if(old!=null) costs.add(old);
                    var billOfMaterials=old==null?bill.inputs():Grafts.cost(bill,Grafts.sourceTier(old,bill.special()));
                    billOfMaterials.forEach((id,n)->costs.add(new ItemStack(id,n)));
                } else bill.inputs().forEach((id,n)->costs.add(new ItemStack(id,n)));
            }
            while(costs.size()<20) costs.add(ItemStack.EMPTY);
            v.text("#Result",result);
            v.slots("#Ingredients",costs);
        }
    }
}
