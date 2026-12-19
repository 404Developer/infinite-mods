package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import org.joml.Vector3i;

/** The precise site shown in a confirmed preview. Never retain a live inventory or a permission result. */
final class PrintChange {
    static final BuilderCodec<PrintChange> CODEC = BuilderCodec.builder(PrintChange.class, PrintChange::new)
        .append(new KeyedCodec<>("Index", Codec.LONG), (c, i) -> c.index = i, c -> c.index)
        .documentation("Drawing index, or complemented volume index for a blank.").add()
        .append(new KeyedCodec<>("Block", Codec.STRING), (c, id) -> c.id = id, c -> c.id)
        .documentation("Original block including its exact state.").add()
        .append(new KeyedCodec<>("Rotation", Codec.INTEGER), (c, r) -> c.rotation = r, c -> c.rotation)
        .documentation("Original block orientation.").add()
        .append(new KeyedCodec<>("Fluid", Codec.STRING), (c, f) -> c.fluid = f, c -> c.fluid)
        .documentation("Original fluid or an empty string.").add()
        .append(new KeyedCodec<>("Level", Codec.INTEGER), (c, v) -> c.level = v, c -> c.level)
        .documentation("Original fluid level.").add().build();

    long index;
    private String id = "", fluid = "";
    private int rotation, level;

    private PrintChange() {}

    static PrintChange capture(long index, World world, Vector3i pos) {
        var result = new PrintChange();
        result.index = index;
        result.id = Blocks.type(world, pos.x, pos.y, pos.z).getId();
        result.rotation = Blocks.rotation(world, pos.x, pos.y, pos.z).index();
        var liquid = Fluids.fluid(world, pos.x, pos.y, pos.z);
        result.fluid = liquid == null ? "" : liquid.getId();
        result.level = Fluids.level(world, pos.x, pos.y, pos.z);
        return result;
    }

    boolean valid() {
        return !id.isEmpty() && id.length() <= 512 && fluid.length() <= 128
            && rotation >= 0 && rotation < RotationTuple.VALUES.length && level >= 0 && level <= 255;
    }

    boolean matches(World world, Vector3i pos) {
        var type = Blocks.type(world, pos.x, pos.y, pos.z);
        if (type == null || !id.equals(type.getId()) || rotation != Blocks.rotation(world, pos.x, pos.y, pos.z).index())
            return false;
        var liquid = Fluids.fluid(world, pos.x, pos.y, pos.z);
        return fluid.equals(liquid == null ? "" : liquid.getId()) && level == Fluids.level(world, pos.x, pos.y, pos.z);
    }
}
