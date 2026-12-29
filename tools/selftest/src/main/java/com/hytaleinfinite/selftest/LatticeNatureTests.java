package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Meteorites;
import com.hytaleinfinite.lattice.PrismGrowth;
import com.hytaleinfinite.lattice.WaterReactions;
import java.util.List;
import java.util.Random;
import org.joml.Vector3d;

record LatticeNatureTests(SelfTest test, World world, int x, int y, int z) {
    private void check(boolean ok,String name) { test.expect(ok,"Lattice • "+name); }

    private static Random toward(Direction face) {
        return new Random(1) {
            @Override public int nextInt(int bound) { return bound==6 ? face.ordinal() : 0; }
        };
    }

    private void chances() {
        int advances=0,worn=0;
        String source="Lattice_Damaged_Budding_Prism";
        test.place(x+3,y,z,source,Direction.UP);
        for (int i=0;i<5;i++) for (int j=0;j<12;j++) {
            int grow=i,decay=j;
            Random roll=new Random(1) {
                @Override public int nextInt(int bound) {
                    return switch(bound) {
                        case 5 -> grow;
                        case 6 -> Direction.SOUTH.ordinal();
                        case 12 -> decay;
                        default -> throw new AssertionError("Unexpected growth roll "+bound);
                    };
                }
            };
            boolean changed=PrismGrowth.sample(world,x+3,y,z,roll);
            if (changed) advances++;
            boolean wear=Blocks.type(world,x+3,y,z).getId().equals("Lattice_Prism_Block");
            if (wear) worn++;
            check(changed==(grow==0) && wear==(grow==0 && decay==0)
                && Blocks.type(world,x+3,y,z+1).getId().equals(changed ? "Lattice_Small_Prism_Bud" : BlockType.EMPTY_KEY),
                "combined growth and wear rolls "+grow+" / "+decay);
            if (changed) test.place(x+3,y,z+1,"air",Direction.UP);
            if (wear) test.place(x+3,y,z,source,Direction.UP);
        }
        check(advances==12 && worn==1,"12 successful trials and one worn block in 60 equally likely cases");
        test.place(x+3,y,z,"air",Direction.UP);
    }

    void run() {
        chances();
        meteor();
        String base="Lattice_Flawless_Budding_Prism";
        test.place(x,y,z,base,Direction.UP);
        check(Blocks.type(world,x,y,z).getRandomTickProcedure() instanceof PrismGrowth,
            "server resolved natural prism tick");
        for (var face:Direction.ALL) {
            int a=x+face.dx, b=y+face.dy, c=z+face.dz;
            for (var stage:List.of("Small_Prism_Bud","Medium_Prism_Bud","Large_Prism_Bud","Prism_Cluster")) {
                boolean advanced=PrismGrowth.sample(world,x,y,z,toward(face));
                var block=Blocks.type(world,a,b,c);
                var drops=BlockBreaking.drops(block,block.getId());
                boolean mature=stage.equals("Prism_Cluster");
                check(advanced && block.getId().equals("Lattice_"+stage)
                    && Direction.UP.toWorld(Blocks.rotation(world,a,b,c))==face
                    && drops.size()==1 && drops.getFirst().getItemId().equals(mature ? "Lattice_Prism" : "Lattice_Prism_Dust")
                    && drops.getFirst().getQuantity()==(mature ? 4 : 1),stage+" grows and yields on "+face);
            }
            check(!PrismGrowth.sample(world,x,y,z,toward(face)) && Blocks.type(world,x,y,z).getId().equals(base),
                "full cluster stays and flawless substrate does not wear on "+face);
        }
        test.place(x+3,y,z,"Lattice_Damaged_Budding_Prism",Direction.UP);
        test.place(x+3,y+1,z,"Rock_Stone",Direction.UP);
        check(!PrismGrowth.sample(world,x+3,y,z,toward(Direction.UP))
            && Blocks.type(world,x+3,y+1,z).getId().equals("Rock_Stone"),"no wear through an obstruction");
        check(PrismGrowth.sample(world,x+3,y,z,toward(Direction.SOUTH))
            && Blocks.type(world,x+3,y,z).getId().equals("Lattice_Prism_Block"),"last grade wears to solid prism");
        water();
    }

