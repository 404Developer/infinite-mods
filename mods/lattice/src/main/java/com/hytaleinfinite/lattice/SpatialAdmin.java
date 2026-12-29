package com.hytaleinfinite.lattice;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.joml.Vector3d;
import static com.hytaleinfinite.lattice.LatticeCommand.tell;

/** Recovery operates on live rooms only. A replacement is another key for the
 * same room in this save, never a copy of the contents. */
final class SpatialAdmin extends AbstractCommandCollection {
    SpatialAdmin() {
        super("spatial","Inspect or recover a live spatial room.");
        requirePermission(LatticeCommand.ADMIN);
        addSubCommand(new Action("info","Show the room and last exchange.",true));
        addSubCommand(new Action("tp","Visit a spatial room.",false));
        addSubCommand(new Action("tpback","Return to the last exchange field.",true));
        addSubCommand(new Action("givecell","Issue another key to the same live room.",false));
    }

    private static final class Action extends AbstractAsyncCommand {
        private final String action;
        private final RequiredArg<Integer> id;

        Action(String name,String text,boolean here) {
            super(name,text);
            action=name;
            requirePermission(LatticeCommand.ADMIN);
            if (!here) id=withRequiredArg("room","Room number",ArgTypes.INTEGER);
            else {
                id=null;
                addUsageVariant(new AbstractAsyncCommand(text) {
                    final RequiredArg<Integer> room=withRequiredArg("room","Room number",ArgTypes.INTEGER);
                    { requirePermission(LatticeCommand.ADMIN); }
                    @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
                        return executeRoom(ctx,name,ctx.get(room));
                    }
                });
            }
        }

