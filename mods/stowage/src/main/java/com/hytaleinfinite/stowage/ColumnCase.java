package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.HashSet;
import java.util.UUID;

/** One paid, non-placeable manifest. A normal block placement cannot materialise a partial column. */
public final class ColumnCase {
    public static final String ID = "Stowage_Column_Case";
    private static final int MAX = 512;
    private static final String KEY = "StowageColumn";
    private static final BuilderCodec<ColumnCase> CODEC = BuilderCodec.builder(ColumnCase.class, ColumnCase::new)
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (c,v) -> c.version = v, c -> c.version).add()
        .append(new KeyedCodec<>("Turns", Codec.INT_ARRAY), (c,v) -> c.turns = v, c -> c.turns).add()
        .append(new KeyedCodec<>("Sections", new ArrayCodec<>(Cistern.CODEC, n -> {
            if (n < 1 || n > MAX) throw new IllegalArgumentException("Invalid column length");
            return new Cistern[n];
        })), (c,v) -> c.sections = v, c -> c.sections).add()
        .build();
    static final KeyedCodec<ColumnCase> DATA = new KeyedCodec<>(KEY, CODEC);
    private int version;
    private int[] turns;
    private Cistern[] sections;

    private ColumnCase() {}

    public int size() { return sections.length; }
    public long volume(int section) { return sections[section].volume(); }
    Cistern section(int i) { return sections[i]; }
    RotationTuple turn(int i) {
        for (var angle : RotationTuple.VALUES) if (angle.index() == turns[i]) return angle;
        return null;
    }

    private boolean valid() {
        if (version != 1 || turns == null || sections == null || sections.length < 1 || sections.length > MAX
                || turns.length != sections.length) return false;
        var ids = new HashSet<UUID>();
        String liquid = "";
        for (int i = 0; i < sections.length; i++) {
            var tank = sections[i];
            if (tank == null || !tank.intact() || tank.identity() == null || !ids.add(tank.identity())
                    || tank.links().parent() != null || !sections[0].id().equals(tank.id()) || turn(i) == null
                    || sections.length > 1 && tank.spec().drawer()) return false;
            if (tank.sample(0).isEmpty()) continue;
            if (!liquid.isEmpty() && !tank.sample(0).equals(liquid)) return false;
            liquid = tank.sample(0);
        }
        return true;
    }

    @SuppressWarnings("deprecation")
    public static ColumnCase read(ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getQuantity() != 1 || !ID.equals(item.getItemId()) || !item.isValid()) return null;
        try {
            var data = item.getMetadata();
            if (data == null || data.size() != 1 || !data.isDocument(KEY)) return null;
            var load = item.getFromMetadataOrNull(DATA);
            return load != null && load.valid() && data.getDocument(KEY).equals(CODEC.encode(load, new ExtraInfo())) ? load : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    static ItemStack seal(Cistern[] sections, int[] turns) {
        var load = new ColumnCase();
        load.version = 1;
        load.sections = sections;
        load.turns = turns;
        if (!load.valid()) return null;
        try {
            var item = new ItemStack(ID).withMetadata(DATA, load);
            ItemMetadataValidation.requireValid(item.getMetadata());
            return read(item) == null ? null : item;
        } catch (RuntimeException tooLarge) {
            return null;
        }
    }
}
