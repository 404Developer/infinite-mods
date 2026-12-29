package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.util.Config;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bson.BsonDocument;

/** Rules describe both occupied layers. A single input cannot silently consume
 * a second layer. A matching pair is replaced in one operation. */
public final class EntropyRecipe {
    static final class Drop {
        static final BuilderCodec<Drop> CODEC=BuilderCodec.builder(Drop.class,Drop::new)
            .append(new KeyedCodec<>("Item",Codec.STRING),(d,v)->d.item=v,d->d.item).add()
            .append(new KeyedCodec<>("Quantity",Codec.INTEGER),(d,v)->d.count=v,d->d.count==1 ? null : d.count).add()
            .build();

        private String item;
        private int count=1;
        private Drop() {}
        private Drop(String item,int count) { this.item=item; this.count=count; }
        String item() { return item; }
        int count() { return count; }
        boolean valid() { return item!=null && !item.isBlank() && count>0 && count<=100; }
    }

    public static final BuilderCodec<EntropyRecipe> CODEC=BuilderCodec.builder(EntropyRecipe.class,EntropyRecipe::new)
        .append(new KeyedCodec<>("Mode",Codec.STRING),(r,v)->r.mode=v.strip().toUpperCase(Locale.ROOT),r->r.mode).add()
        .append(new KeyedCodec<>("InputBlock",Codec.STRING),(r,v)->r.block=v,r->r.block).add()
        .append(new KeyedCodec<>("InputFluid",Codec.STRING),(r,v)->r.fluid=v,r->r.fluid).add()
        .append(new KeyedCodec<>("Match",Codec.BSON_DOCUMENT),(r,v)->r.match=v.clone(),r->r.match).add()
        .append(new KeyedCodec<>("KeepProperties",Codec.BOOLEAN),(r,v)->r.keep=v,r->r.keep).add()
        .append(new KeyedCodec<>("OutputState",Codec.STRING),(r,v)->r.state=v,r->r.state).add()
        .append(new KeyedCodec<>("OutputRotation",Codec.INTEGER),(r,v)->r.rotation=v,r->r.rotation).add()
        .append(new KeyedCodec<>("OutputLevel",Codec.INTEGER),(r,v)->r.level=v,r->r.level).add()
        .append(new KeyedCodec<>("OutputBlock",Codec.STRING),(r,v)->r.solid=v,r->r.solid).add()
        .append(new KeyedCodec<>("OutputFluid",Codec.STRING),(r,v)->r.liquid=v,r->r.liquid).add()
        .append(new KeyedCodec<>("Drop",Codec.STRING),(r,v)->r.drop=v,r->r.drop).add()
        .append(new KeyedCodec<>("Quantity",Codec.INTEGER),(r,v)->r.count=v,r->r.count==1 ? null : r.count).add()
        .append(new KeyedCodec<>("Drops",new ArrayCodec<>(Drop.CODEC,Drop[]::new)),(r,v)->r.drops=v,r->r.drops).add()
        .build();

    private String mode,block,fluid,solid,liquid,drop;
    private String state;
    private Integer rotation,level;
    private Boolean keep;
    private Drop[] drops;
    private BsonDocument match;
    private EntropyMatch compiled;
    private int count=1;
    private record Key(boolean cool,String block,String fluid) {}
    private static volatile Map<Key,List<EntropyRecipe>> lookup=Map.of();

    private EntropyRecipe() {}
    private EntropyRecipe(boolean cool,String block,String fluid,String solid,String liquid,String drop) {
        this.mode=cool ? "COOL" : "HEAT";
        this.block=block;
        this.fluid=fluid;
        this.solid=solid;
        this.liquid=liquid;
        this.drop=drop;
    }

