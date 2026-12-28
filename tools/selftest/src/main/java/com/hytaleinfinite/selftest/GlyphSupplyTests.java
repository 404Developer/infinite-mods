package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Exercise physical storage, the slot API and hot-swapping a wired inventory. */
record GlyphSupplyTests(SelfTest test,World world,int x,int y,int z) {
    private static final String SMALL="Furniture_Crude_Chest_Small",DIRT="Soil_Dirt";

    void run() {
        place(0,0,"Glyph_Rover");
        place(0,1,SMALL);
        place(1,0,"Glyph_Terminal");
        place(1,1,"Glyph_Disk_Dock");
        place(1,-1,SMALL);
        place(2,0,"Glyph_Press");
        place(11,0,"Glyph_Terminal");
        place(11,1,"Glyph_Link_Port");
        place(12,1,"Glyph_Link_Port");
        place(13,1,"Glyph_Terminal");
        place(12,2,SMALL);
        place(12,3,"Glyph_Terminal");
        test.later(8,this::cargo);
        test.later(9,this::network);
        looseCargo();
        mixedChest();
        heightLimit(1,"down","Too low to move");
        heightLimit(ChunkUtil.HEIGHT-1,"up","Too high to move");
        sharedPort();
        travel();
        loop();
        dualPort(17,false);
        dualPort(21,true);
    }

    private void place(int dx,int dz,String id) { test.place(x+dx,y,z+dz,id,Direction.UP); }

    private GlyphNode start(int dx,int dz,String script) {
        var node=GlyphNode.at(world,x+dx,y,z+dz);
        node.save(world,"startup.lua",script);
        node.boot(world,null);
        return node;
    }

    private void check(GlyphNode node,String marker,String label) {
        test.expect(node.screen().contains(marker),"Glyph / "+label+" / "+node.status()+" "+node.screen().replaceAll("\\s+"," ").strip());
    }

    private void cargo() {
        var src=ItemLookup.find(world,x,y,z+1,Direction.NORTH);
        var full=ItemLookup.find(world,x+1,y,z-1,Direction.SOUTH);
        int max=new ItemStack(DIRT,1).getItem().getMaxStack();
        int filled=0;
        while (filled<64 && full.insert(new ItemStack(DIRT,max),false)==max) filled++;
        var cargo=ItemLookup.find(world,x,y,z,Direction.DOWN);
        int added=cargo.insert(new ItemStack(DIRT,72),false);
        var take=cargo.extract(8,s->true,false);
        var bag=GlyphNode.at(world,x,y,z).inventory();
        test.expect(src.insert(new ItemStack(DIRT,16),false)==16 && added==72 && filled>0 && filled<64,
            "Glyph / real chests and cargo accept counted stacks / "+filled+" full slots");
        test.expect(take!=null && take.getQuantity()==8 && take.getItemId().equals(DIRT) &&
            bag.getItemStack((short)0).getQuantity()==64,"Glyph / bottom chute removes eight from Rover cargo");
        bag.setItemStackForSlot((short)2,new ItemStack("Glyph_Disk",1));
        bag.setItemStackForSlot((short)3,new ItemStack("Glyph_Paper",32));
        bag.setItemStackForSlot((short)4,new ItemStack("Glyph_Ink",12));
        bag.setItemStackForSlot((short)5,new ItemStack("Ingredient_Charcoal",2));
        bag.setItemStackForSlot((short)15,new ItemStack(DIRT,max-2));
        var rover=start(0,0,"""
            local ok,err=turtle.refuel()
            assert(not ok and err=="Items not combustible",err)
            turtle.select(2)
            ok,err=turtle.refuel()
            assert(not ok and err=="No items to combust",err)
            print("no fuel")
            turtle.select(6)
            local level=turtle.getFuelLevel()
            assert(turtle.refuel(0) and turtle.getItemCount()==2 and turtle.getFuelLevel()==level)
            assert(turtle.refuel(1) and turtle.getItemCount()==1 and turtle.getFuelLevel()==level+80)
            assert(turtle.refuel() and turtle.getItemCount()==0 and turtle.getFuelLevel()==level+160)
            print("fuel 160")
            turtle.select(1)
            local chest=assert(peripheral.wrap("front"))
            assert(turtle.drop(32) and chest.list()[1].count==48 and turtle.getItemCount()==32)
            print("dropped")
            assert(turtle.suck(20) and chest.list()[1].count==28 and turtle.getItemCount()==52)
            turtle.select(16)
            assert(turtle.getItemSpace()==2 and turtle.suck(10))
            assert(turtle.getItemSpace()==0 and turtle.getItemCount(1)==60 and chest.list()[1].count==18)
            print("wrapped")
            """);
        test.when(()->rover.screen().contains("wrapped") || rover.status().equals("Ready"),145,()->{
            check(rover,"no fuel","empty and incombustible slots reject refuelling");
            check(rover,"fuel 160","zero, one and bulk charcoal refuelling");
            check(rover,"dropped","drop stacks with existing chest contents");
            check(rover,"wrapped","suck fills selected stack then wraps from sixteen to one");
            rover.powerOff(world);
            trays();
        });
    }

