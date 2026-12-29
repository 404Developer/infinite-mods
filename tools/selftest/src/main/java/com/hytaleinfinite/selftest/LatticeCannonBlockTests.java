package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Use real machine inventories and inspect native drops after the break callbacks. */
record LatticeCannonBlockTests(SelfTest test,World world,int x,int y,int z) {
    private static final String CHEST="Furniture_Crude_Chest_Large", CASE="Kinetic_Toolbox_Red";
    private static final String DRIVE="Lattice_Drive", BOX="Lattice_Sky_Stone_Chest", CELL="Lattice_Item_Cell_1K";
    private static final String IRON="Ingredient_Bar_Iron", COPPER="Ingredient_Bar_Copper", GOLD="Ingredient_Bar_Gold";
    private static final short SLOT=0;
    private void check(boolean pass,String message) { test.expect(pass,"Lattice cannon cargo • "+message); }
    private Device loader() { return Device.at(world,x,y,z-2); }

    void visit(PretendPlayer p,Runnable done) {
        p.stand(x+.5,y+1,z-2.5);
        test.place(x,y,z-2,"Lattice_Cell_Chest",Direction.UP);
        test.place(x+1,y,z-2,"Lattice_Creative_Energy_Cell",Direction.UP);
        for (int i=0;i<=8;i++) for (int j=-1;j<=4;j++) test.place(x+i,y,z+j,"Rock_Bedrock",Direction.UP);
        test.place(x+2,y+1,z,BOX,Direction.UP);
        test.place(x+4,y+1,z,DRIVE,Direction.UP);
        test.place(x+6,y+1,z,CASE,Direction.UP);
        test.place(x+8,y+1,z,"Rock_Bedrock",Direction.UP);
        test.place(x+4,y+1,z+3,CHEST,Direction.UP);
        test.when(()->loader()!=null && loader().online() && Device.at(world,x+4,y+1,z)!=null,120,()->{
            loader().configure(Direction.UP,null,0,0);
            var cartridge=load(new ItemStack(CELL),new ItemStack("Lattice_Prism",29));
            Device.at(world,x+4,y+1,z).bays().setItemStackForSlot(SLOT,cartridge,false);
            var box=ItemLookup.find(world,x+2,y+1,z,null);
            check(box!=null && box.insert(new ItemStack(IRON,41),false)==41,"fill the Sky Stone Chest");
            var kit=Toolbox.at(world,x+6,y+1,z);
            check(kit!=null && kit.insert(new ItemStack(COPPER,17),false)==17,"fill the Kinetic toolbox");
            var gun=load(ItemEnergy.with(new ItemStack("Lattice_Matter_Cannon"),3200,200000),new ItemStack(GOLD,2));
            handheld(p,gun);
            wide(gun);
            row(gun);
            test.later(10,()->{
                drops(cartridge);
                for(int i:new int[]{2,4,6,8}) test.place(x+i,y+1,z,"air",Direction.UP);
                test.place(x+4,y+1,z+3,"air",Direction.UP);
                for (int i=0;i<=8;i++) for (int j=-1;j<=4;j++) test.place(x+i,y,z+j,"air",Direction.UP);
                test.place(x,y,z-2,"air",Direction.UP);
                test.place(x+1,y,z-2,"air",Direction.UP);
                test.later(6,done);
            });
        });
    }

    private ItemStack load(ItemStack shell,ItemStack item) {
        var slots=loader().bays();
        slots.setItemStackForSlot(SLOT,shell,false);
        check(loader().port(Direction.DOWN).insert(item,false)==item.getQuantity(),"load "+item.getItemId());
        var full=slots.getItemStack(SLOT);
        slots.clear();
        return full;
    }

    private void fire(ItemStack gun,long dest,Direction dir,boolean paid,String stage) {
        var supply=new SimpleItemContainer((short)1);
        supply.setItemStackForSlot(SLOT,gun,false);
        var use=DispensedItems.use(world,dest,dir,supply,SLOT);
        var after=supply.getItemStack(SLOT);
        if (!paid) {
            check(use==DispensedItems.Result.BLOCKED && gun.equals(after),stage+" refunds the unused round");
            return;
        }
        loader().bays().setItemStackForSlot(SLOT,after,false);
        var ammo=loader().port(Direction.DOWN).extract(8,s->GOLD.equals(s.getItemId()),true);
        loader().bays().clear();
        check(use==DispensedItems.Result.USED && ItemEnergy.get(after)==1600 && !ItemStack.isEmpty(ammo)
            && ammo.getQuantity()==1,stage+" spends one round and 1600 E • "+use);
    }

