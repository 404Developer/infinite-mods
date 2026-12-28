package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** A plate owns its support face. Only the optional cable reaches the other five neighbours. */
final class LinkPlate {
    static final String PLATE="Glyph_Link_Plate",CABLE="Glyph_Data_Cable";
    private LinkPlate() {}

    // Chunk callbacks can run while the component store is being edited.
    // Batch both ends of a join for the first safe world pass after the edit.
    private static final java.util.Map<World,java.util.Set<Long>> DIRTY=
        java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    static void changed(World w,long p) {
        var cells=DIRTY.computeIfAbsent(w,ignored->new java.util.HashSet<>());
        cells.add(p);
        for (var side:Direction.ALL) cells.add(offset(p,side));
    }

    static void flush(World w) {
        var cells=DIRTY.remove(w);
        if (cells==null) return;
        for (long pos:cells) {
            var node=GlyphNode.at(w,pos);
            if (node!=null && (node.cable() || node.plate())) refresh(w,node);
        }
    }

    static Direction mount(World w,long p) {
        return Direction.DOWN.toWorld(Blocks.rotation(w,x(p),y(p),z(p)));
    }

    static boolean supported(World w,long p,Direction face) {
        long q=offset(p,face);
        var type=Blocks.type(w,x(q),y(q),z(q));
        if (type==null || Blocks.isClear(type)) return false;
        var d=GlyphNode.at(w,q);
        return d==null || !d.wired();
    }

    static boolean connects(World w,GlyphNode d,Direction face) {
        return d!=null && d.wired() && (!d.plate() || d.fittedCable && face!=mount(w,d.pos));
    }

    static String state(GlyphNode d,int mask) {
        if (d.cable() && mask==0) return Blocks.DEFAULT_STATE;
        return "Join"+mask+(d.tuned()?"Listening":"");
    }

    static void refresh(World w,GlyphNode d) {
        long p=d.pos;
        int mask=0;
        if (d.plate()) {
            Direction dir=mount(w,p);
            long q=offset(p,dir);
            // A missing section is not a broken support.
            if (Blocks.type(w,x(q),y(q),z(q))==null) return;
            if (!supported(w,p,dir)) {
                if (unclip(w,d))
                    DroppedItems.drop(w,x(p)+.5,y(p)+.45,z(p)+.5,new ItemStack(PLATE));
                return;
            }
            if (!d.fittedCable) return;
        }
        var rot=Blocks.rotation(w,x(p),y(p),z(p));
        for (Direction side:Direction.ALL) {
            if (connects(w,d,side) && connects(w,GlyphNode.at(w,offset(p,side)),side.opposite()))
                mask|=1<<side.toLocal(rot).ordinal();
        }
        if (mask!=d.cableMask && Blocks.setState(w,x(p),y(p),z(p),state(d,mask))) d.cableMask=mask;
    }

    static boolean fit(World w,GlyphNode d,boolean cable) {
        long p=d.pos;
        if (!d.plate() || d.fittedCable==cable || GlyphNode.at(w,p)!=d ||
                !Blocks.setState(w,x(p),y(p),z(p),cable?state(d,0):d.tuned()?"Listening":Blocks.DEFAULT_STATE)) return false;
        d.fittedCable=cable;
        d.cableMask=-1;
        changed(w,p);
        d.changed(w);
        d.animate(w,0);
        return true;
    }

    /** Only the plate leaves. ScatterOnBreak must not also give out the retained cable. */
    static boolean unclip(World w,GlyphNode d) {
        long p=d.pos;
        if (d.moving || !d.plate() || GlyphNode.at(w,p)!=d) return false;
        d.moving=true;
        try { return Blocks.place(w,x(p),y(p),z(p),d.fittedCable?CABLE:"air",Direction.UP); }
        finally { d.moving=false; }
    }

    static boolean onCable(World w,GlyphNode d,Direction face) {
        long p=d.pos;
        if (!d.cable() || GlyphNode.at(w,p)!=d || !supported(w,p,face)) return false;
        if (!Blocks.place(w,x(p),y(p),z(p),PLATE,face.opposite())) return false;
        var plate=GlyphNode.at(w,p);
        if (plate!=null && fit(w,plate,true)) return true;
        Blocks.place(w,x(p),y(p),z(p),CABLE,Direction.UP);
        return false;
    }

    /** A Rover can assemble either way round. Prefer the block behind the target, then the floor. */
    static String[] place(World w,Machine m,long p,Direction dir,ItemStack held) {
        if (ItemStack.isEmpty(held)) return null;
        boolean plate=PLATE.equals(held.getItemId());
        if (!plate && !CABLE.equals(held.getItemId())) return null;
        var target=GlyphNode.at(w,p);
        if (!plate && (target==null || !target.plate())) return null;
        if (plate && target!=null && !target.cable()) return null;
        var rules=w.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockPlacementAllowed() || !m.allows(w,p,dir,Kind.PLACE,held,held.getItemId()) ||
                KineticPlacement.isInWheel(w,new org.joml.Vector3i(x(p),y(p),z(p))))
            return Machine.result(false,"Cannot place block here");
        Direction face=dir;
        if (plate) {
            if (!supported(w,p,face)) face=Direction.DOWN;
            if (!supported(w,p,face) || offset(p,face)==m.node.pos || !m.accessible(w,offset(p,face),face))
                return Machine.result(false,"No mounting surface");
            if (target==null && !BlockMotion.openWater(w,p)) return Machine.result(false,"Cannot place block here");
        }
        var bag=m.node.inventory();
        short slot=(short)m.node.selected;
        if (!bag.removeItemStackFromSlot(slot,1).succeeded()) return Machine.result(false,"Item moved");
        boolean success=!plate?fit(w,target,true):target!=null?onCable(w,target,face):
            Blocks.place(w,x(p),y(p),z(p),PLATE,face.opposite());
        if (!success) bag.setItemStackForSlot(slot,held,false);
        m.node.changed(w);
        return success?Machine.result(true):Machine.result(false,"Cannot place block here");
    }
}
