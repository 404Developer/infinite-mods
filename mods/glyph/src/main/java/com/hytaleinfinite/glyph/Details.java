package com.hytaleinfinite.glyph;

import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hytaleinfinite.api.world.Fluids;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;

/**
 * Named, read-only details contributed by other mods. A probe runs on the
 * world thread. Return null for unrelated assets. Expose only public
 * information, never private inventories, ownership or program contents.
 * Retain the registration and close it when unloading your plugin.
 */
public final class Details {
    private Details() {}
    private static final System.Logger LOG=System.getLogger(Details.class.getName());
    private static final Set<String> BUILTIN=Set.of("name","count","nbt","maxCount","displayName","tags","fuel",
        "maxDamage","damage","durability","itemGroups","lore","potionEffects","unbreakable","enchantments",
        "printout","rover","pocket","disk","state","material","opacity","group","fluid");
    private static final Registry<ItemProvider> ITEMS=new Registry<>();
    private static final Registry<BlockProvider> BLOCKS=new Registry<>();
    private static final Registry<EntityProvider> ENTITIES=new Registry<>();
    private static final Set<String> ENTITY_FIELDS=Set.of("id","role","Pos","health","maxHealth","dimension");

    /** Called on the owning world thread after claim checks. Do not retain the entity reference. */
    @FunctionalInterface
    public interface EntityProvider {
        JsonObject inspect(World world,Ref<EntityStore> entity);
    }

    public static Peripherals.Registration registerEntities(String field,EntityProvider provider) {
        if (field!=null && ENTITY_FIELDS.contains(field)) throw new IllegalArgumentException("Choose a distinct detail name");
        return ENTITIES.add(field,provider);
    }

    static String entity(JsonObject fields,World world,Ref<EntityStore> ref) {
        return ENTITIES.collect(fields,p->p.inspect(world,ref));
    }

    @FunctionalInterface
    public interface ItemProvider {
        JsonObject inspect(ItemStack stack);
    }

    @FunctionalInterface
    public interface BlockProvider {
        JsonObject inspect(World world,int x,int y,int z,BlockType type);
    }

    public static Peripherals.Registration registerItems(String field,ItemProvider provider) {
        return ITEMS.add(field,provider);
    }

    public static Peripherals.Registration registerBlocks(String field,BlockProvider provider) {
        return BLOCKS.add(field,provider);
    }

    static String item(ItemStack item) {
        var fields=new JsonObject();
        ItemLabels.read(fields,item);
        int colour=DiskColours.index(item.getItemId());
        if (colour>0) {
            var detail=new JsonObject();
            detail.addProperty("colour",1<<(colour-1));
            detail.addProperty("finish",RoverCoat.name(colour));
            detail.addProperty("rgb",DiskColours.rgb(item));
            fields.add("disk",detail);
        }
        if (Prints.readable(item.getItemId())) {
            var detail=new JsonObject();
            detail.addProperty("pages",Prints.pages(item).length);
            detail.addProperty("bound","Glyph_Journal".equals(item.getItemId()));
            fields.add("printout",detail);
        }
        if (item.getItemId().endsWith("Rover") && RoverHardware.known(item.getItemId()))
            finish(fields,"rover",item.getFromMetadataOrNull(Drive.KEY));
        if (Handheld.pocket(item.getItemId())) finish(fields,"pocket",item.getFromMetadataOrNull(Drive.KEY));
        return ITEMS.collect(fields,p->p.inspect(item));
    }

    private static void finish(JsonObject fields,String key,Drive drive) {
        int coat=drive==null?0:drive.coat;
        var info=new JsonObject();
        info.addProperty("finish",RoverCoat.name(coat));
        if (drive!=null && drive.bands!=0) info.addProperty("bands",RoverCoat.bands(drive.bands));
        if (coat>0) {
            info.addProperty("colour",1<<(coat-1));
            info.addProperty("rgb",drive.rgb());
        }
        fields.add(key,info);
    }

    static String block(World world,int x,int y,int z,BlockType type,String liquid,Fluid fluid) {
        var fields=new JsonObject();
        if (!liquid.isEmpty()) {
            var info=new JsonObject();
            info.addProperty("name",liquid);
            info.addProperty("variant",fluid.getId());
            info.addProperty("source",Fluids.isSource(fluid));
            info.addProperty("level",Fluids.level(world,x,y,z));
            fields.add("fluid",info);
        }
        if (type.getId().contains("Rover")) {
            var d=GlyphNode.at(world,x,y,z);
            if (d!=null && d.rover()) finish(fields,"rover",d.drive);
        }
        return BLOCKS.collect(fields,p->p.inspect(world,x,y,z,type));
    }

    private static final class Registry<T> {
        private record Entry<T>(T provider) {}
        private final ConcurrentSkipListMap<String,Entry<T>> providers=new ConcurrentSkipListMap<>();

        Peripherals.Registration add(String name,T provider) {
            if (name==null || !name.matches("[a-zA-Z_][a-zA-Z_0-9]{0,63}") || BUILTIN.contains(name))
                throw new IllegalArgumentException("Choose a distinct detail name");
            var entry=new Entry<>(java.util.Objects.requireNonNull(provider));
            if (providers.putIfAbsent(name,entry)!=null) throw new IllegalArgumentException("Detail already registered");
            return ()->providers.computeIfPresent(name,(key,current)->current==entry?null:current);
        }

        String collect(JsonObject fields,Function<T,JsonObject> query) {
            int budget=8000;
            for (var pair:providers.entrySet()) {
                String name=pair.getKey();
                try {
                    var detail=query.apply(pair.getValue().provider());
                    if (detail==null) continue;
                    int size=detail.toString().length()+name.length()+4;
                    if (size>4096 || size>budget) continue;
                    budget-=size;
                    fields.add(name,detail);
                } catch (RuntimeException failure) {
                    providers.computeIfPresent(name,(key,current)->current==pair.getValue()?null:current);
                    FailureReport.log(LOG,System.Logger.Level.WARNING,"Disabled detail provider "+name,failure);
                }
            }
            return fields.size()==0?"":fields.toString();
        }
    }
}
