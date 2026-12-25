package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;

/** Persist pitch and the last input on the block so loading an active bank never strikes it again. */
final class SignalFixtures {
    static final String NOTES = "Signals_Note_Block";
    static final String BELL = "Signals_Bell";
    static final String GATE = "Signals_Gate";
    static final String HATCH = "Signals_Trapdoor";
    static final String TOGGLE_LAMP = "Signals_Toggle_Lamp";
    private static final String[] NOTES_IN_OCTAVE = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    private SignalFixtures() {}

    static void setup() {
        SignalFittings.registerVoice(NOTES, new Travel(false));
        SignalFittings.registerVoice(BELL, new Travel(true));
        SignalInputs.register(NOTES, SignalFixtures::tone);
        SignalInputs.register(BELL, SignalFixtures::bell);
        SignalInputs.register(GATE, SignalFixtures::door);
        SignalInputs.register(HATCH, SignalFixtures::door);
        SignalInputs.register(TOGGLE_LAMP, SignalFixtures::flip);
        SignalReadings.register(TOGGLE_LAMP, (world, x, y, z, kind) -> kind != SignalReadings.Kind.ACTIVITY ? null
            : new SignalReadings.Reading(kind, Blocks.state(world, x, y, z).startsWith(SignalNetwork.ON) ? 1 : 0, 1));
        Inspector.register(SignalFixtures::inspect);
    }

    static boolean use(World world, int x, int y, int z) {
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (type == null) {
            return false;
        }
        String current = Blocks.state(world, x, y, z);
        switch (type.getId()) {
            case NOTES -> {
                int next = (note(current) + 1) % 25;
                if (Blocks.setState(world, x, y, z, key(next, current.startsWith("Lit")))) {
                    play(world, x, y, z, next);
                }
            }
            case BELL -> LeverInteraction.sound(world, x, y, z, "Bell");
            case GATE, HATCH -> {
                if (SignalInputs.level(world, x, y, z) == 0 && !sleeping(world, x, y, z)) {
                    move(world, x, y, z, current, "Manual".equals(current) ? "Closed" : "Manual");
                }
            }
            default -> { return false; }
        }
        return true;
    }

    private static String key(int note, boolean high) {
        return high ? "Lit" + note : note == 0 ? Blocks.DEFAULT_STATE : "Pitch" + note;
    }

    private static int note(String state) {
        return state.startsWith("Lit") ? Integer.parseInt(state.substring(3))
            : state.startsWith("Pitch") ? Integer.parseInt(state.substring(5)) : 0;
    }

    private static String instrument(World world, int x, int y, int z) {
        var base = Blocks.withoutState(Blocks.type(world, x, y - 1, z));
        return instrument(base == null ? "" : base.getId());
    }

    /** The first family that fits. Bricks and ore count as stone, whatever they are made of. */
    private static String instrument(String id) {
        if (id.contains("Pumpkin")) return "Drone";
        if (id.contains("Lantern") || id.contains("Lamp") || id.contains("Lightsource")) return "Pling";
        if (id.contains("Glass") || id.contains("Window")) return "Hat";
        if (id.startsWith("Wood_") || id.contains("Trunk")) return "Bass";
        if (id.startsWith("Ore_")) return "Drum";
        if (id.contains("Crystal") || id.startsWith("Rock_Ice")) return "Glass";
        if (id.startsWith("Rock_Gold_") || id.startsWith("Metal_Gold_")) return "Bell";
        // Bright copper blares. The worn copper of Orbis sounds rounder.
        if (id.startsWith("Metal_Copper")) return "Trumpet";
        if (id.startsWith("Metal_Orbis_Copper")) return "Cornet";
        if (id.startsWith("Metal_") || id.startsWith("Deco_Iron_")) return "Vibraphone";
        if (id.startsWith("Rock_Gem_")) return "Bit";
        if (id.startsWith("Cloth_")) return "Guitar";
        if (id.startsWith("Deco_Bone_")) return "Xylophone";
        if (id.startsWith("Plant_Hay_")) return "Banjo";
        if (id.startsWith("Soil_Clay")) return id.contains("Brick") || id.contains("Cobble") ? "Drum" : "Flute";
        if (id.startsWith("Soil_Ash") || id.startsWith("Soil_Mud")) return "Cowbell";
        if (id.startsWith("Soil_")) return id.contains("Sand") || id.contains("Gravel") ? "Snare" : "Wood";
        return id.startsWith("Rock_") ? "Drum" : "Keys";
    }

    private record Travel(boolean bell) implements SignalFittings.Voice {
        @Override public int highest() { return bell ? 0 : 24; }
        @Override public String state(int pitch) { return bell ? Blocks.DEFAULT_STATE : key(pitch, false); }

        @Override public int pitch(World world, long position) {
            int x = BlockPos.x(position), y = BlockPos.y(position), z = BlockPos.z(position);
            var base = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (base == null || !(bell ? BELL : NOTES).equals(base.getId()) || SignalTimer.at(world, x, y, z) == null) return -1;
            return bell ? 0 : note(Blocks.state(world, x, y, z));
        }

