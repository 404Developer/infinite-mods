package com.hytaleinfinite.selftest;

import com.hytaleinfinite.glyph.GlyphNode;

/** Input under a redirected terminal, with the same key and drag events as the native UI. */
record GlyphLineInputTests(SelfTest test,GlyphNode terminal) {
    void run(Runnable done) {
        terminal.event("run","""
            local view=window.create(term.current(),1,1,8,6,false)
            local parent=term.redirect(view)
            -- Mouse events use physical rows, including the tab strip.
            local top=parent.getPosition and select(2,parent.getPosition()) or 1
            local function key(code) os.queueEvent("key",code,false) end
            local function checkInputs()
                assert(not pcall(read,1))
                assert(not pcall(read,nil,false))
                assert(not pcall(read,nil,nil,"complete"))
                assert(not pcall(read,nil,nil,nil,1))
                assert(shell.complete("")==nil)
                view.setCursorPos(8,1)
                view.write("!")
                view.setCursorPos(2,1)
                key(keys.down) key(keys.tab) key(keys.enter)
                local function nextWord(s)
                    if s=="g" then return {"o","u"} end
                end
                assert(read(nil,nil,nextWord,"g")=="gu")
                assert(view.getLine(1)==" gu    !" and not view.getCursorBlink())
                key(keys.right) key(keys.numPadEnter)
                assert(read("*",nil,nextWord,"g")=="go")
                assert(view.getLine(2)=="**      ")
                parent.write("suggestions ok ")
                view.setCursorPos(2,3)
                key(keys.left)
                os.queueEvent("mouse_drag",1,3,top+2)
                os.queueEvent("char","X")
                key(keys.enter)
                local line=read(nil,nil,nil,"0123456789")
                assert(line=="01234X56789",line)
                assert(view.getLine(3)==" 4X56789")
                parent.write("drag ok ")
                key(keys.up) key(keys.up) key(keys.enter)
                assert(read(nil,{"first","g"},nextWord)=="first")
                os.queueEvent("mouse_click",2,2,top+4)
                os.queueEvent("mouse_drag",2,7,top+4)
                os.queueEvent("paste","mid")
                key(keys.enter)
                assert(read(nil,nil,nil,"ab")=="amidb")
                assert(view.getLine(5)=="amidb   ")
            end
            local ok,why=pcall(checkInputs)
            term.redirect(parent)
            assert(ok,why)
            print("history ok")
            ""","entry.lua");
        test.when(()->terminal.screen().contains("history ok") || terminal.screen().contains("entry.lua:"),130,()->{
            var text=terminal.screen().replaceAll("\\s+"," ");
            test.expect(text.contains("suggestions ok"),"Glyph / initial completion, arrow and Tab selection, masking and nearby label / "+text);
            test.expect(text.contains("drag ok"),"Glyph / drag within a horizontally scrolled input field / "+text);
            test.expect(text.contains("history ok"),"Glyph / recall history, right click, ignore right drag and paste in the middle / "+text);
            done.run();
        });
    }
}
