package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.lattice.FieldGuide;
import com.hytaleinfinite.lattice.PanelTheme;
import com.hypixel.hytale.server.core.universe.world.World;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

record LatticeThemeTests(SelfTest test) {
    private static final List<String> LAYOUTS=List.of("Pages/Infinite/Lattice_Console.ui",
        "Pages/Infinite/Lattice_Research.ui","Pages/Infinite/Lattice_NetworkTool.ui",
        "Pages/Infinite/Lattice_Guide.ui","Pages/Infinite/Lattice_Settings.ui","Hud/Infinite/Lattice_Compass.ui",
        "Pages/Infinite/Lattice_WorkArea.ui");

    private void check(boolean ok,String what) { test.expect(ok,"Lattice theme • "+what); }

    private void command(PretendPlayer player,String choice,String expected,Runnable next) {
        player.forgetMessages();
        var call=CommandManager.get().handleCommand(player.ref(),"lattice theme"+choice);
        test.when(call::isDone,180,()->{
            check(call.isDone() && !call.isCompletedExceptionally()
                && player.messages().stream().anyMatch(s->s.contains("Theme "+expected+".")),
                "ordinary visitor theme"+choice+" "+player.messages());
            next.run();
        });
    }

    void save(World world,int x,int y,int z,Runnable done) {
        new LatticeCeilingTests(test,world,x,z).run(true,()->join(world,x,y,z,done));
    }

    private void join(World world,int x,int y,int z,Runnable done) {
        var player=new PretendPlayer();
        player.join();
        test.when(player::hasJoined,1200,()->{
            if (!test.expect(player.hasJoined(),"Lattice theme visitor joined")) { done.run(); return; }
            player.keepUp(true);
            test.later(8,()->command(player,"","dark",()->command(player," light","light",()->{
                check(PanelTheme.of(player.ref().getUuid())==PanelTheme.LIGHT
                    && PanelTheme.of(new UUID(0,2))==PanelTheme.DARK,"set one preference only");
                new LatticeMilestoneTests(test,world,x,y,z).save(player,
                    ()->new LatticeSettingsTests(test,world,x,y,z).save(player,
                        ()->new LatticeSurveyCommandTests(test,world,x,y,z,player).cold(false,done)));
            })));
        });
    }

    private String normalized(String layout) throws java.io.IOException {
        var path="/Common/UI/Custom/"+layout;
        try (var in=PanelTheme.class.getResourceAsStream(path)) {
            if (in==null) throw new java.io.IOException(path);
            var body=new String(in.readAllBytes(),StandardCharsets.UTF_8);
            var images=java.util.regex.Pattern.compile("\"(Lattice/[^\"\\n]+\\.png)\"").matcher(body);
            while (images.find()) {
                String asset=path.substring(0,path.lastIndexOf('/')+1)+images.group(1);
                if (PanelTheme.class.getResource(asset)==null) throw new java.io.IOException(asset);
            }
            // Pearl swaps the built-in dark container chrome for light fills. Keep
            // the exact control tree, slot sizes, anchors, icons and bindings in the comparison.
            return body.replaceAll("\\(TexturePath: \"\\.\\./\\.\\./Common/Container(HeaderNoRunes|FullPatch|Patch)\\.png\", [^)]*\\)","#101d28")
                .replace("(TexturePath: \"../../Common/Buttons/Secondary.png\", Border: 12)","#cee3eb")
                .replace("(Default: (Background: #cee3eb), Hovered: (Background: #afe8f1), Pressed: (Background: #94cbd8), Sounds: $C.@ButtonSounds)","$C.@SecondaryButtonStyle")
                .replace("../Memories/SlotDefault.png","Lattice/Slot.png")
                .replaceAll("#[a-fA-F0-9]{6}\\b","#RRGGBB").replace("SlotLight.png","Slot.png").replace("\r","");
        }
    }

    void restore() {
        check(PanelTheme.of(new UUID(0,1))==PanelTheme.LIGHT && PanelTheme.of(new UUID(0,2))==PanelTheme.DARK,
            "independent preferences survive server restart");
        for (var layout:LAYOUTS) {
            try {
                var body=normalized(layout);
                check(!body.isBlank() && body.equals(normalized(PanelTheme.LIGHT.layout(layout))),
                    "shared controls, anchors and available textures "+layout);
            } catch (java.io.IOException failure) { check(false,"packaged layout or texture "+failure); }
        }
    }

    void visit(PretendPlayer player,Runnable done) {
        for (var path:LAYOUTS) {
            boolean delivered=player.layouts.contains(PanelTheme.LIGHT.layout(path));
            check(delivered && !player.layouts.contains(path),"sent light "+path+(delivered ? "" : " received "+player.layouts));
        }
        command(player,"","light",()->command(player," dark","dark",()->{
            var actor=player.ref().getReference();
            var hotbar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            var bar=hotbar.getInventory();
            var slot=hotbar.getActiveSlot();
            var saved=bar.getItemStack(slot);
            bar.setItemStackForSlot(slot,new ItemStack("Lattice_Guide"),false);
            player.open(FieldGuide.open(player.ref(),bar,slot));
            test.later(6,()->{
                check(PanelTheme.of(player.ref().getUuid())==PanelTheme.DARK && player.hasPage()
                    && player.layouts.contains("Pages/Infinite/Lattice_Guide.ui")
                    && player.text("Identifier").equals("Lattice_Guide"),"reopen the same guide in dark mode");
                player.dismiss();
                if (ItemStack.isEmpty(saved)) bar.removeItemStackFromSlot(slot);
                else bar.setItemStackForSlot(slot,saved,false);
                done.run();
            });
        }));
    }
}
