package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.concurrent.CompletableFuture;

/** Change protection during a live program, including while streams are open. */
record GlyphProtectionTests(SelfTest test,World world,GlyphNode terminal) {
    private static final String CHECK="""
        local dir="library/field notes"
        local page=dir.."/page"
        fs.writeFile(page,"green")
        assert(not fs.isReadOnly(dir) and not fs.isReadOnly(page))
        local h=assert(fs.open(page,"r+"))
        local d=assert(fs.open("disk/check.lua","a"))
        local previous=fs.attributes(page)
        local free=fs.getFreeSpace("/")
        print("before protection")
        os.pullEvent("locked")
        assert(fs.isReadOnly(dir) and fs.isReadOnly(dir.."/missing/name"))
        assert(not fs.isReadOnly("library") and not fs.isReadOnly(dir.."2"))
        local a=fs.attributes(page)
        assert(a.isReadOnly and a.created==previous.created and a.modified==previous.modified)
        assert(fs.attributes(dir).isReadOnly and fs.getFreeSpace("/")==free)
        local function denied(fn,...)
            local ok,why=pcall(fn,...)
            assert(not ok and tostring(why):find("Access denied"),tostring(why))
        end
        denied(h.write,"red")
        denied(d.write,"!")
        assert(h.readAll()=="green") h.close() d.close()
        for _,mode in ipairs({"r+","r+b","a","ab","w","wb","w+"}) do
            local f,err=fs.open(page,mode)
            assert(not f and err:find("Access denied"),mode)
        end
        denied(fs.makeDir,dir.."/new")
        denied(fs.writeFile,page,"red")
        denied(fs.delete,"library")
        denied(fs.move,"library","disk/library")
        assert(not fs.exists("disk/library"))
        denied(fs.move,dir,"other")
        denied(fs.copy,"disk/check.lua",dir.."/incoming")
        denied(fs.delete,"disk/check.lua")
        assert(dofile("disk/check.lua")==88)
        fs.copy("library", "disk/export")
        fs.writeFile(dir.."2","other")
        fs.move(dir.."2","new")
        denied(fs.move,"new",dir.."/new")
        fs.writeFile("disk/export/field notes/page","orange")
        assert(fs.exists("new") and fs.isReadOnly(page))
        print("writes blocked")
        os.pullEvent("unlocked")
        assert(not fs.isReadOnly(dir) and fs.isReadOnly(page))
        fs.writeFile(dir.."/open","blue")
        print("sibling writable")
        """;

    private static final String RESTORE="""
        local page="library/field notes/page"
        assert(fs.isReadOnly(page) and fs.isReadOnly("disk/check.lua"))
        assert(not fs.isReadOnly(fs.getDir(page)) and not fs.isReadOnly("disk"))
        assert(not fs.open(page,"r+") and not fs.open("disk/check.lua","ab"))
        local f=assert(fs.open(page,"r")) assert(f.readAll()=="green") f.close()
        assert(dofile("disk/check.lua")==88)
        print("marks restored")
        """;

    private void check(boolean pass,String message) { test.expect(pass,"Glyph / "+message); }
    private void await(String marker,Runnable next) {
        test.when(()->terminal.screen().contains(marker) || terminal.status().equals("Ready"),180,()->{
            check(terminal.screen().contains(marker),"drive permissions / "+marker+" / "+terminal.screen());
            next.run();
        });
    }

    void run(Runnable next) {
        var op=new GlyphCommandTests.Sender(true);
        var guest=new GlyphCommandTests.Sender(false);
        String target=" #"+terminal.id()+" ";
        terminal.save(world,"startup.lua",CHECK);
        terminal.boot(world,null);
        await("before protection",()->{
            var changes=CompletableFuture.allOf(
                op.run("protect"+target+"\"library/field notes\""),
                op.run("protect"+target+"disk/check.lua"),
                op.run("protect"+target+"rom"),
                op.run("protect"+target+"\"\""),
                op.run("protect"+target+"library/missing"),
                guest.run("protect"+target+"library"));
            test.when(changes::isDone,90,()->{
                check(op.contains("Read-only   #") && op.contains("Read-only drive") &&
                    op.contains("Choose a file") && op.contains("File not found") && !guest.contains("Read-only   #"),
                    "only operator marks existing writable paths, with quotes and explicit root");
                boolean blocked=false;
                try { terminal.save(world,"library/field notes/page","changed"); }
                catch (IllegalArgumentException e) { blocked=e.getMessage().equals("Read-only drive"); }
                check(blocked,"server editor respects directory protection");
                terminal.event("locked");
                await("writes blocked",()->{
                    var change=op.run("protect"+target+"\"library/field notes/page\"")
                        .thenCompose(v->op.run("unprotect"+target+"\"library/field notes\""))
                        .thenCompose(v->guest.run("unprotect"+target+"disk/check.lua"));
                    test.when(change::isDone,90,()->{
                        check(op.contains("Writable   #"),"operator removed parent mark");
                        terminal.event("unlocked");
                        await("sibling writable",()->{
                            terminal.save(world,"startup.lua",RESTORE);
                            next.run();
                        });
                    });
                });
            });
        });
    }
}
