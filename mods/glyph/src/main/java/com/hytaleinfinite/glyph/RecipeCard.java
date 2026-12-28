package com.hytaleinfinite.glyph;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.*;
import java.util.function.Predicate;

/** Read-only recipe cards. Keep discovery separate from crafting and bench permissions. */
record RecipeCard(String key,String title,String output,int count,List<ItemStack> bill,
                  String station,List<String> instructions,Predicate<Set<String>> discover) {
    private static final String BENCH="Workbench  /  Tinkering", CARGO="Rover Cargo  /  Refit";
    private static final String GOLD="Ingredient_Bar_Gold",CORE="Glyph_Logic_Core";
    private static final String[] PARTS={"","Tool_Pickaxe_Iron","Tool_Hoe_Iron","Weapon_Sword_Iron",
        "Tool_Hatchet_Iron","Tool_Shovel_Iron","Glyph_Radio","Glyph_Rift_Radio","Glyph_Chime","Bench_WorkBench","Glyph_Field_Case"};
    private static final String[] NAMES={"","Pickaxe","Hoe","Sword","Hatchet","Shovel","Radio","Rift Radio","Chime","Workbench","Field Case"};
    private static final List<String> FIRST=List.of("Glyph_Logic_Core","Glyph_Terminal","Glyph_Display",
        "Glyph_Radio","Glyph_Rift_Radio","Glyph_Rover","Glyph_Pocket_Terminal","Glyph_Disk_Dock");
    private static long revision=Long.MIN_VALUE;
    private static List<RecipeCard> entries=List.of();

    boolean bench() { return BENCH.equals(station); }
    static String plain(String id) { return id.replaceFirst("^(Glyph_|Ingredient_|Tool_|Weapon_|Bench_)","").replace('_',' '); }

    static void carried(Set<String> ids,ItemStack item) {
        if (ItemStack.isEmpty(item)) return;
        String id=item.getItemId();
        ids.add(id);
        if (id.equals("Glyph_Terminal") || id.equals("Glyph_Gilded_Terminal") || id.equals("Glyph_Runic_Terminal")) ids.add("#terminal");
        if (id.equals("Glyph_Link_Plate") || id.equals("Glyph_Link_Port")) ids.add("#wired");
        if (id.equals("Glyph_Quarry_Rover") || id.equals("Glyph_Orchard_Rover")) ids.add("Glyph_Rover");
        if (RoverCoat.pigment(id)>0) ids.add("#pigment");
        int form=Equipment.form(id);
        if (form!=0 && Equipment.accepts(item,false)) ids.add("#part"+form);
    }

    private static Predicate<Set<String>> hint(String product,List<ItemStack> bill) {
        if (product.endsWith("_Disk")) return ids->ids.contains("Glyph_Disk_Dock");
        return switch (product) {
            case "Glyph_Terminal" -> ids->ids.contains(CORE);
            case "Glyph_Gilded_Terminal" -> ids->ids.contains(CORE) && ids.contains(GOLD);
            case "Glyph_Rover","Glyph_Gilded_Rover","Glyph_Quarry_Rover","Glyph_Orchard_Rover" -> ids->ids.contains("#terminal");
            case "Glyph_Pocket_Terminal","Glyph_Gilded_Pocket_Terminal" -> ids->ids.contains("#terminal") || ids.contains(CORE);
            case "Glyph_Data_Cable" -> ids->ids.contains("#terminal") || ids.contains("#wired");
            case "Glyph_Link_Plate","Glyph_Link_Port" -> ids->ids.contains("#terminal") || ids.contains("Glyph_Data_Cable");
            case "Glyph_Signal_Relay" -> ids->ids.contains("#wired");
            case "Glyph_Rift_Radio" -> ids->ids.contains("#terminal") || ids.contains("Glyph_Radio");
            case "Glyph_Chime","Glyph_Disk_Dock","Glyph_Display","Glyph_Gilded_Display","Glyph_Press","Glyph_Radio" ->
                ids->ids.contains("#terminal");
            default -> ids->bill.stream().anyMatch(item->ids.contains(item.getItemId()));
        };
    }

    private static ItemStack one(String id) { return new ItemStack(id); }
    private static RecipeCard refit(String key,String title,String output,String base,List<ItemStack> parts,
                                   String tip,Predicate<Set<String>> discover) {
        var cost=new ArrayList<ItemStack>();
        cost.add(one(base));
        cost.addAll(parts);
        return new RecipeCard(key,title,output,1,List.copyOf(cost),CARGO,
            List.of("Leave all other Cargo slots empty.",tip,"Choose Refit. Recover the result in Cargo."),discover);
    }

    private static void fittings(List<RecipeCard> cards,boolean gilded,boolean pocket) {
        String base="Glyph_"+(gilded?"Gilded_":"")+(pocket?"Pocket_Terminal":"Rover");
        String title=(gilded?"Gilded ":"")+(pocket?"Pocket":"Rover");
        for(int i=1;i<PARTS.length;i++) {
            if (pocket && (i<6 || i>8)) continue;
            String tag="#part"+i;
            cards.add(refit("fit/"+base+"/"+i,title+" + "+NAMES[i],base,base,List.of(one(PARTS[i])),
                pocket?"Part in slot 1, Pocket directly below in slot 5.":"Rover in slot 1, part in slot 2. Its left arm must be free.",
                ids->ids.contains(base) && ids.contains(tag)));
        }
    }

    private static void trim(List<RecipeCard> cards,boolean gilded,boolean rainbow) {
        String machine=gilded?"Glyph_Gilded_Rover":"Glyph_Rover";
        String name=rainbow?"Rainbow":"Trans pride";
        cards.add(new RecipeCard("bands/"+machine+"/"+rainbow,plain(machine)+" / "+name,machine,1,
            List.of(one(machine),one("Ingredient_Stick")),CARGO,
            List.of("Add one pigment of each colour in any order.",
                rainbow?"Red, Orange, Yellow, Green, Blue and Purple.":"Azure, Pink and White.",
                "Leave the other slots empty and choose Refit."),ids->ids.contains(machine)||ids.contains("#pigment")));
    }

    private static void cargo(List<RecipeCard> cards) {
        for(boolean gilded:new boolean[]{false,true}) {
            fittings(cards,gilded,false);
            fittings(cards,gilded,true);
            trim(cards,gilded,true);
            trim(cards,gilded,false);
            String terminal=gilded?"Glyph_Gilded_Terminal":"Glyph_Terminal";
            String bars=gilded?GOLD:"Ingredient_Bar_Iron";
            cards.add(refit("tracks/"+terminal,plain(terminal)+" + tracks",gilded?"Glyph_Gilded_Rover":"Glyph_Rover",terminal,
                List.of(new ItemStack(bars,7),one("Furniture_Crude_Chest_Small")),"Pack the Terminal to keep its drive.",s->s.contains(terminal)));
        }
        for(String base:List.of("Terminal","Pocket_Terminal","Rover")) {
            String id="Glyph_"+base;
            cards.add(refit("gild/"+base,"Gild a "+plain(base),"Glyph_Gilded_"+base,id,
                List.of(new ItemStack(GOLD,base.equals("Rover")?14:7)),"Use the packed machine with its original drive.",
                s->s.contains(id) && s.contains(GOLD)));
        }
        cards.add(refit("port","Plate to Port","Glyph_Link_Port","Glyph_Link_Plate",List.of(),
            "Put one Link Plate in any slot.",s->s.contains("#wired")));
        cards.add(refit("plate","Port to Plate","Glyph_Link_Plate","Glyph_Link_Port",List.of(),
            "Put one Link Port in any slot.",s->s.contains("#wired")));
        cards.add(refit("runic","Build a Runic Terminal","Glyph_Runic_Terminal","Glyph_Rune_Relay",
            List.of(new ItemStack(GOLD,7),one("Ingredient_Crystal_Cyan")),"Use a plain Rune Relay from an operator.",s->s.contains("Glyph_Rune_Relay")));
        for(boolean lens:new boolean[]{true,false}) {
            String id=lens?"Glyph_Lenskeeper_Head":"Glyph_Archivist_Head";
            String base=lens?"Glyph_Display":"Glyph_Gilded_Terminal";
            cards.add(new RecipeCard(id,plain(id),id,1,List.of(one(base),new ItemStack("Ingredient_Bone_Fragment",8)),
                "Rover Cargo  /  Craft",List.of("Use a new, unlabelled device. One Skull can replace the bones.",
                    "Keep everything inside a 3 x 3 area. Empty all other slots.","Send  craft 1 "+id),s->s.contains(base)));
        }
        for(boolean cover:new boolean[]{true,false}) {
            String id=cover?"Glyph_Journal":"Glyph_Folio";
            cards.add(new RecipeCard(id,plain(id),id,1,
                List.of(one("Glyph_Print"),one("Ingredient_Fibre"),one(cover?"Ingredient_Leather_Light":"Glyph_Print")),
                "Rover Cargo  /  Craft",List.of("Use separate slots in a 3 x 3 area. Empty all other slots.",
                    "Read order follows slot order. Up to 16 pages.","Send  craft 1 "+id),s->s.contains("Glyph_Press")||s.contains("Glyph_Print")));
        }
    }

    static synchronized List<RecipeCard> all() {
        long version=MachineRecipes.revision();
        if (version==revision) return entries;
        var cards=new ArrayList<RecipeCard>();
        for (var r:MachineRecipes.automatic(BenchType.Crafting)) {
            var out=r.getPrimaryOutput();
            if (out==null || out.getItemId()==null || !out.getItemId().startsWith("Glyph_")) continue;
            String id=out.getItemId();
            var cost=Arrays.stream(r.getInput()).map(MachineRecipes::product).toList();
            cards.add(new RecipeCard(id,plain(id),id,out.getQuantity(),cost,BENCH,
                List.of("Use the Workbench or load the ingredients into a Rover.",
                    "Preview in the Rover shell with  craft 0 "+id,"Make one batch with  craft 1 "+id),hint(id,cost)));
        }
        cards.sort(Comparator.comparingInt((RecipeCard c)->{
            int i=FIRST.indexOf(c.output);
            return i>=0?i:FIRST.size()+(c.output.endsWith("_Disk")?1:0);
        }).thenComparing(RecipeCard::title));
        cargo(cards);
        entries=List.copyOf(cards);
        revision=version;
        return entries;
    }
}
