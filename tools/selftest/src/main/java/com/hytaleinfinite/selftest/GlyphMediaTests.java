package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.glyph.GlyphNode;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Follow one physical disk from materials through an unpowered Dock and a live ejection. */
record GlyphMediaTests(SelfTest test,World world,int x,int y,int z) {
    @SuppressWarnings("deprecation") // Inspect the stored document independently of Glyph's Drive codec.
    private static int serial(ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getMetadata()==null || !item.getMetadata().containsKey("GlyphDrive")) return -1;
        return item.getMetadata().getDocument("GlyphDrive").getNumber("Serial").intValue();
    }

    void run() {
        for (int i=-2;i<=4;i++) for (int j=-2;j<=2;j++) test.place(x+i,y-1,z+j,"Rock_Stone",Direction.UP);
        test.place(x-1,y,z,"Glyph_Rover",Direction.UP);
        test.place(x,y,z,"Glyph_Disk_Dock",Direction.UP);
        test.place(x+2,y,z,"Glyph_Terminal",Direction.UP);
        test.place(x+3,y,z,"Glyph_Disk_Dock",Direction.UP);
        var robot=GlyphNode.at(world,x-1,y,z);
        robot.inventory().setItemStackForSlot((short)5,new ItemStack("Ingredient_Bar_Copper",1));
        robot.inventory().setItemStackForSlot((short)10,new ItemStack("Ingredient_Crystal_Blue",1));
        robot.save(world,"startup.lua","""
            assert(turtle.craft(0,"Glyph_Disk") and turtle.getItemCount(6)==1)
            assert(turtle.craft(1,"Glyph_Disk"))
            assert(turtle.getItemDetail(1).name=="Glyph_Disk")
            print("blank")
            """);
        robot.boot(world,null);
        test.when(()->robot.screen().contains("blank") || robot.status().equals("Ready"),140,()->{
            var made=Containers.stacks(robot.inventory());
            test.expect(robot.screen().contains("blank") && made.size()==1 && serial(made.getFirst())==-1 &&
                made.getFirst().getQuantity()==1,"Glyph / Copper Bar and Blue Crystal make one blank Disk / "+robot.screen().replaceAll("\\s+"," "));
            robot.powerOff(world);
            var disk=ItemLookup.find(world,x-1,y,z,Direction.SOUTH).extract(1,s->s.getItemId().equals("Glyph_Disk"),false);
            if (ItemStack.isEmpty(disk)) return;
            test.place(x-1,y,z,"air",Direction.UP);
            var dock=ItemLookup.find(world,x,y,z,Direction.WEST);
            dock.insert(disk,false);
            test.later(12,()->{
                var formatted=dock.extract(1,s->true,false);
                int id=serial(formatted);
                test.expect(id>=0,"Glyph / standalone Disk Dock assigns an ID without a computer / "+id);
                if (id>=0) remount(formatted,id);
            });
        });
    }

    private void remount(ItemStack formatted,int id) {
        var terminal=GlyphNode.at(world,x+2,y,z);
        terminal.save(world,"startup.lua","""
            local drive=assert(peripheral.wrap("right"))
            assert(not drive.isDiskPresent())
            print("insert")
            local e,s=os.pullEvent("disk")
            assert(s=="right" and disk.getID(s)==%d)
            disk.setLabel(s,"Seed archive")
            local root=assert(disk.getMountPath(s))
            fs.writeFile(root.."/plot","east")
            drive.ejectDisk()
            e,s=os.pullEvent("disk_eject")
            assert(s=="right" and not drive.isDiskPresent() and not fs.exists(root.."/plot"))
            print("ejected")
            e,s=os.pullEvent("disk")
            assert(s=="right" and disk.getID(s)==%d and disk.getLabel(s)=="Seed archive")
            local file=assert(fs.open(disk.getMountPath(s).."/plot","r"))
            assert(file.readAll()=="east")
            file.close()
            print("restored")
            """.formatted(id,id));
        terminal.boot(world,null);
        test.when(()->terminal.screen().contains("insert") || terminal.status().equals("Ready"),100,()->{
            var dock=ItemLookup.find(world,x+3,y,z,Direction.WEST);
            dock.insert(formatted,false);
            test.when(()->terminal.screen().contains("ejected") || terminal.status().equals("Ready"),105,()->{
                test.expect(terminal.screen().contains("ejected"),"Glyph / disk and disk_eject report the Dock side and unmount files / "+
                    terminal.screen().replaceAll("\\s+"," "));
                var items=new SimpleItemContainer((short)6);
                DroppedItems.collect(world,new Vector3d(x+1,y-1,z-2),new Vector3d(x+6,y+4,z+3),ContainerPort.of(items));
                var found=Containers.stacks(items);
                boolean single=found.size()==1 && found.getFirst().getQuantity()==1 && serial(found.getFirst())==id;
                test.expect(single,"Glyph / ejection yields exactly one physical Disk with matching ID / "+found.size());
                if (single) dyeCargo(found.getFirst(),id);
                test.when(()->terminal.screen().contains("restored") || terminal.status().equals("Ready"),240,()->{
                    test.expect(terminal.screen().contains("restored"),"Glyph / recovered Disk retains label and file on remount / "+
                        terminal.screen().replaceAll("\\s+"," "));
                    terminal.powerOff(world);
                });
            });
        });
    }

    private void dyeCargo(ItemStack item,int id) {
        test.place(x-1,y,z,"Glyph_Rover",Direction.UP);
        var robot=GlyphNode.at(world,x-1,y,z);
        robot.inventory().setItemStackForSlot((short)3,item);
        robot.inventory().setItemStackForSlot((short)8,new ItemStack("Plant_Petals_Storm",2));
        robot.save(world,"startup.lua","""
            local blue=turtle.getItemDetail(4,true)
            assert(blue.disk.colour==colors.blue)
            assert(turtle.craft(0,"Glyph_Gray_Disk") and turtle.getItemCount(9)==2)
            assert(turtle.craft(1,"Glyph_Gray_Disk") and turtle.getItemCount(9)==1)
            local gray=turtle.getItemDetail(4,true)
            assert(gray.name=="Glyph_Gray_Disk" and gray.disk.colour==colors.gray)
            assert(not turtle.craft(1) and turtle.getItemCount(9)==1)
            print("dyed disk")
            """);
        robot.boot(world,null);
        test.when(()->robot.screen().contains("dyed disk") || robot.status().equals("Ready"),120,()->{
            var disk=robot.inventory().getItemStack((short)3);
            test.expect(robot.screen().contains("dyed disk") && serial(disk)==id,
                "Glyph / Rover recolours saved Disk, preview and repeated pigment are free / "+robot.screen().strip());
            robot.powerOff(world);
            var out=ItemLookup.find(world,x-1,y,z,Direction.SOUTH).extract(1,s->serial(s)==id,false);
            if (!ItemStack.isEmpty(out)) ItemLookup.find(world,x+3,y,z,Direction.WEST).insert(out,false);
            test.later(5,()->batch(robot));
        });
    }

    private void batch(GlyphNode robot) {
        var bag=robot.inventory();
        bag.clear();
        bag.setItemStackForSlot((short)1,new ItemStack("Glyph_Paper",2));
        bag.setItemStackForSlot((short)6,new ItemStack("Ingredient_Bar_Copper",2));
        bag.setItemStackForSlot((short)8,new ItemStack("Plant_Petals_Red",2));
        bag.setItemStackForSlot((short)12,new ItemStack("Ingredient_Crystal_Blue",2));
        robot.save(world,"startup.lua","""
            assert(turtle.craft(0) and turtle.getItemCount(7)==2)
            assert(turtle.craft(2))
            for i=1,2 do
              local item=turtle.getItemDetail(i,true)
              assert(item.disk.rgb==0xf5acea and item.disk.colour==colors.magenta and item.count==1)
            end
            print("two mixed")
            """);
        robot.boot(world,null);
        test.when(()->robot.screen().contains("two mixed") || robot.status().equals("Ready"),100,()->{
            test.expect(robot.screen().contains("two mixed") && Containers.stacks(bag).size()==2,
                "Glyph / copper and paper plus two pigments make two mixed Disks / "+robot.screen().strip());
            robot.powerOff(world);
            bag.removeItemStackFromSlot((short)0);
            bag.setItemStackForSlot((short)15,new ItemStack("Kinetic_Soaked_Sponge"));
            test.later(4,()->wash(robot));
        });
    }

    private void wash(GlyphNode robot) {
        robot.save(world,"startup.lua","""
            assert(turtle.craft(1))
            local washed=turtle.getItemDetail(2,true)
            assert(washed.name=="Glyph_Disk" and washed.disk.rgb==0x6888ed)
            assert(not turtle.craft(1) and turtle.getItemCount(16)==1)
            print("blue again")
            """);
        robot.boot(world,null);
        test.when(()->robot.screen().contains("blue again") || robot.status().equals("Ready"),100,()->{
            test.expect(robot.screen().contains("blue again"),
                "Glyph / a reusable Soaked Sponge restores a mixed Disk to blue / "+robot.screen().strip());
            robot.powerOff(world);
        });
    }

    void dyeScreen(PretendPlayer player,Runnable done) {
        var terminal=GlyphNode.at(world,x+2,y,z);
        var bay=GlyphNode.at(world,x+3,y,z).inventory();
        var actor=player.ref().getReference();
        var hot=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        var saved=bar.getItemStack((short)0);
        var original=bay.getItemStack((short)0);
        int id=serial(original);
        terminal.save(world,"startup.lua","""
            local key=disk.getID("right")
            local f=assert(fs.open("disk/plot","r"))
            assert(f.read()=="e" and fs.getCapacity("disk")==125000)
            print("paint now")
            os.pullEvent("painted")
            assert(key==disk.getID("right") and disk.getLabel("right")=="Seed archive")
            assert(f.readAll()=="ast")
            f.close()
            print("still open")
            """);
        terminal.boot(world,null);
        player.stand(x+3.5,y+1,z+1.5);
        bar.setItemStackForSlot((short)0,new ItemStack("Plant_Petals_Red",2));
        test.when(()->terminal.screen().contains("paint now") || terminal.status().equals("Ready"),100,()->{
            var control=new BareControlTests(test,world,player,hot,hot.getActiveSlot(),new Vector3i(x+3,y,z));
            test.expect(control.use() && player.hasPage(),"Glyph / use a coloured Disk Dock");
            test.later(7,()->{
                test.expect(player.text("DiskName").equals("Gray Disk  #"+id) && player.text("DiskInk").endsWith("Red")
                    && Blocks.state(world,x+3,y,z).equals("Loaded8"),"Glyph / tray shows gray disk and red offer / "+
                    player.text("DiskName")+" "+player.text("DiskInk"));
                // Click while either side has changed since the last screen refresh.
                var next=new ItemStack("Plant_Petals_Azure");
                bar.setItemStackForSlot((short)0,next);
                player.click("DyeDisk");
                test.expect(bar.getItemStack((short)0)==next && bay.getItemStack((short)0)==original,
                    "Glyph / swapped pigment cancels the previous offer");
                bar.setItemStackForSlot((short)0,new ItemStack("Plant_Petals_Red",2));
                test.later(6,()->player.click("DyeDisk"));
                test.later(14,()->{
                    player.click("DyeDisk");
                    var red=bay.getItemStack((short)0);
                    test.expect(red.getItemId().equals("Glyph_Red_Disk") && serial(red)==id &&
                        bar.getItemStack((short)0).getQuantity()==1 && Blocks.state(world,x+3,y,z).equals("Loaded15") &&
                        player.text("DiskInk").contains("Already"),"Glyph / Dock and Disk turn red for one pigment / "+
                        player.text("DiskName")+" "+player.text("DiskInk"));
                    terminal.event("painted");
                    test.when(()->terminal.screen().contains("still open") || terminal.status().equals("Ready"),80,()->{
                        test.expect(terminal.screen().contains("still open"),"Glyph / open file, label, quota and disk ID survive dyeing / "+
                            terminal.screen().strip());
                        terminal.powerOff(world);
                        bar.setItemStackForSlot((short)0,new ItemStack("Plant_Petals_Orange"));
                        test.later(6,()->{
                            var pending=new ItemStack("Glyph_Disk");
                            bay.setItemStackForSlot((short)0,pending);
                            player.click("DyeDisk");
                            test.expect(bay.getItemStack((short)0)==pending && !ItemStack.isEmpty(bar.getItemStack((short)0)),
                                "Glyph / swapped disk cancels the previous offer");
                            bay.setItemStackForSlot((short)0,red);
                            bar.setItemStackForSlot((short)0,saved);
                            player.dismiss();
                            test.later(6,done);
                        });
                    });
                });
            });
        });
    }
}
