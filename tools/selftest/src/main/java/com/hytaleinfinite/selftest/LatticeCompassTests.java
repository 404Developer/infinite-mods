package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.lattice.MeteorNeedle;
import com.hytaleinfinite.lattice.Meteorites;

record LatticeCompassTests(SelfTest test,World world,int x,int y,int z,PretendPlayer visitor) {
    private static double step(int fps) {
        var dial=new MeteorNeedle();
        double a=0;
        for (int frame=0;frame<=fps/4;frame++) a=dial.advance((double)frame/fps,0,1.2,0);
        return a;
    }
    private static double advance(MeteorNeedle dial,int start,int count,int hz,double facing,double bearing,double spin) {
        double value=0;
        for (int i=start+1;i<=start+count;i++) value=dial.advance((double)i/hz,facing,bearing,spin);
        return value;
    }
    private static void readings(SelfTest test) {
        var dial=new MeteorNeedle();
        dial.advance(0,0,1,0);
        double high=0;
        for (int i=1;i<=60;i++) high=Math.max(high,dial.advance(i/60.,0,1,0));
        double settled=advance(dial,60,540,60,0,1,0);
        double after=advance(dial,600,600,60,2,1,0);
        test.expect(Math.abs(1.37-high)<.05 && Math.abs(settled-1)<.01 && Math.abs(after+1)<.01,
            "Lattice compass • settle for ten seconds before and after turning two radians");
        dial=new MeteorNeedle();
        dial.advance(0,0,3,0);
        advance(dial,0,600,60,0,3,0);
        boolean shortWay=true;
        for (int i=1;i<=60;i++) shortWay&=Math.abs(dial.advance(10+i/60.,0,-3,0))>2.5;
        test.expect(shortWay,"Lattice compass • remain on the short arc from three to minus three");
        var fast=new MeteorNeedle();
        dial=new MeteorNeedle();
        fast.advance(0,0,2,0);
        dial.advance(0,0,2,0);
        test.expect(Math.abs(advance(fast,0,36,144,0,2,0)-advance(dial,0,15,60,0,2,0))<.01,
            "Lattice compass • quarter second comparison on a two-radian target");
        dial=new MeteorNeedle();
        dial.advance(0,0,0,0);
        advance(dial,0,60,60,0,0,0);
        test.expect(advance(dial,60,6,60,1,0,0)>-.9,"Lattice compass • drag after one tenth of a second");
        dial=new MeteorNeedle();
        dial.advance(0,0,Double.NaN,2);
        advance(dial,0,600,60,0,Double.NaN,2);
        double from=advance(dial,600,6,60,0,Double.NaN,2);
        test.expect(Math.abs(advance(dial,606,6,60,0,Double.NaN,2)-from-.2)<.01,
            "Lattice compass • free spin two radians per second");
        dial=new MeteorNeedle();
        dial.advance(0,0,1,0);
        double paused=advance(dial,0,12,60,0,1,0);
        test.expect(paused==dial.advance(.2,0,1,0) && paused==dial.advance(.1,0,1,0)
            && advance(dial,12,1,60,0,1,0)>paused,"Lattice compass • pause, rewind and resume");
        dial=new MeteorNeedle();
        dial.advance(0,0,1,0);
        paused=advance(dial,0,12,60,0,1,0);
        test.expect(Math.abs(paused-dial.advance(10.2,3,1,0)-3)<.01,"Lattice compass • ten-second gap resets velocity");
        boolean match=true;
        for (int[] v:new int[][]{{1,0,0},{0,1,0},{-3,2,40},{2,-7,135},{-1,-1,-100}}) {
            double yaw=Math.toRadians(v[2]),fx=-Math.sin(yaw),fz=Math.cos(yaw);
            double localX=fx*v[1]-fz*v[0],forward=fx*v[0]+fz*v[1];
            double relative=MeteorNeedle.bearing(v[0],v[1])-MeteorNeedle.bearing(fx,fz);
            match&=Math.abs(Math.sin(.5*(relative-Math.atan2(localX,forward))))<.001;
        }
        test.expect(match,"Lattice compass • all five displacement and facing pairs match the look vector");
    }

