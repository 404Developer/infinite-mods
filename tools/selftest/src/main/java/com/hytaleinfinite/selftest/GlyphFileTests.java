package com.hytaleinfinite.selftest;

import com.hytaleinfinite.glyph.GlyphNode;

/** Check the native editor and Lua against each other's paths and byte positions. */
record GlyphFileTests(SelfTest test,PretendPlayer player,GlyphNode terminal) {
    private static final String NAME="library/"+"n".repeat(255)+"/"+"f".repeat(251)+".lua";
    private void check(boolean ok,String what) {
        test.expect(ok,"Glyph / "+what+" / "+terminal.screen().replaceAll("\\s+"," ").trim());
    }

    void run(Runnable done) {
        player.type("Path",NAME);
        player.type("Source","return 21");
        player.click("Save");
        test.later(5,()->{
            check("return 21".equals(terminal.file(NAME)) && terminal.file(NAME.substring(0,240))==null,
                "editor saves both 255-byte names without shortening the path");
            terminal.event("run","""
                term.clear() term.setCursorPos(1,1)
                local root="library/"..("n"):rep(255)
                local long=root.."/"..("f"):rep(251)..".lua"
                assert(fs.combine("library",("n"):rep(256),("f"):rep(251)..".lua.more")==long)
                assert(fs.combine("  a  ","\\2..","b"," . . ","...","c")=="b/c")
                assert(fs.combine(" a  b \\\\./..//a//b")=="a/b")
                assert(fs.getName(" "..("a"):rep(254).." bc")==("a"):rep(254))
                assert(fs.getName("*.lua")=="*.lua" and fs.getDir("a?b/*.lua")=="a?b")
                assert(dofile(long)==21 and dofile(long.."x")==21)
                assert(fs.find(root.."/*.lua")[1]==long)
                fs.copy(long,"library/r?ou*te")
                assert(dofile("library/route")==21 and not fs.exists("library/rou"))
                fs.move("library/rou*te","library/m?oved")
                assert(dofile("library/moved")==21)
                fs.writeFile(long,"return 42")
                print("paths ok")
                local name="library/sample"
                local function fill(bytes)
                  fs.writeFile(name,bytes)
                  return assert(fs.open(name,"rb"))
                end
                local f=fill(("A"):rep(5))
                assert(f.read()==65 and f.read(0)=="" and f.read(10)=="AAAA" and f.read(0)==nil)
                assert(select("#",f.read())==0 and select("#",f.read(0))==0 and select("#",f.read(1))==0)
                assert(select("#",f.readLine())==0 and select("#",f.readLine(true))==0)
                assert(select("#",f.readAll())==1 and f.readAll()=="")
                f.close()
                f=assert(fs.open(name,"w+b"))
                f.write(-1.9) f.write(256.9) f.write(65.1)
                assert(f.seek("set")==0 and f.read(-.4)=="" and f.read()==255)
                assert(f.read(4294967297)==string.char(0) and f.read(1.9)=="A")
                assert(not pcall(f.read,2147483648) and not pcall(f.read,math.huge) and not pcall(f.read,0/0))
                assert(not pcall(f.seek,"set",0/0) and not pcall(f.seek,"cur",math.huge))
                f.close()
                local reader=assert(io.open(name,"r"))
                assert(reader:read()==string.char(255,0,65))
                assert(select("#",reader:read())==0 and select("#",reader:read("l"))==1)
                reader:close()
                print("file arity ok")
                for _,sample in ipairs({{10,5},{5,10},{10000,9000},{10000,11000},{1000,11000}}) do
                  f=fill(("b"):rep(sample[1]))
                  local n=math.min(sample[1],sample[2])
                  assert(f.read(sample[2])==("b"):rep(n) and f.seek()==n)
                  f.close()
                end
                f=fill("hello\\r\\nworld\\r!")
                assert(f.readLine()=="hello" and f.readLine()=="world\\r!" and f.readLine()==nil)
                assert(f.seek("set")==0)
                assert(f.readLine(true)=="hello\\r\\n" and f.readLine(true)=="world\\r!" and f.readLine()==nil)
                assert(not pcall(f.readLine,42))
                f.close()
                print("byte reads ok")
                f=assert(fs.open(name,"w+"))
                f.write("abc")
                local v,why=f.seek("set",-1)
                assert(v==nil and why=="Position is negative" and f.seek()==3)
                assert(f.seek("set",1500000)==1500000 and f.read()==nil and f.readAll()=="")
                assert(not pcall(f.write,"!"))
                assert(f.seek("end",-1.5)==2 and f.read()=="c" and fs.getSize(name)==3)
                assert(not pcall(f.seek,"set","1") and not pcall(f.seek,"unknown"))
                assert(not pcall(f.read,-1))
                f.close()
                local append=assert(fs.open(name,"ab"))
                assert(append.seek==nil)
                append.write(255)
                append.close()
                local tail=assert(io.open(name,"a"))
                v,why=tail:seek()
                assert(v==nil and why=="file is not seekable")
                tail:write("z")
                tail:close()
                f=assert(fs.open(name,"rb"))
                assert(f.readAll()=="abc"..string.char(255).."z")
                f.close()
                print("seeks ok")
                ""","filecheck.lua");
            test.when(()->terminal.screen().contains("seeks ok"),110,()->{
                check(terminal.screen().contains("paths ok"),"long names, escaped separators and wildcard file access");
                check(terminal.screen().contains("byte reads ok"),"binary partial reads from 0 to 11000 bytes and preserved line endings");
                check(terminal.screen().contains("file arity ok"),"raw file EOF, formatted reads and integer byte conversions");
                check(terminal.screen().contains("seeks ok"),"seek beyond quota, failed write, rewind and append-only handles");
                player.click("Load");
                test.later(5,()->{
                    check(player.text("Source").equals("return 42"),"editor reopens the long path modified by Lua");
                    done.run();
                });
            });
        });
    }
}
