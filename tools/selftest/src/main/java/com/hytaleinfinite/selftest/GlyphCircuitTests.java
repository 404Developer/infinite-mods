package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;

/** Independent parallel rows, with both wire feedback and direct lamp loads. */
record GlyphCircuitTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        for (int n=0;n<6;n++) {
            boolean relay=n>=3;
            int cx=x+n*4;
            switch (n%3) {
                case 0 -> isolation(cx,relay,1);
                case 1 -> isolation(cx,relay,-1);
                default -> feedback(cx,relay);
            }
        }
    }

    private void setup(int cx,boolean relay) {
        for (int i=-2;i<=2;i++) test.place(cx,y-1,z+i,"Rock_Stone",Direction.UP);
        test.place(cx,y,z,relay?"Glyph_Signal_Relay":"Glyph_Terminal",Direction.UP);
        if (relay) test.place(cx-1,y,z,"Glyph_Terminal",Direction.UP);
    }

    private GlyphNode start(int cx,boolean relay,String script) {
        var terminal=GlyphNode.at(world,relay?cx-1:cx,y,z);
        terminal.save(world,"startup.lua",(relay?"local r=assert(peripheral.find('redstone_relay'))":"local r=rs")+"\n"+script);
        terminal.boot(world,null);
        return terminal;
    }

    private boolean lit(int cx,int dz) {
        return "On".equals(Blocks.state(world,cx,y,z+dz));
    }

    private static String report(GlyphNode node) {
        return node.status()+" "+node.screen().replaceAll("\\s+"," ").strip();
    }

    private void isolation(int cx,boolean relay,int sign) {
        setup(cx,relay);
        test.place(cx,y,z-sign,"Signals_Constant",Direction.UP);
        test.place(cx,y,z+sign,"Signals_Lamp",Direction.UP);
        String name=(relay?"Relay":"Terminal")+(sign==1?" forward":" reverse");
        test.later(15,()->{
            var terminal=start(cx,relay,"""
                local input,output="%s","%s"
                assert(r.getInput(input) and r.getAnalogInput(input)==15 and not r.getOutput(output))
                print("isolated")
                os.pullEvent("light")
                r.setOutput(output,true)
                assert(r.getAnalogOutput(output)==15)
                print("powered")
                """.formatted(sign==1?"back":"front",sign==1?"front":"back"));
            test.when(()->terminal.screen().contains("isolated") || terminal.status().equals("Ready"),85,()->{
                test.expect(terminal.screen().contains("isolated") && !lit(cx,sign),
                    "Glyph / "+name+" reads initial input without conducting / "+report(terminal));
                terminal.event("light");
                test.when(()->lit(cx,sign) && terminal.screen().contains("powered"),70,()->{
                    boolean on=lit(cx,sign);
                    test.place(cx,y,z,"air",Direction.UP);
                    test.later(12,()->{
                        test.expect(on && !lit(cx,sign),"Glyph / "+name+" powers lamp until removed / "+on+
                            " then "+Blocks.state(world,cx,y,z+sign));
                        if (relay) terminal.powerOff(world);
                    });
                });
            });
        });
    }

    private void feedback(int cx,boolean relay) {
        setup(cx,relay);
        test.place(cx,y,z+1,"Signals_Wire",Direction.UP);
        test.place(cx,y,z+2,"Signals_Lamp",Direction.UP);
        String name=relay?"Relay":"Terminal";
        test.later(15,()->{
            var terminal=start(cx,relay,"""
                assert(not r.getInput("front"))
                r.setOutput("front",true)
                sleep(.4)
                print("wire",r.getAnalogInput("front"))
                assert(r.getInput("front"))
                print("high")
                os.pullEvent("release")
                r.setOutput("front",false)
                sleep(.4)
                assert(not r.getInput("front"))
                print("low")
                """);
            test.when(()->terminal.screen().contains("high") || terminal.status().equals("Ready"),110,()->{
                boolean on=lit(cx,2);
                terminal.event("release");
                test.when(()->terminal.screen().contains("low") || terminal.status().equals("Ready"),95,()->{
                    test.expect(on && !lit(cx,2) && terminal.screen().contains("high") && terminal.screen().contains("low"),
                        "Glyph / "+name+" reads both edges of its own wire / lamp "+on+" then "+lit(cx,2)+" / "+report(terminal));
                    terminal.powerOff(world);
                });
            });
        });
    }
}
