package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import org.joml.Vector3i;

/** Two separate stands remain in the save. One reads a Journal and one runs a Pocket. */
record GlyphStandTests(SelfTest test,World world,int x,int y,int z) {
    private GlyphNode at(int dx) { return GlyphNode.at(world,x+dx,y,z); }
    private void check(boolean ok,String message) { test.expect(ok,"Glyph / "+message); }
    private int read(int dx) {
        var reading=SignalReadings.read(world,x+dx,y,z,SignalReadings.Kind.ITEMS);
        return reading==null?-1:reading.level();
    }
    private boolean use(PretendPlayer player,int dx) {
        var ref=player.ref().getReference();
        var hand=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var control=new BareControlTests(test,world,player,hand,hand.getActiveSlot(),new Vector3i(x+dx,y,z));
        return control.use() && player.hasPage();
    }

    void run(PretendPlayer visitor,Runnable done) {
        for (int i=0;i<=3;i++) for (int j=0;j<=2;j++)
            test.place(x+i,y-1,z+j,i==3 && j==0?"Furniture_Crude_Chest_Small":"Rock_Stone",Direction.UP);
        test.place(x,y,z,"Glyph_Script_Stand",Direction.UP);
        test.place(x+3,y,z,"Glyph_Script_Stand",Direction.UP);
        visitor.stand(x+1.5,y+1,z+1.5);
        var page=at(0);
        var slot=page.port(Direction.UP);
        check(read(0)==0 && slot.insert(new ItemStack("Glyph_Disk"),false)==0 &&
            slot.insert(new ItemStack("Glyph_Rover"),false)==0,"empty Script Stand rejects Disks and Rovers");
        var journal=new ItemStack("Glyph_Journal").withMetadata(new KeyedCodec<>("GlyphPages",Codec.STRING_ARRAY),
            new String[]{"First\nA","Second\nB","Third\nC"});
        check(slot.insert(journal,false)==1,"fit three-page Journal to stand");
        test.later(6,()->{
            check(use(visitor,0),"use the stand with a Journal");
            test.later(7,()->{
                check(read(0)==1 && visitor.text("BookTitle").equals("First") &&
                    Blocks.state(world,x,y,z).equals("Loaded"),"stand opens at page one and comparator reads one");
                visitor.click("Next");
                test.later(2,()->{
                    check(page.output(Direction.SOUTH)==15 && read(0)==8,
                        "middle page pulses for Signals and reads eight / "+page.output(Direction.SOUTH)+" / "+read(0));
                    test.later(7,()->{
                        check(visitor.text("BookTitle").equals("Second") && page.output(Direction.SOUTH)==0,
                            "stand pulse ends with the second page still open");
                        visitor.click("Next");
                        test.later(7,()->{
                            check(read(0)==15 && visitor.text("BookTitle").equals("Third"),"last page reads fifteen");
                            visitor.click("Previous");
                            test.later(5,()->{
                                visitor.dismiss();
                                test.later(3,()->pocket(visitor,done));
                            });
                        });
                    });
                });
            });
        });
    }

    private void pocket(PretendPlayer visitor,Runnable done) {
        var stand=at(3);
        var port=stand.port(Direction.UP);
        check(port.insert(new ItemStack("Glyph_Gilded_Pocket_Terminal"),false)==1,"fit a Gilded Pocket into another stand");
        test.later(5,()->{
            check(read(3)==15 && Blocks.state(world,x+3,y,z).equals("GildedPocket") && use(visitor,3),
                "stand shows the unpowered Gilded Pocket");
            test.later(6,()->visitor.click("OpenPocket"));
            test.later(14,()->{
                var child=stand.mountedPocket(world);
                if (!test.expect(child!=null,"Glyph / mounted Pocket is available")) { done.run(); return; }
                check(visitor.hasPage() && child.id()>=0 && Blocks.state(world,x+3,y,z).equals("GildedPocketLive"),
                    "opening the stand console lights the Pocket / "+visitor.text("Title")+" / "+child.status());
                visitor.dismiss();
                child.save(world,"startup.lua","""
                    local bottom=assert(peripheral.wrap("bottom"))
                    assert(bottom.size()>0 and peripheral.wrap("back").isWireless())
                    assert(not peripheral.isPresent("right"))
                    local f=fs.open("visits","r")
                    local n=1
                    if f then n=tonumber(f.readAll())+1 f.close() end
                    fs.writeFile("visits",tostring(n))
                    print("stand ready",n,os.getComputerID())
                    os.pullEvent("pause")
                    """);
                child.boot(world,visitor.ref().getUuid());
                int id=child.id();
                test.when(()->child.screen().contains("stand ready") || child.status().equals("Ready"),120,()->{
                    check("1".equals(child.file("visits")),"Pocket uses chest below and Radio on back / "+report(child));
                    var saved=port.extract(1,s->true,false);
                    test.later(6,()->{
                        check(!ItemStack.isEmpty(saved) && stand.mountedPocket(world)==null && read(3)==0 &&
                            !child.event("pause"),"removal stops the old machine and empties the stand");
                        check(port.insert(saved,false)==1,"replace the same powered Pocket");
                        test.when(()->{
                            var returned=stand.mountedPocket(world);
                            return returned!=null && "2".equals(returned.file("visits"));
                        },120,()->{
                            var returned=stand.mountedPocket(world);
                            check(returned!=null && id==returned.id() && "2".equals(returned.file("visits")),
                                "same serial boots the saved Pocket program on remount / "+report(returned));
                            done.run();
                        });
                    });
                });
            });
        });
    }

    void resume(Runnable done) {
        test.when(()->{
            var stand=at(3);
            var child=stand==null?null:stand.mountedPocket(world);
            return child!=null && "3".equals(child.file("visits"));
        },160,()->{
            var child=at(3)==null?null:at(3).mountedPocket(world);
            check(child!=null && "3".equals(child.file("visits")) && read(3)==15,
                "stand restarts exactly one mounted Pocket after server restart / "+report(child));
            check(at(0)!=null && at(0).screen().startsWith("B") && read(0)==8,
                "stand Journal reopens on the middle page with signal eight");
            done.run();
        });
    }

    private static String report(GlyphNode node) {
        return node==null?"absent":node.status()+" "+node.screen().replaceAll("\\s+"," ");
    }
}
