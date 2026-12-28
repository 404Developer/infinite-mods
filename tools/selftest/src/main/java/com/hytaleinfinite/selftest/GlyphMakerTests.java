package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.bson.BsonDocument;
import org.joml.Vector3d;

/** Test both ways of making and recovering a signed wearable. No powered drive is a crafting blank. */
record GlyphMakerTests(SelfTest test,World world,int x,int y,int z) {
    private static final String TERMINAL="Glyph_Gilded_Terminal";
    private static final String OWL="Glyph_Archivist_Head";
    private static final String EYE="Glyph_Lenskeeper_Head";

    private static boolean signed(ItemStack stack,String id) {
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId()) && stack.getQuantity()==1 &&
            ("The "+id.split("_")[1]).equals(stack.getFromMetadataOrNull("GlyphMaker",Codec.STRING));
    }

    void run() {
        for (var id:new String[]{OWL,EYE}) {
            var stack=new ItemStack(id);
            var armor=stack.getItem().getArmor();
            test.expect(stack.isValid() && id.equals(stack.getItem().getBlockId()) && armor!=null &&
                armor.getArmorSlot().name().equalsIgnoreCase("Head"),"Glyph / wearable and placeable "+id);
        }
        for (int i=0;i<=2;i++) test.place(x,y-1,z+i,"Rock_Stone",Direction.UP);
        test.place(x,y,z,"Glyph_Quarry_Rover",Direction.UP);
        var rover=GlyphNode.at(world,x,y,z);
        var bag=rover.inventory();
        var protectedItem=new ItemStack(TERMINAL).withMetadata("GlyphDrive",BsonDocument.parse("""
            {"Serial":2048,"Title":"My workshop"}
            """));
        bag.setItemStackForSlot((short)0,protectedItem);
        bag.setItemStackForSlot((short)1,new ItemStack("Ingredient_Bone_Fragment",10));
        rover.save(world,"startup.lua","""
            assert(not turtle.craft(1,"Glyph_Archivist_Head"))
            print("safe")
            os.pullEvent("blank")
            assert(turtle.craft(0,"Glyph_Archivist_Head") and turtle.getItemCount(2)==10)
            assert(shell.run("craft","1","Glyph_Archivist_Head") and turtle.getItemCount(2)==2)
            assert(turtle.getItemDetail().nbt and turtle.place() and not peripheral.isPresent("front"))
            assert(turtle.dig() and turtle.getItemDetail().name=="Glyph_Archivist_Head")
            print("owl")
            os.pullEvent("lens")
            assert(turtle.craft(1,"Glyph_Lenskeeper_Head"))
            assert(turtle.getItemDetail().nbt and turtle.place())
            print("watching")
            """);
        rover.boot(world,null);
        test.when(()->rover.screen().contains("safe") || rover.status().equals("Ready"),100,()->{
            test.expect(rover.screen().contains("safe") && protectedItem.equals(bag.getItemStack((short)0)) &&
                bag.getItemStack((short)1).getQuantity()==10,"Glyph / head recipe protects a labelled Gilded Terminal");
            bag.setItemStackForSlot((short)0,new ItemStack(TERMINAL));
            rover.event("blank");
            test.when(()->rover.screen().contains("owl") || rover.status().equals("Ready"),140,()->{
                test.expect(rover.screen().contains("owl") && signed(bag.getItemStack((short)0),OWL),
                    "Glyph / signed Archivist output survives Rover placement and pickup / "+report(rover));
                bag.setItemStackForSlot((short)0,new ItemStack("Glyph_Display"));
                bag.setItemStackForSlot((short)1,new ItemStack("Deco_Bone_Skulls"));
                rover.event("lens");
                test.when(()->rover.screen().contains("watching") || rover.status().equals("Ready"),110,()->{
                    boolean placed=rover.screen().contains("watching") && BlockBreaking.shatter(world,x,y,z+1);
                    test.later(5,()->{
                        var found=new SimpleItemContainer((short)8);
                        DroppedItems.collect(world,new Vector3d(x-2,y-2,z-1),new Vector3d(x+3,y+3,z+4),ContainerPort.of(found));
                        var items=Containers.stacks(found);
                        test.expect(placed && items.size()==1 && signed(items.getFirst(),EYE),
                            "Glyph / native break returns the signed Lenskeeper Head exactly once / "+items+" / "+report(rover));
                        rover.powerOff(world);
                    });
                });
            });
        });
    }

    private static String report(GlyphNode d) { return d.status()+" "+d.screen().replaceAll("\\s+"," "); }
}
