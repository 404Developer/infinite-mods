package com.hytaleinfinite.glyph;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.*;

/** Shared by Rovers and Runic queries. Only asset properties are published, never
 * component data, private inventories, programs or the contents of item metadata. */
final class Inspection {
    private Inspection() {}

    private static void asset(Set<String> tags,AssetExtraInfo.Data data) {
        if (data==null || data.getRawTags()==null) return;
        data.getRawTags().forEach((key,values)->{
            tags.add(key);
            if (values!=null) for (var value:values) tags.add(key+AssetExtraInfo.Data.TAG_VALUE_SEPARATOR+value);
        });
    }

    private static String encode(Set<String> tags) {
        var text=new StringBuilder();
        for (var tag:tags) {
            if (tag==null || tag.isBlank() || tag.indexOf('\n')>=0 || tag.indexOf('\r')>=0) continue;
            if (tag.length()+text.length()>2047) break;
            text.append(tag).append('\n');
        }
        return text.toString();
    }

    static String itemTags(ItemStack item) {
        var tags=new TreeSet<String>();
        var kind=item.getItem();
        asset(tags,kind.getData());
        if (RoverBoat.accepts(item) || item.getItemId().equals("Potion_Empty")) tags.add("RoverAction=Place");
        if (kind.getResourceTypes()!=null) for (var type:kind.getResourceTypes()) tags.add(type.id);
        return encode(tags);
    }

    static Set<String> blockTags(BlockType type) {
        var base=Blocks.withoutState(type);
        String name=base.getId();
        var tags=new TreeSet<String>();
        tags.add(String.valueOf(type.getMaterial()));
        tags.add(String.valueOf(type.getOpacity()));
        if (base.getGroup()!=null && !base.getGroup().isEmpty()) tags.add(base.getGroup());
        if (base.getFarming()!=null) tags.add("Farming");
        if (base.getBench()!=null) tags.add("Bench");
        asset(tags,base.getData());
        if (base!=type) asset(tags,type.getData());
        Equipment.toolTags(tags,name,base.getFarming()!=null);
        if (name.equals("Kinetic_Apiary") || name.equals("Kinetic_Cauldron") || name.equals("Circuitry_Compost_Bin"))
            tags.add("RoverAction=Use");
        return tags;
    }

    static String block(World world,int x,int y,int z,BlockType type,List<String> fields) {
        var base=Blocks.withoutState(type);
        // Hytale stores liquid alongside a block. Preserve a sign, crop or other
        // block as the main result while allowing a pure liquid to be inspected.
        var fluid=Fluids.fluid(world,x,y,z);
        String liquid=WorldLiquids.liquid(fluid);
        if (fluid!=null && liquid.isEmpty()) liquid=Objects.toString(fluid.getId(),"");
        boolean pure=!liquid.isEmpty() && base.getId().equals(BlockType.EMPTY_KEY);
        String name=pure?liquid:base.getId();
        if (fields==null) return name;
        var rotation=Blocks.rotation(world,x,y,z);
        String material=pure?"Liquid":String.valueOf(type.getMaterial()),opacity=String.valueOf(type.getOpacity());
        String group=pure?"Fluid":Objects.toString(base.getGroup(),"");
        Set<String> tags=pure?new TreeSet<>():blockTags(type);
        if (pure) {
            tags.add(material);
            tags.add(opacity);
            tags.add(group);
            tags.add(liquid);
            tags.add(WorldLiquids.source(fluid)?"Source":"Flowing");
            asset(tags,fluid.getData());
        }
        fields.add(name);
        fields.add(pure?fluid.getId():Objects.toString(Blocks.state(world,x,y,z),""));
        fields.add(Integer.toString(rotation.index()));
        fields.add(material);
        fields.add(opacity);
        fields.add(group);
        fields.add(Direction.SOUTH.toWorld(rotation).name().toLowerCase(Locale.ROOT));
        fields.add(encode(tags));
        fields.add(Details.block(world,x,y,z,type,liquid,fluid));
        return name;
    }
}
