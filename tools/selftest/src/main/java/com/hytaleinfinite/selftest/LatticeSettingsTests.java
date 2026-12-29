package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.PanelTheme;

record LatticeSettingsTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice settings • "+text); }

    private void open(PretendPlayer player,Runnable next) {
        player.keepUp(true);
        player.stand(x-.5,y+1,z+.5);
        test.later(5,()->{
            player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
            test.later(5,()->{
                check(player.seen().contains("#Options"),"available on the live terminal");
                player.click("Options");
                test.later(6,next);
            });
        });
    }

    private void change(PretendPlayer player,Runnable next,String... buttons) {
        for (int i=0;i<buttons.length;i++) {
            String key=buttons[i];
            test.later(1+i*4,()->player.click(key));
        }
        test.later(4+buttons.length*4,next);
    }

    void save(PretendPlayer player,Runnable done) {
        open(player,()->{
            check(player.text("ThemeText").equals("Light") && player.text("NoticeText").equals("On")
                && player.text("FocusSearchText").equals("Auto-focus off") && player.text("LargeCountsText").equals("Normal counts")
                && player.text("AutoPinText").equals("On") && player.text("RowsText").startsWith("4 rows")
                && player.text("RecallText").equals("On") && player.text("CleanupText").equals("Keep in grid"),"default controls under the selected theme");
            change(player,()->{
                check(player.text("SortText").equals("Count -") && player.text("TrafficText").contains("Craftable")
                    && player.text("ActionText").contains("Half stack") && player.slots("Index").size()==18,
                    "save and return to 18 stock slots with new defaults");
                player.type("Search","fibre");
                test.later(5,()->{
                    player.dismiss();
                    test.later(4,()->{
                        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z)));
                        test.later(5,()->{
                            check(player.text("Search").equals("fibre") && player.text("Search.AutoFocus").equals("true"),"reopen during same connection remembers the query");
                            player.dismiss();
                            test.later(4,done);
                        });
                    });
                });
            },"AutoPin","Notice","Cleanup","Half","FocusSearch","LargeCounts","BackRows","BackRows","Sort","View","Save");
        });
    }

    void restore(PretendPlayer player,Runnable done) {
        open(player,()->{
            check(player.text("ThemeText").equals("Light") && player.text("NoticeText").equals("Off")
                && player.text("FocusSearchText").equals("Auto-focus on") && player.text("LargeCountsText").equals("Large counts")
                && player.text("AutoPinText").equals("Off") && player.text("RowsText").startsWith("2 rows")
                && player.text("CleanupText").equals("Return to network") && player.text("ViewText").equals("Craftable")
                && player.text("RecallText").equals("On") && player.text("HalfText").equals("Half stack")
                && player.text("SortText").equals("Count -"),"personal preferences saved across restart");
            change(player,()->{
                check(player.text("Search.AutoFocus").isEmpty() && player.text("Search").isEmpty() && player.text("TrafficText").contains("Both")
                    && player.text("SortText").equals("Name +") && player.text("ActionText").contains("One")
                    && PanelTheme.of(player.ref().getUuid())==PanelTheme.LIGHT,
                    "restore stock settings, preserve the personal light layout, forget previous connection search");
                player.dismiss();
                test.later(5,done);
            },"Defaults","Theme","Save");
        });
    }
}
