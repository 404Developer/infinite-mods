package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.ExplosionConfig;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.entity.Creatures;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

final class PulseCharge {
    private PulseCharge() {}
    private static final int FUSE=4*5;

    private static boolean permitted(Device d,UUID owner) {
        var w=d.grid.world;
        int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
        var target=Blocks.type(w,x,y,z);
        var rules=w.getGameplayConfig().getWorldConfig();
        return target!=null && rules.isBlockGatheringAllowed() && rules.isBlockBreakingAllowed(target)
            && MachinePermissions.check(new MachinePermissions.Contact(w,owner,x,y,z,Direction.UP,
                MachinePermissions.Kind.BREAK,"Lattice_Pulse_Charge",target,ItemStack.EMPTY,""))!=MachinePermissions.Decision.DENY
            && Device.at(w,x,y,z)==d;
    }

    static boolean prime(Device d,UUID owner) {
        return prime(d,owner,FUSE);
    }

    private static boolean prime(Device d,UUID owner,int steps) {
        if (d.grid==null || !d.charge() || d.progress!=0 || !permitted(d,owner)) return false;
        return arm(d,owner,steps);
    }

    /** A new component exists before its first grid rebuild. Persist the fuse on it immediately. */
    private static boolean arm(Device d,UUID owner,int steps) {
        d.progress=steps;
        d.address=owner==null ? "" : owner.toString();
        d.status="Armed";
        d.changed();
        return true;
    }

