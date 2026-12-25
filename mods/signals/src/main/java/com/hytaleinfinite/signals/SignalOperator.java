package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nullable;

/** What an operator told a Command Relay or a Prefab Relay to do, and how the last run went. */
public final class SignalOperator implements Component<ChunkStore> {
    static final String ID = "InfiniteSignalOperator";
    static final int LONGEST = 1024, REACH = 64, SIZE = 64;
    static ComponentType<ChunkStore, SignalOperator> type;
    public static final BuilderCodec<SignalOperator> CODEC = BuilderCodec.builder(SignalOperator.class, SignalOperator::new)
        .append(new KeyedCodec<>("Text", Codec.STRING), (s, v) -> s.text = v.length() > LONGEST ? "" : v, s -> s.text)
        .documentation("The command, or the name of the build.").add()
        .append(new KeyedCodec<>("Place", Codec.STRING), (s, v) -> s.place = v, s -> s.place)
        .documentation("Where an operator saved this. A copy anywhere else does nothing until one saves it there.").add()
        .append(new KeyedCodec<>("Saver", Codec.STRING), (s, v) -> s.saver = v, s -> s.saver)
        .documentation("The player ID of who saved this. Anything a command goes on to do needs their own rights.").add()
        .append(new KeyedCodec<>("Rights", Codec.STRING_ARRAY), (s, v) -> s.rights = v.clone(), s -> s.rights.clone())
        .documentation("The rights the command needs, which its saver had. It keeps these if they lose them.").add()
        .append(new KeyedCodec<>("InputHigh", Codec.BOOLEAN), (s, v) -> s.high = v, s -> s.high)
        .documentation("Whether it last had power, so that loading it doesn't run it again.").add()
        .append(new KeyedCodec<>("Worked", Codec.BOOLEAN), (s, v) -> s.worked = v, s -> s.worked)
        .documentation("Whether the last run worked. A comparator reads this.").add()
        .append(new KeyedCodec<>("Answer", Codec.STRING), (s, v) -> s.answer = v, s -> s.answer)
        .documentation("What the last run said.").add()
        .append(new KeyedCodec<>("Load", Codec.BOOLEAN), (s, v) -> s.load = v, s -> s.load)
        .documentation("Load the build on a pulse, rather than save it.").add()
        .append(new KeyedCodec<>("Turn", Codec.INTEGER), (s, v) -> s.turn = v & 3, s -> s.turn)
        .documentation("Quarter turns to load the build at.").add()
        .append(new KeyedCodec<>("Offset", Codec.INT_ARRAY), (s, v) -> s.offset = three(v, -REACH, REACH, s.offset), s -> s.offset.clone())
        .documentation("The lowest corner of the build, from this block.").add()
        .append(new KeyedCodec<>("Size", Codec.INT_ARRAY), (s, v) -> s.size = three(v, 1, SIZE, s.size), s -> s.size.clone())
        .documentation("How many blocks to save each way.").add().build();

    String text = "";
    String place = "";
    String saver = "";
    String[] rights = {};
    String answer = "";
    boolean worked;
    boolean load;
    int turn;
    int[] offset = {0, 1, 0};
    int[] size = {8, 8, 8};
    /** Counts the runs, so that a slow one can't overwrite what a later one said. */
    int run;
    /** A build is still being saved or loaded. Pulses until then are lost. */
    boolean busy;
    private boolean high;

    static int[] three(@Nullable int[] values, int low, int high, int[] otherwise) {
        if (values == null || values.length != 3) return otherwise;
        for (int v : values) if (v < low || v > high) return otherwise;
        return values.clone();
    }

    @Override
    public SignalOperator clone() {
        var copy = new SignalOperator();
        copy.text = text;
        copy.place = place;
        copy.saver = saver;
        copy.rights = rights.clone();
        copy.answer = answer;
        copy.worked = worked;
        copy.load = load;
        copy.turn = turn;
        copy.offset = offset.clone();
        copy.size = size.clone();
        copy.high = high;
        return copy;
    }

    @Nullable
    public static SignalOperator at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public static ComponentType<ChunkStore, SignalOperator> getComponentType() { return type; }

    boolean input(boolean now) {
        boolean changed = now != high;
        high = now;
        return changed;
    }

    public boolean worked() { return worked; }
    public String answer() { return answer; }
    public String text() { return text; }
}