    private void heightLimit(int height,String direction,String message) {
        int cx=x+8;
        var ready=PeerWorld.prepare(world,cx,height,z,()->Blocks.place(world,cx,height,z,"Glyph_Rover",Direction.UP));
        test.when(ready::isDone,240,()->{
            var rover=GlyphNode.at(world,cx,height,z);
            if (!test.expect(ready.getNow(false) && rover!=null,"Glyph / Rover at world height "+height)) return;
            rover.inventory().setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal"));
            rover.save(world,"startup.lua","""
                assert(turtle.drop%1$s(0) and turtle.suck%1$s(0) and turtle.getItemCount()==1)
                assert(turtle.refuel(1))
                local ok,why=turtle.%2$s()
                assert(not ok and why=="%3$s",why)
                assert(turtle.getFuelLevel()==80)
                print("height limit")
                """.formatted(height==1?"Down":"Up",direction,message));
            rover.boot(world,null);
            test.when(()->rover.screen().contains("height limit") || rover.status().equals("Ready"),160,()->{
                check(rover,"height limit",message+" preserves fuel at "+height);
                rover.powerOff(world);
            });
        });
    }

    private void mixedChest() {
        place(4,0,"Glyph_Rover");
        place(4,1,SMALL);
        test.later(8,()->{
            var bag=GlyphNode.at(world,x+4,y,z).inventory();
            for (short i=0;i<16;i++) bag.setItemStackForSlot(i,new ItemStack(DIRT));
            var chest=ItemLookup.find(world,x+4,y,z+1,Direction.NORTH);
            chest.insert(new ItemStack("Ingredient_Charcoal",2),false);
            chest.insert(new ItemStack(DIRT,3),false);
            var rover=start(4,0,"""
                local box=assert(peripheral.wrap("front"))
                assert(turtle.select(16) and turtle.suck(5))
                assert(turtle.getItemCount()==4 and turtle.getItemCount(1)==1)
                local ok,why=turtle.suck()
                assert(not ok and why=="No space for items")
                local left=box.list()
                assert(left[1].name=="Ingredient_Charcoal" and left[1].count==2 and left[2]==nil)
                print("mixed chest")
                """);
            test.when(()->rover.screen().contains("mixed chest") || rover.status().equals("Ready"),100,()->{
                check(rover,"mixed chest","suck skips incompatible stacks when every slot is occupied");
                rover.powerOff(world);
            });
        });
    }

