package com.hytaleinfinite.selftest;

import com.google.gson.JsonArray;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.glyph.Peripherals;
import java.util.HashMap;
import java.util.Map;
import org.joml.Vector3i;

/** A single cable route folded into one loaded section. There are no parallel shortcuts. */
record GlyphBackboneTests(SelfTest test,World world,int x,int y,int z) {
    private static final int ROWS=84,LENGTH=ROWS*29-1;

    // Rows are separated by a gap in both Z and Y. Join alternate ends with one extra block.
    private Vector3i point(int i) {
        int row=i/29,col=i%29,level=row/14,line=row%14;
        int east=row%2==0?2+Math.min(col,27):29-Math.min(col,27);
        int up=2+2*level,south=level%2==0?2+2*line:28-2*line;
        if (col==28) {
            if (line==13) up++;
            else south+=level%2==0?1:-1;
        }
        return new Vector3i(x+east,y+up,z+south);
    }

    void run(Runnable done) {
        var section=PeerWorld.prepare(world,x+1,y+2,z+2,()->true);
        test.when(section::isDone,250,()->{
            if (!test.expect(section.getNow(false),"Glyph / load the long cable section")) { done.run(); return; }
            // Keep the farm and its supporting soil in the same loaded section.
            // Finish the library reload before starting the radio lesson.
            new GlyphHarvestTests(test,world,x+3,y+25,z+12).run();
            new GlyphFamilyTests(test,world,x+8,y+25,z+7).run();
            new GlyphLibraryTests(test,world,x+3,y+25,z+7).run(()->
                new GlyphItemTests(test,world,x+4,y+20,z+16).run(()->lesson(()->lay(0,false,()->endpoints(done)))));
        });
    }

    private GlyphNode terminal(int row,String radio) {
        test.place(x+19,y+20,z+row,"Glyph_"+radio,Direction.UP);
        test.place(x+20,y+20,z+row,"Glyph_Terminal",Direction.UP);
        return GlyphNode.at(world,x+20,y+20,z+row);
    }

    private boolean listening(int row) {
        return "Listening".equals(Blocks.state(world,x+19,y+20,z+row));
    }

    // Run the three wireless lessons together using the shipped Lua environment.
    private void lesson(Runnable done) {
        var first=terminal(10,"Radio");
        var second=terminal(14,"Radio");
        var third=terminal(18,"Rift_Radio");
        test.place(x+21,y+20,z+18,"Glyph_Gilded_Display",Direction.UP);
        var panel=GlyphNode.at(world,x+21,y+20,z+18);
        first.save(world,"startup.lua","""
            rednet.open("left")
            local id, message = rednet.receive("workshop", 60)
            if id then
              print(id, message)
            else
              print("Timed out")
            end
            """);
        second.save(world,"startup.lua","""
            rednet.open("left")
            rednet.broadcast("Radio online", "workshop")
            """);
        third.save(world,"startup.lua","""
            local p = assert(peripheral.wrap("right"))
            p.setFineGrid(true)
            p.setTextScale(1)
            rednet.open("left")
            local id, message = rednet.receive("workshop", 60)
            assert(id, "Timed out")
            print(id, message)
            p.clear()
            p.setCursorPos(4, 6)
            p.write(tostring(message))
            print(os.pullEvent("monitor_touch"))
            """);
        first.boot(world,null);
        third.boot(world,null);
        test.when(()->listening(10) && listening(18),120,()->test.later(6,()->{
            second.boot(world,null);
            // The Display write and the receiving Terminal's own redraw are separate commands.
            test.when(()->first.screen().contains("Radio online") && panel.screen().contains("Radio online") &&
                    third.screen().contains("Radio online"),150,()->{
                test.expect(report(first).contains(second.id()+" Radio online"),
                    "Glyph / guide broadcast from Radio to Radio with sender number / "+report(first));
                test.expect(report(third).contains(second.id()+" Radio online") && panel.screen().contains("Radio online"),
                    "Glyph / guide broadcast from Radio to Rift Radio and Gilded Display / "+report(third)+" / "+report(panel));
                third.event("monitor_touch","right","4","6");
                test.when(()->third.screen().contains("monitor_touch"),80,()->{
                    test.expect(report(third).contains("monitor_touch right 4 6"),
                        "Glyph / guide prints the injected Display event / "+report(third));
                    first.powerOff(world);
                    second.powerOff(world);
                    third.powerOff(world);
                    done.run();
                });
            });
        }));
    }