    static boolean dispense(World w,PoweredTools.Use use) {
        long pos=use.dest();
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var p=new Vector3i(x,y,z);
        var id=use.original().getItemId();
        var target=BlockType.getAssetMap().getAsset(id);
        var rules=w.getGameplayConfig().getWorldConfig();
        if (y<=0 || target==null || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(target)
                || !BlockMotion.clear(w,pos) || BlockMotion.partOfLoad(w,pos) || KineticPlacement.isInWheel(w,p)
                || Fluids.fluid(w,x,y,z)!=null || Blocks.type(w,x,y,z)!=BlockType.EMPTY
                || !PoweredTools.allowed(w,use,p,use.front(),MachinePermissions.Kind.PLACE,id)
                || MachinePermissions.check(new MachinePermissions.Contact(w,null,x,y,z,Direction.UP,
                    MachinePermissions.Kind.BREAK,id,target,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY
                || !use.valid() || !use.bar().removeItemStackFromSlot(use.slot(),1).succeeded()) return false;
        if (BlockMotion.clear(w,pos) && Blocks.place(w,x,y,z,id,RotationTuple.NONE)) {
            var d=Device.at(w,x,y,z);
            if (d!=null && d.charge()) return arm(d,null,FUSE);
            // Retain payment if the world holds the placed item and refuses rollback.
            if (!PrismGrowth.replace(w,x,y,z,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX)) return true;
        }
        use.bar().setItemStackForSlot(use.slot(),use.original(),false);
        return false;
    }

    static void tick(Device d) {
        var w=d.grid.world;
        int x=BlockPos.x(d.pos), y=BlockPos.y(d.pos), z=BlockPos.z(d.pos);
        boolean struck="Struck".equals(Blocks.state(w,x,y,z));
        var fluid=Fluids.fluid(w,x,y,z);
        if (d.progress==0) {
            if (struck) prime(d,null,shortFuse());
            else if (Machines.signal(w,d.pos)) prime(d,d.builder);
            else if (fluid!=null && "Fire".equals(fluid.getId())) prime(d,null);
        } else {
            if (struck) d.progress=Math.min(d.progress,shortFuse());
            if (Fluids.isWater(fluid)) d.progress=0;
            else d.progress--;
            d.changed();
            if (d.progress==0) {
                w.execute(()->burst(d,w));
                return;
            }
        }
        Blocks.setState(w,x,y,z,d.progress==0 ? Blocks.DEFAULT_STATE : d.progress%2==0 ? "Armed" : "Fuse");
    }

    private static int shortFuse() {
        return java.util.concurrent.ThreadLocalRandom.current().nextInt(1,4);
    }

    private static void burst(Device d,World w) {
        if (d.grid==null || d.grid.world!=w || d.progress!=0) return;
        int x=BlockPos.x(d.pos), y=BlockPos.y(d.pos), z=BlockPos.z(d.pos);
        UUID owner;
        try { owner=d.address.isEmpty() ? null : UUID.fromString(d.address); }
        catch (IllegalArgumentException invalid) { return; }
        d.status="";
        if (!permitted(d,owner)) return;
        if (Fluids.isWater(Fluids.fluid(w,x,y,z))) {
            // The item is staged on the world thread. Roll it back if the block cannot be removed.
            var item=DroppedItems.spawn(w,new Vector3d(x+.5,y+.5,z+.5),new Vector3d(),new ItemStack("Lattice_Pulse_Charge"));
            if (item!=null && !PrismGrowth.replace(w,x,y,z,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX) && item.isValid())
                item.getStore().removeEntity(item,RemoveReason.REMOVE);
            return;
        }
        // The native radius effect cannot consult per-block claim rules. Protect the
        // terrain whenever a claims provider is installed, even with damage enabled.
        boolean terrain=LatticeSettings.chargeDamage() && !MachinePermissions.registered();
        var visual=ExplosionConfig.CODEC.decode(BsonDocument.parse("""
            {
              "SoundEventId":"SFX_Explosion_Boomshroom", "Particles":[{"SystemId":"Explosion_Barrel"}],
              "DamageBlocks":%s, "BlockDamageRadius":2, "BlockDropChance":1.0,
              "DamageEntities":false, "DetonateExplosiveBlocks":%s,
              "ItemTool":{"Specs":[{"GatherType":"Benches","Power":2.5},{"GatherType":"Soils","Power":2.5},
                  {"GatherType":"Woods","Power":2.5},{"GatherType":"Branches","Power":2.5},
                  {"GatherType":"Cloths","Power":2.5},{"GatherType":"SoftBlocks","Power":2.5},
                  {"GatherType":"Rocks","Power":2.5}]}
            }
            """.formatted(terrain,terrain)),new ExtraInfo());
        if (visual==null || !PrismGrowth.replace(w,x,y,z,BlockType.EMPTY_KEY,RotationTuple.NONE_INDEX)) return;
        // Hytale only forwards its explosion reaction state when block damage is on.
        // Propagate across exposed faces in protected worlds too, checking every charge.
        for (var side:Direction.ALL) {
            for (int i=1;i<=2;i++) {
                int a=x+side.dx*i,b=y+side.dy*i,c=z+side.dz*i;
                if (b<0 || b>=com.hypixel.hytale.math.util.ChunkUtil.HEIGHT) break;
                var target=Blocks.type(w,a,b,c);
                if (target==BlockType.EMPTY) continue;
                if (target!=null) {
                    var neighbour=Device.at(w,a,b,c);
                    if (neighbour!=null && neighbour.charge()) prime(neighbour,owner,shortFuse());
                }
                break;
            }
        }
        var at=new Vector3d(x+.5,y+.5,z+.5);
        var store=w.getEntityStore().getStore();
        hurtNearby(w,at,owner);
        ExplosionUtils.performExplosion(Damage.NULL_SOURCE,at,new Rotation3f(),visual,null,store,w.getChunkStore().getStore());
        entangle(w,at,null);
    }

    // Native explosions have one damage switch for all entities. Respect
    // player-vs-player settings and claims individually for every contact.
    private static void hurtNearby(World w,Vector3d centre,UUID owner) {
        var store=w.getEntityStore().getStore();
        for (var ref:Creatures.touching(w,new Vector3d(centre).sub(2,2,2),new Vector3d(centre).add(2,2,2))) {
            if (!ref.isValid() || !w.getWorldConfig().isPvpEnabled() && store.getComponent(ref,Player.getComponentType())!=null) continue;
            var pose=store.getComponent(ref,TransformComponent.getComponentType());
            if (pose==null || pose.getPosition().distanceSquared(centre)>4) continue;
            var p=pose.getPosition();
            int x=(int)Math.floor(p.x),y=(int)Math.floor(p.y),z=(int)Math.floor(p.z);
            var target=Blocks.type(w,x,y,z);
            if (target==null || MachinePermissions.check(new MachinePermissions.Contact(w,owner,x,y,z,Direction.UP,
                    MachinePermissions.Kind.ATTACK,"Lattice_Pulse_Charge",target,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY) continue;
            Creatures.hurt(w,ref,"Explosion",30);
        }
    }

    static boolean entangle(World world,Vector3d centre,Ref<EntityStore> hit) {
        return ExplosionRecipes.react(world,centre,hit);
    }
}