    private void looseCargo() {
        place(8,0,"Glyph_Rover");
        test.place(x+8,y-1,z+1,DIRT,Direction.UP);
        test.later(8,()->{
            var bag=GlyphNode.at(world,x+8,y,z).inventory();
            bag.setItemStackForSlot((short)0,new ItemStack("Glyph_Paper",2));
            bag.setItemStackForSlot((short)1,new ItemStack("Glyph_Ink",2));
            var coal=new ItemStack("Ingredient_Charcoal",1);
            int remaining=251;
            for (short i=2;remaining>0 && i<16;i++) {
                int n=Math.min(remaining,coal.getItem().getMaxStack());
                bag.setItemStackForSlot(i,coal.withQuantity(n));
                remaining-=n;
            }
            var rover=start(8,0,"""
                local function count() return turtle.getItemCount(1)+turtle.getItemCount(2) end
                assert(turtle.drop() and turtle.select(2) and turtle.drop())
                assert(turtle.select(1) and turtle.suck(0) and count()==0)
                assert(turtle.suck() and count()==2)
                assert(turtle.getItemCount(1)==2 and turtle.getItemCount(2)==0)
                print("one pile")
                assert(turtle.drop() and turtle.sweep(3) and count()==3)
                assert(turtle.sweep() and count()==4)
                assert(turtle.getItemDetail(1).name~=turtle.getItemDetail(2).name)
                assert(not turtle.suck() and pcall(turtle.sweepDown,100) and not pcall(turtle.sweepDown,-1))
                print("both piles")
                local slot=3
                while turtle.getFuelLevel()<turtle.getFuelLimit() do
                    assert(turtle.select(slot) and turtle.refuel())
                    if turtle.getItemCount()==0 then slot=slot+1 end
                end
                assert(turtle.select(slot) and turtle.getItemCount()==1)
                assert(turtle.refuel(0) and turtle.refuel(1) and turtle.refuel())
                assert(turtle.getItemCount()==1 and turtle.getFuelLevel()==20000)
                assert(turtle.select(1) and not turtle.refuel())
                print("full tank")
                """);
            test.when(()->rover.screen().contains("full tank") || rover.status().equals("Ready"),300,()->{
                check(rover,"one pile","suck takes one loose stack even with spare capacity");
                check(rover,"both piles","sweep respects a total limit across two loose stacks");
                check(rover,"full tank","full Rover accepts valid fuel without spending the last charcoal");
                rover.powerOff(world);
            });
        });
    }

    private void dualPort(int dx,boolean plate) {
        int dz=6;
        place(dx,dz,"Glyph_Terminal");
        String port=plate?"Glyph_Link_Plate":"Glyph_Link_Port";
        int[] installed={0};
        if (plate) {
            test.place(x+dx,y,z+dz+1,port,Direction.SOUTH);
            test.place(x+dx+1,y,z+dz,port,Direction.EAST);
            for (int step=0;step<2;step++) {
                int px=x+dx+step,pz=z+dz+1-step;
                test.place(px,y+1,pz,"Glyph_Rover",Direction.UP);
                var fitter=GlyphNode.at(world,px,y+1,pz);
                fitter.inventory().setItemStackForSlot((short)0,new ItemStack("Glyph_Data_Cable"));
                fitter.save(world,"startup.lua","assert(turtle.placeDown()) print('cabled')");
                fitter.boot(world,null);
                test.when(()->fitter.screen().contains("cabled") || fitter.status().equals("Ready"),140,()->{
                    String state=com.hytaleinfinite.api.world.Blocks.state(world,px,y,pz);
                    check(fitter,"cabled","fit cable over "+(px==x+dx?"south":"east")+" plate / "+state);
                    installed[0]++;
                    fitter.powerOff(world);
                });
            }
        } else {
            place(dx,dz+1,port);
            place(dx+1,dz,port);
        }
        String name=plate?"Link Plates":"Link Ports";
        test.when(()->!plate || installed[0]==2,145,()->{
            var host=start(dx,dz,"""
                local a=assert(peripheral.wrap("front"))
                local b=assert(peripheral.wrap("right"))
                assert(table.concat(rs.getSides(),",")=="bottom,top,back,front,right,left")
                assert(table.concat({peripheral.getType("front")},",")=="modem,peripheral_hub")
                assert(peripheral.hasType(b,"peripheral_hub") and not b.isWireless())
                local hubs=table.pack(peripheral.find("peripheral_hub"))
                assert(hubs.n==2 and peripheral.getName(hubs[1])=="front" and peripheral.getName(hubs[2])=="right")
                local id,other=assert(a.getNameLocal()),assert(b.getNameLocal())
                assert(id:match("^computer_%d+$") and other:match("^computer_%d+$") and id~=other)
                assert(not peripheral.isPresent(id) and not peripheral.isPresent(other) and #peripheral.getNames()==2)
                a.open(4471)
                assert(a.isOpen(4471) and not b.isOpen(4471))
                print("separate")
                os.pullEvent("join")
                assert(peripheral.isPresent(id) and peripheral.isPresent(other) and #peripheral.getNames()==4)
                assert(table.concat(peripheral.getNames(),",")=="front,"..other..",right,"..id)
                assert(not a.isPresentRemote(id) and not b.isPresentRemote(other))
                assert(a.callRemote(other,"getID")==os.getComputerID() and b.callRemote(id,"getID")==os.getComputerID())
                assert(a.isOpen(4471) and not b.isOpen(4471))
                print("returned")
                """);
            test.when(()->host.screen().contains("separate") || host.status().equals("Ready"),300,()->{
                // Never connect the two ports before Lua has inspected the disconnected network.
                if (!test.expect(host.screen().contains("separate"),"Glyph / "+name+
                        " start with distinct local names and independent listeners / "+host.status()+" "+host.screen())) {
                    host.powerOff(world);
                    return;
                }
                place(dx+1,dz+1,"Glyph_Data_Cable");
                test.later(6,()->{
                    host.event("join");
                    test.when(()->host.screen().contains("returned") || host.status().equals("Ready"),95,()->{
                        check(host,"returned",name+" report their host only through another connected port");
                        String a=Blocks.state(world,x+dx,y,z+dz+1);
                        String b=Blocks.state(world,x+dx+1,y,z+dz);
                        test.expect(a.endsWith("Listening") && !b.endsWith("Listening")
                            && (!plate || a.startsWith("Join") && b.startsWith("Join")),
                            "Glyph / "+name+" retain independent listeners and cable geometry after joining / "+a+" "+b);
                        host.powerOff(world);
                    });
                });
            });
        });
    }

