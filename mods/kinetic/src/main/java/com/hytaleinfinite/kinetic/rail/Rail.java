package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** One piece of track. Exactly one block owns each car, including between stops. */
public final class Rail implements Component<ChunkStore> {
    public static final int STRAIGHT = 0;
    public static final int CURVE = 1;
    public static final int SWITCH = 2;
    public static final int POWERED = 3;
    public static final int DETECTOR = 4;
    public static final int STOP = 5;
    public static final int SIGNAL = 6;
    public static final int ASSEMBLER = 7;
    public static final int LINES = 16;
    static final int[] DELAYS = {15, 60, 150};
    static ComponentType<ChunkStore, Rail> type;

    public static final BuilderCodec<Rail> CODEC = BuilderCodec.builder(Rail.class, Rail::new)
        .documentation("A piece of freight track and its resident wagon.")
        .append(new KeyedCodec<>("Kind", Codec.INTEGER), (r, v) -> r.kind = Math.clamp(v, STRAIGHT, ASSEMBLER), r -> r.kind)
        .documentation("Straight, bend, switch, powered, detector, stop, signal or cart assembler.").add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (r, v) -> r.name = v == null ? "" : v, r -> r.name)
        .documentation("Station name shown on timetables.").add()
        .append(new KeyedCodec<>("Mode", Codec.BOOLEAN), (r, v) -> r.mode = v, r -> r.mode)
        .documentation("Manual diversion, power, laden detection or unloading.").add()
        .append(new KeyedCodec<>("Line", Codec.INTEGER), (r, v) -> r.line = Math.clamp(v, 0, LINES), r -> r.line)
        .documentation("Stop service or automatic switch line. Zero disables line switching.").add()
        .append(new KeyedCodec<>("Delay", Codec.INTEGER), (r, v) -> r.delay = Math.clamp(v, 0, DELAYS.length - 1), r -> r.delay)
        .documentation("Departure delay setting.").add()
        .append(new KeyedCodec<>("Wagon", Wagon.CODEC), (r, v) -> r.car = v, r -> r.car)
        .documentation("The rolling stock and its freight.").add()
        .build();

    private int kind;
    String name = "";
    boolean mode;
    int line;
    int delay;
    @Nullable Wagon car;

    @Nullable
    public static Rail at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public int kind() { return kind; }
    public String name() { return name; }
    public boolean mode() { return mode; }
    public int line() { return kind == STOP ? Math.max(1, line) : line; }
    public int dwell() { return DELAYS[delay]; }
    public boolean occupied() { return car != null; }
    public boolean coupled() { return car != null && car.link != 0; }
    public boolean parked() { return car != null && car.parked; }
    @Nullable public ItemStack frame() { return car == null ? null : car.frame; }
    @Nullable public ItemStack fitting() { return car == null ? null : car.fitting; }
    public int wagonLine() { return car == null ? 0 : car.line; }
    public int phase() { return car == null ? 0 : car.phase; }
    /** Route exit. A reversing chassis faces back along this route. */
    @Nullable public Direction heading() { return car == null ? null : car.out; }
    public boolean reversed() { return car != null && car.reversed; }
    @Nullable public ItemStack cargo() { return car == null ? null : car.cargo; }
    @Nullable public WagonBody body() { return car == null ? null : car.body; }
    public String bodyStatus() { return car == null ? "" : car.assembly; }

    boolean detects() {
        return car != null && (!mode || car.cargo != null);
    }

    public List<ItemStack> contents() {
        if (car == null) return List.of();
        var result = new ArrayList<ItemStack>();
        result.add(car.frame);
        if (car.fitting != null) result.add(car.fitting);
        if (car.cargo != null) result.add(car.cargo);
        if (car.body != null) {
            for (var part : car.body.parts()) result.add(part.item());
        }
        return List.copyOf(result);
    }

    @Override
    public Rail clone() {
        Rail copy = new Rail();
        copy.kind = kind;
        copy.name = name;
        copy.mode = mode;
        copy.line = line;
        copy.delay = delay;
        copy.car = car == null ? null : car.copy();
        return copy;
    }
}
