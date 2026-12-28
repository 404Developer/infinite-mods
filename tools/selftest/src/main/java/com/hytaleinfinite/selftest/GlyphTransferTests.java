package com.hytaleinfinite.selftest;

import com.hytaleinfinite.glyph.GlyphNode;

/** Drive the same editor page an operator uses, including native page updates. */
record GlyphTransferTests(SelfTest test,PretendPlayer player,GlyphNode terminal) {
    private void check(boolean ok,String description) {
        test.expect(ok,"Glyph / "+description+" / "+player.text("Reply")+" / "+terminal.screen().replaceAll("\\s+"," ").trim());
    }

    private void draft(String path,String bytes) {
        player.type("Path",path);
        player.type("Source",bytes);
    }

    private void offerPair() {
        draft("notes/added","second");
        player.click("Stage");
        draft("kept","changed");
        player.click("Transfer");
    }

    void run(Runnable done) {
        draft("abandoned","discard this");
        player.click("Stage");
        player.click("ClearBatch");
        offerPair();
        test.when(()->terminal.screen().contains("Overwrite?"),80,()->{
            check(terminal.screen().contains("Overwrite?") && terminal.file("added")==null,"batch lists replacements before writing");
            terminal.event("line","n");
            test.later(10,()->{
                check("421".equals(terminal.file("kept")) && terminal.file("added")==null,"decline cancels entire batch");
                terminal.event("run","""
                    term.clear() term.setCursorPos(1,1)
                    os.queueEvent("key",keys.q,false)
                    assert(shell.run("import"))
                    term.clear() term.setCursorPos(1,1)
                    print("first cancelled")
                    assert(shell.run("import"))
                    print("import finished")
                    ""","batch.lua");
                test.when(()->terminal.screen().contains("first cancelled") && terminal.screen().contains("Choose Transfer"),60,()->{
                    offerPair();
                    test.when(()->terminal.screen().contains("Overwrite?"),55,()->{
                        terminal.event("line","YES");
                        test.when(()->terminal.screen().contains("import finished"),80,()->{
                            check(terminal.file("abandoned")==null && "second".equals(terminal.file("added")) &&
                                "changed".equals(terminal.file("kept")) && terminal.screen().contains("first cancelled") &&
                                terminal.screen().contains("import finished"),
                                "accept batch uses leaf names and leaves cleared entry behind");
                            pages(done);
                        });
                    });
                });
            });
        });
    }

    private void pages(Runnable done) {
        check(player.seen().containsAll(java.util.List.of("#Editor","#Program","#Save","#Transfer","#Run"))
            && !player.seen().contains("#PageBack"),"local editor opens without a previous page");
        var prefix="local n=42\n--"+"z".repeat(16370)+"\n";
        draft("pages.lua",prefix);
        player.click("PageNext");
        test.when(()->player.text("PageCount").equals("Page 2 / 2"),25,()->{
            check(player.seen().contains("#PageBack"),"editor continuation shows Back");
            var end="print('result',n)";
            player.type("Source",end);
            player.click("PageBack");
            test.later(5,()->{
                player.click("Save");
                player.click("Run");
                test.when(()->terminal.screen().matches("(?s).*result\\s+42.*"),65,()->{
                    check((prefix+end).equals(terminal.file("pages.lua")) && terminal.screen().matches("(?s).*result\\s+42.*"),
                        "Save and Run include full 16384-character page and continuation");
                    player.type("Source","changed");
                    player.click("Load");
                    test.later(5,()->{
                        check(!player.seen().contains("#PageBack") && player.text("PageCount").equals("Page 1 / 2") && player.text("NextCaption").equals("Next >"),
                            "reopen long program at first page");
                        player.click("PageNext");
                        test.later(5,()->{
                            player.type("Source","print('final')");
                            player.click("Save");
                            test.later(5,()->{
                                check((prefix+"print('final')").equals(terminal.file("pages.lua")),"edit page two preserves page one");
                                player.type("Path","sample.lua");
                                player.click("Load");
                                test.later(5,()->largeBatch(done));
                            });
                        });
                    });
                });
            });
        });
    }

    private void largeBatch(Runnable done) {
        terminal.event("run","""
            print("read in order")
            local _,batch=os.pullEvent("file_transfer")
            local list=batch.getFiles()
            assert(#list==32,#list)
            for i,h in ipairs(list) do
                assert(h.getName()=="part"..i,h.getName())
                assert(h.seek("end")==16384-(i==32 and 1 or 0))
                assert(h.seek("set")==0 and h.read()==122)
                h.close()
            end
            print("all files intact")
            ""","large.lua");
        test.when(()->terminal.screen().contains("read in order"),65,()->{
            String full="z".repeat(16384);
            player.type("Source",full);
            for (int file=1;file<=32;file++) {
                player.type("Path","part"+file);
                player.click("Stage");
            }
            test.when(()->player.text("Reply").startsWith("Keep under"),25,()->{
                check(player.text("StageCaption").equals("Add (31)") && player.text("Reply").contains("524288"),
                    "batch exactly at byte limit rejected without losing earlier files");
                player.type("Source",full.substring(1));
                player.click("Stage");
                player.type("Path","part33");
                player.click("Transfer");
                test.when(()->player.text("Reply").startsWith("At most"),25,()->{
                    check(player.text("StageCaption").equals("Add (32)") && player.text("Reply").startsWith("At most"),
                        "file 33 refused and selection retained");
                    player.type("Path","part32");
                    player.click("Transfer");
                    test.when(()->terminal.screen().contains("all files intact"),90,()->{
                        check(player.text("StageCaption").equals("Add file") && terminal.screen().contains("all files intact"),
                            "32 files and 524287 bytes arrive in one event with separate seek positions");
                        writers(done);
                    });
                });
            });
        });
    }

    private void writers(Runnable done) {
        terminal.event("run","""
            local name="concurrent"
            local before=fs.getFreeSpace("")
            local left=assert(fs.open(name,"w+b"))
            left.write(("a"):rep(750))
            assert(fs.getSize(name)==750 and fs.getFreeSpace("")==before-750)
            local right=assert(fs.open(name,"w+b"))
            assert(fs.getSize(name)==0)
            left.write("test")
            assert(fs.getFreeSpace("")==before-754)
            assert(right.read(750)==string.rep(string.char(0),750) and right.readAll()=="test")
            local a=assert(fs.open(name,"a"))
            local b=assert(fs.open(name,"a"))
            a.write("1") b.write("2") a.write("3")
            a.close() b.close()
            assert(right.readAll()=="123")
            left.seek("set",749) left.write("X")
            right.seek("set",749) assert(right.readAll()=="Xtest123")
            right.close() left.close()
            fs.delete(name)
            assert(fs.getFreeSpace("")==before)
            print("writers ok")
            local handles={}
            for i=1,128 do handles[i]=assert(fs.open("kept","r")) end
            local extra,why=fs.open("kept","w")
            assert(not extra and why=="Too many files already open",tostring(why))
            handles[45].close()
            handles[45]=assert(fs.open("kept","r"))
            assert(handles[45].readAll()=="changed")
            for _,h in ipairs(handles) do h.close() end
            print("handles released")
            ""","writers.lua");
        test.when(()->terminal.screen().contains("handles released"),155,()->{
            check(terminal.screen().contains("writers ok"),"concurrent writes, sparse gap, append and live free space");
            check(terminal.screen().contains("handles released"),"128 open files, non-destructive refusal and slot reuse");
            done.run();
        });
    }
}
