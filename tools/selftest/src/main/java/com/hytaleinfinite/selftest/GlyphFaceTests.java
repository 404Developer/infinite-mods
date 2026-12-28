package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Swap hardware around a stationary computer, then observe both modem upgrades at rest. */
record GlyphFaceTests(SelfTest test,World world,int x,int y,int z) {
    private static final String[] TYPES={
        "Terminal computer","Gilded_Terminal computer","Runic_Terminal -",
        "Rover turtle","Gilded_Rover turtle","Quarry_Rover turtle","Orchard_Rover turtle",
        "Disk_Dock drive","Press printer","Chime speaker","Display monitor","Gilded_Display monitor",
        "Radio modem","Rift_Radio modem","Link_Port modem","Signal_Relay redstone_relay","Rune_Relay command",
        "Data_Cable -","Copper_Sign -","Print_Frame inventory"
    };
    private static final int[] LIGHTS={0,1,3,2,0,1,0};
    void run() {
        lights();
        test.place(x,y,z,"Glyph_Terminal",Direction.UP);
        var terminal=GlyphNode.at(world,x,y,z);
        terminal.save(world,"startup.lua","""
            local sides={"bottom","top","back","front","left","right"}
            print("waiting")
            for i=1,%d do
                local _,wanted=os.pullEvent("probe")
                for _,side in ipairs(sides) do
                    local kind=peripheral.getType(side) or "-"
                    assert(kind==wanted,side.." got "..kind.." wanted "..wanted)
                end
                print("checked "..i..".")
            end
            """.formatted(TYPES.length));
        terminal.boot(world,null);
        test.when(()->terminal.screen().contains("waiting") || terminal.status().equals("Ready"),130,()->step(terminal,0));
    }

    private void step(GlyphNode terminal,int i) {
        if (i==TYPES.length) {
            test.expect(true,"Glyph / all six faces discover each device and hide the Runic Terminal");
            terminal.powerOff(world);
            return;
        }
        var pair=TYPES[i].split(" ");
        for (var face:Direction.ALL) test.place(x+face.dx,y+face.dy,z+face.dz,"Glyph_"+pair[0],Direction.UP);
        test.later(2,()->{
            terminal.event("probe",pair[1]);
            String expected="checked "+(i+1)+".";
            test.when(()->terminal.screen().contains(expected) || terminal.status().equals("Ready"),75,()->{
                if (!terminal.screen().contains(expected)) {
                    test.expect(false,"Glyph / peripheral faces on "+pair[0]+" / "+terminal.screen().replaceAll("\\s+"," "));
                    terminal.powerOff(world);
                    return;
                }
                step(terminal,i+1);
            });
        });
    }

    private void lights() {
        test.place(x+5,y,z,"Glyph_Rover",Direction.UP);
        var rover=GlyphNode.at(world,x+5,y,z);
        rover.inventory().setItemStackForSlot((short)0,new ItemStack("Glyph_Radio"));
        rover.inventory().setItemStackForSlot((short)1,new ItemStack("Glyph_Rift_Radio"));
        rover.save(world,"startup.lua","""
            assert(turtle.equipLeft() and turtle.select(2) and turtle.equipRight())
            local a,b=peripheral.wrap("left"),peripheral.wrap("right")
            local function check(i) print("stage "..i) os.pullEvent("proceed") end
            assert(not a.isOpen(1) and not b.isOpen(2))
            check(0)
            a.open(1) a.open(9) a.close(9)
            check(1)
            b.open(2)
            check(2)
            a.closeAll()
            check(3)
            b.close(2)
            check(4)
            a.open(3)
            check(5)
            assert(turtle.select(1) and turtle.unequipLeft() and turtle.equipLeft())
            assert(not peripheral.wrap("left").isOpen(3))
            check(6)
            """);
        rover.boot(world,null);
        confirm(rover,0);
    }

    private void confirm(GlyphNode rover,int i) {
        int frame=7*256+63+32*LIGHTS[i];
        var frames=BlockFrames.of(world);
        test.when(()->rover.screen().contains("stage "+i) && frames.frame(x+5,y,z)==frame ||
                rover.status().equals("Ready"),130,()->{
            if (!rover.screen().contains("stage "+i) || frames.frame(x+5,y,z)!=frame) {
                test.expect(false,"Glyph / modem indicator stage "+i+" wanted "+frame+" got "+
                    frames.frame(x+5,y,z)+" / "+rover.screen().replaceAll("\\s+"," "));
                rover.powerOff(world);
                return;
            }
            rover.event("proceed");
            if (i+1<LIGHTS.length) confirm(rover,i+1);
            else {
                test.expect(true,"Glyph / independent Radio and Rift Radio lamps follow channels and reset on refit");
                rover.powerOff(world);
            }
        });
    }
}
