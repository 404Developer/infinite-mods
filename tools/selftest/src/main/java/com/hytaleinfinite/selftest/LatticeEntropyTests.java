package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.EntropyRecipe;
import com.hytaleinfinite.lattice.Handheld;
import org.bson.BsonDocument;
import org.joml.Vector3d;

record LatticeEntropyTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice entropy • "+msg); }

    private EntropyRecipe matching(String fragment,boolean fluid) {
        String input=fluid ? "'InputFluid':'Water'" : "'InputBlock':'Soil_Dirt'";
        var data=BsonDocument.parse("{'Mode':'HEAT',"+input+",'Match':"+fragment+",'OutputBlock':'Rock_Stone'}");
        var rule=EntropyRecipe.CODEC.decode(data,new ExtraInfo());
        check(EntropyRecipe.CODEC.encode(rule,new ExtraInfo()).equals(data),"match document "+fragment);
        return rule;
    }

    private void properties() {
        var named=matching("{'State':'xyz'}",false);
        var list=matching("{'State':['a','b']}",false);
        var span=matching("{'State':{'min':'a','max':'b'}}",false);
        check(named.valid() && named.matches("xyz",0,0,false) && !named.matches("x",0,0,false)
            && list.valid() && list.matches("a",0,0,false) && list.matches("b",0,0,false) && !list.matches("ab",0,0,false)
            && span.valid() && span.matches("a",0,0,false) && span.matches("ab",0,0,false) && span.matches("b",0,0,false)
            && !span.matches("c",0,0,false),"state string, alternatives and inclusive range preserve their meanings");
        int explained=0;
        for (var value:new String[]{"123","{'a':123}"}) {
            var invalid=matching("{'State':"+value+"}",false);
            try { invalid.matches("xyz",0,0,false); }
            catch (IllegalArgumentException bad) {
                var message=bad.getMessage();
                if (!invalid.valid() && message.contains("State") && message.contains("string")
                    && message.contains("alternatives") && message.contains("min/max")) explained++;
            }
        }
        check(explained==2,"invalid numeric and object predicates identify the field and supported shapes");
    }

    private void codec() {
        properties();
        var one=matching("{'State':'default'}",false);
        var any=matching("{'Rotation':['0','2','11']}",false);
        var between=matching("{'Rotation':{'min':'2','max':'11'}}",false);
        var fluid=matching("{'Level':{'min':'4'},'Source':'false'}",true);
        check(one.valid() && one.matches("default",1,0,false) && !one.matches("other",1,0,false)
            && any.valid() && any.matches("default",11,0,false) && !any.matches("default",7,0,false),
            "exact and alternative states");
        check(between.valid() && between.matches("",2,0,false) && between.matches("",10,0,false)
            && between.matches("",11,0,false) && !between.matches("",1,0,false) && !between.matches("",12,0,false)
            && fluid.valid() && fluid.matches("",0,4,false) && !fluid.matches("",0,5,true)
            && !fluid.matches("",0,3,false),"numeric closed, open and compound ranges");
        int refused=0;
        for (String bad:new String[]{"{'Source':true}","{'Level':4}","{'Level':'0'}","{'Level':[]}",
                "{'Level':{'min':'5','max':'4'}}","{'Level':{'value':'5'}}","{'State':'default'}","{'Unknown':'x'}"})
            if (!matching(bad,true).valid()) refused++;
        check(refused==8,"invalid matches rejected "+refused);
        var data=BsonDocument.parse("{'Mode':'COOL','InputBlock':'Soil_Grass','OutputBlock':'Soil_Dirt'}");
        var rule=EntropyRecipe.CODEC.decode(data,new ExtraInfo());
        check(rule.valid() && rule.cool() && rule.inputBlock().equals("Soil_Grass") && rule.outputBlock().equals("Soil_Dirt")
            && rule.inputFluid()==null && rule.outputFluid()==null && rule.drop()==null,"read a minimal cooling recipe");
        check(EntropyRecipe.CODEC.encode(rule,new ExtraInfo()).equals(data),"omit optional fields on write");
        check(!EntropyRecipe.CODEC.decode(BsonDocument.parse("{'Mode':'HEAT'}"),new ExtraInfo()).valid(),
            "a rule needs a block, fluid or both");
        var both=BsonDocument.parse("{'Mode':'HEAT','InputFluid':'Water','InputBlock':'Rock_Ice',"
            +"'Match':{'State':'default','Level':'4','Source':'false'},'OutputFluid':'Water_NoRegen',"
            +"'KeepProperties':true,'Drops':[{'Item':'Ingredient_Bar_Gold','Quantity':2},{'Item':'Ingredient_Bar_Iron'}]}");
        var compound=EntropyRecipe.CODEC.decode(both,new ExtraInfo());
        check(compound.valid() && compound.matches("default",1,4,false) && !compound.matches("west",1,4,false)
            && !compound.matches("default",1,5,false) && !compound.matches("default",1,4,true)
            && EntropyRecipe.CODEC.encode(compound,new ExtraInfo()).equals(both),"two input layers and two drops survive a round trip");
        for (String tail:new String[]{"'Drops':[{'Item':''}]","'Drops':[{'Item':'Rock_Stone','Quantity':0}]",
                "'Drop':'Rock_Ice','Drops':[{'Item':'Rock_Stone'}]","'Quantity':2"}) {
            var bad=BsonDocument.parse("{'Mode':'COOL','InputBlock':'Rock_Basalt',"+tail+"}");
            check(!EntropyRecipe.CODEC.decode(bad,new ExtraInfo()).valid(),"invalid output refused "+tail);
        }
    }

    private void change(PretendPlayer user,int h,String before,String after,boolean cool) {
        if (!before.equals(Blocks.type(world,x,h,z).getId())) test.place(x,h,z,before,Direction.UP);
        var result=Handheld.activate(user.ref(),cool);
        var current=Blocks.type(world,x,h,z);
        check(result.isEmpty() && current!=null && after.equals(current.getId()),
            before+" to "+after+" ("+result+")");
    }

    void visit(PretendPlayer user,Runnable done) {
        codec();
        // Nearby effect packets use the spatial index from the last tick.
        user.stand(x-3.5,y-1,z+.5);
        test.later(8,()->conversions(user,done));
    }

    private void conversions(PretendPlayer user,Runnable done) {
        var actor=user.ref().getReference();
        var store=actor.getStore();
        var head=store.getComponent(actor,HeadRotation.getComponentType());
        var facing=new Rotation3f(head.getRotation());
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var saved=bar.getItemStack(slot);
        user.stand(x-3.5,y-1,z+.5);
        head.setRotation(Rotation3f.lookAt(1,0,0));
        int h=(int)Math.floor(BlockHit.eye(store,actor).y);
        var tool=ItemEnergy.with(new ItemStack("Lattice_Entropy_Manipulator"),100000,200000);
        bar.setItemStackForSlot(slot,tool,false);
        test.place(x,h,z,"Rock_Stone",Direction.UP);
        try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==x && c.y()==h && c.z()==z
                && c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            check(!Handheld.activate(user.ref(),true).isEmpty() && tool.equals(bar.getItemStack(slot))
                && Blocks.type(world,x,h,z).getId().equals("Rock_Stone"),"denied replacement returns charge");
        }
        var limit=ItemEnergy.with(tool,1600,200000);
        bar.setItemStackForSlot(slot,limit,false);
        check(Handheld.activate(user.ref(),true).contains("1,601") && limit.equals(bar.getItemStack(slot))
            && Blocks.type(world,x,h,z).getId().equals("Rock_Stone"),"exact payment cannot start a transformation");
        if (!"Rock_Stone".equals(Blocks.type(world,x,h,z).getId())) test.place(x,h,z,"Rock_Stone",Direction.UP);
        bar.setItemStackForSlot(slot,ItemEnergy.with(tool,1601,200000),false);
        check(Handheld.activate(user.ref(),true).isEmpty() && ItemEnergy.get(bar.getItemStack(slot))==1
            && "Rock_Stone_Cobble".equals(Blocks.type(world,x,h,z).getId()),"one unit above the minimum payment works");
        bar.setItemStackForSlot(slot,tool,false);
        var sounds=new java.util.concurrent.CopyOnWriteArrayList<Integer>();
        user.forgetParticles();
        user.observePackets(packet->{ if (packet instanceof PlaySoundEvent3D s) sounds.add(s.soundEventIndex); });
        change(user,h,"Rock_Stone","Rock_Stone_Cobble",true);
        change(user,h,"Rock_Stone_Brick_Smooth","Rock_Stone_Brick",true);
        change(user,h,"Rock_Stone_Brick","Rock_Stone_Cobble",true);
        change(user,h,"Rock_Basalt_Cobble","Rock_Basalt",false);
        change(user,h,"Soil_Grass","Soil_Dirt",true);
        change(user,h,"Soil_Grass_Cold","Soil_Dirt_Cold",true);
        change(user,h,"Rootstock_Soulstone_Bricks","Rootstock_Soulstone_Cracked_Bricks",true);
        boolean custom=Boolean.getBoolean("lattice.testEntropyProperties");
        for (String snow:new String[]{"Soil_Snow","Soil_Snow_Half"}) {
            // Aim at the lower quarter so the crosshair intersects both snow shapes.
            double eye=TargetUtil.getLook(actor,store).getPosition().y();
            user.stand(x-3.5,y-1+h+.25-eye,z+.5);
            test.place(x,h,z,snow,Direction.UP);
            String result=Handheld.activate(user.ref(),false);
            var water=Fluids.fluid(world,x,h,z);
            check(result.isEmpty() && Blocks.type(world,x,h,z)==BlockType.EMPTY && Fluids.isWater(water)
                && Fluids.isSource(water)==custom && Fluids.level(world,x,h,z)==(custom ? 9 : 1),
                snow+(custom ? " retains the customised source rule" : " makes level-one flowing water")+" ("+result+")");
            user.stand(x-3.5,y-1,z+.5);
            test.place(x,h,z,"air",Direction.UP);
            Fluids.set(world,x,h,z,null,0);
        }
        test.place(x,h,z,"Rock_Ice",Direction.UP);
        check(Handheld.activate(user.ref(),false).isEmpty() && Blocks.type(world,x,h,z)==BlockType.EMPTY
            && Fluids.isSource(Fluids.fluid(world,x,h,z)) && Fluids.level(world,x,h,z)==9,"ice still makes a water source");
        if (!custom) {
            check(Fluids.set(world,x,h,z,"Lava",4) && Handheld.activate(user.ref(),true).isEmpty()
                && "Rock_Basalt".equals(Blocks.type(world,x,h,z).getId()) && Fluids.fluid(world,x,h,z)==null,
                "cool flowing lava as well as sources");
            test.place(x,h,z,"air",Direction.UP);
        }
        check(Fluids.set(world,x,h,z,"Lava_Source",9) && Handheld.activate(user.ref(),true).isEmpty()
            && "Rock_Basalt".equals(Blocks.type(world,x,h,z).getId()) && Fluids.fluid(world,x,h,z)==null,
            "cool a lava source");
        test.place(x,h,z,"air",Direction.UP);
        check(Fluids.set(world,x,h,z,"Water",4) && Handheld.activate(user.ref(),true).isEmpty()
            && Fluids.fluid(world,x,h,z)==null && Blocks.type(world,x,h,z)==BlockType.EMPTY,"cool flowing water");
        long balance=100000L-(custom ? 12 : 13)*1600;
        check(ItemEnergy.get(bar.getItemStack(slot))==balance,"one payment per conversion, "+ItemEnergy.get(bar.getItemStack(slot))+" E left");
        if (custom) {
            check(Fluids.set(world,x,h,z,"Water",7) && !Handheld.activate(user.ref(),true).isEmpty()
                && Fluids.level(world,x,h,z)==7 && ItemEnergy.get(bar.getItemStack(slot))==balance,
                "no matching level preserves water and charge");
            check(Fluids.set(world,x,h,z,"Water",5) && Handheld.activate(user.ref(),false).isEmpty()
                && Fluids.level(world,x,h,z)==2,"specific water recipe overrides general evaporation");
            check(Handheld.activate(user.ref(),false).isEmpty() && Fluids.fluid(world,x,h,z)==null,
                "general water recipe handles other levels");
            change(user,h,"Soil_Dirt","Rock_Basalt",false);
            check(ItemEnergy.get(bar.getItemStack(slot))==balance-4800,"three custom rule payments");
        }
        test.place(x,h,z,"Rock_Stone",Direction.UP);
        try (var veto=MachinePermissions.register(c->c.world()==world && c.x()==x-1 && c.y()==h && c.z()==z
                && c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            var before=bar.getItemStack(slot);
            check(!Handheld.activate(user.ref(),false).isEmpty() && before.equals(bar.getItemStack(slot))
                && Fluids.fluid(world,x-1,h,z)==null,"veto at the fire position prevents ignition and payment");
        }
        check(Handheld.activate(user.ref(),false).isEmpty() && Fluids.fluid(world,x-1,h,z)!=null
            && Fluids.fluid(world,x-1,h,z).getId().equals("Fire"),"ignite exposed face once");
        Fluids.set(world,x-1,h,z,null,0);
        test.place(x,h,z,"air",Direction.UP);
        head.setRotation(facing);
        if (ItemStack.isEmpty(saved)) bar.removeItemStackFromSlot(slot);
        else bar.setItemStackForSlot(slot,saved,false);
        // Dropped items enter the world's spatial index on its next update.
        test.later(3,()->{
            user.observePackets(null);
            var ids=SoundEvent.getAssetMap();
            int hiss=ids.getIndexOrDefault("SFX_Goblin_Flamethrower_Extinguish",-1);
            int strike=ids.getIndexOrDefault("SFX_Torch_Ignite",-1);
            long puffs=user.particles().stream().filter(s->s.startsWith("Lattice_Steam ")).count();
            int heats=custom ? 7 : 4;
            check(hiss>=0 && java.util.Collections.frequency(sounds,hiss)==heats && puffs==heats,
                "one steam burst and hiss per heated recipe ("+puffs+" bursts, "+java.util.Collections.frequency(sounds,hiss)+" sounds, all packets "+sounds+" / "+user.particles().size()+" effects)");
            check(strike>=0 && java.util.Collections.frequency(sounds,strike)==1,"one ignition sound for the permitted exposed face");
            int snow=drops(h);
            check(snow==1,"single snow drop ("+snow+")");
            fuse(user,h,done);
        });
    }

    private void fuse(PretendPlayer user,int h,Runnable done) {
        test.place(x,h,z,"Lattice_Pulse_Charge",Direction.UP);
        test.when(()->{
            var device=Device.at(world,x,h,z);
            return device!=null && !device.networkStatus().equals("Unassigned");
        },80,()->{
            var actor=user.ref().getReference();
            var store=actor.getStore();
            var head=store.getComponent(actor,HeadRotation.getComponentType());
            var facing=new Rotation3f(head.getRotation());
            var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
            var bar=hot.getInventory();
            short slot=hot.getActiveSlot();
            var saved=bar.getItemStack(slot);
            try {
                user.stand(x-3.5,h-1,z+.5);
                var eye=TargetUtil.getLook(actor,store).getPosition();
                head.setRotation(Rotation3f.lookAt(x+.5-eye.x,h+.28-eye.y,z+.5-eye.z));
                var tool=ItemEnergy.with(new ItemStack("Lattice_Entropy_Manipulator"),1601,200000);
                bar.setItemStackForSlot(slot,tool,false);
                try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==x && c.y()==h && c.z()==z
                        && c.kind()==MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                    check(!Handheld.activate(user.ref(),false).isEmpty() && tool.equals(bar.getItemStack(slot)),
                        "protected fuse stays off and keeps its energy");
                }
                String result=Handheld.activate(user.ref(),false);
                var device=Device.at(world,x,h,z);
                check(result.isEmpty() && device!=null && device.status().equals("Armed") && tool.equals(bar.getItemStack(slot)),
                    "arming a Pulse Charge needs power but does not consume it ("+result+")");
                check(!Handheld.activate(user.ref(),false).isEmpty() && tool.equals(bar.getItemStack(slot)),
                    "an armed fuse is never primed twice");
            } finally {
                test.place(x,h,z,"air",Direction.UP);
                head.setRotation(facing);
                bar.setItemStackForSlot(slot,saved,false);
            }
            done.run();
        });
    }

    private int drops(int h) {
        int snow=0;
        for (var ref:DroppedItems.within(world,new Vector3d(x-1,h-1,z-1),new Vector3d(x+2,h+2,z+2))) {
            var item=ref.getStore().getComponent(ref,ItemComponent.getComponentType());
            if (item!=null && "Soil_Snow_Half".equals(item.getItemStack().getItemId())) snow+=item.getItemStack().getQuantity();
        }
        return snow;
    }
}
