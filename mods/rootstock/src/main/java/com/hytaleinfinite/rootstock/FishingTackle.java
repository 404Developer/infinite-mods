package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.builtin.beam.asset.Beam;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3d;

final class FishingTackle {
    private WorldProp cork,fish;
    void clearFish() {
        if(fish!=null) fish.remove();
        fish=null;
    }
    void remove() {
        clearFish();
        if(cork!=null) cork.remove();
        cork=null;
    }
    boolean fish(World w,Vector3d point,double heading,float size) {
        if(fish==null) fish=WorldProp.spawn(w,"River_Darter",point);
        return fish!=null && fish.move(point,new Rotation3f(0,(float)heading,0),size);
    }
    boolean show(World w,Ref<EntityStore> actor,Vector3d eye,Vector3d floatAt,double tilt) {
        if(cork==null) {
            int id=Beam.getAssetMap().getIndexOrDefault("Rootstock_Silk_Line",-1);
            if(id<0) return false;
            cork=WorldProp.tethered(w,"Float",floatAt,new FishingLine.Link(actor,id));
        }
        double bearing=Math.atan2(eye.x-floatAt.x,eye.z-floatAt.z);
        return cork!=null && cork.move(floatAt,new Rotation3f((float)tilt,(float)bearing,0),1);
    }
}