        @Override public boolean restore(World world, long position, int pitch) {
            if (pitch < 0 || pitch > highest() || pitch(world, position) < 0) return false;
            int x = BlockPos.x(position), y = BlockPos.y(position), z = BlockPos.z(position);
            boolean high = SignalInputs.level(world, x, y, z) > 0;
            String picture = bell ? high ? "Ring" : Blocks.DEFAULT_STATE : key(pitch, high);
            if (!Blocks.setState(world, x, y, z, picture)) return false;
            var timer = SignalTimer.at(world, x, y, z);
            if (timer == null) return false;
            timer.input(high);
            BlockEntities.markChanged(world, x, y, z);
            SignalTimer.rejoin(world, position);
            return true;
        }

        @Override public String sound(int pitch, String support, boolean covered) {
            if (bell) return "SFX_Signals_Bell";
            return covered ? null : "SFX_Signals_" + instrument(support) + "_" + pitch;
        }
    }

    private static void play(World world, int x, int y, int z, int pitch) {
        if (Blocks.isClear(Blocks.type(world, x, y + 1, z))) {
            LeverInteraction.sound(world, x, y, z, instrument(world, x, y, z) + "_" + pitch);
        }
    }

    private static void tone(World world, int x, int y, int z, int previous, int level) {
        String state = Blocks.state(world, x, y, z);
        int pitch = note(state);
        if (strike(world, x, y, z, state.startsWith("Lit"), level > 0, key(pitch, level > 0))) {
            play(world, x, y, z, pitch);
        }
    }

    private static void bell(World world, int x, int y, int z, int previous, int level) {
        boolean struck = "Ring".equals(Blocks.state(world, x, y, z));
        if (strike(world, x, y, z, struck, level > 0, level > 0 ? "Ring" : Blocks.DEFAULT_STATE)) {
            LeverInteraction.sound(world, x, y, z, "Bell");
        }
    }

    /** Reconcile a restored picture silently. Older saves only have the picture to go by. */
    private static boolean strike(World world, int x, int y, int z, boolean lit, boolean high, String state) {
        if (lit != high && !Blocks.setState(world, x, y, z, state)) {
            return false;
        }
        SignalTimer timer = SignalTimer.at(world, x, y, z);
        if (timer != null) {
            if (!timer.input(high)) {
                return false;
            }
            BlockEntities.markChanged(world, x, y, z);
        }
        return high && !lit;
    }

    private static boolean sleeping(World world, int x, int y, int z) {
        return SignalNetwork.of(world).boundary.sleeping(BlockPos.pack(x, y, z));
    }

    private static void door(World world, int x, int y, int z, int previous, int level) {
        String current = Blocks.state(world, x, y, z);
        if (level > 0) {
            move(world, x, y, z, current, "Open");
        } else if (current.equals("Open")) {
            move(world, x, y, z, current, "Closed");
        }
    }

    private static void move(World world, int x, int y, int z, String from, String to) {
        if (!from.equals(to) && Blocks.setState(world, x, y, z, to)
                && !(from.equals("Manual") && to.equals("Open"))) {
            LeverInteraction.sound(world, x, y, z, to.equals("Closed") ? "Close" : "Open");
        }
    }

    /** Its state says whether it is lit and whether it is powered, so a load or a move never looks like a new pulse. */
    private static void flip(World world, int x, int y, int z, int previous, int level) {
        String state = Blocks.state(world, x, y, z);
        boolean lit = state.startsWith(SignalNetwork.ON), high = level > 0;
        if (state.endsWith("High") == high) return;
        if (high) lit = !lit;
        String next = high ? lit ? "OnHigh" : "High" : lit ? SignalNetwork.ON : Blocks.DEFAULT_STATE;
        if (Blocks.setState(world, x, y, z, next) && high) LeverInteraction.sound(world, x, y, z, lit ? "On" : "Off");
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (base == null) {
            return;
        }
        if ((SignalPart.of(base) != null || Blocks.template(base, SignalTimer.type) != null
                || SignalInputs.receiver(base) != null) && sleeping(world, x, y, z)) {
            lines.add(SignalBoundary.PAUSED);
            var timer = SignalTimer.at(world, x, y, z);
            if (timer != null && timer.remaining > 0) {
                lines.add("Saved countdown · " + timer.remaining + (timer.remaining == 1 ? " step" : " steps"));
            }
            if (GATE.equals(base.getId()) || HATCH.equals(base.getId())) {
                return;
            }
        }
        switch (base.getId()) {
            case NOTES -> {
                int pitch = note(Blocks.state(world, x, y, z));
                int midi = 54 + pitch;
                lines.add(instrument(world, x, y, z) + " · " + NOTES_IN_OCTAVE[midi % 12] + (midi / 12 - 1)
                    + " · " + (pitch + 1) + "/25");
                lines.add(Blocks.isClear(Blocks.type(world, x, y + 1, z)) ? "F to tune" : "Muted · clear the space above");
            }
            case BELL -> lines.add("Rings once per pulse · F to ring now");
            case TOGGLE_LAMP -> lines.add("Each pulse switches it on or off");
            case RailPower.POWERED -> lines.add(RailPower.live(Blocks.state(world, x, y, z)) ? "On · Speeds carts up" : "Off · Holds carts");
            case RailPower.ACTIVATOR -> lines.add(RailPower.live(Blocks.state(world, x, y, z)) ? "On · Puts riders out" : "Off");
            case GATE, HATCH -> lines.add(SignalInputs.level(world, x, y, z) > 0 ? "Held open by signal" : "F to open or close");
            default -> { }
        }
    }
}