    private void meteor() {
        var p=Meteorites.candidate(8991L,-2,7);
        int a=Math.floorDiv(p.x,32), b=Math.floorDiv(p.y,32), c=Math.floorDiv(p.z,32);
        var rock=new BlockSection();
        var map=BlockType.getAssetMap();
        int stone=map.getIndex("Rock_Stone");
        for (int i=0;i<ChunkUtil.SIZE_BLOCKS;i++) rock.set(i,stone,0,0);
        int index=ChunkUtil.indexBlock(p.x&31,p.y&31,p.z&31);
        rock.set(index,map.getIndex("Lattice_Drive"),0,0);
        check(Meteorites.generate(8991L,a,b,c,rock,null,null)==0 && rock.get(index-1)==stone,
            "obstructed core aborts entire meteor");
        rock.set(index,stone,0,0);
        var surface=new BlockSection();
        for (int u=0;u<32;u++) for (int v=0;v<32;v++) for (int h=0;h<=16;h++)
            surface.set(ChunkUtil.indexBlock(u,h,v),h==16 ? map.getIndex("Soil_Grass") : stone,0,0);
        check(Meteorites.generate(8991L,a,b+1,c,surface,null,null)==0
            && surface.count(map.getIndex("Soil_Grass"))==1024,
            "terrain above the core section never receives a second, empty impact");
        int made=Meteorites.generate(8991L,a,b,c,rock,null,null);
        check(made>180 && rock.get(index)==map.getIndex("Lattice_Meteor_Core")
            && Meteorites.generate(8991L,a,b,c,rock,null,null)==0
            && rock.get(ChunkUtil.indexBlock((p.x&31)-2,p.y&31,p.z&31))==map.getIndex("Lattice_Flawless_Budding_Prism"),
            "deterministic meteor on negative coordinates with one intact core and a flawless seed");
        for (var side:List.of(Direction.WEST,Direction.EAST,Direction.NORTH,Direction.SOUTH)) {
            String grade=switch(side) {
                case WEST -> "Flawless";
                case EAST -> "Flawed";
                case NORTH -> "Chipped";
                case SOUTH -> "Damaged";
                default -> throw new IllegalStateException();
            };
            String expected="Lattice_"+grade+"_Budding_Prism";
            int i=ChunkUtil.indexBlock((p.x+2*side.dx)&31,p.y&31,(p.z+2*side.dz)&31);
            check(rock.get(i)==map.getIndex(expected),"meteor seed "+expected+" on "+side);
        }
        int seeds=0;
        for (String quality:List.of("Flawless","Flawed","Chipped","Damaged"))
            seeds+=rock.count(map.getIndex("Lattice_"+quality+"_Budding_Prism"));
        check(seeds==7 && rock.count(map.getIndex("Lattice_Prism_Block"))>0
            && rock.count(map.getIndex("Lattice_Small_Prism_Bud"))+rock.count(map.getIndex("Lattice_Medium_Prism_Bud"))
                +rock.count(map.getIndex("Lattice_Large_Prism_Bud"))>0,
            "seven budding sources with growing buds and plain Prism in the chamber");
        var drops=BlockBreaking.drops(map.getAsset("Lattice_Meteor_Core"),"");
        check(drops.size()==6 && drops.stream().allMatch(s->s.getQuantity()==1)
            && drops.stream().anyMatch(s->s.getItemId().equals("Lattice_Guide"))
            && drops.stream().map(ItemStack::getItemId).distinct().filter(s->s.endsWith("_Press")).count()==4
            && drops.stream().anyMatch(s->s.getItemId().equals("Lattice_Spent_Core")), "core drops the guide, four distinct presses and shell");
    }

