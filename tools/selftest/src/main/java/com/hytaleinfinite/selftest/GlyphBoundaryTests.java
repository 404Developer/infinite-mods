package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.List;

/** Start on a corner, visit three chunks and leave a program and a Disk in the section above. */
record GlyphBoundaryTests(SelfTest test,World world,int x,int y,int z) {
    private static final String PROGRAM="""
        local id=tostring(os.getComputerID())
        local function checked()
            assert(turtle.getEquippedRight().name=="Tool_Pickaxe_Iron")
            assert(turtle.getEquippedLeft().name=="Glyph_Rift_Radio")
            assert(turtle.getItemDetail(3).name=="Ingredient_Bar_Copper" and turtle.getItemCount(3)==13)
        end
        if fs.exists("home") then
            assert(turtle.getFuelLevel()==77 and turtle.getSelectedSlot()==16)
            checked()
            assert(turtle.getItemCount()==0)
            local path=assert(disk.getMountPath("top"))
            local f=assert(fs.open(path.."/trail","r"))
            assert(f.readAll()==id)
            f.close()
            assert(turtle.suckUp(1) and turtle.getItemDetail().name=="Glyph_Disk")
            assert(turtle.down())
            assert(turtle.back())
            assert(turtle.turnRight())
            assert(turtle.back())
            assert(turtle.getFuelLevel()==74 and turtle.getSelectedSlot()==16)
            checked()
            assert(not peripheral.isPresent("top"))
            local saved=assert(fs.open("home","r"))
            assert(saved.readAll()==id)
            saved.close()
            print("back home")
            return
        end
        assert(turtle.refuel())
        assert(turtle.select(2) and turtle.equipLeft())
        local radio=assert(peripheral.wrap("left"))
        radio.open(62711)
        assert(not turtle.forward() and turtle.getFuelLevel()==80)
        assert(turtle.dig())
        assert(turtle.forward())
        assert(turtle.turnLeft())
        assert(turtle.forward())
        assert(turtle.up())
        assert(turtle.getFuelLevel()==77)
        checked()
        assert(radio.isOpen(62711))
        assert(turtle.select(16) and turtle.dropUp(1))
        assert(turtle.getItemCount()==0)
        local path=assert(disk.getMountPath("top"))
        fs.writeFile(path.."/trail",id)
        fs.writeFile("home",id)
        print("at summit")
        """;

    void start(boolean resume,Runnable done) {
        var supply=List.of(PeerWorld.prepare(world,x,y,z+1,()->true),
            PeerWorld.prepare(world,x+1,y,z+1,()->true),
            PeerWorld.prepare(world,x+1,y+1,z+1,()->true));
        test.when(()->supply.stream().allMatch(f->f.isDone()),300,()->{
            if (!test.expect(supply.stream().allMatch(f->f.getNow(false)),
                    "Glyph / loaded sections on both sides of the corner")) { done.run(); return; }
            if (!resume) {
                test.place(x,y,z,"Glyph_Quarry_Rover",Direction.UP);
                test.place(x,y,z+1,"Rock_Stone",Direction.UP);
                test.place(x+1,y,z+1,"air",Direction.UP);
                test.place(x+1,y+1,z+1,"air",Direction.UP);
                test.place(x+1,y+2,z+1,"Glyph_Disk_Dock",Direction.UP);
            }
            test.later(8,()->trip(resume,done));
        });
    }

    private List<GlyphNode> rovers() {
        var nodes=new java.util.ArrayList<GlyphNode>();
        for (int i=0;i<4;i++) {
            var unit=GlyphNode.at(world,x+(i>=2?1:0),y+(i==3?1:0),z+(i>0?1:0));
            if (unit!=null && unit.rover()) nodes.add(unit);
        }
        return nodes;
    }

    private void trip(boolean resume,Runnable done) {
        var unit=resume?GlyphNode.at(world,x+1,y+1,z+1):GlyphNode.at(world,x,y,z);
        if (!test.expect(unit!=null && unit.rover() && rovers().size()==1,
                "Glyph / one boundary Rover at "+(resume?"summit after restart":"base before trip"))) {
            done.run();
            return;
        }
        if (resume) {
            test.expect(PROGRAM.equals(unit.file("startup.lua")) && Integer.toString(unit.id()).equals(unit.file("home")),
                "Glyph / Rover program and original serial survive in the upper section");
        } else {
            var bag=unit.inventory();
            bag.setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal"));
            bag.setItemStackForSlot((short)1,new ItemStack("Glyph_Rift_Radio"));
            bag.setItemStackForSlot((short)2,new ItemStack("Ingredient_Bar_Copper",13));
            bag.setItemStackForSlot((short)15,new ItemStack("Glyph_Disk"));
            unit.save(world,"startup.lua",PROGRAM);
        }
        int serial=unit.id();
        String marker=resume?"back home":"at summit";
        unit.boot(world,null);
        test.when(()->rovers().stream().anyMatch(r->r.screen().contains(marker) || r.status().equals("Ready")),450,()->{
            var here=resume?GlyphNode.at(world,x,y,z):GlyphNode.at(world,x+1,y+1,z+1);
            var all=rovers();
            String status=all.stream().map(r->r.id()+" "+r.status()+" "+r.screen().replaceAll("\\s+"," ").trim()).toList().toString();
            test.expect(here!=null && all.size()==1 && here.id()==serial && here.screen().contains(marker)
                    && here.fuel()==(resume?74:77),
                "Glyph / "+(resume?"recovered Disk and returned from upper section":"crossed X, Z and Y sections with working Radio and cargo")+" / "+status);
            test.expect(Blocks.isClear(Blocks.type(world,x,y,z+1)) && Blocks.isClear(Blocks.type(world,x+1,y,z+1))
                    && (resume?Blocks.isClear(Blocks.type(world,x+1,y+1,z+1)):Blocks.isClear(Blocks.type(world,x,y,z))),
                "Glyph / no old Rover blocks left along the route");
            for (var d:all) d.powerOff(world);
            done.run();
        });
    }
}
