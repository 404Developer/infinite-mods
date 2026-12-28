package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import java.util.UUID;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** One real item is the source of truth. The stand never owns a second persistent drive. */
final class ScriptStand {
    final GlyphNode stand;
    private ItemStack current;
    private GlyphNode pocket;
    private String surface="";
    private int pulse;

    ScriptStand(GlyphNode stand) { this.stand=stand; }

    boolean present(World world,GlyphNode candidate) {
        return candidate!=null && pocket==candidate && current==stand.inventory().getItemStack((short)0)
            && GlyphNode.at(world,stand.pos)==stand;
    }

    GlyphNode device(World world) { return present(world,pocket)?pocket:null; }

    void close() {
        if (pocket!=null) {
            pocket.stop();
            pocket.savePocket=null;
        }
        pocket=null;
        current=null;
        surface="";
    }

    private void save(World world,GlyphNode child) {
        if (!present(world,child) || child.drive==null) return;
        var updated=child.drive.attach(current).withMetadata(Handheld.WAKE,child.active?child.operator:"");
        var tray=stand.inventory();
        if (!tray.replaceItemStackInSlot((short)0,current,updated).succeeded()) { close(); return; }
        current=tray.getItemStack((short)0);
        stand.changed(world);
    }

    boolean sync(World world,ItemStack stack) {
        if (current!=stack && pocket!=null) close();
        if (ItemStack.isEmpty(stack) || !Handheld.pocket(stack.getItemId())) return false;
        if (pocket==null) {
            current=stack;
            var child=new GlyphNode();
            child.kind=stack.getItemId().substring("Glyph_".length());
            child.drive=stack.getFromMetadataOrNull(Drive.KEY);
            child.pos=stand.pos;
            child.mount=this;
            child.savePocket=()->save(world,child);
            pocket=child;
            var wake=stack.getFromMetadataOrNull(Handheld.WAKE);
            if (wake!=null && !wake.isBlank() && child.drive!=null) {
                UUID owner=null;
                try { owner=UUID.fromString(wake); }
                catch (IllegalArgumentException ignored) { /* Wait for a player to open the Pocket. */ }
                if (owner!=null) child.boot(world,owner);
            }
        }
        String next=(pocket.gilded()?"GildedPocket":"Pocket")+(pocket.active?"Live":"");
        long pos=stand.pos;
        if (!surface.equals(next) && Blocks.setState(world,x(pos),y(pos),z(pos),next)) {
            surface=next;
            stand.animate(world,0);
        }
        return true;
    }

    void tick(World world) {
        if (pulse>0 && --pulse==0) stand.outputs=0;
        if (pocket!=null) pocket.tick(world,stand.pos);
    }

    void turn(World world) {
        pulse=Math.max(2,Math.round(world.getTps()*.10f));
        stand.outputs=0xffffff;
    }

    static SignalReadings.Reading reading(GlyphNode stand) {
        var item=stand.inventory().getItemStack((short)0);
        if (ItemStack.isEmpty(item)) return new SignalReadings.Reading(SignalReadings.Kind.ITEMS,0,1);
        int total=Prints.pages(item).length;
        int page=Math.clamp(stand.openPage,0,Math.max(total-1,0));
        int level=total<=1?15:1+14*page/(total-1);
        return new SignalReadings.Reading(SignalReadings.Kind.ITEMS,page+1,Math.max(1,total),level);
    }

    boolean show(BlockScreen.View view,Prints.Letters letters) {
        view.visible("#OpenPocket",pocket!=null);
        view.text("#FrameHint",pocket==null?"Turn a page to send a signal.":"The device underneath is on the bottom side.");
        if (pocket==null) return false;
        view.visible("#Previous",false);
        view.visible("#Next",false);
        view.text("#State",pocket.status());
        view.text("#BookTitle",pocket.gilded()?"Gilded Pocket Terminal":"Pocket Terminal");
        String label=pocket.drive==null?"":pocket.drive.label;
        String id=pocket.id()<0?"New Pocket":"Computer #"+pocket.id();
        letters.draw(view,"\n"+id+"\n"+label+"\n\nOpen Pocket to use\nthe computer here.\n\nThe slot underneath\nis available as\n\n  bottom\n\nOpen the stand again\nto take the Pocket.","");
        return true;
    }
}
