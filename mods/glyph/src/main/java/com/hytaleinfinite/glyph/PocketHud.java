package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import javax.annotation.Nonnull;

/** Mirror the selected Pocket privately while the player walks. This layer never takes input. */
final class PocketHud extends CustomUIHud {
    private static final String KEY="Infinite_Glyph_Pocket";
    private final GlyphNode device;
    private TerminalCells cells;
    private final TerminalViewport viewport=new TerminalViewport();
    private String caption="",screen="",ink="",paper="",palette="";
    private String[] colours;
    private int cursor=-1,cursorInk;

    private PocketHud(PlayerRef viewer,GlyphNode device) {
        super(viewer,KEY);
        this.device=device;
    }

    static void refresh(World world,PlayerRef viewer,GlyphNode selected) {
        var ref=viewer.getReference();
        if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=world) return;
        var player=ref.getStore().getComponent(ref,Player.getComponentType());
        if (player==null) return;
        var manager=player.getHudManager();
        var previous=manager.getCustomHud(KEY);
        if (player.getPageManager().getCustomPage()!=null) selected=null;
        if (previous instanceof PocketHud hud) {
            if (hud.device==selected) {
                hud.render(DisplayWall.cursor(world,selected));
                return;
            }
            manager.removeCustomHud(viewer,KEY);
        }
        if (selected!=null && (previous==null || previous instanceof PocketHud))
            manager.addCustomHud(viewer,new PocketHud(viewer,selected));
    }

    @Override protected void build(@Nonnull UICommandBuilder ui) {
        ui.append("Hud/Infinite/Glyph_Pocket.ui");
        cells=new TerminalCells();
        var panel=new Panel(ui);
        panel.background("#Case",device.gilded()?"#db8834":"#a4897c");
        panel.background("#Rim",device.gilded()?"#ffdb78":"#f0d5be");
        paint(panel,DisplayWall.cursor(device.holder.world,device),true);
    }

    private void render(int caret) {
        if (screen.equals(device.screen) && ink.equals(device.ink) && paper.equals(device.paper)
                && palette.equals(device.palette) && cursor==caret && cursorInk==device.cursorInk
                && caption.equals(device.drive.label)) return;
        var ui=new UICommandBuilder();
        paint(new Panel(ui),caret,false);
        if (ui.getCommands().length>0) update(false,ui);
    }

    private void paint(Panel panel,int caret,boolean first) {
        if (first || !caption.equals(device.drive.label)) {
            caption=device.drive.label;
            panel.ui.set("#Caption.Text",caption.isBlank()?"POCKET  /  "+device.id():caption);
        }
        if (first || !palette.equals(device.palette)) {
            palette=device.palette;
            colours=GlyphPalette.colours(device);
        }
        screen=device.screen;
        ink=device.ink;
        paper=device.paper;
        cursor=caret;
        cursorInk=device.cursorInk;
        var image=viewport.project(device,DisplayUpdates.Screen.of(device));
        cells.render(panel,device,image,colours,device.lines(image.text(),image.ink()),cursor<0?-1:image.cursor());
    }

    private record Panel(UICommandBuilder ui) implements TerminalCells.Panel {
        @Override public void visible(String id,boolean show) { ui.set(id+".Visible",show); }
        @Override public void background(String id,String colour) {
            ui.setObject(id+".Background",new PatchStyle().setColor(Value.of(colour)));
        }
        @Override public void patch(String id,String key,PatchStyle style) {
            ui.setObject(id+".Background",style);
        }
        @Override public void letter(String id,String text,String colour) {
            ui.set(id+".TextSpans",Message.raw(text).color(colour));
        }
    }
}
