package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.glyph.ComputerDirectory.Entry;
import java.util.concurrent.CompletableFuture;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.BlockPos.*;

final class ComputerVisit {
    private ComputerVisit() {}

    static World source(PlayerRef player) {
        if (player==null || !player.isValid() || player.getWorldUuid()==null)
            throw new IllegalArgumentException("A player in a world is required");
        World w=Universe.get().getWorld(player.getWorldUuid());
        if (w==null) throw new IllegalArgumentException("Player world unavailable");
        return w;
    }

    static boolean permitted(World w,PlayerRef player,long p,String action) {
        if (!player.hasPermission(GlyphCommand.PREFIX+action)) return false;
        if (!MachinePermissions.registered()) return true;
        BlockType block=Blocks.type(w,x(p),y(p),z(p));
        return block!=null && MachinePermissions.check(new MachinePermissions.Contact(w,player.getUuid(),
            x(p),y(p),z(p),Direction.DOWN,MachinePermissions.Kind.USE,"Glyph_"+action,block,ItemStack.EMPTY,""))
            !=MachinePermissions.Decision.DENY;
    }

    private static Vector3d landing(World w,long p,PlayerRef player) {
        for (int r=0;r<=3;r++) for (int h:new int[]{0,1,-1,2,-2}) {
            for (int i=-r;i<=r;i++) for (int j=-r;j<=r;j++) {
                if (Math.max(Math.abs(i),Math.abs(j))!=r) continue;
                int a=x(p)+i,b=y(p)+h,c=z(p)+j;
                if (b<1 || b+1>=com.hypixel.hytale.math.util.ChunkUtil.HEIGHT) continue;
                if (Blocks.type(w,a,b,c)!=BlockType.EMPTY || Blocks.type(w,a,b+1,c)!=BlockType.EMPTY) continue;
                var base=Blocks.type(w,a,b-1,c);
                if (base==null || base==BlockType.EMPTY || base.isTrigger() || base.getDamageToEntities()>0 ||
                        Fluids.fluid(w,a,b,c)!=null || Fluids.fluid(w,a,b+1,c)!=null) continue;
                boolean stable=false;
                for (var box:Blocks.boxes(w,a,b-1,c))
                    if (box.min.x<=.2 && box.max.x>=.8 && box.min.z<=.2 && box.max.z>=.8 && box.max.y==1) stable=true;
                if (!stable || !permitted(w,player,pack(a,b-1,c),"tp")) continue;
                var min=new Vector3d(a+.2,b,c+.2);
                if (!Creatures.touching(w,min,new Vector3d(a+.8,b+2,c+.8)).isEmpty()) continue;
                return new Vector3d(a+.5,b+.001,c+.5);
            }
        }
        throw new IllegalArgumentException("No safe, permitted place to stand near this computer");
    }

    static CompletableFuture<Void> teleport(PlayerRef player,Entry entry) {
        World here=source(player),there=entry.world();
        return ComputerDirectory.in(there,()->{
            GlyphNode node=ComputerDirectory.resolve(entry);
            if (node==null || !permitted(there,player,node.pos,"tp"))
                throw new IllegalArgumentException("Computer unavailable");
            return landing(there,node.pos,player);
        }).thenCompose(point->ComputerDirectory.in(here,()->{
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || !there.isAlive() || !player.hasPermission(GlyphCommand.PREFIX+"tp") ||
                !PassengerMount.available(here,ref)) throw new IllegalArgumentException("Unable to travel now");
            var store=ref.getStore();
            var body=store.getComponent(ref,TransformComponent.getComponentType());
            if (body==null) throw new IllegalArgumentException("Unable to travel now");
            store.putComponent(ref,Teleport.getComponentType(),Teleport.createForPlayer(there,point,body.getRotation()));
            return null;
        }));
    }
}
