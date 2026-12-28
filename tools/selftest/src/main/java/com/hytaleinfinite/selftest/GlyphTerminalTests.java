package com.hytaleinfinite.selftest;

import com.hytaleinfinite.glyph.GlyphNode;

/** Exercise both the native buffer and the windows used by tabs. */
record GlyphTerminalTests(SelfTest test,GlyphNode terminal) {
    private void check(boolean ok,String what) {
        test.expect(ok,"Glyph / "+what+" / "+terminal.screen().replaceAll("\\s+"," ").trim());
    }

    void run(Runnable done) {
        terminal.event("run","""
            local base=term.current()
            local m=term.native()
            local w,h=m.getSize()
            assert(w==51 and h==19)
            local red=colors.red
            local r0,g0,b0=m.getPaletteColor(red)
            local parent=window.create(m,1,1,16,6,false)
            local a=window.create(parent,2,2,8,3,false)
            local b=window.create(parent,2,2,8,3,false)
            a.setPaletteColor(red,0.17,0.55,0.81)
            assert(parent.getPaletteColour(red)==r0 and b.getPaletteColour(red)==r0)
            local r,g,bv=a.getPaletteColour(red)
            assert(r==0.17 and g==0.55 and bv==0.81)
            a.setVisible(true)
            assert(parent.getPaletteColor(red)==r and m.getPaletteColour(red)==r0)
            parent.setVisible(true)
            assert(m.getPaletteColour(red)==r)
            b.setPaletteColour(red,0x010203)
            assert(m.getPaletteColour(red)==r)
            a.setVisible(false) b.setVisible(true)
            assert(colors.packRGB(m.getPaletteColor(red))==0x010203)
            b.setVisible(false) a.setVisible(true)
            assert(m.getPaletteColour(red)==r)
            a.setCursorPos(10,1)
            assert(parent.getCursorPos()==0 and m.getCursorPos()==0)
            a.setCursorPos(2,2)
            assert(m.getCursorPos()==3)
            parent.setVisible(false)
            m.setPaletteColor(red,r0,g0,b0)
            term.clear() term.setCursorPos(1,1)
            print("palette ok")

            local v=window.create(base,1,1,8,4,false)
            local before=term.redirect(v)
            local lines=write("red birch")
            assert(lines==1 and v.getLine(1)=="red     " and v.getLine(2)=="birch   ")
            assert(write(" leaves!")==1 and v.getLine(3)=="leaves! ")
            term.setCursorPos(1,1)
            term.clear()
            assert(print("ab","cd")==1 and v.getLine(1)=="ab\\tcd   ")
            term.setCursorPos(6,2)
            assert(write("ABCDEFGHIJK")==1 and v.getLine(2)=="     ABC" and v.getLine(3)=="DEFGHIJK")
            term.setCursorPos(1,4)
            assert(write("42\\n")==1 and v.getLine(3)=="42      " and v.getLine(4)=="        ")
            local incomplete={write=function() end}
            term.redirect(incomplete)
            local ok,msg=pcall(term.getSize)
            term.redirect(before)
            assert(not ok and msg:find("Redirect object is missing method getSize.",1,true))
            print("wrap ok")

            v.setTextColor(colors.orange) v.setBackgroundColour(colors.blue)
            v.clear()
            local function row(i,s,f,bg)
                local text,ink,paper=v.getLine(i)
                assert(s==text and ink==f and paper==bg,i)
            end
            row(1,"        ","11111111","bbbbbbbb")
            v.setCursorPos(-1,1)
            v.blit("xyz!","DEAF","CBBB")
            row(1,"z!      ","af111111","bbbbbbbb")
            assert(v.getCursorPos()==3)
            v.setCursorPos(7,2) v.write("abcd")
            v.setCursorPos(1,6) v.clearLine() v.write("no")
            assert(v.getCursorPos()==3 and v.getLine(2)=="      ab")
            v.scroll(0)
            v.scroll(-1)
            row(2,"z!      ","af111111","bbbbbbbb")
            v.scroll(1)
            v.reposition(2,1,10,5)
            row(1,"z!        ","af11111111","bbbbbbbbbb")
            row(5,"          ","1111111111","bbbbbbbbbb")
            v.reposition(1,1,1,1)
            row(1,"z","a","b")
            v.setCursorPos(1,1) v.clearLine()
            row(1," ","1","b")
            assert(not pcall(m.blit,"bad","1","f"))
            -- The tab bar uses the first row when a second shell is open.
            m.setCursorPos(-1.6,4.8)
            local x,y=m.getCursorPos()
            assert(x==-1 and y==4)
            m.blit("xxnative","01234567","fedcba98")
            m.setCursorPos(w-1,5) m.write("edge")
            m.scroll(-1) m.scroll(1)
            m.setCursorPos(1,6) m.write("ready to read")
            os.pullEvent("continue_screen")
            term.setCursorPos(1,8)
            print("screen done")
            ""","windowcheck.lua");
        test.when(()->terminal.screen().contains("ready to read"),95,()->{
            String text=terminal.screen();
            check(text.contains("palette ok"),"hidden windows keep separate colours, precision and clipped cursors");
            check(text.contains("wrap ok"),"word wrap, long words, tab separators, line counts and partial redirects");
            check(text.contains("ready to read"),"window blit clips, scrolls, grows, shrinks and clears with current inks");
            check(text.contains("\nnative") && text.contains("ed\n"),"native Terminal clips both edges and reverses a scroll");
            terminal.event("continue_screen");
            test.when(()->terminal.screen().contains("screen done"),45,()->{
                check(terminal.screen().contains("screen done"),"return to the tab after native terminal drawing");
                done.run();
            });
        });
    }
}
