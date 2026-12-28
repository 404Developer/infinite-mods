package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** The two scripts from the web guide run without a simulated modem or clock. */
record GlyphMailTests(SelfTest test,World world,int x,int y,int z) {
    private GlyphNode station(int offset,String program) {
        test.place(x+offset,y-1,z,"Rock_Stone",Direction.UP);
        test.place(x+offset,y,z,"Glyph_Terminal",Direction.UP);
        test.place(x+offset,y+1,z,"Glyph_Radio",Direction.UP);
        var node=GlyphNode.at(world,x+offset,y,z);
        node.save(world,"startup.lua",program);
        return node;
    }

    private static String report(GlyphNode node) {
        return node.status()+" "+node.screen().replaceAll("\\s+"," ");
    }

    void run(Runnable done) {
        var receiver=station(0,"""
            rednet.open("top")
            rednet.host("mail", "quarry")
            local mine = rednet.lookup("mail", "localhost")
            assert(mine == os.getComputerID())
            print("Mail ready " .. mine)
            local sender, note = rednet.receive("mail", 60)
            if sender then
              print(note)
              rednet.send(sender, "delivered", "receipt")
            else
              print("Timed out")
            end
            rednet.unhost("mail")
            rednet.close("top")
            assert(rednet.lookup("mail", "localhost") == nil)
            """);
        var sender=station(4,"""
            rednet.open("top")
            local hosts = {rednet.lookup("mail")}
            print("Hosts " .. #hosts)
            local direct = rednet.lookup("mail", "quarry", 0)
            local station = rednet.lookup("mail", "quarry")
            if station and station == direct then
              rednet.send(station, "north gate", "mail")
              local sender, reply = rednet.receive("receipt", 4)
              if sender == station and reply == "delivered" then
                print("Receipt from " .. sender)
              else
                print("No receipt")
              end
            else
              print("Check direct range")
            end
            rednet.close("top")
            """);
        receiver.boot(world,null);
        test.when(()->receiver.screen().contains("Mail ready") || receiver.status().equals("Ready"),195,()->{
            test.expect(receiver.screen().contains("Mail ready "+receiver.id()),"Glyph / quarry mail registers the receiver ID / "+report(receiver));
            sender.boot(world,null);
            test.when(()->sender.status().equals("Ready") && receiver.status().equals("Ready"),395,()->{
                String result=report(sender);
                test.expect(sender.screen().contains("Hosts 1"),"Glyph / guide lists one host over a radio link / "+result);
                test.expect(sender.screen().contains("Receipt from "+receiver.id()) && !sender.screen().contains("startup.lua:"),
                    "Glyph / guide gets delivery confirmation from the displayed ID / "+result);
                test.expect(receiver.screen().contains("north gate") && receiver.status().equals("Ready") &&
                    !receiver.screen().contains("startup.lua:"),"Glyph / guide receives the note and releases the name / "+report(receiver));
                receiver.powerOff(world);
                sender.powerOff(world);
                done.run();
            });
        });
    }
}
