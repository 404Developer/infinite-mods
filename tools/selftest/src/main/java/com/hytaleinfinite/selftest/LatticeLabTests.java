package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.LabUse;
import org.joml.Vector3d;

record LatticeLabTests(SelfTest test,World world,int x,int y,int z,PretendPlayer visitor) {
    private static final String STONE="Rock_Stone";
    private boolean check(boolean ok,String message) { return test.expect(ok,"Lattice lab • "+message); }
    private boolean put(int i,int j,int k,String id) { return Blocks.place(world,x+i,y+j,z+k,id,Direction.UP); }
    private String id(int i,int j,int k) { return Blocks.type(world,x+i,y+j,z+k).getId(); }
    private Device device(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private void open(int i,int k) { visitor.open(Console.open(visitor.ref(),BlockModule.getBlockEntity(world,x+i,y,z+k))); }
    private void hold(String kind) {
        var ref=visitor.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        if (hot.getActiveSlot()<0) hot.setActiveSlot((byte)0,ref,ref.getStore());
        hot.getInventory().setItemStackForSlot((short)hot.getActiveSlot(),new ItemStack("Lattice_Lab_"+kind),false);
    }
    private String hit(int i,int j,int k) {
        var ref=visitor.ref().getReference();
        var aim=new Vector3d(x+i+.5,y+j+.5,z+k+.5).sub(BlockHit.eye(ref.getStore(),ref));
        ref.getStore().getComponent(ref,HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(aim.x,aim.y,aim.z));
        return LabUse.activate(visitor.ref(),false);
    }
    void run(Runnable done) {
        new LatticeCatalogTests(test).run(visitor,false,1f,()->fixtures(done));
    }
    private void fixtures(Runnable done) {
        if (!check(put(0,0,0,"Lattice_Lab_Supply") && put(3,0,0,"Lattice_Lab_Dynamo")
            && put(4,0,0,"Lattice_Energy_Cell") && put(-3,0,0,"Lattice_Lab_Node")
            && put(-4,0,0,"Lattice_Creative_Energy_Cell") && put(0,0,5,"Lattice_Lab_Builder"),
            "place all four fixtures")) { done.run(); return; }
        visitor.stand(x+.5,y,z+2.5);
        test.later(12,()->{
            var actor=visitor.ref().getReference();
            var user=actor.getStore().getComponent(actor,Player.getComponentType());
            var mode=user.getGameMode();
            if (mode!=GameMode.Adventure) Player.setGameMode(actor,GameMode.Adventure,actor.getStore());
            hold("Eraser");
            check(hit(0,0,0).equals("Creative mode required"),"a tool is inert outside Creative");
            var items=ItemLookup.find(world,x,y,z,Direction.SOUTH);
            check(items!=null && items.extract(1,s->true,false)==null && !device(-3,0).online(),
                "a new source cannot generate items and an unattached node cannot route");
            Player.setGameMode(actor,GameMode.Creative,actor.getStore());
            test.later(6,()->stations(()->new LatticeWorkAreaTests(test,world,x,y+66,z,visitor).run(()->{
                Player.setGameMode(actor,mode,actor.getStore());
                test.later(6,done);
            })));
        });
    }
    private void stations(Runnable done) {
        var ref=visitor.ref().getReference();
        var pack=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        pack.clear();
        pack.setItemStackForSlot((short)0,new ItemStack(STONE,6),false);
        hold("Probe");
        var info=hit(0,0,0);
        check(info.contains("Lab_Supply") && LabUse.activate(visitor.ref(),true).contains("Items"),"probe sees a fixture and its native port ("+info+")");
        open(0,0);
        test.later(5,()->visitor.click("Action"));
        test.later(10,()->{
            var items=ItemLookup.find(world,x,y,z,Direction.SOUTH);
            var preview=items.extract(1,s->true,true);
            var first=items.extract(1,s->true,false);
            var second=items.extract(1,s->true,true);
            check(first!=null && first.equals(preview) && !first.equals(second),"preview is stable and collection advances the catalogue");
            visitor.click("Storage",0,false);
        });
        test.later(15,()->{
            var items=ItemLookup.find(world,x,y,z,Direction.SOUTH);
            var first=items.extract(13,s->s.getItemId().equals(STONE),false);
            var second=items.extract(13,s->s.getItemId().equals(STONE),false);
            check(first!=null && first.getQuantity()==13 && first.equals(second) && pack.getItemStack((short)0).getQuantity()==6,
                "sample remains in inventory and the selected type replenishes");
            visitor.dismiss();
        });
        test.later(20,()->open(0,5));
        test.later(25,()->visitor.click("Storage",0,false));
        test.later(30,()->visitor.click("Action"));
        test.later(35,()->{
            check(visitor.text("ActionText").equals("Cancel build"),"arm ten-second countdown with a plain sample");
            visitor.dismiss();
        });
        test.later(40,()->open(3,0));
        test.later(45,()->visitor.type("Amount","220"));
        test.later(50,()->visitor.click("Set"));
        test.later(55,()->visitor.click("Action"));
        test.later(60,visitor::dismiss);
        test.later(65,()->open(-3,0));
        test.later(70,()->visitor.click("Action"));
        test.later(82,()->{
            check(device(-3,0).online() && device(-3,0).channels()==1,"attach one simulated load");
            var battery=EnergyLookup.find(world,x+4,y,z,null);
            check(battery!=null && battery.getAmount()>=220,"dynamo pushes energy into an independent cell");
            visitor.click("Action");
        });
        test.later(95,()->{
            check(!device(-3,0).online(),"detach a node without removing its cable");
            visitor.dismiss();
            test.later(6,()->terrain(done));
        });
    }

    @SuppressWarnings("try")
    private void terrain(Runnable done) {
        put(6,0,2,STONE);
        put(7,0,2,STONE);
        put(6,0,7,STONE);
        visitor.stand(x+6.5,y+4,z+2.5);
        hold("Copier");
        check(hit(6,0,2).startsWith("First corner") && hit(7,0,2).startsWith("Second corner")
            && LabUse.activate(visitor.ref(),true).equals("2 copies per axis"),"select two corners and repeat count");
        visitor.stand(x+6.5,y+4,z+7.5);
        try (var deny=MachinePermissions.register(c->c.world()==world && c.y()==y+2 && c.kind()==MachinePermissions.Kind.PLACE
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            String result=hit(6,0,7);
            check(result.equals("Access denied") && !id(6,1,7).equals(STONE),"a protected last layer prevents the whole paste ("+result+")");
        }
        var result=hit(6,0,7);
        check(result.equals("Changed 16 blocks") && id(9,2,8).equals(STONE),"eight separate copies preserve both blocks ("+result+")");
        hold("Eraser");
        check(hit(6,2,7).equals("Enable terrain first"),"common stone requires an explicit mode change");
        LabUse.activate(visitor.ref(),true);
        result=hit(6,2,7);
        check(result.equals("Changed 17 blocks") && !id(9,2,8).equals(STONE) && id(7,0,2).equals(STONE),
            "erase only the connected patch ("+result+")");
        check(put(16,0,10,STONE),"set a meteor target");
        visitor.stand(x+16.5,y+3,z+2.5);
        hold("Meteor");
        result=hit(16,0,10);
        check(result.startsWith("Changed ") && id(16,5,10).equals("Lattice_Meteor_Core")
            && id(16,9,10).equals("Lattice_Sky_Stone"),"create a surface meteor with a real core ("+result+")");
        check(LabUse.activate(visitor.ref(),true).equals("Crater") && LabUse.activate(visitor.ref(),true).equals("Buried"),
            "choose a crater or buried vault");
        test.when(()->device(0,5).status().startsWith("Changed "),320,()->{
            check(device(0,5).status().equals("Changed 27 blocks") && id(1,3,6).equals(STONE)
                && id(-1,1,4).equals(STONE),"the builder fills the selected volume ("+device(0,5).status()+")");
            new LatticeCompassTests(test,world,x+16,y+5,z+10,visitor).use(done);
        });
    }
}