    private void travel() {
        place(17,0,"Glyph_Terminal");
        place(18,0,"Glyph_Rover");
        place(17,1,"Glyph_Gilded_Display");
        place(19,1,"Glyph_Gilded_Display");
        test.later(8,()->{
            var observer=start(17,0,"""
                local rover=assert(peripheral.wrap("right"))
                local serial=rover.getID()
                local label=table.pack(rover.getLabel())
                assert(label.n==1 and label[1]==nil and select("#",os.getComputerLabel())==0)
                print("observer")
                local function change()
                    while true do
                        local e,s=os.pullEvent()
                        if e=="peripheral" or e=="peripheral_detach" then return e..":"..s end
                    end
                end
                local first=change()
                assert(first=="peripheral_detach:right" and not peripheral.isPresent("right"),first)
                print("departed")
                local second=change()
                assert(second=="peripheral:right" and peripheral.wrap("right").getID()==serial,second)
                print("round trip")
                os.setComputerLabel("Docked")
                """);
            test.when(()->observer.screen().contains("observer"),80,()->{
                var bag=GlyphNode.at(world,x+18,y,z).inventory();
                bag.setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal",1));
                bag.setItemStackForSlot((short)1,new ItemStack("Glyph_Gilded_Display",1));
                start(18,0,"""
                    assert(turtle.refuel())
                    assert(turtle.forward())
                    assert(not peripheral.isPresent("back") and not peripheral.isPresent("front"))
                    print("away")
                    os.pullEvent("return_to_base")
                    assert(turtle.back())
                    assert(not peripheral.isPresent("front") and not peripheral.isPresent("back"))
                    local dock=assert(peripheral.wrap("right"))
                    while dock.getLabel()~="Docked" do sleep(0) end
                    for n=1,2 do
                        assert(turtle.up())
                        assert(#peripheral.getNames()==0,"ghost below")
                        assert(turtle.down())
                        assert(#peripheral.getNames()==1 and peripheral.getType("right")=="computer","ghost above")
                    end
                    print("no ghost")
                    turtle.select(2)
                    assert(turtle.place())
                    sleep(.3)
                    local panel=assert(peripheral.wrap("front"))
                    local w,h=panel.getSize()
                    print(w,h)
                    assert(w==29 and h==5 and turtle.getItemCount()==0)
                    panel.write("123456789ABCDEFGHIJabcdefghij")
                    print("joined")
                    """);
                // Hold both positions until the observer reads the actual side and ID.
                // Otherwise the first upward move can start between wrap and getID.
                test.when(()->{
                    var away=GlyphNode.at(world,x+18,y,z+1);
                    return away!=null && away.screen().contains("away") && observer.screen().contains("departed");
                },120,()->{
                    var away=GlyphNode.at(world,x+18,y,z+1);
                    test.expect(away!=null && observer.screen().contains("departed") && away.event("return_to_base"),
                        "Glyph / launch dock confirms Rover detached before calling it home");
                });
                test.when(()->{
                    var unit=GlyphNode.at(world,x+18,y,z);
                    return unit!=null && (unit.screen().contains("joined") || unit.screen().contains("startup.lua:"));
                },250,()->{
                    check(observer,"round trip","Rover leaves and returns on the same side and serial");
                    observer.powerOff(world);
                    var done=GlyphNode.at(world,x+18,y,z);
                    if (done==null) {
                        test.expect(false,"Glyph / Rover failed to return to its launch block");
                        return;
                    }
                    check(done,"no ghost","horizontal and vertical moves leave no ghost peripheral");
                    check(done,"joined","Rover places and writes to a joined three-Display wall");
                    StringBuilder row=new StringBuilder();
                    for (int column=17;column<=19;column++) {
                        var panel=GlyphNode.at(world,x+column,y,z+1);
                        if (panel!=null) row.append(panel.screen().lines().findFirst().orElse(""));
                    }
                    test.expect(row.toString().equals("123456789ABCDEFGHIJabcdefghij"),
                        "Glyph / all 29 columns of the Rover-built wall received ink / "+row);
                    done.powerOff(world);
                });
            });
        });
    }

