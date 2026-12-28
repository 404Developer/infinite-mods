package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Two computers write from opposite ends of one wall. Power both off before saving. */
record GlyphPanelMemoryTests(SelfTest test,World world,int x,int y,int z) {
    private GlyphNode at(int n) { return GlyphNode.at(world,x+n,y,z); }
    private void run(int n,String source,String marker,String action,Runnable done) {
        var t=at(n);
        if (!test.expect(t!=null,"Glyph / "+action+" Terminal is present")) { done.run(); return; }
        t.save(world,"startup.lua",source);
        t.boot(world,null);
        test.when(()->t.screen().contains(marker) || t.status().equals("Ready"),115,()->{
            test.expect(t.screen().contains(marker),"Glyph / "+action+" / "+t.status()+" "+t.screen().replaceAll("\\s+"," "));
            t.powerOff(world);
            done.run();
        });
    }

    private static final String READ="""
        local m = assert(peripheral.find("monitor"))
        local w, h = m.getSize()
        assert(w == 18 and h == 5, "Use two normal tiles at scale 1")
        local r, g, b = m.getPaletteColour(colors.orange)
        assert(r == 0.1234567890123456 and g == 0.50001 and b == 0.1212)
        assert(colors.packRGB(m.getPaletteColor(colors.blue)) == 0xaaccee)
        assert(m.getTextColour() == colors.orange)
        assert(m.getBackgroundColor() == colors.green)
        assert(m.getCursorBlink())
        local x, y = m.getCursorPos()
        """;

    void run(Runnable done) {
        for (int n=0;n<4;n++) {
            test.place(x+n,y-1,z,"Rock_Stone",Direction.UP);
            test.place(x+n,y,z,n==0 || n==3?"Glyph_Gilded_Terminal":"Glyph_Gilded_Display",Direction.UP);
        }
        run(0,"""
            local m = assert(peripheral.wrap("right"))
            m.setTextScale(1)
            local w, h = m.getSize()
            assert(w == 18 and h == 5, "Use two normal tiles at scale 1")
            m.setPaletteColor(colors.blue, 0xaaccee)
            m.setPaletteColor(colors.orange, 0.1234567890123456, 0.50001, 0.1212)
            m.setTextColor(colors.orange)
            m.setBackgroundColor(colors.green)
            m.clear()
            m.setCursorPos(9, 3)
            m.setCursorBlink(true)
            m.write("ABC")
            assert(m.getCursorPos() == 12)
            print("ready wall")
            ""","ready wall","fine colour across the seam",()->run(3,READ+"""
            assert(x == 12 and y == 3)
            m.setCursorPos(16, 4)
            assert(m.getCursorPos() == 16)
            print("second pen")
            ""","second pen","opposite Terminal reads fractional palette and moves only the cursor",done));
    }

    void resume(Runnable done) {
        run(0,READ+"""
            assert(x == 16 and y == 4)
            m.write("END")
            m.setPaletteColour(colors.orange, 0x2255aa)
            assert(colors.packRGB(m.getPaletteColor(colors.orange)) == 0x2255aa)
            print("pen restored")
            ""","pen restored","cursor, blink, inks and fractional palette through restart",()->{
            test.expect(at(2)!=null && at(2).screen().lines().skip(3).findFirst().orElse("").endsWith("END"),
                "Glyph / restored cursor writes to the far panel at the saved location");
            done.run();
        });
    }
}
