package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Two ordinary radios exchange DNS packets and manually addressed data. */
record GlyphRednetTests(SelfTest test,World world,int x,int y,int z) {
    private GlyphNode station(int offset,String program) {
        for (int n=0;n<2;n++) {
            test.place(x+offset,y-1,z+n,"Rock_Stone",Direction.UP);
            test.place(x+offset,y,z+n,n==0?"Glyph_Terminal":"Glyph_Radio",Direction.UP);
        }
        var node=GlyphNode.at(world,x+offset,y,z);
        node.save(world,"startup.lua",program);
        return node;
    }

    private static String report(GlyphNode node) {
        return node.status()+" "+node.screen().replaceAll("\\s+"," ");
    }

    void run(Runnable done) {
        var target=station(0,"""
            local id=os.getComputerID()
            local function missing(...) assert(select("#",...)==1 and (...)==nil) end
            missing(rednet.lookup("mail","localhost"))
            assert(select("#",rednet.lookup("mail"))==0)
            rednet.host("mail","quarry")
            assert(rednet.lookup("mail","localhost")==id)
            assert(rednet.lookup("mail","localhost",0)==id)
            missing(rednet.lookup("mail","",0))
            missing(rednet.lookup("other","localhost",0))
            rednet.open("front")
            assert(not rednet.isOpen("") and not pcall(rednet.close,"") and rednet.isOpen())
            assert(not pcall(rednet.receive,0.1,0.2))
            print("mail ready")
            local a,m=rednet.receive("test",8)
            assert(a==91 and m=="broadcast",tostring(m))
            print("broadcast ok")
            local b,n=rednet.receive("test",4)
            assert(b==87 and n=="addressed",tostring(n))
            print("addressed ok")
            local function inject(key,source,body)
                os.queueEvent("modem_message","front",65535,21,{
                    nSender=source,nMessageID=key,message=body,sProtocol="manual"})
            end
            inject(0/0,30,"bad id")
            inject(77,0/0,"bad sender")
            inject(77,32,"valid")
            local sender,text=rednet.receive("manual")
            assert(sender==32 and text=="valid",tostring(text))
            rednet.unhost("mail")
            rednet.close()
            missing(rednet.lookup("mail","localhost"))
            print("queued ok")
            """);
        var source=station(3,"""
            rednet.open("front")
            local direct=assert(rednet.lookup("mail","quarry",0))
            assert(rednet.lookup("mail","",0)==nil)
            local radio=peripheral.wrap("front")
            local name="quarry"
            local remote=assert(rednet.lookup("mail",name,3))
            assert(remote==direct)
            print("dns ok")
            local function packet(ch,key,sender,dest,body)
                radio.transmit(ch,91,{nSender=sender,nRecipient=dest,
                    nMessageID=key,message=body,sProtocol="test"})
            end
            local channel=remote%65500
            packet(channel,40,82,65535,"wrong channel")
            packet(65535,41,nil,nil,"broadcast")
            packet(channel,41,88,remote,"duplicate")
            packet(channel,42,87,remote,"addressed")
            print("all sent")
            """);
        target.boot(world,null);
        test.when(()->target.screen().contains("mail ready") || target.status().equals("Ready"),140,()->{
            test.expect(target.screen().contains("mail ready"),"Glyph / hosted and unhosted localhost, empty names and modem sides / "+report(target));
            source.boot(world,null);
            test.when(()->source.status().equals("Ready") && target.status().equals("Ready"),375,()->{
                String status=report(target);
                test.expect(source.screen().contains("all sent"),"Glyph / direct snapshot and DNS response agree / "+report(source));
                test.expect(target.screen().contains("broadcast ok"),"Glyph / broadcast without a recipient falls back to reply channel / "+status);
                test.expect(target.screen().contains("addressed ok"),"Glyph / matching message IDs deduplicate across senders / "+status);
                test.expect(target.screen().contains("queued ok"),"Glyph / queued modem event, invalid numbers and unhosting / "+status);
                target.powerOff(world);
                source.powerOff(world);
                done.run();
            });
        });
    }
}
