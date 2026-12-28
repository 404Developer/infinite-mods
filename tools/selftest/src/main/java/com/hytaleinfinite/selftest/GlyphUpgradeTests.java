package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.glyph.Retrofit;
import java.util.*;
import org.bson.*;

/** Exercise the recipe used by both the Cargo button and turtle.craft against the loaded part catalogue. */
@SuppressWarnings("deprecation")
record GlyphUpgradeTests(SelfTest test) {
    private static final List<String> CHASSIS=List.of("Rover","Gilded_Rover","Quarry_Rover","Orchard_Rover");
    private static final List<String> POCKETS=List.of("Pocket_Terminal","Gilded_Pocket_Terminal");
    private static final Set<String> MOBILE=Set.of("Glyph_Radio","Glyph_Rift_Radio","Glyph_Chime");
    private static final short CENTER=5;

    private static SimpleItemContainer setup(String name) {
        var tray=new SimpleItemContainer((short)16);
        var drive=BsonDocument.parse("""
            {"Serial":6217,"Title":"Kiln","Configured":true,"Fuel":84,"Enamel":4}
            """);
        drive.put("Files",Codec.STRING_ARRAY.encode(new String[]{"keep.lua","return 12"},new ExtraInfo()));
        tray.setItemStackForSlot(CENTER,new ItemStack("Glyph_"+name).withMetadata("GlyphDrive",drive));
        return tray;
    }

    private static boolean fitted(String name,String part,int offset) {
        var tray=setup(name);
        var tool=new ItemStack(part);
        short position=(short)(CENTER+offset);
        tray.setItemStackForSlot(position,tool);
        var result=Retrofit.preview(tray);
        if (result==null || result.slot()!=CENTER || !tool.equals(tray.getItemStack(position))
                || !ItemStack.isEmpty(result.tray().getItemStack(position)) || Containers.stacks(result.tray()).size()!=1)
            return false;
        var item=result.machine();
        var drive=item.getMetadata().getDocument("GlyphDrive");
        String mount=offset==-4?"Back":offset==-1?"Right":"Left";
        if (!drive.containsKey(mount) || !tool.equals(ItemStack.CODEC.decode(drive.get(mount),new ExtraInfo()))) return false;
        // It must not overwrite an occupied mount.
        result.tray().setItemStackForSlot(position,new ItemStack("Glyph_Radio"));
        return Retrofit.preview(result.tray())==null && item.getItemId().equals("Glyph_"+name) &&
            drive.getNumber("Serial").intValue()==6217 && drive.getNumber("Fuel").intValue()==84 &&
            drive.getNumber("Enamel").intValue()==4 && drive.getString("Title").getValue().equals("Kiln") &&
            Arrays.equals(Codec.STRING_ARRAY.decode(drive.get("Files"),new ExtraInfo()),new String[]{"keep.lua","return 12"});
    }

    private static boolean pair(String a,String b) {
        var tray=setup("Rover");
        tray.setItemStackForSlot((short)4,new ItemStack(a));
        tray.setItemStackForSlot((short)6,new ItemStack(b));
        var result=Retrofit.preview(tray);
        if (result==null || Containers.stacks(result.tray()).size()!=1) return false;
        var metadata=result.machine().getMetadata().getDocument("GlyphDrive");
        return ItemStack.CODEC.decode(metadata.get("Left"),new ExtraInfo()).getItemId().equals(b)
            && ItemStack.CODEC.decode(metadata.get("Right"),new ExtraInfo()).getItemId().equals(a);
    }

    private static boolean trim(String name) {
        var tray=setup(name);
        tray.setItemStackForSlot((short)4,new ItemStack("Tool_Pickaxe_Iron"));
        var first=Retrofit.preview(tray);
        if (first==null) return false;
        var input=first.tray();
        input.setItemStackForSlot((short)0,new ItemStack("Ingredient_Stick",2));
        input.setItemStackForSlot((short)12,new ItemStack("Plant_Petals_White"));
        input.setItemStackForSlot((short)15,new ItemStack("Plant_Petals_Pink"));
        if (Retrofit.preview(input)!=null) return false;
        input.setItemStackForSlot((short)2,new ItemStack("Plant_Petals_Azure"));
        var result=Retrofit.preview(input);
        if (result==null || input.getItemStack((short)0).getQuantity()!=2 ||
                result.tray().getItemStack((short)0).getQuantity()!=1) return false;
        var drive=result.machine().getMetadata().getDocument("GlyphDrive");
        if (drive.getNumber("Bands").intValue()!=2 || drive.getNumber("Enamel").intValue()!=4 ||
                drive.getNumber("Serial").intValue()!=6217 || drive.getNumber("Fuel").intValue()!=84 ||
                !drive.containsKey("Right") || !drive.containsKey("Files")) return false;
        var plain=Retrofit.preview(result.tray());
        if (plain==null || Containers.stacks(plain.tray()).size()!=1) return false;
        var saved=plain.machine().getMetadata().getDocument("GlyphDrive");
        if (saved.getNumber("Bands",new BsonInt32(0)).intValue()!=0 || saved.getNumber("Enamel").intValue()!=4) return false;
        plain.tray().setItemStackForSlot((short)7,new ItemStack("Plant_Petals_Red"));
        var dyed=Retrofit.preview(plain.tray());
        return dyed!=null && dyed.machine().getMetadata().getDocument("GlyphDrive").getNumber("Enamel").intValue()==15;
    }

