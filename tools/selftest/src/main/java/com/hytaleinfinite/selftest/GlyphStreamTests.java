package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Capture exact character and colour bytes before returning to the main screen. */
record GlyphStreamTests(SelfTest test,World world,int x,int y,int z) {
    void run(Runnable done) {
        station(false,()->station(true,done));
    }

    private void station(boolean colour,Runnable done) {
        int cx=x+(colour?2:0);
        String kind=colour?"Gilded_Terminal":"Terminal";
        test.place(cx,y-1,z,"Rock_Stone",Direction.UP);
        test.place(cx,y,z,"Glyph_"+kind,Direction.UP);
        var node=GlyphNode.at(world,cx,y,z);
        node.save(world,"startup.lua","""
            assert(io.stdin~=io.stderr and io.stderr~=io.stdout)
            assert(io.output()==io.stdout and io.input()==io.stdin)
            for _,stream in ipairs({io.stdin,io.stdout,io.stderr}) do
                assert(io.type(stream)=="file" and stream:flush())
                assert(select("#",stream:setvbuf("no"))==0)
                local ok,why=stream:close()
                assert(not ok and why=="attempt to close standard stream")
                ok,why=stream:seek()
                assert(not ok and why=="file is not seekable")
            end
            assert(not pcall(io.output,false) and not pcall(io.input,{}))
            assert(not pcall(io.close,1) and not pcall(io.stdout.write,{},12))
            assert(not pcall(io.stdout.write,io.stdout,true))
            local view=window.create(term.current(),1,1,12,4,false)
            local parent=term.redirect(view)
            local colour=term.isColour()
            local ok,why=pcall(function()
                local ink=colour and colors.blue or colors.white
                term.setTextColour(ink)
                assert(io.stderr:write("E",7)==io.stderr)
                assert(term.getTextColour()==ink and term.getCursorPos()==3)
                assert(io.write("ok")==io.stdout)
                local text,fg=view.getLine(1)
                assert(text:sub(1,4)=="E7ok")
                assert(fg:sub(1,4)==(colour and "eebb" or "0000"),fg)
                term.setCursorPos(1,2)
                os.queueEvent("paste","reader")
                os.queueEvent("key",keys.enter,false)
                assert(io.stdin:read()=="reader")
            end)
            term.redirect(parent)
            assert(ok,why)
            print(colour and "red restored" or "mono restored")
            local file=io.output("note.bin")
            assert(io.write(65,"z",255)==file and io.flush())
            assert(io.close() and io.type(file)=="closed file")
            assert(not pcall(io.write,"bad"))
            io.output(io.stdout)
            local reader=io.input("note.bin")
            assert(io.read(3)=="Az"..string.char(255))
            assert(select("#",io.read("*l","a","l"))==3)
            assert(io.read("*a")=="")
            assert(reader:seek("set")==0)
            assert(io.read("*all")=="Az"..string.char(255))
            reader:close()
            io.input(io.stdin)
            print("bytes ok")
            file=assert(io.open("notes.txt","w+"))
            assert(file:write(65,"e2 ",-3," end")==file)
            assert(file:seek("set")==0)
            local a,b,rest=file:read("n","*n","l")
            assert(a==6500 and b==-3 and rest==" end")
            assert(file:seek("set")==0)
            local ok,msg=pcall(file.read,file,"loud")
            assert(ok and msg=="65e2 -3 end")
            ok,msg=pcall(file.read,file,"bad")
            assert(not ok and msg:find("bad argument #1 (invalid format)",1,true))
            local lines=file:lines()
            file:close()
            assert(not pcall(lines))
            print("formats ok")
            """);
        node.boot(world,null);
        test.when(()->node.status().equals("Ready"),225,()->{
            var text=node.screen().replaceAll("\\s+"," ");
            test.expect(text.contains(colour?"red restored":"mono restored"),
                "Glyph / "+kind+" stdin and separate stderr preserve output colour / "+text);
            test.expect(text.contains("bytes ok"),"Glyph / "+kind+" numeric bytes, read formats and EOF arity / "+text);
            test.expect(text.contains("formats ok"),"Glyph / "+kind+" text numbers, invalid modes and closed iterator / "+text);
            node.powerOff(world);
            done.run();
        });
    }
}