    private void loop() {
        place(5,2,"Glyph_Terminal");
        place(5,3,"Glyph_Link_Port");
        place(6,3,"Glyph_Link_Port");
        place(5,4,"Glyph_Data_Cable");
        place(6,4,"Glyph_Data_Cable");
        place(4,3,"Glyph_Disk_Dock");
        place(6,2,"Glyph_Press");
        place(7,3,SMALL);
        test.later(12,()->{
            var full=ItemLookup.find(world,x+7,y,z+3,Direction.WEST);
            int max=new ItemStack(DIRT,1).getItem().getMaxStack();
            int slots=0;
            while (slots<64 && full.insert(new ItemStack(DIRT,max),false)==max) slots++;
            GlyphNode.at(world,x+6,y,z+2).inventory().setItemStackForSlot((short)1,new ItemStack("Glyph_Paper",9));
            var term=start(5,2,"""
                local m=assert(peripheral.wrap("front"))
                local p,d,c
                for _,name in ipairs(m.getNamesRemote()) do
                    local t=m.getTypeRemote(name)
                    if t=="printer" then p=name elseif t=="drive" then d=name elseif t=="inventory" then c=name end
                end
                assert(p and d and c and #m.getNamesRemote()==3 and not m.isPresentRemote(assert(m.getNameLocal())))
                print("loop")
                local first=assert(peripheral.wrap(p))
                -- This Press is also immediately to our right. Use its wired name for both wrappers.
                local second=assert(peripheral.find("printer",function(name) return name==p end))
                assert(first~=second and peripheral.getName(first)==peripheral.getName(second))
                first.getPaperLevel=function() return -1 end
                first.injected=true
                getmetatable(first).types[1]="changed"
                assert(first.getPaperLevel()==-1 and second.getPaperLevel()==9)
                assert(peripheral.getType(second)=="printer" and peripheral.getType(peripheral.wrap(p))=="printer")
                assert(m.callRemote(p,"getPaperLevel")==9 and peripheral.call(p,"getPaperLevel")==9)
                for _,method in ipairs(m.getMethodsRemote(p)) do assert(method~="injected") end
                print("private wrappers")
                local ok,err=pcall(m.callRemote,"lost","list")
                assert(not ok and err:find("No peripheral: lost",1,true),err)
                ok,err=pcall(m.callRemote,p,"lostMethod")
                assert(not ok and err:find("No such method lostMethod",1,true),err)
                assert(not pcall(m.isPresentRemote,1) and not pcall(m.hasTypeRemote,p,false))
                local function absent(...) return select("#",...)==1 and (...)==nil end
                assert(not pcall(m.callRemote,p,1) and absent(peripheral.wrap("missing")))
                assert(absent(peripheral.getMethods("missing")) and absent(peripheral.getType("missing")))
                assert(absent(peripheral.call("missing","read")) and absent(peripheral.hasType("missing","drive")))
                assert(select("#",peripheral.find("missing"))==0 and select("#",disk.eject("missing"))==0)
                assert(select("#",m.getTypeRemote("missing"))==0 and not peripheral.isPresent("missing"))
                print("remote errors")
                assert(m.callRemote(d,"getItemLimit",1)==1 and m.callRemote(p,"getItemLimit",8)==1)
                print("limits")
                assert(m.callRemote(p,"pushItems",d,2)==0)
                assert(m.callRemote(p,"list")[2].count==9 and not next(m.callRemote(d,"list")))
                print("rejected")
                assert(m.callRemote(p,"pushItems",c,2)==0)
                assert(m.callRemote(p,"list")[2].count==9)
                print("unchanged")
                """);
            test.when(()->term.screen().contains("unchanged") || term.status().equals("Ready"),330,()->{
                check(term,"loop","cable loop lists each peripheral once and omits the Terminal");
                check(term,"private wrappers","editing one wrapper leaves other wrappers, methods and calls intact");
                check(term,"remote errors","wired lookup distinguishes missing device and unknown method");
                check(term,"limits","wired tray limits on both ends of a cable loop");
                check(term,"rejected","wired Dock rejects paper from a remote Press");
                check(term,"unchanged","full wired chest returns zero and preserves Press stock");
                term.powerOff(world);
            });
        });
    }

