package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** Only the controls and a share of the paid steam follow a fitting through a save. */
public abstract class SteamPart implements Component<ChunkStore> {
    private static final KeyedCodec<Integer> STEAM = new KeyedCodec<>("Steam", Codec.INTEGER);
    private static final String SHARE = "This block's share of the boiler reserve in 1/32 mB.";
    int share;

    Boiler boiler = Boiler.DETACHED;
    Boiler.Load load;
    Vessel vessel;

    @Override
    public abstract SteamPart clone();

    public boolean detached() { return share == 0 && boiler == Boiler.DETACHED; }

    abstract String adjust(boolean backwards);

    public static final class Engine extends SteamPart {
        static ComponentType<ChunkStore, Engine> type;
        public static final BuilderCodec<Engine> CODEC = BuilderCodec.builder(Engine.class, Engine::new)
            .documentation("Drives the exposed shaft with steam from the tank behind the engine.")
            .append(STEAM, (e, v) -> e.share = Math.clamp(v, 0, Boiler.MAX_STEAM), e -> e.share)
            .documentation(SHARE).add()
            .append(new KeyedCodec<>("Reversed", Codec.BOOLEAN), (e, v) -> e.reversed = v, e -> e.reversed)
            .documentation("Run the crank in the opposite direction.").add()
            .append(new KeyedCodec<>("FreshFeed", Codec.BOOLEAN), (e, v) -> e.freshFeed = v, e -> e.freshFeed)
            .documentation("Require incoming water for every engine on the same tank.").add()
            .build();

        boolean reversed;
        boolean freshFeed = true;
        float exhaust;

        @Override
        String adjust(boolean backwards) {
            if (backwards) {
                if (com.hytaleinfinite.kinetic.KineticSettings.current().boilerNeedsFlow())
                    return "Steam Engine · This server requires a continuous water feed";
                freshFeed = !freshFeed;
                return "Steam Engine · " + (freshFeed ? "Require a continuous water feed" : "Allow stored water");
            }
            reversed = !reversed;
            return "Steam Engine · " + (reversed ? "Reverse" : "Forward");
        }

        @Override
        public Engine clone() {
            Engine copy = new Engine();
            copy.share = share;
            copy.reversed = reversed;
            copy.freshFeed = freshFeed;
            return copy;
        }
    }

    public static final class Whistle extends SteamPart {
        private static final String[] NOTES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B", "C"};
        static ComponentType<ChunkStore, Whistle> type;
        public static final BuilderCodec<Whistle> CODEC = BuilderCodec.builder(Whistle.class, Whistle::new)
            .documentation("Opens a tuned steam whistle while powered by a signal.")
            .append(STEAM, (w, v) -> w.share = Math.clamp(v, 0, Boiler.MAX_STEAM), w -> w.share)
            .documentation(SHARE).add()
            .append(new KeyedCodec<>("Note", Codec.INTEGER), (w, v) -> w.note = Math.clamp(v, 1, NOTES.length), w -> w.note)
            .documentation("Semitone from 1 through 13, lowest first.").add()
            .append(new KeyedCodec<>("Register", Codec.INTEGER), (w, v) -> w.band = Math.clamp(v, -1, 1), w -> w.band)
            .documentation("Low, middle or high register relative to middle C.").add()
            .build();

        int note = 1;
        int band;
        boolean triggered;
        boolean blowing;
        int soundDelay;
        // Rebuilt from loaded neighbours. The manually selected note remains saved.
        int length;
        Direction axis;

        private int selected() { return length == 0 ? note : NOTES.length - length; }

        /** Note names are shared by tuning controls and sound captions. */
        public static String noteName(int band, int note) {
            if (band < -1 || band > 1 || note < 1 || note > NOTES.length) return "";
            return NOTES[note - 1] + (4 + band + (note == NOTES.length ? 1 : 0));
        }

        String pitch() {
            int note = selected();
            String register = band < 0 ? "Low" : band > 0 ? "High" : "Middle";
            return noteName(band, note)
                + " · " + register + " · Note " + note + " / " + NOTES.length
                + (length > 0 ? " · " + length / 2.0 + " extensions" : "");
        }

        public Whistle tuning() {
            var copy = new Whistle();
            copyTuning(copy);
            return copy;
        }

        public void copyTuning(Whistle target) {
            target.note = selected();
            target.band = band;
        }

        public String tone() {
            return "SFX_Kinetic_Whistle_" + (band < 0 ? "Low_" : band > 0 ? "High_" : "") + selected();
        }

        String changeRegister(boolean backwards) {
            band = Math.floorMod(band + 1 + (backwards ? -1 : 1), 3) - 1;
            soundDelay = 0;
            return "Steam Whistle · " + pitch();
        }

        String state() {
            if (length > 0) return blowing ? "Blowing1" : Blocks.DEFAULT_STATE;
            return blowing ? "Blowing" + note : note == 1 ? Blocks.DEFAULT_STATE : "Note" + note;
        }

        @Override
        String adjust(boolean backwards) {
            if (length > 0) return changeRegister(backwards);
            note = 1 + Math.floorMod(note - 1 + (backwards ? -1 : 1), NOTES.length);
            soundDelay = 0;
            return "Steam Whistle · " + pitch();
        }

        @Override
        public Whistle clone() {
            Whistle copy = new Whistle();
            copy.share = share;
            copy.note = note;
            copy.band = band;
            return copy;
        }
    }

    public static final class Gauge extends SteamPart {
        static final int PRESSURE = 0, WATER = 1, HEAT = 2;
        private static final String[] MODES = {"Pressure", "Water", "Heat"};
        static ComponentType<ChunkStore, Gauge> type;
        public static final BuilderCodec<Gauge> CODEC = BuilderCodec.builder(Gauge.class, Gauge::new)
            .documentation("Displays a boiler measurement and transmits it from the front of the gauge.")
            .append(STEAM, (g, v) -> g.share = Math.clamp(v, 0, Boiler.MAX_STEAM), g -> g.share)
            .documentation(SHARE).add()
            .append(new KeyedCodec<>("Mode", Codec.INTEGER), (g, v) -> g.mode = Math.clamp(v, PRESSURE, HEAT), g -> g.mode)
            .documentation("Read pressure, water or heat.").add()
            .build();

        int mode;

        String label() {
            return MODES[mode];
        }

        String state() {
            double fraction = boiler.reading(mode).fraction();
            int notch = fraction <= 0 ? 0 : 1 + (int) (fraction * 15);
            if (mode == PRESSURE) {
                return notch == 0 ? Blocks.DEFAULT_STATE : "Level" + notch;
            }
            return label() + notch;
        }

        @Override
        String adjust(boolean backwards) {
            mode = Math.floorMod(mode + (backwards ? -1 : 1), MODES.length);
            return "Boiler Gauge · " + label();
        }

        @Override
        public Gauge clone() {
            Gauge copy = new Gauge();
            copy.share = share;
            copy.mode = mode;
            return copy;
        }
    }
}
