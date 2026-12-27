package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The item registry decides which optional recipes are live. Never substitute a missing mod's metal. */
public final class Catalog {
    private Catalog() {}
    public static final List<String> TIERS = List.of("Inferium","Prudentium","Tertium","Imperium","Supremium","Awakened_Supremium");
    public static final List<String> STATIONS = List.of("Grafting_Bench","Tinkering_Table","Harvester","Soul_Extractor",
        "Seed_Reprocessor","Ore_Infuser","Soulium_Spawner","Furnace","Enchanter");
    static final List<String> ARMOR = List.of("Helm","Cuirass","Gauntlets","Greaves");
    static final List<String> ELEMENTS = List.of("Air","Earth","Water","Fire");
    static final String PREFIX = "Rootstock_", PLANT = "Plant_Crop_Rootstock_", PACKET = "Plant_Seeds_Rootstock_";
    public record Crop(String name, int tier, String material, String role, int souls, int extraction,
                       String crux, List<String> environments, double secondaryChance, boolean respectsEffectiveFarmland) {
        public Crop(String name,int tier,String material,String role,int souls,int extraction) {
            this(name,tier,material,role,souls,extraction,"",List.of(),.1,true);
        }
        private static Crop parse(String[] v) {
            int tier=Integer.parseInt(v[1]),souls=Integer.parseInt(v[4]),extract=Integer.parseInt(v[5]);
            if(v.length==6) return new Crop(v[0],tier,v[2],v[3],souls,extract);
            return new Crop(v[0],tier,v[2],v[3],souls,extract,v[6],
                v[7].isEmpty()?List.of():List.of(v[7].split(",")),Double.parseDouble(v[8]),"1".equals(v[9]));
        }
        double chance(int grade) {
            if(grade<=0) return 0;
            return Math.min(1,secondaryChance+(respectsEffectiveFarmland && (grade==tier || grade==6)?.1:0));
        }
        String jar() { return PREFIX+name+"_Soul_Jar"; }
        String essence() { return PREFIX+name+"_Essence"; }
        // The crop key is also part of planted blocks, recipes and partial Soul Jar metadata.
        // Keep it stable while showing the source creature's name to players.
        public String displayName(String language) {
            if(role.isEmpty()) return name.replace('_',' ');
            // These two jars accept a whole family, including several distinct NPC roles.
            if(name.equals("Fish")) return translated("rootstock.species.Fish",language,"Fish");
            if(name.equals("Skeleton")) return roleName("Skeleton",language,"Skeleton");
            return roleName(role,language,role.replace('_',' '));
        }
        boolean present() { return exists(material); }
    }
    record Augment(int tier, String slots) {
        boolean fits(String gear) {
            return switch (slots) {
                case "any" -> true;
                case "armor" -> ARMOR.contains(gear);
                case "tools" -> !ARMOR.contains(gear);
                default -> List.of(slots.split(" ")).contains(gear);
            };
        }
    }
    public record Bill(String page,int tier,String output,int count,String special,Map<String,Integer> inputs,int cookTicks) {
        // Stock smelting recipes specify 200 ticks. Other benches use their own machine timer.
        public Bill(String page,int tier,String output,int count,String special,Map<String,Integer> inputs) {
            this(page,tier,output,count,special,inputs,200);
        }
        boolean active() {
            // These two native states are usable filled buckets. Never admit model variants as seed sources.
            boolean bucket=page.equals("Produce") && (LiquidMeasure.WATER.equals(output) || LiquidMeasure.MILK.equals(output));
            if(bucket ? Item.getAssetMap().getAsset(output)==null : !exists(output)) return false;
            if(!inputs.keySet().stream().allMatch(Catalog::exists)) return false;
            String id=page.equals("Seed_Reprocessor") ? inputs.keySet().iterator().next() : output;
            if (id.startsWith(PACKET)) {
                Crop c=CROPS.get(PLANT+id.substring(PACKET.length())+"_Block");
                return c!=null && c.present();
            }
            if (id.startsWith(PREFIX) && id.endsWith("_Cluster")) {
                Crop c=CROPS.get(PLANT+id.substring(PREFIX.length(),id.length()-8)+"_Block");
                return c==null || c.present();
            }
            return true;
        }
        public boolean masterOnly() { return special.equals("crystal") && output.endsWith("_Block"); }
        public boolean till() { return special.equals("till"); }
        public boolean emptiesJar() { return special.equals("empty_jar"); }
        boolean acceptsJar(ItemStack stack) {
            return emptiesJar() && Souls.filledJar(stack) && (inputs.containsKey(output) || inputs.containsKey(stack.getItemId()));
        }
        public boolean usesHoe(String material) { return till() && material.equals("Tool_Hoe_Crude"); }
        public boolean acceptsHoe(ItemStack item) {
            return till() && !ItemStack.isEmpty(item) && item.getQuantity()==1 && !item.isBroken()
                && Grafts.equipment(item).equals("Hoe") && !com.hytaleinfinite.api.item.Containers.holdsItems(item);
        }
        public boolean anyTrunk() { return output.equals(PACKET+"Wood") || output.equals(RecordPlayer.BLOCK); }
        public boolean acceptsTrunk(String id) { return anyTrunk() && id.startsWith("Wood_") && id.endsWith("_Trunk") && exists(id); }
        public boolean spawns() { return special.equals("spawn") || special.startsWith("spawn:"); }
        public String spawnName(String language) {
            if(special.startsWith("spawn:")) {
                String role=special.substring(6);
                return roleName(role,language,title(role));
            }
            Crop source=Souls.byJar(output);
            return source==null ? title(output,language) : source.displayName(language);
        }
        public int soulUnits() { return special.startsWith("extract:") ? Integer.parseInt(special.substring(8)) : 0; }
        public String key() {
            // Existing recipe locks predate the book, which only a detached scroll consumes.
            String items=String.join("+",inputs.keySet());
            return page+"|"+output+"|"+(page.equals("Enchanter")?items.replace("+Rootstock_Blank_Book",""):items);
        }
        public ItemStack result() { return result(1); }
        ItemStack result(int spellLevel) {
            var stack=new ItemStack(output,count);
            // Even level I is explicit. Untagged scrolls from older saves grant one additional rank.
            if(special.equals("spell")) return stack.withMetadata(Grafts.SPELL_LEVEL,spellLevel);
            int uses=Settings.live.infusionCrystalUses;
            return output.equals("Rootstock_Infusion_Crystal") && uses!=1000
                ? stack.withMaxDurability(uses).withDurability(uses) : stack;
        }
    }
    public static final Map<String,Crop> CROPS = new LinkedHashMap<>();
    static final Map<String,Augment> AUGMENTS = new LinkedHashMap<>();
    static final Map<String,Augment> SCROLLS = new LinkedHashMap<>();
    static final Map<String,String> CALLS = new LinkedHashMap<>();
    static final Map<String,String> BASE = new LinkedHashMap<>();
    static final Map<String,Bill> ALL = new LinkedHashMap<>();
    private record Index(Map<String,List<Bill>> pages,Map<String,Bill> byKey) {}
    private static volatile Index live=new Index(Map.of(),Map.of());
    private static volatile long revision=-1;
    static void reloadIfNeeded() { if(MachineRecipes.revision()!=revision) refresh(); }