    private void handheld(PretendPlayer p,ItemStack gun) {
        var actor=p.ref().getReference();
        var store=actor.getStore();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        short slot=hot.getActiveSlot();
        var bar=hot.getInventory();
        var held=bar.getItemStack(slot);
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var facing=new Rotation3f(head.getRotation());
        // The growth fixture has a stone wall at eye height on the south side.
        int lane=z-1;
        var first=new Vector3i(x+3,y+2,lane);
        var next=new Vector3i(x+6,y+2,lane);
        boolean clear=true;
        for (int i=0;i<=8;i++) clear&=Blocks.type(world,x+i,y+2,lane)==BlockType.EMPTY;
        check(clear,"the handheld sight line is clear before installing targets");
        p.stand(x+.5,y+1,lane+.5);
        var eye=TargetUtil.getLook(actor,store).getPosition();
        var aim=new Vector3d(next).add(.5,.5,.5).sub(eye);
        head.setRotation(Rotation3f.lookAt(aim.x,aim.y,aim.z));
        test.place(x+8,y+2,lane,"Rock_Bedrock",Direction.UP);
        try {
            // A player listener can veto even when every machine policy passed.
            test.place(first.x,first.y,first.z,"Rock_Stone",Direction.UP);
            bar.setItemStackForSlot(slot,gun,false);
            try (var guard=BreakGuard.protect(world,first)) {
                var result=Handheld.activate(p.ref(),false);
                check(guard.denied()==1 && p.ref().getUuid().equals(guard.actor()) && !result.isEmpty()
                    && gun.equals(bar.getItemStack(slot)) && stone(first),"native player veto keeps stone, round and charge");
            }
            restore(first);
            bar.setItemStackForSlot(slot,gun,false);
            boolean[] revoked={false};
            try (var rule=MachinePermissions.register(hit->hit.world()==world && hit.kind()==MachinePermissions.Kind.BREAK
                    && revoked[0] ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                    var observer=BreakGuard.observe(world,first,()->revoked[0]=true)) {
                var result=Handheld.activate(p.ref(),false);
                check(revoked[0] && !result.isEmpty() && gun.equals(bar.getItemStack(slot)) && stone(first),
                    "a claim change during the event stops the break");
            }
            restore(first);
            bar.setItemStackForSlot(slot,gun,false);
            try (var observer=BreakGuard.observe(world,first,()->{
                test.place(first.x,first.y,first.z,"air",Direction.UP);
                test.place(first.x,first.y,first.z,"Rock_Volcanic",Direction.UP);
            })) {
                var result=Handheld.activate(p.ref(),false);
                check(p.ref().getUuid().equals(observer.actor()) && !result.isEmpty() && gun.equals(bar.getItemStack(slot))
                    && "Rock_Volcanic".equals(Blocks.type(world,first.x,first.y,first.z).getId()),
                    "a replacement block is never hit on the old permission");
            }
            restore(first);
            test.place(next.x,next.y,next.z,"Rock_Stone",Direction.UP);
            bar.setItemStackForSlot(slot,gun,false);
            try (var guard=BreakGuard.protect(world,next)) {
                var result=Handheld.activate(p.ref(),false);
                check(result.isEmpty() && guard.denied()==1 && p.ref().getUuid().equals(guard.actor())
                    && ItemEnergy.get(bar.getItemStack(slot))==1600 && stone(next)
                    && Blocks.type(world,first.x,first.y,first.z)==BlockType.EMPTY,
                    "a veto on the next impact preserves the second stone and charges only once");
            }
        } finally {
            head.setRotation(facing);
            bar.setItemStackForSlot(slot,held,false);
            p.stand(x+.5,y+1,z-2.5);
            for(int i:new int[]{3,6,8}) test.place(x+i,y+2,lane,"air",Direction.UP);
        }
    }

    private boolean stone(Vector3i p) {
        return "Rock_Stone".equals(Blocks.type(world,p.x,p.y,p.z).getId());
    }

    private void restore(Vector3i p) {
        if (stone(p)) return;
        test.place(p.x,p.y,p.z,"air",Direction.UP);
        test.place(p.x,p.y,p.z,"Rock_Stone",Direction.UP);
    }

    private void wide(ItemStack gun) {
        long root=BlockPos.pack(x+4,y+1,z+3);
        long part=Arrays.stream(Blocks.spaces(world,x+4,y+1,z+3))
            .filter(pos->pos!=root && BlockPos.y(pos)==y+1).findFirst().orElse(root);
        var chest=ItemLookup.find(world,x+4,y+1,z+3,null);
        check(part!=root && chest!=null && chest.insert(new ItemStack(IRON,37),false)==37,"fill a two-space native chest");
        for (long blocked:new long[]{root,part}) {
            long aim=blocked==root ? part : root;
            boolean[] seen={false};
            try (var guard=MachinePermissions.register(hit->{
                if (hit.world()!=world || hit.kind()!=MachinePermissions.Kind.BREAK
                        || BlockPos.pack(hit.x(),hit.y(),hit.z())!=blocked) return MachinePermissions.Decision.PASS;
                seen[0]=true;
                return MachinePermissions.Decision.DENY;
            })) {
                fire(gun,BlockPos.offset(aim,Direction.UP),Direction.DOWN,false,"protected half");
            }
            check(seen[0] && Blocks.type(world,x+4,y+1,z+3)!=BlockType.EMPTY,"check the opposite half before removal");
        }
        fire(gun,BlockPos.offset(part,Direction.UP),Direction.DOWN,true,"strike the second half");
        check(Blocks.type(world,x+4,y+1,z+3)==BlockType.EMPTY
            && Blocks.type(world,BlockPos.x(part),y+1,BlockPos.z(part))==BlockType.EMPTY,"both halves come away");
    }

    private void row(ItemStack gun) {
        var out=BlockPos.pack(x+1,y+1,z);
        final String setting="infinite.lattice.cannonBlockDamage";
        var original=System.setProperty(setting,"false");
        try {
            fire(gun,out,Direction.EAST,false,"block damage off");
            check(Blocks.type(world,x+2,y+1,z)!=BlockType.EMPTY,"disabled terrain damage leaves the chest");
        } finally {
            if (original==null) System.clearProperty(setting);
            else System.setProperty(setting,original);
        }
        try (var guard=MachinePermissions.register(hit->hit.world()==world && hit.kind()==MachinePermissions.Kind.BREAK
                && hit.x()==x+4 ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            fire(gun,out,Direction.EAST,true,"pierce the chest up to the protected Drive");
        }
        check(Blocks.type(world,x+2,y+1,z)==BlockType.EMPTY && Device.at(world,x+4,y+1,z)!=null
            && Toolbox.at(world,x+6,y+1,z)!=null,"denied second impact stops the shot");
        fire(gun,out,Direction.EAST,true,"pierce the Drive and toolbox");
        check(Blocks.type(world,x+4,y+1,z)==BlockType.EMPTY && Blocks.type(world,x+6,y+1,z)==BlockType.EMPTY
            && Blocks.type(world,x+8,y+1,z)!=BlockType.EMPTY,"both machines break and bedrock holds");
    }

    private static int count(List<ItemStack> drops,String id) {
        return drops.stream().filter(s->id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void drops(ItemStack cartridge) {
        var drops=new ArrayList<ItemStack>();
        for (var ref:DroppedItems.within(world,new Vector3d(x-1,y-2,z-3),new Vector3d(x+10,y+5,z+7))) {
            if (!ref.isValid()) continue;
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item!=null) drops.add(item.getItemStack());
        }
        // The large Crude Chest's native drop table returns two small chests.
        int small=count(drops,"Furniture_Crude_Chest_Small");
        check(small==2 && count(drops,CHEST)==0 && count(drops,BOX)==1 && count(drops,IRON)==78,
            "two small chests, one Sky Stone Chest and all 78 bars • "+small+", "+count(drops,BOX)+", "+count(drops,IRON));
        check(count(drops,DRIVE)==1 && count(drops,CELL)==1 && drops.contains(cartridge) && count(drops,"Lattice_Prism")==0,
            "one Drive with its exact sealed cartridge and no loose duplicate");
        var tool=drops.stream().filter(s->CASE.equals(s.getItemId())).findFirst().map(Toolbox::packed).orElse(null);
        check(count(drops,CASE)==1 && count(drops,COPPER)==0 && tool!=null
            && tool.contents().equals(List.of(new ItemStack(COPPER,17))),"one intact toolbox • end of block and cargo checks");
    }
}
