package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3d;

/** A brief line from the outlet or the player's muzzle to the last contact.
 * One burst per shot, even for a boosted round that traverses several blocks. */
final class CannonTrace {
    private CannonTrace() {}

    static void show(World world,ToolRay hit,boolean paint) {
        var store=world.getEntityStore().getStore();
        var sight=hit.sight();
        var start=new Vector3d(sight.origin());
        var end=new Vector3d(hit.end());
        boolean contact=hit.block()!=null || hit.body()!=null;
        double range=start.distance(end);
        if (!contact && range>32) end.set(start).fma(32,sight.ray());
        if (sight.user()!=null) {
            // Put the first spark ahead of the camera and low on the tool
            // side. Near a wall compress that offset instead of crossing it.
            var side=new Vector3d(sight.ray()).cross(0,1,0);
            if (side.lengthSquared()<1e-6) side.set(1,0,0);
            else side.normalize();
            double scale=Math.min(1,range*.8);
            start.fma(.72*scale,sight.ray()).fma(.26*scale,side).add(0,-.14*scale,0);
        }
        int sound=SoundEvent.getAssetMap().getIndexOrDefault("SFX_Weapon_Goblin_Cannon_Fire",-1);
        if (sound>=0) SoundUtil.playSoundEvent3d(sound,SoundCategory.SFX,start.x,start.y,start.z,
            paint ? .38f : .55f,paint ? 1.65f : 1.24f,store);

        String id=paint ? "Lattice_Cannon_Paint" : "Lattice_Cannon_Trace";
        int count=Math.clamp((int)Math.ceil(start.distance(end)*2),1,32);
        var point=new Vector3d();
        for (int i=0;i<count;i++) {
            double t=(i+.5)/count;
            point.set(start).lerp(end,t);
            ParticleUtil.spawnParticleEffect(id,point,store);
        }
        if (contact) ParticleUtil.spawnParticleEffect("Lattice_Cannon_Impact",end,store);
    }
}
