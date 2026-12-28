package com.hytaleinfinite.glyph;

import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Locale;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** Local propagation at one endpoint. The stronger endpoint sets the link distance. */
public record RadioRange(int ground,int high,int stormGround,int stormHigh) {
    static final RadioRange SERVER=new RadioRange(setting("range",64),setting("highRange",384),
        setting("stormRange",64),setting("stormHighRange",384));

    private static int setting(String key,int fallback) {
        return Math.clamp(Integer.getInteger("infinite.glyph.radio."+key,fallback),0,100000);
    }

    double clear(int altitude) { return at(altitude,ground,high); }

    private static double at(int altitude,int base,int top) {
        return base+Math.max(0,top-base)*Math.clamp((altitude-96.0)/(ChunkUtil.HEIGHT-1-96),0,1);
    }

    public double range(World world,long pos) {
        if ((ground!=stormGround || high!=stormHigh) && storm(world,pos)) return at(y(pos),stormGround,stormHigh);
        return clear(y(pos));
    }

    private static boolean storm(World world,long pos) {
        var type=WeatherResource.getResourceType();
        if (type==null) return false;
        var weather=world.getEntityStore().getStore().getResource(type);
        if (weather==null) return false;
        int index=weather.getForcedWeatherIndex();
        if (index==0) {
            int x=x(pos),y=y(pos),z=z(pos);
            var ref=Blocks.sectionRef(world,x,y,z);
            if (ref==null) return false;
            var areas=world.getChunkStore().getStore().getComponent(ref,EnvironmentSection.getComponentType());
            if (areas==null) return false;
            int mask=ChunkUtil.SIZE_MASK;
            index=weather.getEffectiveWeatherIndex(areas.get(x&mask,y&mask,z&mask));
        }
        var asset=index==0?null:Weather.getAssetMap().getAsset(index);
        return asset!=null && asset.getId().toLowerCase(Locale.ROOT).contains("storm");
    }
}
