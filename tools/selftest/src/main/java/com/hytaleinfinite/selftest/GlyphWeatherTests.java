package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.glyph.RadioRange;

/** Give adjacent antenna sites two different weather reports for a single world step. */
record GlyphWeatherTests(SelfTest test,World world,int x,int y,int z) {
    void run() {
        var ref=Blocks.sectionRef(world,x,y,z);
        var section=ref==null?null:world.getChunkStore().getStore().getComponent(ref,EnvironmentSection.getComponentType());
        if (!test.expect(section!=null && ref==Blocks.sectionRef(world,x+1,y,z),
            "Glyph / adjacent antennas in one environment section")) return;
        var weather=world.getEntityStore().getStore().getResource(WeatherResource.getResourceType());
        int forced=weather.getForcedWeatherIndex();
        var map=Weather.getAssetMap();
        String before=forced==0?null:map.getAsset(forced).getId();
        var reports=weather.getEnvironmentWeather();
        int mask=ChunkUtil.SIZE_MASK;
        int ax=x&mask,ay=y&mask,az=z&mask;
        int a=section.get(ax,ay,az),b=section.get(ax+1,ay,az);
        int other=a==b?(a==1?2:1):b;
        boolean hadA=reports.containsKey(a),hadB=reports.containsKey(other);
        int prevA=reports.get(a),prevB=reports.get(other);
        var range=new RadioRange(64,64,16,16);
        long left=BlockPos.pack(x,y,z),right=BlockPos.pack(x+1,y,z);
        try {
            weather.setForcedWeather(null);
            section.set(ax+1,ay,az,other);
            reports.put(a,map.getIndex("Zone1_Storm"));
            reports.put(other,map.getIndex("Zone1_Rain"));
            test.expect(range.range(world,left)==16 && range.range(world,right)==64,
                "Glyph / local storm and ordinary rain use different antenna ranges");
            reports.put(a,map.getIndex("Zone1_Rain"));
            reports.put(other,map.getIndex("Zone1_Storm"));
            test.expect(range.range(world,left)==64 && range.range(world,right)==16,
                "Glyph / moving storm front changes both antenna readings");
            weather.setForcedWeather("Zone1_Rain");
            test.expect(range.range(world,left)==64 && range.range(world,right)==64,
                "Glyph / forced weather overrides both local reports");
            weather.setForcedWeather(null);
            reports.remove(other);
            test.expect(range.range(world,right)==64,
                "Glyph / missing local weather report keeps ordinary range");
        } finally {
            if (hadA) reports.put(a,prevA); else reports.remove(a);
            if (hadB) reports.put(other,prevB); else reports.remove(other);
            section.set(ax+1,ay,az,b);
            weather.setForcedWeather(before);
        }
    }
}