    private void water() {
        int a=x+7;
        var p=new Vector3d(a+.5,y+.5,z+.5);
        var catalyst=DroppedItems.spawn(world,p,new Vector3d(),new ItemStack("Lattice_Charged_Prism",4));
        var base=DroppedItems.spawn(world,p,new Vector3d(),new ItemStack("Lattice_Prism_Block",2));
        check(WaterReactions.react(world,catalyst,List.of(base))==0 && base.isValid(),"no dry reactions");
        check(Fluids.set(world,a,y,z,"Water_Source",9),"filled reaction basin");
        check(WaterReactions.react(world,catalyst,List.of(base))==2 && !base.isValid()
            && catalyst.getStore().getComponent(catalyst,ItemComponent.getComponentType()).getItemStack().getQuantity()==2,
            "repair consumes exactly one charge per block");
        var flawless=DroppedItems.spawn(world,p,new Vector3d(),new ItemStack("Lattice_Flawed_Budding_Prism"));
        check(WaterReactions.react(world,catalyst,List.of(flawless))==0 && flawless.isValid(),
            "repair never creates flawless stone");
        var purple=DroppedItems.spawn(world,p,new Vector3d(),new ItemStack("Ingredient_Crystal_Purple",2));
        var copper=DroppedItems.spawn(world,p,new Vector3d(),new ItemStack("Ingredient_Bar_Copper",2));
        check(WaterReactions.react(world,catalyst,List.of(purple,copper))==8 && !catalyst.isValid()
            && !purple.isValid() && !copper.isValid(),"phase crystals use three submerged ingredients atomically");
        flawless.getStore().removeEntity(flawless,RemoveReason.REMOVE);
        Fluids.set(world,a,y,z,null,0);
        edge(a);
    }

    private Ref<EntityStore> drop(Vector3d centre,String id,int quantity) {
        return DroppedItems.spawn(world,new Vector3d(centre),new Vector3d(),new ItemStack(id,quantity));
    }
    private int count(Ref<EntityStore> entity) {
        return entity.isValid() ? entity.getStore().getComponent(entity,ItemComponent.getComponentType()).getItemStack().getQuantity() : 0;
    }

    private void edge(int x) {
        var centre=new Vector3d(x+.5,y+.5,z+.5);
        var trigger=drop(centre,"Lattice_Charged_Prism",5);
        var dust=drop(new Vector3d(centre).add(.82,.22,.88),"Lattice_Prism_Dust",2);
        check(WaterReactions.react(world,trigger,List.of(dust))==0 && dust.isValid(),"the trigger itself needs liquid");
        check(Fluids.set(world,x,y,z,"Water_Source",9),"wet only the trigger");
        var beyond=drop(new Vector3d(centre).add(1.01,0,0),"Lattice_Prism_Dust",1);
        check(WaterReactions.react(world,trigger,List.of(beyond))==0 && beyond.isValid(),"reject a drop beyond one axis");
        check(WaterReactions.react(world,trigger,List.of(trigger,dust,dust,beyond))==4 && !dust.isValid()
            && count(trigger)==3 && count(beyond)==1,"diagonal ingredient across the waterline is used once");
        var red=drop(new Vector3d(centre).add(.61,0,.8),"Ingredient_Bar_Copper",1);
        var next=drop(new Vector3d(centre).add(-.87,0,0),"Ingredient_Bar_Copper",3);
        var purple=drop(new Vector3d(centre).add(0,0,-.92),"Ingredient_Crystal_Purple",4);
        check(WaterReactions.react(world,trigger,List.of(red,red,next,purple))==12 && !trigger.isValid()
            && !red.isValid() && count(next)==1 && count(purple)==1,"split stacks pay three batches without charging a duplicate reference");
        for (var entity:List.of(beyond,next,purple)) if (entity.isValid()) entity.getStore().removeEntity(entity,RemoveReason.REMOVE);
        Fluids.set(world,x,y,z,null,0);
    }
}