    private void trays() {
        var terminal=start(1,0,"""
            local r=assert(peripheral.wrap("left"))
            local d=assert(peripheral.wrap("front"))
            local p=assert(peripheral.wrap("right"))
            assert(r.size()==16 and d.getItemLimit(1)==1 and p.getItemLimit(8)==1)
            print("limits")
            assert(r.pushItems("front",4,1,1)==0 and r.pushItems("right",4,1,1)==0)
            assert(r.list()[4].count==32 and not next(d.list()) and not next(p.list()))
            print("filtered")
            assert(r.pushItems("back",4,1)==0 and r.list()[4].count==32)
            print("full chest")
            assert(p.pullItems("left",4,3,2)==3)
            assert(p.pushItems("left",2,2,4)==2)
            assert(p.pullItems("left",4,5)==5)
            assert(r.list()[4].count==26 and p.list()[2].count==6)
            print("six sheets")
            """);
        test.when(()->terminal.screen().contains("six sheets") || terminal.status().equals("Ready"),130,()->{
            check(terminal,"limits","Dock and Press output slots have a one-item limit");
            check(terminal,"filtered","invalid transfers leave tray and source unchanged");
            check(terminal,"full chest","full chest refuses transfer without taking an item");
            check(terminal,"six sheets","bidirectional Press transfer merges and conserves paper");
            terminal.powerOff(world);
        });
    }