        @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
            return executeRoom(ctx,action,id==null ? null : ctx.get(id));
        }
    }

    private static CompletableFuture<Void> executeRoom(CommandContext ctx,String action,Integer id) {
        var player=ctx.sender() instanceof PlayerRef p ? p : null;
        var source=player==null || player.getWorldUuid()==null ? null : Universe.get().getWorld(player.getWorldUuid());
        if (source==null && (id==null || !action.equals("info"))) {
            tell(ctx,"Use this in game, or specify a room number with info.");
            return CompletableFuture.completedFuture(null);
        }
        var number=id!=null ? CompletableFuture.completedFuture(id) : CompletableFuture.supplyAsync(()->{
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=source.getEntityStore().getStore()) return 0;
            var body=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
            return body==null ? 0 : SpatialPocket.inside(source,body.getPosition());
        },source);
        return number.thenCompose(n->{
            if (n<=0 || n>1024*1024) return CompletableFuture.completedFuture("Specify a valid room number.");
            return SpatialPocket.lookup(n).thenCompose(address->{
                if (address==null) return CompletableFuture.completedFuture("Unknown room #"+n);
                var room=address.room();
                var origin=room.origin();
                if (action.equals("info")) {
                    var f=room.field();
                    var where="Room #"+n+"   "+room.w()+" × "+room.h()+" × "+room.d()+" at "
                        +f.x()+", "+f.y()+", "+f.z()+(address.busy() ? "   busy" : "");
                    if (origin==null) return CompletableFuture.completedFuture(where+"   No recorded exchange");
                    var home=Universe.get().getWorld(origin.world());
                    return CompletableFuture.completedFuture(where+"   Last exchange in "
                        +(home!=null ? home.getName() : origin.world())+" at "+BlockPos.toString(origin.position())
                        +"   "+Instant.ofEpochMilli(origin.when())+(origin.actor()==null ? "" : " by "+origin.actor()));
                }
                if (address.busy()) return CompletableFuture.completedFuture("Room busy");
                if (action.equals("givecell")) return CompletableFuture.supplyAsync(()->give(source,player,address),source);
                boolean back=action.equals("tpback");
                if (back && origin==null) return CompletableFuture.completedFuture("No recorded exchange");
                var target=Universe.get().getWorld(back ? origin.world() : address.save());
                if (target==null || !target.isAlive()) return CompletableFuture.completedFuture("Destination world offline");
                var f=room.field();
                long base=back ? origin.position() : BlockPos.pack(f.x(),f.y(),f.z());
                return landing(target,base,f,player.getUuid()).thenApplyAsync(point->{
                    if (point==null || !target.isAlive()) return "No clear, permitted landing in this field";
                    var ref=player.getReference();
                    if (ref==null || !ref.isValid() || ref.getStore()!=source.getEntityStore().getStore()
                            || !PassengerMount.available(source,ref) || !player.hasPermission(LatticeCommand.ADMIN))
                        return "Cannot travel now";
                    var body=ref.getStore().getComponent(ref,TransformComponent.getComponentType());
                    if (body==null) return "Cannot travel now";
                    var move=Teleport.createForPlayer(target,point,new Rotation3f(body.getRotation()));
                    ref.getStore().putComponent(ref,Teleport.getComponentType(),move);
                    return (back ? "Returning from room #" : "Visiting room #")+n;
                },source);
            });
        }).thenAccept(result->tell(ctx,result)).exceptionally(error->{ tell(ctx,"Room unavailable"); return null; });
    }

    private static String give(World source,PlayerRef player,SpatialPocket.Address address) {
        var ref=player.getReference();
        if (ref==null || !ref.isValid() || ref.getStore()!=source.getEntityStore().getStore()
                || !player.hasPermission(LatticeCommand.ADMIN)) return "Player unavailable";
        var room=address.room();
        var key=room.recover(address.save());
        var pockets=InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        return ContainerPort.of(pockets).insert(key,false)==1 ? "Issued key to room #"+(room.index()+1) : "Inventory full";
    }

    private static CompletableFuture<Vector3d> landing(World world,long base,SpatialField size,UUID actor) {
        int a=BlockPos.x(base),b=BlockPos.y(base),c=BlockPos.z(base);
        var loads=new ArrayList<CompletableFuture<?>>();
        for (int x=a>>5;x<=(a+size.width()-1)>>5;x++)
            for (int y=(b-1)>>5;y<=(b+size.height()-1)>>5;y++)
                for (int z=c>>5;z<=(c+size.depth()-1)>>5;z++)
                    loads.add(world.getChunkStore().getChunkSectionReferenceAtBlockAsync(
                        x<<5,y<<5,z<<5,GetChunkFlags.SET_TICKING|GetChunkFlags.NO_GENERATE));
        return CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).orTimeout(10,TimeUnit.SECONDS)
            .thenApplyAsync(ok->{
                for (int y=b;y<b+size.height()-1;y++) for (int x=a;x<a+size.width();x++)
                    for (int z=c;z<c+size.depth();z++) {
                        if (Blocks.type(world,x,y,z)!=BlockType.EMPTY || Blocks.type(world,x,y+1,z)!=BlockType.EMPTY) continue;
                        var floor=Blocks.type(world,x,y-1,z);
                        if (floor==null || floor==BlockType.EMPTY || floor.getDamageToEntities()>0 || floor.isTrigger()
                                || Fluids.fluid(world,x,y,z)!=null || Fluids.fluid(world,x,y+1,z)!=null) continue;
                        boolean support=false;
                        for (var box:Blocks.boxes(world,x,y-1,z))
                            if (box.min.x<=.2 && box.max.x>=.8 && box.min.z<=.2 && box.max.z>=.8 && box.max.y==1) support=true;
                        if (!support) continue;
                        var feet=new Vector3d(x+.5,y+.001,z+.5);
                        if (!Creatures.touching(world,new Vector3d(x+.2,y,z+.2),new Vector3d(x+.8,y+2,z+.8)).isEmpty()) continue;
                        try { SpatialPassengers.check(world,feet,actor); }
                        catch (IOException denied) { continue; }
                        return feet;
                    }
                return null;
            },world);
    }
}