    private void lay(int start,boolean clear,Runnable done) {
        int end=Math.min(start+116,LENGTH);
        for (int i=start;i<end;i++) {
            var p=point(i);
            test.place(p.x,p.y,p.z,clear?"air":i==0 || i==LENGTH-1?"Glyph_Link_Port":"Glyph_Data_Cable",Direction.UP);
        }
        if (end<LENGTH) test.later(1,()->lay(end,clear,done));
        else test.later(2,done);
    }

    private static Peripherals.Device hub(int base) {
        var devices=new HashMap<String,Peripherals.Device>();
        for (int i=1;i<=100;i++) {
            int id=base+i;
            devices.put("probe_"+id,new Peripherals.Device("gauge",Map.of("number",(computer,args)->{
                var out=new JsonArray();
                out.add(id);
                return out;
            })));
        }
        return Peripherals.Device.hub(devices);
    }

    private void endpoints(Runnable done) {
        var port=point(LENGTH-1);
        var hubs=Map.of(new Vector3i(port).add(-1,0,0),hub(0),
            new Vector3i(port).add(0,1,0),hub(100),new Vector3i(port).add(0,0,-1),hub(200));
        for (var p:hubs.keySet()) test.place(p.x,p.y,p.z,"Rock_Stone",Direction.UP);
        var addon=Peripherals.register((w,i,j,k,face)->w==world?hubs.get(new Vector3i(i,j,k)):null);
        test.place(x+1,y+2,z+2,"Glyph_Terminal",Direction.UP);
        test.place(port.x,port.y,port.z+1,"Glyph_Terminal",Direction.UP);
        var near=GlyphNode.at(world,x+1,y+2,z+2);
        var far=GlyphNode.at(world,port.x,port.y,port.z+1);
        far.save(world,"startup.lua","""
            local m=assert(peripheral.find("modem"))
            m.open(1761)
            print("listening")
            local _,side,ch,reply,payload,distance=os.pullEvent("modem_message")
            assert(ch==1761 and reply==42 and payload=="over the ridge",tostring(payload))
            print("distance",distance)
            assert(distance==%d)
            print("delivered")
            """.formatted(LENGTH+1));
        far.boot(world,null);
        test.when(()->far.screen().contains("listening") || far.status().equals("Ready"),100,()->{
            test.expect(far.screen().contains("listening"),"Glyph / far Link Port accepts a channel / "+report(far));
            near.save(world,"startup.lua","""
                local m=assert(peripheral.wrap("right"))
                local function connected()
                  local all=peripheral.getNames()
                  local names=m.getNamesRemote()
                  assert(#all==305 and #names==304,#all.."/"..#names)
                  assert(m.callRemote("probe_300","number")==300)
                end
                local function split()
                  os.pullEvent("peripheral_detach")
                  assert(#m.getNamesRemote()==0 and not peripheral.isPresent("probe_300"))
                  assert(not pcall(m.callRemote,"probe_300","number"))
                end
                connected()
                print("all gauges")
                split()
                print("cable cut")
                os.pullEvent("peripheral")
                connected()
                print("reconnected")
                split()
                print("claim blocked")
                os.pullEvent("peripheral")
                connected()
                m.transmit(1761,42,"over the ridge")
                print("sent packet")
                """);
            near.boot(world,null);
            String title="Glyph / 300 gauges behind 3 hubs across "+LENGTH+" network blocks";
            var cut=point(28);
            waitFor(near,"all gauges",title,()->{
                test.place(cut.x,cut.y,cut.z,"air",Direction.UP);
                waitFor(near,"cable cut","Glyph / breaking a bend revokes the far devices",()->{
                    test.place(cut.x,cut.y,cut.z,"Glyph_Data_Cable",Direction.UP);
                    waitFor(near,"reconnected","Glyph / rebuilding a bend restores all three hubs",()->{
                        var claim=MachinePermissions.register(c->c.world()==world && c.x()==cut.x && c.y()==cut.y && c.z()==cut.z
                            ?MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
                        waitFor(near,"claim blocked","Glyph / denying access to one cable blocks all three hubs",()->{
                            claim.close();
                            waitFor(near,"sent packet","Glyph / lifting the claim restores discovery and calling",()->
                                waitFor(far,"delivered","Glyph / cable distance includes every bend and both leads",()->{
                                    addon.close();
                                    near.powerOff(world);
                                    far.powerOff(world);
                                    lay(0,true,done);
                                }));
                        });
                    });
                });
            });
        });
    }

    private static String report(GlyphNode node) { return node.screen().replaceAll("\\s+"," "); }
    private void waitFor(GlyphNode node,String text,String description,Runnable done) {
        test.when(()->node.screen().contains(text) || node.status().equals("Ready"),120,()->{
            test.expect(node.screen().contains(text),description+" / "+report(node));
            done.run();
        });
    }
}
