package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import java.util.HashSet;

/** A filled wall must make it to one viewer, including the far corners and unequal tiles. */
record GlyphWallTests(SelfTest test,World world,PretendPlayer reader,int x,int y,int z) {
    private void wall(String id) {
        for (int row=0;row<6;row++) for (int col=0;col<8;col++)
            test.place(x+col,y+row,z,id,Direction.UP);
    }

    void run(Runnable done) {
        reader.stand(x+4,y+3,z+5.5);
        wall("Glyph_Gilded_Display");
        test.later(5,()->{
            test.expect("Wall10".equals(Blocks.state(world,x,y+5,z)) &&
                        "Wall15".equals(Blocks.state(world,x+4,y+3,z)) &&
                        "Wall5".equals(Blocks.state(world,x+7,y,z)),
                "Glyph / complete 8 by 6 glass before first peripheral access");
            test.place(x-1,y,z,"Glyph_Terminal",Direction.UP);
            test.later(4,()->start(done));
        });
    }

    private void start(Runnable done) {
        var terminal=GlyphNode.at(world,x-1,y,z);
        terminal.save(world,"startup.lua","""
            local m=assert(peripheral.wrap("right"))
            m.setTextScale(0.5)
            for _,fine in ipairs({false,true}) do
                m.setFineGrid(fine)
                local w,h=m.getSize()
                assert(w==(fine and 464 or 164) and h==(fine and 144 or 81),w.."x"..h)
                local text=fine and ("A"..(" "):rep(56).."Z"):rep(8) or ("G"):rep(w)
                for i=1,h do m.setCursorPos(1,i) m.write(text) end
                print(fine and "fine" or "filled")
                os.pullEvent("next_grid")
            end
            m.clear()
            print("blank")
            """);
        terminal.boot(world,null);
        test.when(()->terminal.screen().contains("filled") && rows(false)==648,300,()->{
            int filled=rows(false);
            test.expect(filled==648,"Glyph / all 13284 characters reach a viewer in 648 correctly aligned rows / "+filled+" "+terminal.screen());
            terminal.event("next_grid");
            test.when(()->terminal.screen().contains("fine") && rows(true)==1152,300,()->{
                int fine=rows(true);
                test.expect(fine==1152,"Glyph / all 1152 fine rows have the first and last socket / "+fine+" "+terminal.screen());
                terminal.event("next_grid");
                test.when(()->terminal.screen().contains("blank") && rows(true)==0,60,()->{
                    test.expect(terminal.screen().contains("blank") && rows(true)==0,
                        "Glyph / no stale rows after clearing a full wall");
                    terminal.powerOff(world);
                    test.place(x-1,y,z,"air",Direction.UP);
                    test.place(x+7,y,z,"air",Direction.UP);
                    test.later(6,()->{
                        test.expect("Wall1".equals(Blocks.state(world,x+6,y,z)) &&
                            "Wall5".equals(Blocks.state(world,x+7,y+1,z)),
                            "Glyph / broken corner splits the glass after both readers are gone");
                        wall("air");
                        done.run();
                    });
                });
            });
        });
    }

    private int rows(boolean fine) {
        int width=fine?464:164,height=fine?144:81;
        double unit=Math.min(7.75/(width*6),5.75/(height*9));
        var seen=new HashSet<Integer>();
        for (int id:reader.displayNumbers("Glyph_Line")) {
            var p=reader.position(id);
            if (p==null || Math.abs(p.z-z-.5-14.31/32)>.001) continue;
            var actor=reader.actor(id);
            if (actor==null || Math.abs(actor.model.scale-64*unit)>.0001) continue;
            double row=(height-1)*.5-(p.y-y-3)/(9*unit);
            int r=(int)Math.round(row);
            if (Math.abs(row-r)>.001 || r<0 || r>=height) continue;
            var letters=actor.model.attachments;
            for (int col=0;col<8;col++) {
                int left=width*col/8,n=width*(col+1)/8-left;
                // Decode the first and last cell from the centered strip.
                double first=p.x-(n-1)*3*unit;
                if (Math.abs(first-x-4-(left-(width-1)*.5)*6*unit)>.0001) continue;
                if (!actor.model.path.endsWith("/PanelLine"+n+".blockymodel") ||
                        actor.model.hitbox.minX > -n*3*unit || actor.model.hitbox.maxX < n*3*unit) continue;
                if (fine) {
                    if (letters.length!=2 || !letters[0].model.endsWith("/Cell0_0.blockymodel") ||
                        !letters[0].texture.endsWith("/Ink65.png") || !letters[1].model.endsWith("/Cell57_0.blockymodel") ||
                        !letters[1].texture.endsWith("/Ink90.png")) continue;
                } else {
                    if (letters.length!=n || !java.util.Arrays.stream(letters).allMatch(a->a.texture.endsWith("/Ink71.png"))) continue;
                }
                seen.add(8*r+col);
            }
        }
        return seen.size();
    }
}