    private void sharedPort() {
        place(8,7,"Glyph_Terminal");
        place(9,7,"Glyph_Link_Port");
        place(10,7,"Glyph_Terminal");
        test.later(8,()->{
            var west=start(8,7,"""
                local port=assert(peripheral.wrap("right"))
                assert(not port.isOpen(4310))
                port.open(4310)
                port.open(4311)
                print("tuned")
                local _,side,ch,reply,body,dist=os.pullEvent("modem_message")
                assert(side=="right" and ch==4310 and reply==4311 and body=="question" and dist==2)
                port.close(4310)
                port.transmit(reply,ch,"answer")
                print("across")
                """);
            test.when(()->west.screen().contains("tuned") || west.status().equals("Ready"),95,()->{
                var east=start(10,7,"""
                    local port=assert(peripheral.wrap("left"))
                    assert(port.isOpen(4310) and port.isOpen(4311))
                    print("shared")
                    port.transmit(4310,4311,"question")
                    local _,side,ch,reply,body,dist=os.pullEvent("modem_message")
                    assert(side=="left" and ch==4311 and reply==4310 and body=="answer" and dist==2)
                    assert(not port.isOpen(4310) and port.isOpen(4311))
                    print("closed")
                    """);
                test.when(()->east.screen().contains("closed") || east.status().equals("Ready"),135,()->{
                    check(east,"shared","second Terminal sees both channels on one Link Port");
                    check(west,"across","Link Port transmits from one face to the other at distance two");
                    check(east,"closed","shared close and reply without hearing the original sender twice");
                    west.powerOff(world);
                    east.powerOff(world);
                    var restart=start(8,7,"""
                        local port=assert(peripheral.wrap("right"))
                        assert(port.isOpen(4311))
                        port.closeAll()
                        assert(not port.isOpen(4311))
                        print("still tuned")
                        """);
                    test.when(()->restart.screen().contains("still tuned") || restart.status().equals("Ready"),90,()->{
                        check(restart,"still tuned","loaded Link Port retains channel when both Terminals restart");
                        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+9,y,z+7)),
                            "Glyph / shared Link Port lamps go dark after closeAll");
                        restart.powerOff(world);
                    });
                });
            });
        });
    }

    private void network() {
        var peer=start(13,1,"""
            local port=assert(peripheral.wrap("left"))
            port.open(4331)
            print("listening")
            local _,side,channel,reply,payload,dist=os.pullEvent("modem_message")
            assert(side=="left" and channel==4331 and reply==4332 and payload=="joined" and dist==3)
            port.transmit(reply,channel,"confirmed")
            print("received")
            """);
        var direct=start(12,3,"""
            local chest=assert(peripheral.wrap("back"))
            local slots=chest.size()
            print("small",slots)
            os.pullEvent("resize")
            assert(chest.size()>slots)
            print("direct",chest.size())
            """);
        test.when(()->peer.screen().contains("listening"),80,()->{
            var term=start(11,0,"""
                local port=assert(peripheral.wrap("front"))
                local self=assert(port.getNameLocal())
                assert(not port.isPresentRemote(self) and not peripheral.isPresent(self))
                print("no self")
                local chest,peer
                for _,name in ipairs(port.getNamesRemote()) do
                    if port.getTypeRemote(name)=="inventory" then chest=name end
                    if port.getTypeRemote(name)=="computer" then peer=name end
                end
                assert(peer and chest and #port.getNamesRemote()==2)
                local slots=port.callRemote(chest,"size")
                print("remote",slots)
                port.open(4332)
                port.transmit(4331,4332,"joined")
                local _,side,channel,reply,payload,dist=os.pullEvent("modem_message")
                assert(side=="front" and channel==4332 and reply==4331 and payload=="confirmed" and dist==3)
                print("handshake")
                os.pullEvent("resize")
                local count=port.callRemote(chest,"size")
                assert(count>slots)
                print("larger",count)
                """);
            test.when(()->term.screen().contains("handshake") || term.status().equals("Ready"),135,()->{
                check(term,"no self","Link Port omits its own Terminal");
                check(term,"remote","Link Ports enumerate the distant Terminal and chest");
                check(term,"handshake","adjacent Link Ports exchange packets without a cable");
                peer.powerOff(world);
                place(12,2,"air");
                place(12,2,"Furniture_Crude_Chest_Large");
                test.later(10,()->{
                    direct.event("resize");
                    term.event("resize");
                    test.when(()->direct.screen().contains("direct") && term.screen().contains("larger"),75,()->{
                        check(direct,"direct","direct wrapper sees a larger chest at the same position");
                        check(term,"larger","wired name sees a larger chest at the same position");
                        direct.powerOff(world);
                        term.powerOff(world);
                    });
                });
            });
        });
    }
}
