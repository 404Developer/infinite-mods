package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalFittings;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.hytaleinfinite.api.world.Direction.UP;

/** The block under a Note Block picks its voice. Every voice has all twenty-five notes. */
final class NoteVoiceTests {
    private static final String NOTE = "Signals_Note_Block";
    private static final Map<String, String> VOICES = new LinkedHashMap<>();
    static {
        VOICES.put("Signals_Constant", "Keys");
        VOICES.put("Wood_Softwood_Planks", "Bass");
        VOICES.put("Rock_Stone", "Drum");
        VOICES.put("Soil_Clay_Brick", "Drum");
        VOICES.put("Soil_Sand", "Snare");
        VOICES.put("Soil_Gravel", "Snare");
        VOICES.put("Kinetic_Clear_Glass", "Hat");
        VOICES.put("Rock_Gold_Brick", "Bell");
        VOICES.put("Soil_Clay", "Flute");
        VOICES.put("Rock_Ice", "Glass");
        VOICES.put("Rock_Crystal_Blue_Block", "Glass");
        VOICES.put("Cloth_Block_Wool_Red", "Guitar");
        VOICES.put("Deco_Bone_Full", "Xylophone");
        VOICES.put("Metal_Iron", "Vibraphone");
        VOICES.put("Metal_Bronze", "Vibraphone");
        VOICES.put("Metal_Copper", "Trumpet");
        VOICES.put("Metal_Copper_Roof_Flat", "Trumpet");
        VOICES.put("Metal_Orbis_Copper", "Cornet");
        VOICES.put("Ore_Copper_Stone", "Drum");
        VOICES.put("Soil_Ash", "Cowbell");
        VOICES.put("Plant_Crop_Pumpkin_Block", "Drone");
        VOICES.put("Rock_Gem_Emerald", "Bit");
        VOICES.put("Plant_Hay_Bundle", "Banjo");
        VOICES.put("Build_Lightsource_White", "Pling");
        VOICES.put("Soil_Dirt", "Wood");
    }

    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    NoteVoiceTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(20, this::voices);
        return 25;
    }

    private void voices() {
        var voice = SignalFittings.voice(NOTE);
        int i = 0;
        for (var entry : VOICES.entrySet()) {
            String under = entry.getKey(), name = entry.getValue();
            int a = x + 1 + i % 10 * 3, b = z + 2 + i / 10 * 3;
            test.place(a, y, b, under, UP);
            test.place(a, y + 1, b, NOTE, UP);
            var lines = Inspector.inspect(world, a, y + 1, b);
            test.expect(lines.stream().anyMatch(line -> line.startsWith(name + " · F#3 · 1/25")),
                "a Note Block on " + under + " plays " + name + " · " + lines);
            for (int n = 0; n < 25; n++) {
                String sound = voice.sound(n, under, false);
                if (!("SFX_Signals_" + name + "_" + n).equals(sound) || SoundEvent.getAssetMap().getIndexOrDefault(sound, -1) < 0) {
                    test.fail("note " + n + " on " + under + " is " + sound + ", wanted " + name);
                    break;
                }
            }
            i++;
        }
        test.expect(new HashSet<>(VOICES.values()).size() == 19, "eighteen instruments and the wood block");
    }
}