    static {
        for (String[] v:table("Crops")) {
            Crop crop=Crop.parse(v);
            CROPS.put(PLANT+crop.name+"_Block",crop);
        }
        for (String[] v:table("Records")) CALLS.put(v[0],v[1]);
        for (String[] v:table("Enchantments")) SCROLLS.put(v[0],new Augment(Integer.parseInt(v[1]),v[2]));
        for (String[] v:table("Gear")) BASE.put(v[0],v[1]);
        for (String[] v:table("Augments")) AUGMENTS.put(v[0],new Augment(Integer.parseInt(v[1]),v[2]));
        for (String[] v:table("Recipes")) {
            Map<String,Integer> inputs=new LinkedHashMap<>();
            for (String term:v[5].split(",")) {
                String[] pair=term.split(":");
                inputs.merge(pair[0],Integer.parseInt(pair[1]),Integer::sum);
            }
            Bill bill=new Bill(v[0],Integer.parseInt(v[1]),v[2],Integer.parseInt(v[3]),v[4],Collections.unmodifiableMap(inputs));
            if (ALL.put(bill.key(),bill)!=null) throw new IllegalStateException("Duplicate Rootstock recipe "+bill.key());
        }
    }

    private static List<String[]> table(String name) {
        var rows=new ArrayList<String[]>();
        for(String source:List.of(name,"Extra"+name)) {
            var stream=Catalog.class.getResourceAsStream("/Rootstock/"+source+".tsv");
            if(stream==null && !name.equals(source)) continue;
            try (var in=new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream,name),StandardCharsets.UTF_8))) {
                in.lines().filter(s->!s.isBlank()).map(s->s.split("\t",-1)).forEach(rows::add);
            } catch(IOException e) { throw new UncheckedIOException(e); }
        }
        return rows;
    }

    static boolean exists(String id) {
        // A loaded display model can have an item ID without being a player item.
        var item=Item.getAssetMap().getAsset(id);
        return item!=null && !item.isVariant();
    }
    // Expand a material family to one selectable bill per valid item. Let the game's matcher
    // enforce its own tag exclusions. Multi-product and probabilistic recipes stay on their bench.
    private static void extensions(Map<String,Bill> active,String page,String bench,List<ItemStack> items) {
        recipes: for(var r:MachineRecipes.of(bench)) {
            if(r.isKnowledgeRequired() || r.getRequiredMemoriesLevel()>1 || r.isRestrictedByBenchTierLevel(bench,1)) continue;
            if(Arrays.stream(r.getBenchRequirement()).anyMatch(b->bench.equals(b.id) &&
                    b.requiredAugmentTags!=null && b.requiredAugmentTags.length>0)) continue;
            var outputs=r.getOutputs();
            if(outputs==null || outputs.length!=1) continue;
            var product=outputs[0];
            if(product.getItemId()==null || product.getQuantity()<=0 ||
                    product.getMetadata()!=null && !product.getMetadata().isEmpty()) continue;
            var costs=new LinkedHashMap<String,Integer>();
            MaterialQuantity family=null;
            for(var input:MachineRecipes.ingredients(r)) {
                if(input.getQuantity()<=0 || input.getMetadata()!=null && !input.getMetadata().isEmpty()) continue recipes;
                if(input.getItemId()!=null) costs.merge(input.getItemId(),input.getQuantity(),Math::addExact);
                else if(family==null) family=input;
                else continue recipes; // Multiple independent families need a dynamic ingredient selector.
            }
            float seconds=r.getTimeSeconds();
            int cookTicks=page.equals("Furnace") && Float.isFinite(seconds) && seconds>0
                ? Math.clamp(Math.round(seconds*20.0),1,Integer.MAX_VALUE) : 200;
            if(family==null) addExtension(active,page,product,costs,cookTicks);
            else for(var item:items) if(CraftingManager.matches(family,item)) {
                var exact=new LinkedHashMap<>(costs);
                exact.merge(item.getItemId(),family.getQuantity(),Math::addExact);
                addExtension(active,page,product,exact,cookTicks);
            }
        }
    }
    private static void addExtension(Map<String,Bill> active,String page,MaterialQuantity product,Map<String,Integer> costs,int cookTicks) {
        if(costs.isEmpty() || costs.size()>12) return;
        var bill=new Bill(page,0,product.getItemId(),product.getQuantity(),"",Collections.unmodifiableMap(costs),cookTicks);
        if(bill.active()) active.putIfAbsent(bill.key(),bill);
    }
    static synchronized void refresh() {
        long seen=MachineRecipes.revision();
        Map<String,Bill> active=new LinkedHashMap<>();
        for(Bill bill:ALL.values()) if(bill.active()) active.put(bill.key(),bill);
        var items=Item.getAssetMap().getAssetMap().keySet().stream().filter(Catalog::exists)
            .sorted().map(ItemStack::new).toList();
        // A filled jar is a predicate on the stack, not just a species-specific item id.
        var empty=new Bill("Craft",0,"Rootstock_Soul_Jar",1,"empty_jar",Map.of("Rootstock_Soul_Jar",1));
        active.put(empty.key(),empty);
        extensions(active,"Furnace","Furnace",items);
        for(String name:List.of("Furnace","Ore_Infuser","Seed_Reprocessor","Enchanter","Craft","Produce"))
            extensions(active,name,PREFIX+name,items);
        Map<String,List<Bill>> grouped=new LinkedHashMap<>();
        for(var bill:active.values()) grouped.computeIfAbsent(bill.page(),k->new ArrayList<>()).add(bill);
        grouped.replaceAll((k,v)->List.copyOf(v));
        // Old stations saved one lock per species. Keep their narrower filters without
        // showing duplicate recipes or ever widening a saved lock to other species.
        for(var crop:CROPS.values()) if(crop.souls()>0 && exists(crop.jar())) {
            var legacy=new Bill("Craft",0,empty.output(),1,empty.special(),Map.of(crop.jar(),1));
            active.putIfAbsent(legacy.key(),legacy);
        }
        live=new Index(Map.copyOf(grouped),Map.copyOf(active));
        revision=seen;
    }
    public static List<String> inactiveRecipes() {
        return ALL.keySet().stream().filter(k -> !live.byKey.containsKey(k)).toList();
    }
    public static List<Bill> page(String name) { return live.pages.getOrDefault(name,List.of()); }
    public static Bill recipe(String key) { return live.byKey.get(key); }
    private static String roleName(String role,String language,String fallback) {
        // Hytale's Spectre asset and its translation use different IDs. Some languages
        // omit the mountable launcher entirely, so supply the same names as its crops.
        String key=switch(role) {
            case "Void_Spectre" -> "server.npcRoles.Spectre_Void.name";
            case "Goblin_Launcher" -> "rootstock.species.Goblin_Launcher";
            default -> "server.npcRoles."+role+".name";
        };
        return translated(key,language,fallback);
    }
    private static String translated(String key,String language,String fallback) {
        var text=I18nModule.get();
        if(text==null) return fallback;
        String label=text.getMessage(language,key);
        if(label==null || label.isBlank()) label=text.getMessage(I18nModule.DEFAULT_LANGUAGE,key);
        return label==null || label.isBlank()?fallback:label;
    }
    static String title(String id) { return title(id,I18nModule.DEFAULT_LANGUAGE); }
    static boolean rootstockItem(String id) {
        return id.startsWith(PREFIX) || id.startsWith(PACKET) || id.startsWith(PLANT);
    }
    static String title(String id,String language) {
        if(LiquidMeasure.WATER.equals(id)) return "Water Bucket";
        if(LiquidMeasure.MILK.equals(id)) return "Milk Bucket";
        if(rootstockItem(id)) {
            String label=translated("rootstock.items."+id+".name",language,null);
            if(label!=null) return label;
        }
        Crop source=CROPS.get(PLANT+id+"_Block");
        if(source!=null && source.souls()>0) return source.displayName(language);
        return id.replace(PACKET,"").replace(PLANT,"").replace(PREFIX,"").replace('_',' ');
    }
    static int level(String id, String suffix) {
        for (int i=0;i<TIERS.size();i++) if (id.equals(PREFIX+TIERS.get(i)+"_"+suffix)) return i+1;
        return 0;
    }
}