    public boolean valid() {
        if (!wellFormed()) return false;
        try { compile(); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    private EntropyMatch compile() {
        if (compiled==null) compiled=new EntropyMatch(match,block!=null,fluid!=null);
        return compiled;
    }

    private boolean wellFormed() {
        if (drops!=null) {
            if (drop!=null) return false;
            for (var d:drops) if (d==null || !d.valid()) return false;
        }
        return ("COOL".equals(mode) || "HEAT".equals(mode)) && (block!=null || fluid!=null)
            && (block==null || !block.isBlank()) && (fluid==null || !fluid.isBlank())
            && (state==null || solid!=null && !state.isBlank())
            && (rotation==null || solid!=null && rotation>=0 && rotation<RotationTuple.VALUES.length)
            && (level==null || liquid!=null && level>=1 && level<=9)
            && (solid==null || !solid.isBlank() && (!solid.equals(block) || fluid!=null || rotation!=null || state!=null))
            && (liquid==null || !liquid.isBlank() && (!liquid.equals(fluid) || block!=null || level!=null))
            && (solid==null || liquid==null) && (drop==null ? count==1 : !drop.isBlank() && count>0 && count<=100);
    }

    public boolean cool() { return "COOL".equals(mode); }
    public String inputBlock() { return block; }
    public String inputFluid() { return fluid; }
    public String outputBlock() { return solid; }
    public String outputFluid() { return liquid; }
    public String drop() { return drop; }
    public int quantity() { return count; }
    List<Drop> drops() {
        if (drops!=null) return List.of(drops);
        return drop==null ? List.of() : List.of(new Drop(drop,count));
    }
    boolean selectsState() { return match!=null && match.containsKey("State") || keepProperties(); }
    boolean keepProperties() { return Boolean.TRUE.equals(keep); }
    public String outputState() { return state; }
    public int outputRotation(int previous) {
        if (rotation!=null) return rotation;
        // Existing books implicitly preserve rotation alone.
        return Boolean.FALSE.equals(keep) ? RotationTuple.NONE_INDEX : previous;
    }
    boolean keepLevel() { return level==null && keepProperties() && fluid!=null && liquid!=null; }
    public int outputLevel() { return level==null ? 9 : level; }

    public boolean matches(String state,int rotation,int level,boolean source) {
        return compile().matches(state,rotation,level,source);
    }

    static final class Book {
        static final BuilderCodec<Book> CODEC=BuilderCodec.builder(Book.class,Book::new)
            .append(new KeyedCodec<>("Recipes",new ArrayCodec<>(EntropyRecipe.CODEC,EntropyRecipe[]::new)),
                (b,v)->b.rules=v,b->b.rules).add().build();
        private EntropyRecipe[] rules=defaults(false);

        void migrate() {
            var prior=defaults(true);
            if (rules.length!=prior.length) return;
            // Only the complete, unmodified old list should follow the new
            // defaults. Keep the exact semantics of customised books.
            var info=new ExtraInfo();
            for (int i=0;i<rules.length;i++) {
                if (rules[i]==null || !EntropyRecipe.CODEC.encode(prior[i],info).equals(EntropyRecipe.CODEC.encode(rules[i],info))) return;
            }
            rules=defaults(false);
        }
    }

    private static EntropyRecipe[] defaults(boolean legacy) {
        var rows=new ArrayList<EntropyRecipe>();
        for (String material:new String[]{"Aqua","Basalt","Calcite","Chalk","Dawnstone","Lime","Magma_Cooled","Marble",
                "Quartzite","Sandstone","Sandstone_Red","Sandstone_White","Shale","Slate","Stone","Volcanic"}) {
            var rock="Rock_"+material;
            rows.add(new EntropyRecipe(false,rock+"_Cobble",null,rock,null,null));
            rows.add(new EntropyRecipe(true,rock,null,rock+"_Cobble",null,null));
        }
        for (String climate:new String[]{"","_Burnt","_Cold","_Deep","_Dry","_Sunny","_Wet"}) {
            String dirt="Soil_Dirt"+switch (climate) {
                case "_Deep","_Sunny" -> "_Lush";
                default -> climate;
            };
            for (String suffix:new String[]{"","_Full"})
                rows.add(new EntropyRecipe(true,"Soil_Grass"+climate+suffix,null,dirt,null,null));
        }
        rows.add(new EntropyRecipe(true,"Rock_Stone_Brick_Smooth",null,"Rock_Stone_Brick",null,null));
        rows.add(new EntropyRecipe(true,"Rock_Stone_Brick",null,"Rock_Stone_Cobble",null,null));
        rows.add(new EntropyRecipe(true,"Rootstock_Soulstone_Bricks",null,"Rootstock_Soulstone_Cracked_Bricks",null,null));
        rows.add(new EntropyRecipe(false,"Rock_Ice",null,null,"Water_Source",null));
        for (String snow:new String[]{"Soil_Snow","Soil_Snow_Half"}) {
            var melt=new EntropyRecipe(false,snow,null,null,legacy ? "Water_Source" : "Water",null);
            if (!legacy) melt.level=1;
            rows.add(melt);
        }
        rows.add(new EntropyRecipe(true,null,"Water_Source","Rock_Ice",null,null));
        rows.add(new EntropyRecipe(true,null,"Water",null,null,"Soil_Snow_Half"));
        rows.add(new EntropyRecipe(true,null,"Lava_Source","Rock_Basalt",null,null));
        if (!legacy) rows.add(new EntropyRecipe(true,null,"Lava","Rock_Basalt",null,null));
        rows.add(new EntropyRecipe(true,null,"Fire",null,null,null));
        rows.add(new EntropyRecipe(false,null,"Water_Source",null,null,null));
        rows.add(new EntropyRecipe(false,null,"Water",null,null,null));
        return rows.toArray(EntropyRecipe[]::new);
    }

    static void load(Config<Book> config) {
        config.get().migrate();
        var recipes=new HashMap<Key,List<EntropyRecipe>>();
        for (var recipe:config.get().rules) {
            if (recipe==null || !recipe.wellFormed()) throw new IllegalArgumentException("Invalid Lattice entropy recipe");
            recipe.compile();
            var key=new Key(recipe.cool(),recipe.block,recipe.fluid);
            var options=recipes.computeIfAbsent(key,k->new ArrayList<>());
            for (var existing:options)
                if (existing.conditions().equals(recipe.conditions()))
                    throw new IllegalArgumentException("Duplicate entropy match for "+key);
            options.add(recipe);
        }
        // Specific recipes precede general ones. Preserve file order on ties.
        for (var options:recipes.values()) options.sort(java.util.Comparator
            .comparingInt((EntropyRecipe r)->r.conditions().size()).reversed());
        lookup=Map.copyOf(recipes);
        config.save().join();
    }

    static List<EntropyRecipe> all() {
        return lookup.values().stream().flatMap(List::stream)
            .sorted(java.util.Comparator.comparing(EntropyRecipe::cool)
                .thenComparing(r->r.block!=null ? r.block : r.fluid)
                .thenComparing(r->r.fluid==null ? "" : r.fluid)).toList();
    }
    String requirement() { return match==null || match.isEmpty() ? "" : match.toJson(); }

    private BsonDocument conditions() { return match==null ? new BsonDocument() : match; }

    static List<EntropyRecipe> candidates(boolean cool,String block,Fluid fluid) {
        if (fluid==null) return lookup.getOrDefault(new Key(cool,block,null),List.of());
        var result=lookup.get(new Key(cool,block,fluid.getId()));
        if (result!=null) return result;
        if (Fluids.isWater(fluid)) return lookup.getOrDefault(new Key(cool,block,Fluids.isSource(fluid) ? "Water_Source" : "Water"),List.of());
        if (Fluids.isSource(fluid) && fluid.getId().startsWith("Lava"))
            return lookup.getOrDefault(new Key(cool,block,"Lava_Source"),List.of());
        return List.of();
    }
}
