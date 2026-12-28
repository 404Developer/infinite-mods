package com.hytaleinfinite.selftest;

import com.google.gson.JsonArray;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.glyph.LuaApis;
import com.hytaleinfinite.glyph.Peripherals;
import java.util.HashMap;
import java.util.Map;

/** A server plugin contributes a global and a module. The same names may be reused after a reload. */
record GlyphLibraryTests(SelfTest test,World world,int x,int y,int z) {
    private static final String GLOBAL="fixtureSensor", MODULE="fixture.sensor";

    private static JsonArray number(int n) {
        var result=new JsonArray();
        result.add(n);
        return result;
    }

    private static boolean refuses(String global,String module,Map<String,Peripherals.Method> methods) {
        try (var unexpected=LuaApis.register(global,module,methods)) { return false; }
        catch (IllegalArgumentException expected) { return true; }
    }

    void run(Runnable done) {
        test.place(x,y,z,"Glyph_Gilded_Terminal",Direction.UP);
        var unit=GlyphNode.at(world,x,y,z);
        var tick=Thread.currentThread();
        var methods=new HashMap<String,Peripherals.Method>();
        methods.put("sample",(id,args)->{
            if (Thread.currentThread()!=tick || id!=unit.id()) throw new IllegalArgumentException("Wrong context");
            return number(123);
        });
        methods.put("count",(id,args)->number(LuaApis.sequenceLength(args.get(0))));
        methods.put("absent",(id,args)->{ var result=new JsonArray(); result.add(com.google.gson.JsonNull.INSTANCE); return result; });
        methods.put("bind",Peripherals.references((id,args)->{ var result=new JsonArray(); result.add("sample"); return result; }));
        for (int n:new int[]{321,456}) methods.put("read"+n,(id,args)->number(n));
        var plugin=LuaApis.register(GLOBAL,MODULE,methods);
        test.expect(refuses("term",null,methods) && refuses(null,"cc.expect",methods)
                && refuses(GLOBAL,null,methods) && refuses(null,MODULE,methods) && refuses(null,"bad..path",methods),
            "Glyph / server APIs protect core names and reject duplicate global and module names");
        unit.save(world,"probe.lua","assert(require('fixture.sensor').sample()==123)");
        unit.save(world,"startup.lua","""
            local m=require("fixture.sensor")
            assert(fixtureSensor.sample()==123 and fixtureSensor.read321()==321)
            assert(m==require("fixture.sensor") and m~=fixtureSensor)
            assert(select("#",m.absent())==1 and m.absent()==nil and m.read456()==456)
            local f=m.bind()
            assert(type(f)=="function" and f()==123)
            print("library live")
            assert(m.count({})==0 and m.count({"a"})==1 and m.count({"a","b"})==2)
            assert(m.count({"a",nil,"c"})==1)
            m.sample=false
            assert(shell.run("probe.lua") and fixtureSensor.sample()==123)
            print("module loaded")
            os.pullEvent("unloaded")
            local ok,err=pcall(f)
            assert(not ok and err:find("Lua API unavailable",1,true))
            assert(not pcall(fixtureSensor.sample) and not pcall(m.read321))
            print("retired")
            """);
        unit.boot(world,null);
        test.when(()->unit.screen().contains("module loaded") || unit.status().equals("Ready"),140,()->{
            test.expect(unit.screen().contains("library live"),"Glyph / Lua API caller on world thread, dynamic methods, nil and function / "+report(unit));
            test.expect(unit.screen().contains("module loaded"),"Glyph / separate require cache per program and Lua prefix lengths 0 1 2 1 / "+report(unit));
            plugin.close();
            var next=LuaApis.register(GLOBAL,MODULE,Map.of("sample",(id,args)->number(789)));
            plugin.close();
            unit.event("unloaded");
            test.when(()->unit.screen().contains("retired") || unit.status().equals("Ready"),65,()->{
                test.expect(unit.screen().contains("retired"),"Glyph / old global, module and captured function cannot use a reloaded API / "+report(unit));
                unit.powerOff(world);
                unit.save(world,"startup.lua","assert(fixtureSensor.sample()==789 and require('fixture.sensor').sample()==789) print('new API')");
                unit.boot(world,null);
                test.when(()->unit.screen().contains("new API") || unit.status().equals("Ready"),110,()->{
                    next.close();
                    test.expect(unit.screen().contains("new API"),"Glyph / reboot sees replacement server library / "+report(unit));
                    unit.powerOff(world);
                    done.run();
                });
            });
        });
    }

    private static String report(GlyphNode unit) {
        return unit.status()+" "+unit.screen().replaceAll("\\s+"," ").strip();
    }
}
