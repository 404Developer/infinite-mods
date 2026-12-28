package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import java.time.ZoneId;

/** Check fixed instants, independently of the date or zone on the player's computer. */
record GlyphCalendarTests(SelfTest test,World world,int x,int y,int z) {
    void run(Runnable done) {
        test.place(x,y-1,z,"Rock_Stone",Direction.UP);
        test.place(x,y,z,"Glyph_Terminal",Direction.UP);
        var node=GlyphNode.at(world,x,y,z);
        String zone=ZoneId.systemDefault().getId();
        node.save(world,"startup.lua","local chicago="+zone.equals("America/Chicago")+"\n"+"""
            local function weeks(t)
                return os.date("!%Y %U %W %V %G %g %j",t)
            end
            assert(weeks(1577836800)=="2020 01 01 01 2020 20 001")
            assert(weeks(1609459200)=="2021 01 00 53 2020 20 001")
            assert(weeks(1609718400)=="2021 01 01 01 2021 21 004")
            assert(os.date("!%F %T %Z %z %%",-0.5)=="1970-01-01 00:00:00 ISO +0000 %")
            assert(os.date("!%F %T",-1.9)=="1969-12-31 23:59:59")
            assert(os.date("!50%% done%",0)=="50% done")
            print("week ok")
            local day={year=2024,month=2,day=29}
            assert(os.date("%F %T",os.time(day))=="2024-02-29 12:00:00")
            local ok,why=pcall(os.time,{year=2024,day=3})
            assert(not ok and why:find('field "month" missing',1,true))
            assert(not pcall(os.time,{year=2021,month=2,day=29}))
            day.isdst=1
            assert(not pcall(os.time,day))
            assert(not pcall(os.date,false) and not pcall(os.date,"%c","now"))
            ok,why=pcall(os.date,"!%q",0)
            assert(not ok and why:find("invalid conversion specifier '%q'",1,true))
            print("dates ok")
            local first,second=1730615400,1730619000
            local early,late=os.date("*t",first),os.date("*t",second)
            local name1,offset1=os.zone(first)
            local name2,offset2=os.zone(second)
            assert(#name1>0 and #name2>0)
            assert(offset1==os.date("%z",first) and offset2==os.date("%z",second))
            if chicago then
                assert(os.date("%T",first)=="01:30:00" and os.date("%T",second)=="01:30:00")
                assert(early.isdst and not late.isdst)
                assert(offset1=="-0500" and offset2=="-0600")
            end
            assert(os.time(early)==first and os.time(late)==second)
            print("zone ok "..name1..offset1.." "..name2..offset2)
            """);
        node.boot(world,null);
        test.when(()->node.status().equals("Ready"),200,()->{
            String out=node.screen().replaceAll("\\s+"," ");
            test.expect(out.contains("week ok"),"Glyph / calendar and ISO week years at New Year / "+out);
            test.expect(out.contains("dates ok"),"Glyph / leap days, noon default, invalid tables and formats / "+out);
            test.expect(out.contains("zone ok"),"Glyph / local times round-trip over the repeated hour in "+zone+" / "+out);
            node.powerOff(world);
            done.run();
        });
    }
}
