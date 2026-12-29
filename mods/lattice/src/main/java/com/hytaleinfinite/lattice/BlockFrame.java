package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.world.Direction;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A rigid block orientation. Hytale models look along local +Z. Rotation
 * around a face is clockwise when looking toward the center of the block. */
public record BlockFrame(Direction front,Direction top) {
    private static final Map<BlockFrame,RotationTuple> ROTATIONS=rotations();

    public BlockFrame {
        if (front.axis()==top.axis()) throw new IllegalArgumentException("Top must be perpendicular to front");
    }

    private static Map<BlockFrame,RotationTuple> rotations() {
        var unique=new LinkedHashMap<BlockFrame,RotationTuple>();
        for (var turn:RotationTuple.VALUES) unique.putIfAbsent(of(turn),turn);
        return Collections.unmodifiableMap(unique);
    }

    public static BlockFrame of(RotationTuple turn) {
        return new BlockFrame(Direction.SOUTH.toWorld(turn),Direction.UP.toWorld(turn));
    }

    /** A stored spin is indexed from vertical (north on horizontal faces).
     * Both Z faces index the first turn toward west. Physical wrench turns
     * still use the signed axis and never mirror an existing frame. */
    public static BlockFrame facing(Direction side,int spin) {
        var frame=new BlockFrame(side,side.dy==0 ? Direction.UP : Direction.NORTH);
        for (int i=0;i<(spin&3);i++) frame=frame.clockwise(side==Direction.SOUTH ? Direction.NORTH : side);
        return frame;
    }

    public static List<BlockFrame> all() { return List.copyOf(ROTATIONS.keySet()); }
    public RotationTuple rotation() { return ROTATIONS.get(this); }
    public Direction world(Direction local) { return local.toWorld(rotation()); }
    public Direction local(Direction world) { return world.toLocal(rotation()); }
    public int mask(int local) { return Direction.turnMask(local,this::world); }

    public BlockFrame clockwise(Direction axis) {
        return new BlockFrame(quarter(front,axis),quarter(top,axis));
    }

    static Direction quarter(Direction v,Direction axis) {
        if (v.axis()==axis.axis()) return v;
        return Direction.of(v.dy*axis.dz-v.dz*axis.dy,v.dz*axis.dx-v.dx*axis.dz,v.dx*axis.dy-v.dy*axis.dx);
    }
}
