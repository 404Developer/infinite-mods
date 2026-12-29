package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** One sight line, a native animal, a solid stop, and the actual machine Use handler. */
record LatticeCannonTests(SelfTest test,World world,int x,int y,int z) {
    private static final String ROUND="Lattice_Matter_Ball", PAINT="Lattice_Paintball_Cyan";
    private static final short SLOT=0;
    private void check(boolean pass,String message) { test.expect(pass,"Lattice cannon • "+message); }
    private Device chest() { return Device.at(world,x,y,z-2); }

    void visit(PretendPlayer p,Runnable done) {
        check(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Weapon_Goblin_Cannon_Fire",-1)>=0,"firing sound resolves");
        test.place(x,y,z-2,"Lattice_Cell_Chest",Direction.UP);
        test.place(x+1,y,z-2,"Lattice_Creative_Energy_Cell",Direction.UP);
        for (int i=0;i<=8;i++) test.place(x+i,y,z,"Rock_Stone",Direction.UP);
        for (int i=1;i<=3;i++) test.place(x+8,y+i,z,"Rock_Bedrock",Direction.UP);
        p.stand(x+.5,y+1,z+.5);
        test.when(()->chest()!=null && chest().online(),120,()->{
            chest().configure(Direction.UP,null,0,0);
            var target=NPCPlugin.get().spawnNPC(world.getEntityStore().getStore(),"Cow",null,
                new Vector3d(x+5.5,y+1.01,z+.5),new Rotation3f());
            check(target!=null && target.first().isValid(),"spawn native target");
            test.later(5,()->{
                var body=target.first();
                shots(p,body);
                test.later(4,()->{
                    long line=effects(p,"Trace"), impacts=effects(p,"Impact");
                    check(line>1 && line<=32 && impacts==1,"one bounded trail to the live hit • "+line+" and "+impacts);
                    if (body.isValid()) body.getStore().removeEntity(body,RemoveReason.REMOVE);
                    pierce(p,done);
                });
            });
        });
    }

    private long effects(PretendPlayer p,String effect) {
        return p.particles().stream().filter(s->s.startsWith("Lattice_Cannon_"+effect+" ")).count();
    }

    private ItemStack load(String round,int energy) {
        var bays=chest().bays();
        bays.setItemStackForSlot(SLOT,ItemEnergy.with(new ItemStack("Lattice_Matter_Cannon"),energy,200000),false);
        int n=chest().port(Direction.DOWN).insert(new ItemStack(round,2),false);
        var full=bays.getItemStack(SLOT);
        bays.clear();
        check(n==2,"load two "+round);
        return full;
    }

    private int rounds(ItemStack tool,String id) {
        chest().bays().setItemStackForSlot(SLOT,tool,false);
        var available=chest().port(Direction.DOWN).extract(8,s->id.equals(s.getItemId()),true);
        chest().bays().clear();
        return ItemStack.isEmpty(available) ? 0 : available.getQuantity();
    }

    private void shots(PretendPlayer p,Ref<EntityStore> body) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var previous=bar.getItemStack(slot);
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var facing=new Rotation3f(head.getRotation());
        var pose=store.getComponent(body,TransformComponent.getComponentType());
        var box=store.getComponent(body,BoundingBox.getComponentType()).getBoundingBox();
        var health=store.getComponent(body,EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
        float before=health.get();
        p.stand(x+.5,y+1,z+.5);
        var aim=new Vector3d(box.min).add(box.max).mul(.5).add(pose.getPosition()).sub(BlockHit.eye(store,actor));
        head.setRotation(Rotation3f.lookAt(aim.x,aim.y,aim.z));
        var load=load(ROUND,3200);
        bar.setItemStackForSlot(slot,load,false);
        var mounts=MountedComponent.getComponentType();
        store.addComponent(actor,mounts,MountedComponent.forEntity(body,1,null,new Vector3f(),MovementControllerType.Passenger));
        int[] attempts={0},wall={0};
        try (var guard=MachinePermissions.register(hit->{
            if (hit.world()!=world) return MachinePermissions.Decision.PASS;
            // Bedrock stops a solid round but can still carry paint. Deny the
            // mark and record whether the paintball reached the wall.
            if (hit.kind()==MachinePermissions.Kind.USE && hit.x()==x+8) {
                wall[0]++;
                return MachinePermissions.Decision.DENY;
            }
            if (hit.kind()!=MachinePermissions.Kind.ATTACK) return MachinePermissions.Decision.PASS;
            attempts[0]++;
            return MachinePermissions.Decision.DENY;
        })) {
            for (var round:new String[]{ROUND,PAINT}) {
                var gun=round.equals(ROUND) ? load : load(round,3200);
                bar.setItemStackForSlot(slot,gun,false);
                Handheld.activate(p.ref(),false);
                check(attempts[0]==0 && bar.getItemStack(slot).equals(gun),"own mount skipped before "+round+" meets bedrock");
            }
            check(wall[0]==1,"paint crosses the mount and reaches the wall");
            store.removeComponent(actor,mounts);
            bar.setItemStackForSlot(slot,load,false);
            attempts[0]=0;
            Handheld.activate(p.ref(),false);
            check(attempts[0]==1 && bar.getItemStack(slot).equals(load),"same animal is on the sight line after dismount");
        } finally {
            if (store.getComponent(actor,mounts)!=null) store.removeComponent(actor,mounts);
            bar.setItemStackForSlot(slot,previous,false);
            head.setRotation(facing);
        }

        // Stand clear of the outlet. A player right behind the mouth of
        // the dispenser would intersect the initial projectile radius.
        p.stand(x+1.5,y+1,z-1.5);
        var supply=new SimpleItemContainer((short)1);
        supply.setItemStackForSlot(SLOT,load,false);
        var out=BlockPos.pack(x+1,y+1,z);
        var center=new Vector3d(x+5.5,y+1.01,z+.5-box.min.z);
        pose.setPosition(new Vector3d(center).add(0,0,.36));
        p.forgetParticles();
        check(DispensedItems.use(world,out,Direction.EAST,supply,SLOT)==DispensedItems.Result.BLOCKED
            && health.get()==before && load.equals(supply.getItemStack(SLOT)),"0.36 outside the body hits the unbreakable backstop");
        pose.setPosition(new Vector3d(center).add(0,0,.24));
        int[] target={-1};
        try (var guard=MachinePermissions.register(hit->{
            if (hit.world()!=world || hit.kind()!=MachinePermissions.Kind.ATTACK) return MachinePermissions.Decision.PASS;
            target[0]=hit.x()-x;
            return MachinePermissions.Decision.DENY;
        })) {
            check(DispensedItems.use(world,out,Direction.EAST,supply,SLOT)==DispensedItems.Result.BLOCKED
                && health.get()==before && load.equals(supply.getItemStack(SLOT)),"a denied grazing hit refunds the shot");
        }
        check(target[0]>=4 && target[0]<=5,"grazing contact checks permission on the animal • "+target[0]);
        check(effects(p,"Trace")==0 && effects(p,"Impact")==0,"denial never emits a paid hit");
        var result=DispensedItems.use(world,out,Direction.EAST,supply,SLOT);
        var after=supply.getItemStack(SLOT);
        check(result==DispensedItems.Result.USED && health.get()==before-10,"0.24 outside the body lands one Matter Ball • "+result);
        check(ItemEnergy.get(after)==1600 && rounds(after,ROUND)==1,"grazing hit costs one round and 1600 E");
    }

    private void pierce(PretendPlayer p,Runnable done) {
        var gold="Ingredient_Bar_Gold";
        var supply=new SimpleItemContainer((short)1);
        var out=BlockPos.pack(x+1,y+1,z);
        var ammo=load(gold,3200);
        supply.setItemStackForSlot(SLOT,ammo,false);
        for (int i:new int[]{3,5}) test.place(x+i,y+1,z,"Rock_Stone",Direction.UP);
        p.forgetParticles();
        try (var guard=MachinePermissions.register(hit->hit.world()==world && hit.kind()==MachinePermissions.Kind.BREAK
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            check(DispensedItems.use(world,out,Direction.EAST,supply,SLOT)==DispensedItems.Result.BLOCKED
                && ammo.equals(supply.getItemStack(SLOT)) && Blocks.type(world,x+3,y+1,z)!=BlockType.EMPTY,
                "blocked first stone costs nothing and stays intact");
        }
        var shot=DispensedItems.use(world,out,Direction.EAST,supply,SLOT);
        var after=supply.getItemStack(SLOT);
        check(shot==DispensedItems.Result.USED && Blocks.type(world,x+3,y+1,z)==BlockType.EMPTY
            && Blocks.type(world,x+5,y+1,z)==BlockType.EMPTY && Blocks.type(world,x+8,y+1,z)!=BlockType.EMPTY,
            "one gold round pierces both stones and stops at bedrock");
        check(rounds(after,gold)==1 && ItemEnergy.get(after)==1600,"two breaks cost a single round and charge");
        test.later(4,()->{
            var points=p.particles().stream().filter(s->s.startsWith("Lattice_Cannon_Trace "))
                .mapToDouble(s->Double.parseDouble(s.split(" ")[1])-x).summaryStatistics();
            check(points.getCount()>=2 && points.getCount()<=32 && points.getMin()>=1 && points.getMin()<2
                && points.getMax()>4 && points.getMax()<=5,"tracer extends through the first break to the second");
            check(effects(p,"Impact")==1 && p.particles().stream().anyMatch(s->s.startsWith("Lattice_Cannon_Impact ")
                && Math.abs(Double.parseDouble(s.split(" ")[1])-x-5)<.01),"only the last paid break flashes");
            for (int i:new int[]{3,5}) test.place(x+i,y+1,z,"air",Direction.UP);
            empty(p,done);
        });
    }

    private void empty(PretendPlayer p,Runnable done) {
        var supply=new SimpleItemContainer((short)1);
        var out=BlockPos.pack(x+2,y+2,z);
        p.forgetParticles();
        var flat=load(ROUND,1599);
        supply.setItemStackForSlot(SLOT,flat,false);
        check(DispensedItems.use(world,out,Direction.UP,supply,SLOT)==DispensedItems.Result.BLOCKED
            && flat.equals(supply.getItemStack(SLOT)),"1599 E cannot launch a shot");
        var paint=load(PAINT,3200);
        supply.setItemStackForSlot(SLOT,paint,false);
        var use=DispensedItems.use(world,out,Direction.UP,supply,SLOT);
        var after=supply.getItemStack(SLOT);
        check(use==DispensedItems.Result.USED && rounds(after,PAINT)==1 && ItemEnergy.get(after)==1600,
            "firing at the clear sky costs one paintball and 1600 E • "+use);
        test.later(4,()->{
            check(effects(p,"Paint")>0 && effects(p,"Paint")<=32 && effects(p,"Impact")==0,
                "a clear miss leaves a short tracer and no false impact");
            test.place(x,y,z-2,"air",Direction.UP);
            test.place(x+1,y,z-2,"air",Direction.UP);
            for(int i=0;i<=8;i++)test.place(x+i,y,z,"air",Direction.UP);
            for(int i=1;i<=3;i++)test.place(x+8,y+i,z,"air",Direction.UP);
            test.later(6,done);
        });
    }
}
