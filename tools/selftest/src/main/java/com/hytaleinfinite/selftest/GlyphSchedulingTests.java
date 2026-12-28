package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Check two live computers on one interpreter, without sleeping on the world thread. */
record GlyphSchedulingTests(SelfTest test,World world,int x,int y,int z) {
    void run(Runnable done) {
        for (int n : new int[]{0,2}) {
            test.place(x+n,y-1,z,"Rock_Stone",Direction.UP);
            test.place(x+n,y,z,n==0?"Glyph_Gilded_Terminal":"Glyph_Terminal",Direction.UP);
        }
        var busy=GlyphNode.at(world,x,y,z);
        var peer=GlyphNode.at(world,x+2,y,z);
        if (!test.expect(busy!=null && peer!=null,"Glyph / scheduler test computers present")) {
            done.run();
            return;
        }
        peer.save(world,"startup.lua","""
            print("listening")
            local _,token=os.pullEvent("ping")
            assert(token=="still here")
            print("pong")
            """);
        busy.save(world,"startup.lua","""
            local calculate=coroutine.wrap(function(n)
                local total=0
                for i=1,n do total=(total+i)%1000000 end
                return total,coroutine.yield(total,"partial")
            end)
            local ok,sum,marker=pcall(calculate,3000000)
            assert(ok and sum==500000 and marker=="partial")
            local final,reply=calculate("finished")
            assert(final==sum and reply=="finished")
            fs.writeFile("started","yes")
            local success,why=pcall(function() while true do end end)
            assert(not success and why:find("Too long without yielding",1,true),why)
            print("timeout caught")
            """);
        peer.boot(world,null);
        test.when(()->peer.screen().contains("listening"),120,()->{
            busy.boot(world,null);
            test.when(()->"yes".equals(busy.file("started")) || busy.status().equals("Ready"),270,()->{
                test.expect("yes".equals(busy.file("started")),"Glyph / wrapped coroutine preserves sums, yields and returns / "+report(busy));
                test.later(4,()->{
                    peer.event("ping","still here");
                    test.when(()->peer.screen().contains("pong"),45,()->{
                        test.expect(peer.screen().contains("pong") && busy.status().equals("Running") &&
                            !busy.screen().contains("timeout caught"),"Glyph / peer answers during unbroken loop / "+report(peer));
                        test.when(()->busy.status().equals("Ready"),390,()->{
                            test.expect(busy.screen().contains("timeout caught") && busy.status().equals("Ready"),
                                "Glyph / protected loop catches time limit and returns to the shell / "+report(busy));
                            peer.powerOff(world);
                            busy.powerOff(world);
                            done.run();
                        });
                    });
                });
            });
        });
    }

    private static String report(GlyphNode node) {
        return node.status()+" "+node.screen().replaceAll("\\s+"," ");
    }
}
