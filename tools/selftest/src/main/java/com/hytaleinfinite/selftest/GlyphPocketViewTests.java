package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.packets.interface_.CustomHud;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.glyph.Handheld;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Observe the actual HUD commands routed to the holding client, independently of the console page. */
record GlyphPocketViewTests(SelfTest test,World world,PretendPlayer player) {
    private static final String VIEW="Infinite_Glyph_Pocket";

    private int lamp() { return stat("Glyph_Pocket"); }

    private int stat(String name) {
        var ref=player.ref().getReference();
        var stats=ref.getStore().getComponent(ref,EntityStatMap.getComponentType());
        int key=EntityStatType.getAssetMap().getIndexOrDefault(name,-1);
        var value=stats==null || key<0?null:stats.get(key);
        return value==null?-1:(int)value.get();
    }

    private static String cell(Map<String,String> seen,int k) {
        return GlyphText.read(seen,"#C11x"+k);
    }

    private static boolean row(Map<String,String> seen,int k,String text) {
        for (int i=0;i<text.length();i++) {
            char ch=text.charAt(i);
            if (ch!=' ' && !GlyphText.matches(cell(seen,k+i),ch)) return false;
        }
        return true;
    }

    void run(Runnable done) {
        var actor=player.ref().getReference();
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (hand.getActiveSlot()<0) hand.setActiveSlot((byte)0,actor,actor.getStore());
        var bar=hand.getInventory();
        byte slot=hand.getActiveSlot();
        var tinted=new ItemStack("Glyph_Gilded_Pocket_Terminal").withMetadata("GlyphDrive",
            org.bson.BsonDocument.parse("{Enamel:3,Mixed:16100586}"));
        bar.setItemStackForSlot(slot,tinted);
        int shell=3*5;
        var page=Handheld.open(player.ref(),bar,slot);
        if (!test.expect(page!=null,"Glyph / prepare held Pocket")) { done.run(); return; }
        var d=page.device();
        var seen=new ConcurrentHashMap<String,String>();
        player.observePackets(packet->{
            if (!(packet instanceof CustomHud hud) || !VIEW.equals(hud.hudId)) return;
            if (hud.clear) seen.clear();
            if (hud.commands!=null) for (var command:hud.commands) {
                if (command.selector!=null && command.data!=null) seen.put(command.selector,command.data);
            }
        });
        d.save(world,"startup.lua","""
            term.clear()
            term.setCursorPos(1,1)
            term.setCursorBlink(false)
            term.write("Hello, world!")
            term.setCursorPos(1,2)
            term.setTextColor(colors.magenta)
            term.setBackgroundColor(colors.lightBlue)
            term.write("Some coloured text")
            term.setCursorPos(26,20)
            term.write("Z")
            os.pullEvent("update")
            peripheral.wrap("back").open(1762)
            term.setCursorPos(1,1)
            term.setCursorBlink(true)
            term.write("Updated text :)")
            os.pullEvent("done")
            """);
        d.boot(world,player.ref().getUuid());
        test.when(()->row(seen,0,"Hello, world!") && row(seen,519,"Z"),90,()->{
            test.expect(row(seen,0,"Hello, world!") && row(seen,26,"Some coloured text") && row(seen,519,"Z")
                && cell(seen,26).toLowerCase().contains("ef84df")
                && seen.getOrDefault("#B11x26.Background","").toLowerCase().contains("86caff"),
                "Glyph / held Pocket sends both colours and the last cell / "+cell(seen,26)+" / "+seen.get("#B11x26.Background"));
            test.expect(lamp()==shell+1,"Glyph / held Pocket has a teal power light / "+lamp());
            d.event("update");
            test.when(()->row(seen,0,"Updated text :)_"),90,()->{
                test.expect(row(seen,0,"Updated text :)_") && row(seen,519,"Z"),
                    "Glyph / held Pocket synchronises text and blinking cursor / "+cell(seen,15));
                test.expect(lamp()==shell+4,"Glyph / held Pocket amber radio light brightens with cursor / "+lamp());
                hand.setActiveSlot((byte)((slot+1)%bar.getCapacity()),actor,actor.getStore());
                test.later(4,()->{
                    test.expect(seen.isEmpty() && lamp()==0 && d.screen().contains("Updated text"),
                        "Glyph / switching slots hides Pocket and keeps program running");
                    hand.setActiveSlot(slot,actor,actor.getStore());
                    test.later(5,()->{
                        test.expect(row(seen,0,"Updated text :)"),"Glyph / returning Pocket to hand restores latest screen");
                        player.open(page);
                        test.later(6,()->{
                            test.expect(seen.isEmpty() && lamp()>=shell+3 && lamp()<=shell+4,"Glyph / interactive Pocket page hides passive view");
                            player.dismiss();
                            test.later(5,()->{
                                test.expect(row(seen,519,"Z"),"Glyph / dismissing Pocket restores passive view");
                                d.powerOff(world);
                                test.later(4,()->{
                                    test.expect(seen.isEmpty() && lamp()==shell,"Glyph / stopping Pocket dismisses its HUD");
                                    test.expect(lamp()==shell,"Glyph / mixed Pocket retains the magenta shell with lamps off");
                                    player.observePackets(null);
                                    bar.removeItemStackFromSlot(slot);
                                    rovers(done);
                                });
                            });
                        });
                    });
                });
            });
        });
    }

    private void rovers(Runnable done) {
        var actor=player.ref().getReference();
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hand.getInventory();
        byte slot=hand.getActiveSlot();
        var drive=org.bson.BsonDocument.parse("{Serial:111,Title:'Grumm',Configured:true,Enamel:4,Bands:1}");
        var pick=new ItemStack("Tool_Pickaxe_Iron");
        drive.put("Left",ItemStack.CODEC.encode(pick,new com.hypixel.hytale.codec.ExtraInfo()));
        var held=new ItemStack("Glyph_Quarry_Rover").withMetadata("GlyphDrive",drive);
        bar.setItemStackForSlot(slot,held);
        test.later(4,()->{
            test.expect(stat("Glyph_Rig")==21*242+133 && held.equals(bar.getItemStack(slot)),
                "Glyph / hand shows inverted left pick, rainbow bands and Azure without changing stack / "+stat("Glyph_Rig"));
            bar.setItemStackForSlot(slot,new ItemStack("Glyph_Quarry_Rover"));
            test.later(4,()->{
                test.expect(stat("Glyph_Rig")==2,
                    "Glyph / exchanging same item type updates its held tool and paint");
                bar.removeItemStackFromSlot(slot);
                test.later(4,()->{
                    test.expect(stat("Glyph_Rig")==0,"Glyph / empty hand clears held Rover");
                    done.run();
                });
            });
        });
    }
}
