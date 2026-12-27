package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.*;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Temporary ice occupies only the air above a source. The water and its level stay intact. */
public final class Frost extends BlockTracker {
    public static final String ICE="Rootstock_Frosted_Ice";
    static final class Sheet implements Component<ChunkStore> {
        static ComponentType<ChunkStore,Sheet> type;
        static final BuilderCodec<Sheet> CODEC=BuilderCodec.builder(Sheet.class,Sheet::new)
            .append(new KeyedCodec<>("MeltAt",Codec.LONG),(s,v)->s.until=v,s->s.until).add().build();
        long until;
        @Override public Sheet clone() { var s=new Sheet(); s.until=until; return s; }
    }
    Frost() { super(Sheet.type); }

    private static boolean water(World w,int x,int y,int z) {
        var f=Fluids.fluid(w,x,y-1,z);
        return f!=null && "Water_Source".equals(f.getId()) && Blocks.type(w,x,y-1,z)==BlockType.EMPTY;
    }

    public static void walk(World w,UUID owner,int x,int y,int z,int level,boolean dive) {
        if(level<1 || y<1 || y>=319 || !w.isInThread() || !w.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return;
        int radius=dive?1:2+Math.min(level,2);
        for(int dx=-radius;dx<=radius;dx++) for(int dz=-radius;dz<=radius;dz++) {
            if(!dive && dx*dx+dz*dz>radius*radius) continue;
            int a=x+dx,c=z+dz;
            var target=Blocks.type(w,a,y,c);
            if(target==null) continue;
            if(dive) {
                if(ICE.equals(target.getId()) && BlockEntities.get(Sheet.type,w,a,y,c)!=null)
                    Blocks.placeOver(w,a,y,c,"air",Direction.UP);
                continue;
            }
            if(target!=BlockType.EMPTY || !water(w,a,y,c) || Fluids.fluid(w,a,y,c)!=null ||
                    !BlockMotion.clear(w,BlockPos.pack(a,y,c))) continue;
            if(MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(
                    w,owner,a,y,c,Direction.UP,MachinePermissions.Kind.PLACE,"Rootstock_Frost_Walker",target,
                    ItemStack.EMPTY,ICE))==MachinePermissions.Decision.DENY) continue;
            if(!Blocks.placeOver(w,a,y,c,ICE,Direction.UP)) continue;
            var sheet=BlockEntities.get(Sheet.type,w,a,y,c);
            if(sheet!=null) {
                sheet.until=System.currentTimeMillis()+ThreadLocalRandom.current().nextLong(3000,6001);
                BlockEntities.markChanged(w,a,y,c);
            }
        }
    }

    void tick(World w) {
        if(w.getTick()%Math.max(1,w.getTps()/5)!=0) return;
        long now=System.currentTimeMillis();
        for(long pos:positions(w)) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var sheet=BlockEntities.get(Sheet.type,w,x,y,z);
            if(sheet==null) continue;
            if(sheet.until>now && sheet.until<=now+6000 && water(w,x,y,z)) continue;
            var block=Blocks.type(w,x,y,z);
            if(block!=null && ICE.equals(block.getId())) Blocks.placeOver(w,x,y,z,"air",Direction.UP);
        }
    }
}
