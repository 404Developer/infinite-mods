package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Exercise real harvesting, including non-solid blocks, tool selection and native drops. */
record GlyphHarvestTests(SelfTest test,World world,int x,int y,int z) {
    private static final String SWORD="Weapon_Sword_Iron", HOE="Tool_Hoe_Iron", SHOVEL="Tool_Shovel_Iron";
    private static final String PUMPKIN="Plant_Crop_Pumpkin_Block";

    void run() {
        cut(0,"Cloth_Block_Wool_Blue",SWORD,SHOVEL,"Cloth_Block_Wool_Blue");
        cut(1,"Deco_SpiderWeb_Full",SWORD,HOE,null);
        cut(2,"Plant_Leaves_Oak",SHOVEL,"Glyph_Radio",null);
        cut(3,"Wood_Bamboo_Trunk",HOE,"Glyph_Chime","Wood_Bamboo_Trunk");
        cut(4,"Plant_Sapling_Bamboo",SWORD,"Glyph_Radio","Plant_Sapling_Bamboo");
        cut(5,"Plant_Cactus_1",HOE,SWORD,"Plant_Cactus_1");
        cut(6,"Deco_Halloween_Pumpkin_Cute",SHOVEL,SWORD,null);
        cut(7,"Plant_Grass_Lush",HOE,"Glyph_Radio",null);
        cut(8,"Plant_Flower_Bushy_Red","Tool_Hatchet_Iron","Glyph_Chime",null);
        cut(9,PUMPKIN,SHOVEL,SWORD,"Plant_Crop_Pumpkin_Item");
        protect(10,"Deco_SpiderWeb_Full",SWORD,true);
        protect(11,PUMPKIN,SHOVEL,false);
    }

    private GlyphNode prepare(int index,String block,String left,String right) {
        int cx=x+index*2;
        test.place(cx,y,z,"Glyph_Rover",Direction.UP);
        test.place(cx,y-1,z+1,block.equals(PUMPKIN)?"Soil_Dirt_Tilled":"Soil_Grass",Direction.UP);
        if (block.equals("Plant_Leaves_Oak")) test.place(cx,y,z+2,"Wood_Oak_Trunk",Direction.UP);
        test.place(cx,y,z+1,block,Direction.UP);
        var unit=GlyphNode.at(world,cx,y,z);
        unit.inventory().setItemStackForSlot((short)0,new ItemStack(left));
        unit.inventory().setItemStackForSlot((short)1,new ItemStack(right));
        return unit;
    }

    private void cut(int index,String block,String tool,String wrong,String drop) {
        var unit=prepare(index,block,tool,wrong);
        if (block.equals(PUMPKIN)) test.expect(Blocks.setState(world,x+2*index,y,z+1,"StageFinal"),
            "Glyph / advance shovel pumpkin to harvest");
        if (block.equals("Deco_Halloween_Pumpkin_Cute")) test.expect(Blocks.setState(world,x+2*index,y,z+1,"Off"),
            "Glyph / switch off the carved pumpkin before cutting it");
        exercise(unit,block,"cut","""
            assert(not turtle.dig("right"),"wrong tool succeeded")
            assert(turtle.detect(),"lost target")
            assert(turtle.dig())
            assert(not turtle.detect(),"target still present")
            """+(drop==null?"":"assert(turtle.getItemDetail() and turtle.getItemDetail().name=='"+drop+"','missing drop')"),
            ()->{});
    }

    private void protect(int index,String block,String tool,boolean claimed) {
        var unit=prepare(index,block,tool,"Glyph_Radio");
        boolean[] checked={false};
        var gate=MachinePermissions.register(contact->{
            if (claimed && contact.world()==world && contact.x()==x+index*2 && contact.y()==y && contact.z()==z+1
                && contact.kind()==MachinePermissions.Kind.BREAK) {
                checked[0]=contact.hand().getItemId().equals(tool);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        exercise(unit,block,claimed?"claimed":"unripe","""
            local ok,why=turtle.dig("left")
            assert(not ok and why=="%s",tostring(why))
            assert(turtle.detect() and turtle.getItemCount()==0)
            """.formatted(claimed?"Cannot break protected block":"No ripe crop"),()->{
            gate.close();
            if (claimed) test.expect(checked[0],"Glyph / protected web checked the fitted sword");
        });
    }

    private void exercise(GlyphNode unit,String block,String scenario,String action,Runnable cleanup) {
        String match=switch (block) {
            case "Cloth_Block_Wool_Blue","Deco_SpiderWeb_Full" -> "Sword";
            case PUMPKIN,"Deco_Halloween_Pumpkin_Cute" -> "Shovel";
            case "Plant_Cactus_1" -> "Hoe";
            default -> "Any";
        };
        unit.save(world,"startup.lua","""
            assert(turtle.equipLeft() and turtle.select(2) and turtle.equipRight())
            assert(turtle.select(1) and turtle.detect() and not turtle.compare(),"detection")
            local ok,seen=turtle.inspect()
            assert(ok and seen.name=="%s",tostring(ok and seen.name or seen))
            assert(seen.tags["RoverTool=%s"],"tool tag")
            %s
            print("material ok")
            """.formatted(block,match,action));
        unit.boot(world,null);
        test.when(()->unit.screen().contains("material ok") || unit.status().equals("Ready"),155,()->{
            cleanup.run();
            test.expect(unit.screen().contains("material ok"),"Glyph / Rover material "+scenario+" "+block+" / "+
                unit.status()+" "+unit.screen().replaceAll("\\s+"," ").strip());
            unit.powerOff(world);
        });
    }
}