    private static boolean blend(String name) {
        var tray=setup(name);
        boolean pocket=name.endsWith("Pocket_Terminal");
        short mount=pocket?(short)1:(short)6;
        tray.setItemStackForSlot(mount,new ItemStack("Glyph_Radio"));
        var fitted=Retrofit.preview(tray);
        if (fitted==null) return false;
        var start=fitted.tray();
        start.setItemStackForSlot((short)0,new ItemStack("Ingredient_Crystal_Blue",2));
        start.setItemStackForSlot((short)15,new ItemStack("Plant_Petals_Red",2));
        var tinted=Retrofit.preview(start);
        if (tinted==null || start.getItemStack((short)0).getQuantity()!=2 ||
                tinted.tray().getItemStack((short)0).getQuantity()!=1 || Retrofit.preview(tinted.tray())!=null) return false;
        var drive=tinted.machine().getMetadata().getDocument("GlyphDrive");
        if (drive.getNumber("Mixed").intValue()!=0xf5acea || drive.getNumber("Enamel").intValue()!=3 ||
            drive.getNumber("Serial").intValue()!=6217 || drive.getNumber("Fuel").intValue()!=84 ||
            !drive.containsKey(pocket?"Back":"Left") || !drive.containsKey("Files")) return false;
        var weighted=tinted.tray();
        weighted.setItemStackForSlot((short)13,new ItemStack("Plant_Petals_Red"));
        var again=Retrofit.preview(weighted);
        if (again==null || again.machine().getMetadata().getDocument("GlyphDrive").getNumber("Mixed").intValue()!=0xf895b5) return false;
        var wash=again.tray();
        var sponge=new ItemStack("Kinetic_Soaked_Sponge");
        wash.setItemStackForSlot((short)10,sponge);
        wash.setItemStackForSlot((short)14,new ItemStack("Plant_Petals_Pink"));
        if (Retrofit.preview(wash)!=null) return false;
        wash.removeItemStackFromSlot((short)14);
        var clean=Retrofit.preview(wash);
        if (clean==null || !sponge.equals(clean.tray().getItemStack((short)10)) || Retrofit.preview(clean.tray())!=null) return false;
        var data=clean.machine().getMetadata().getDocument("GlyphDrive");
        return data.getNumber("Enamel",new BsonInt32(0)).intValue()==0 &&
            data.getNumber("Mixed",new BsonInt32(-1)).intValue()==-1 && data.getNumber("Serial").intValue()==6217;
    }

    void run() {
        test.expect(POCKETS.stream().allMatch(GlyphUpgradeTests::blend),
            "Glyph / both Pockets mix by slot, preserve the Radio and reuse the Soaked Sponge");
        test.expect(CHASSIS.stream().allMatch(GlyphUpgradeTests::blend),
            "Glyph / all four Rovers mix exact RGB and wash without losing their fitted parts and files");
        test.expect(CHASSIS.stream().allMatch(GlyphUpgradeTests::trim),
            "Glyph / all four Rover chassis take trans pride bands and keep the tool, colour, serial and files through removal");
        var found=Retrofit.upgrades(false);
        var expected=new TreeSet<>(MOBILE);
        expected.add("Glyph_Field_Case");
        expected.add("Bench_WorkBench");
        for (String id:Item.getAssetMap().getAssetMap().keySet()) {
            if (!id.matches("(Tool_(Pickaxe|Hatchet|Hoe|Shovel)|Weapon_Sword)_.+")) continue;
            var stack=new ItemStack(id);
            if (stack.isValid() && !stack.isBroken() && !Containers.holdsItems(stack)) expected.add(id);
        }
        test.expect(expected.size()>=10 && found.containsAll(expected) && MOBILE.equals(Set.copyOf(Retrofit.upgrades(true))),
            "Glyph / recipe catalogue covers all loaded tools and portable parts / "+found.size());
        var failures=new ArrayList<String>();
        for (String name:CHASSIS) for (String part:found) for (int offset:new int[]{-1,1})
            if (!fitted(name,part,offset)) failures.add(name+" "+part+" "+offset);
        test.expect(failures.isEmpty(),"Glyph / every advertised part fits either free Rover arm and preserves metadata / "+
            (found.size()*8)+" layouts / "+failures.stream().limit(5).toList());
        failures.clear();
        for (String name:POCKETS) for (String part:found) {
            var tray=setup(name);
            tray.setItemStackForSlot((short)1,new ItemStack(part));
            if (MOBILE.contains(part)?!fitted(name,part,-4):Retrofit.preview(tray)!=null) failures.add(name+" "+part);
        }
        test.expect(failures.isEmpty(),"Glyph / both Pocket models accept exactly the portable upgrades / "+
            (found.size()*2)+" layouts / "+failures.stream().limit(5).toList());
        var parts=List.of("Glyph_Radio","Glyph_Rift_Radio","Glyph_Chime","Bench_WorkBench","Glyph_Field_Case",
            "Tool_Hatchet_Iron","Tool_Shovel_Iron","Tool_Hoe_Iron","Tool_Pickaxe_Iron","Weapon_Sword_Iron");
        failures.clear();
        for (String left:parts) for (String right:parts) if (!pair(left,right)) failures.add(left+" "+right);
        test.expect(failures.isEmpty(),"Glyph / all 100 ordered pairs of fitted arm types preserve driver sides / "+
            failures.stream().limit(5).toList());
    }
}
