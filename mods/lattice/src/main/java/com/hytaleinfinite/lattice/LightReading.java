package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;

/** Separate a block's own lamp, propagated light and time-scaled skylight.
 * The strongest of the three becomes the detector or light tunnel signal.
 * Reading an unloaded section never requests terrain. */
public record LightReading(int source,int spread,int sky) {
    public LightReading {
        source=Math.clamp(source,0,15);
        spread=Math.clamp(spread,0,15);
        sky=Math.clamp(sky,0,15);
    }

    public int level() { return Math.max(source,Math.max(spread,sky)); }

    public static int daylight(int sky,double sun) {
        if (!Double.isFinite(sun)) return 0;
        return (int)Math.round(Math.clamp(sky,0,15)*Math.clamp(sun,0,1));
    }

    static int source(BlockType block) {
        var lamp=block==null ? null : block.getLight();
        return lamp==null ? 0 : Math.max(lamp.red,Math.max(lamp.green,lamp.blue));
    }

    public static LightReading at(World world,int x,int y,int z) {
        if (!world.isInThread()) throw new IllegalStateException("Sample light on the world thread");
        var section=Blocks.section(world,x,y,z);
        if (section==null) return new LightReading(0,0,0);
        var block=Blocks.type(world,x,y,z);
        int own=Math.max(source(block),SurfaceDisplays.light(world,Device.at(world,x,y,z)));
        // A solid cap closes the optical input. The cached light volume can
        // still contain the full sky value of the air it replaced. A glowing
        // cap can illuminate the input with its own light even in that case.
        if (block!=null && block.getOpacity()==Opacity.Solid) return new LightReading(own,0,0);
        var lighting=section.hasGlobalLight() ? section.getGlobalLight()
            : section.hasLocalLight() ? section.getLocalLight() : null;
        if (lighting==null) return new LightReading(own,0,0);
        var clock=world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        int daylight=daylight(lighting.getSkyLight(x&31,y&31,z&31),clock.getSunlightFactor());
        return new LightReading(own,lighting.getBlockLightIntensity(x&31,y&31,z&31),daylight);
    }
}
