package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.*;
import java.time.Instant;
import java.util.concurrent.ThreadLocalRandom;

/** Field rules shared by the natural clock, growth accelerators, watering and the suit bonus. */
public final class GrowingConditions {
    private GrowingConditions() {}

    public static final class Moisture implements Component<ChunkStore> {
        static ComponentType<ChunkStore,Moisture> type;
        static final BuilderCodec<Moisture> CODEC=BuilderCodec.builder(Moisture.class,Moisture::new)
            .append(new KeyedCodec<>("Level", Codec.INTEGER),(s,v)->s.level=Math.clamp(v,0,7),s->s.level).add().build();
        int level;
        @Override public Moisture clone() { var copy=new Moisture(); copy.level=level; return copy; }
    }

    // At 20 ticks/s, each half-second gives a block 30 draws out of a 16^3 section.
    // Sample the gaps geometrically so the normal (no draw) case costs one random number.
    private static final double LOG_MISS=Math.log1p(-1.0/4096);
    static int samples(World world,int x,int z,int halfSeconds) {
        int draws=30*halfSeconds;
        var random=ThreadLocalRandom.current();
        double first=Math.log1p(-random.nextDouble())/LOG_MISS;
        if(first>=draws) return 0;
        boolean nearby=false;
        for(var player:world.getPlayerRefs()) {
            var p=player.getTransform().getPosition();
            double dx=x+.5-p.x(),dz=z+.5-p.z();
            if(dx*dx+dz*dz<=128*128) { nearby=true; break; }
        }
        if(!nearby) return 0;
        int hits=1;
        for(int i=(int)first+1;i<draws;i++) if(random.nextInt(4096)==0) hits++;
        return hits;
    }

    private static boolean openSky(World world,int x,int y,int z) {
        for(int h=y+1;h<ChunkUtil.HEIGHT;h++) {
            var type=Blocks.type(world,x,h,z);
            if(type!=null && type.getMaterial()==BlockMaterial.Solid) return false;
        }
        return true;
    }

    static boolean raining(World world,int x,int y,int z) {
        var type=WeatherResource.getResourceType();
        if(type==null) return false;
        var weather=world.getEntityStore().getStore().getResource(type);
        if(weather==null) return false;
        int index=weather.getForcedWeatherIndex();
        if(index==0) {
            var ref=Blocks.sectionRef(world,x,y,z);
            if(ref==null) return false;
            var env=world.getChunkStore().getStore().getComponent(ref, EnvironmentSection.getComponentType());
            if(env==null) return false;
            int mask=ChunkUtil.SIZE_MASK;
            index=weather.getEffectiveWeatherIndex(env.get(x&mask,y&mask,z&mask));
        }
        var asset=index==0?null:Weather.getAssetMap().getAsset(index);
        var precipitation=asset==null?null:asset.getParticle();
        return precipitation!=null && precipitation.systemId!=null &&
            (precipitation.systemId.equals("Rain") || precipitation.systemId.startsWith("Rain_")) && openSky(world,x,y,z);
    }

    public static boolean irrigated(World world,int x,int y,int z) {
        for(int dx=-4;dx<=4;dx++) for(int dz=-4;dz<=4;dz++) {
            for(int dy=0;dy<2 && y+dy<ChunkUtil.HEIGHT;dy++)
                if(Fluids.isWater(Fluids.fluid(world,x+dx,y+dy,z+dz))) return true;
        }
        return raining(world,x,y,z);
    }

    public static int moisture(World world,int x,int y,int z) {
        var bucket=BlockEntities.get(Moisture.type,world,x,y,z);
        return bucket==null?0:bucket.level;
    }

    public static void soilTick(World world,int x,int y,int z) {
        var type=Blocks.withoutState(Blocks.type(world,x,y,z));
        if(type==null || !Fields.infused(type.getId())) return;
        var bed=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x,y,z);
        var ref=BlockModule.getBlockEntity(world,x,y,z);
        if(bed==null || ref==null || !ref.isValid()) return;
        // Older planted worlds have the native component only.
        var bucket=ref.getStore().ensureAndGetComponent(ref,Moisture.type);
        int next=irrigated(world,x,y,z)?7:Math.max(0,bucket.level-1);
        if(next==bucket.level && (next==0 || bed.hasExternalWater())) return;
        bucket.level=next;
        bed.setExternalWater(next>0);
        BlockEntities.markChanged(world,x,y,z);
    }

    static boolean wet(TilledSoilBlock bed,Instant now) {
        return bed!=null && (bed.hasExternalWater() || bed.getWateredUntil()!=null && bed.getWateredUntil().isAfter(now));
    }

    public static int growthDenominator(World world,int x,int y,int z) {
        var crop=Blocks.withoutState(Blocks.type(world,x,y,z));
        var now=world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        int quarters=4;
        boolean row=false,column=false,diagonal=false;
        for(int dx=-1;dx<=1;dx++) for(int dz=-1;dz<=1;dz++) {
            var bed=BlockEntities.get(TilledSoilBlock.getComponentType(),world,x+dx,y-1,z+dz);
            boolean center=dx==0 && dz==0;
            if(bed!=null || center || WateringCan.bed(Blocks.type(world,x+dx,y-1,z+dz))) {
                // The native flag can be recomputed between a field update and a machine pulse.
                boolean hydrated=wet(bed,now) || (bed!=null && moisture(world,x+dx,y-1,z+dz)>0);
                quarters+=(hydrated?3:1)*(center?4:1);
            }
            if(center || crop==null || Blocks.withoutState(Blocks.type(world,x+dx,y,z+dz))!=crop) continue;
            if(dx==0) row=true;
            else if(dz==0) column=true;
            else diagonal=true;
        }
        return 1+(diagonal || row && column?200:100)/quarters;
    }

    public static boolean lit(double sky,double sun,double lamp) {
        return lamp>=9 || sky*sun>=9;
    }

    public static boolean lit(World world,int x,int y,int z) {
        var section=Blocks.section(world,x,y,z);
        if(section==null) return false;
        var light=section.hasGlobalLight()?section.getGlobalLight():section.hasLocalLight()?section.getLocalLight():null;
        int mask=ChunkUtil.SIZE_MASK;
        double sun=world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getSunlightFactor();
        if(light==null) return lit(15,sun,0) && openSky(world,x,y,z);
        return lit(light.getSkyLight(x&mask,y&mask,z&mask),sun,light.getBlockLightIntensity(x&mask,y&mask,z&mask));
    }
}