    static void movement(SelfTest test) {
        readings(test);
        var dial=new MeteorNeedle();
        double peak=0,last=0;
        for (int n=0;n<=720;n++) {
            last=dial.advance(n/120.,0,1,0);
            peak=Math.max(peak,last);
        }
        test.expect(peak>1.32 && peak<1.42 && Math.abs(1-last)<1e-6,
            "Lattice compass • swing and settle ("+peak+")");
        test.expect(Math.abs(step(24)-step(144))<1e-6 && Math.abs(step(60)-step(144))<1e-6,
            "Lattice compass • same angle at 24, 60 and 144 updates a second");
        double drag=dial.advance(6.1,1,1,0);
        for (int n=1;n<=60;n++) last=dial.advance(6.1+n*.1,1,1,0);
        test.expect(drag>.1 && Math.abs(last)<1e-6,"Lattice compass • the case drags the needle then the bearing wins");
        double spin=dial.advance(12.2,1,Double.NaN,2.5);
        double next=dial.advance(12.4,1,Double.NaN,2.5);
        test.expect(Math.abs(next-spin-.5)<1e-6 && next==dial.advance(12.4,1,0,0)
                && next==dial.advance(11.5,1,0,0) && Math.abs(dial.advance(18,1.25,0,0)+.25-next)<1e-6,
            "Lattice compass • free spin, stopped and backwards clocks, long idle gap");
        dial=new MeteorNeedle();
        boolean shortcut=true;
        for (int n=0;n<=40;n++) shortcut&=Math.abs(dial.advance(n*.02,3.10,-3.10,0))<.2;
        test.expect(shortcut && MeteorNeedle.bearing(0,-1)==0 && MeteorNeedle.bearing(1,0)==Math.PI/2
            && MeteorNeedle.bearing(-1,0)==-Math.PI/2 && Math.abs(MeteorNeedle.bearing(0,1))==Math.PI
            && Double.isNaN(MeteorNeedle.bearing(0,0)),"Lattice compass • cardinal directions and shortest turn across south");
    }
    private void look(double dx,double dz) {
        var actor=visitor.ref().getReference();
        actor.getStore().getComponent(actor,HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(dx,0,dz));
    }
    private void secondary(ItemStack item) {
        var actor=visitor.ref().getReference();
        var type=InteractionType.Secondary;
        var root=RootInteraction.getAssetMap().getAsset(item.getItem().getInteractions().get(type));
        boolean[] started={false};
        actor.getStore().forEachChunk(PlayerRef.getComponentType(),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) if (chunk.getReferenceTo(i).equals(actor)) {
                var manager=chunk.getComponent(i,InteractionModule.get().getInteractionManagerComponent());
                var context=InteractionContext.forInteraction(manager,actor,type,buffer);
                started[0]=root!=null && manager.tryStartChain(actor,buffer,type,context,root);
            }
        });
        test.expect(started[0],"Lattice compass • use the loaded Survey Compass binding");
    }
    private int heldAngle() {
        var actor=visitor.ref().getReference();
        var stats=actor.getStore().getComponent(actor,com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap.getComponentType());
        int key=com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType.getAssetMap().getIndexOrDefault("Lattice_Bearing",-1);
        return key<0 || stats==null || stats.get(key)==null ? -1 : (int)stats.get(key).get();
    }
    private void matchingDial(String phase) {
        int step=heldAngle();
        var tip=visitor.compassMarks.get("#Mark8.Anchor");
        double angle=Math.toRadians(5*step);
        test.expect(step>=0 && step<72 && tip!=null && tip.containsKey("Left") && tip.containsKey("Top")
            && Math.abs(tip.getNumber("Left").intValue()-(42.5+28*Math.sin(angle)))<=.51
            && Math.abs(tip.getNumber("Top").intValue()-(42.5-28*Math.cos(angle)))<=.51,
            "Lattice compass • "+phase+" in-hand needle matches the HUD at step "+step+" "+tip);
    }
    void use(Runnable done) {
        var actor=visitor.ref().getReference();
        var store=actor.getStore();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        short slot=hot.getActiveSlot();
        var held=hot.getInventory().getItemStack(slot);
        var site=Meteorites.nearest(world,x,z-8);
        test.expect(site!=null && site.confirmed() && site.x()==x && site.y()==y && site.z()==z
            && site==Meteorites.nearest(world,x,z-8),"Lattice compass • cache the closest lab core");
        visitor.stand(x+.5,y-2,z-7.5);
        look(0,1);
        hot.getInventory().setItemStackForSlot(slot,new ItemStack("Lattice_Meteorite_Compass"),false);
        test.later(9,()->{
            var labels=visitor.compass;
            test.expect("METEOR CORE".equals(labels.get("Source")) && "8 m   Ahead".equals(labels.get("Range"))
                && labels.getOrDefault("Height","").contains("2 above") && visitor.compassMarks.size()==9,
                "Lattice compass • held HUD reads the nearby core and elevation "+labels);
            look(1,0);
        });
        test.later(22,()->{
            test.expect("8 m   90° right".equals(visitor.compass.get("Range")),"Lattice compass • turn relative to the head "+visitor.compass);
            matchingDial("core to the right");
            visitor.stand(x+.5,y-1,z+.5);
        });
        test.later(30,()->{
            test.expect("On site".equals(visitor.compass.get("Range")),"Lattice compass • spin directly above or below the core");
            matchingDial("spinning on site");
            var old=Meteorites.nearest(world,x,z);
            test.expect(BlockBreaking.shatter(world,x,y,z) && !java.util.Objects.equals(old,Meteorites.nearest(world,x,z)),
                "Lattice compass • mining invalidates even a same-tick cached target");
        });
        test.later(38,()->{
            test.expect(!"On site".equals(visitor.compass.get("Range")),"Lattice compass • the overlay retargets after removal");
            var compass=new ItemStack("Lattice_Survey_Compass");
            hot.getInventory().setItemStackForSlot(slot,compass,false);
            look(1,0);
            secondary(compass);
        });
        test.later(49,()->{
            var labels=visitor.compass;
            test.expect("TRUE NORTH".equals(labels.get("Source")) && "90°   E".equals(labels.get("Range"))
                && ("Y "+(y-1)).equals(labels.get("Height")) && visitor.compassMarks.size()==9,
                "Lattice compass • the plain compass replaces the survey with the player's heading "+labels);
            String position="Position   /   X "+x+"   Y "+(y-1)+"   Z "+z;
            test.expect(visitor.messages().contains(position),"Lattice compass • secondary action reads "+position);
            look(-1,-1);
        });
        test.later(58,()->{
            test.expect("315°   NW".equals(visitor.compass.get("Range")),
                "Lattice compass • west of north wraps through 360 degrees "+visitor.compass);
            matchingDial("survey turned northwest");
            hot.getInventory().setItemStackForSlot(slot,held,false);
        });
        test.later(66,()->{
            var manager=store.getComponent(actor,Player.getComponentType()).getHudManager();
            test.expect(heldAngle()==0,"Lattice compass • reset the hand on holstering");
            test.expect(manager.getCustomHud("Infinite_Lattice_Compass")==null,"Lattice compass • holstering removes the survey layer");
            done.run();
        });
    }
}
