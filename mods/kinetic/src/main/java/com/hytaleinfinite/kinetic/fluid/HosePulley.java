package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A reversible winch. The fluid socket is opposite the axle. Only a settled nozzle touches the pool. */
public final class HosePulley implements Component<ChunkStore>, FluidPorts, FluidPort {
    public static final String BLOCK = "Kinetic_Hose_Pulley";
    static final String ID = "KineticHosePulley";
    static ComponentType<ChunkStore, HosePulley> type;
    static final int REACH = 128;
    private static final int BUCKET = 1_000;
    public static final BuilderCodec<HosePulley> CODEC = BuilderCodec.builder(HosePulley.class, HosePulley::new)
        .documentation("Lowers a hose into a pool and buffers partial bucket transfers.")
        .append(new KeyedCodec<>("Length", Codec.DOUBLE), (h, n) -> h.depth = Double.isFinite(n) ? Math.clamp(n, 0, REACH) : 0,
            HosePulley::depth).documentation("Distance below the drum in blocks.").add()
        .append(new KeyedCodec<>("Contents", FluidStore.CODEC), (h, c) -> h.buffer.set(c.fluid(), c.amount()), h -> h.buffer)
        .documentation("Liquid between the socket and the nozzle.").add().build();

    private final FluidStore buffer = new FluidStore(1_500);
    private double depth;
    private World world;
    private int x, y, z;
    private Direction socket;
    private boolean settled;
    private HosePool pool;

    @Nullable
    public static HosePulley at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public double depth() { return depth; }
    public int buffered() { return buffer.amount(); }
    String stored() { return buffer.fluid(); }
    Direction socket() { return socket; }
    boolean settled() { return settled; }

    void detach() {
        world = null;
        socket = null;
        settled = false;
        pool = null;
    }

    boolean tick(World world, int x, int y, int z, float speed) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        socket = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        double before = depth;
        double travel = speed * 20.0 / (512.0 * Math.max(1, world.getTps()));
        double target = speed == 0 ? Math.round(depth) : Math.clamp(depth + travel, 0, Math.min(REACH, y));
        // The hose is part of the controller model. Nothing is placed or destroyed along its path.
        for (int step = 1; step <= Math.ceil(target); step++) {
            BlockType type = Blocks.type(world, x, y - step, z);
            if (type == null) {
                // A section still loading must not shorten a saved hose.
                settled = false;
                pool = null;
                return false;
            }
            if (!air(type)) {
                target = step - 1;
                break;
            }
        }
        depth = target;
        boolean changed = depth != before;
        settled = depth >= 1 && (!changed || speed == 0);
        if (changed || !settled || !"Lava".equals(source())) {
            pool = null;
        } else {
            if (pool == null || !pool.connected(world)) {
                pool = new HosePool(BlockPos.pack(x, tip(), z));
            }
            pool.advance(world);
        }
        return changed;
    }

    static boolean air(@Nullable BlockType type) {
        return type != null && BlockType.EMPTY_KEY.equals(type.getId());
    }

    private int tip() {
        return y - (int) Math.round(depth);
    }

    private boolean clear() {
        if (!settled) {
            return false;
        }
        for (int level = y - 1; level >= tip(); level--) {
            if (!air(Blocks.type(world, x, level, z))) {
                return false;
            }
        }
        return true;
    }

    private String source() {
        var fluid = Fluids.fluid(world, x, tip(), z);
        if (fluid == null) {
            return "";
        }
        return switch (fluid.getId()) {
            case "Water_Source" -> "Water";
            case "Lava_Source" -> "Lava";
            default -> "";
        };
    }

    /** Deposit one source at the nozzle. Never flood sideways or overwrite flowing or unlike liquid. */
    private boolean canFill(String id) {
        if (!clear() || tip() <= 0 || Fluids.fluid(world, x, tip(), z) != null) {
            return false;
        }
        BlockType floor = Blocks.type(world, x, tip() - 1, z);
        var below = Fluids.fluid(world, x, tip() - 1, z);
        if (below != null) {
            return (id + "_Source").equals(below.getId());
        }
        return floor != null && floor.getMaterial() == BlockMaterial.Solid;
    }

    private boolean available(String id) {
        return settled && id.equals(source()) && ("Water".equals(id)
            || "Lava".equals(id) && pool != null && pool.ready() && pool.connected(world));
    }

    @Override
    @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return side == null || side == socket ? this : null;
    }

    @Override
    public int capacity() { return buffer.capacity(); }

    @Override
    @Nonnull
    public String fluid() {
        if (buffer.amount() > 0) {
            return buffer.fluid();
        }
        String id = settled ? source() : "";
        return available(id) ? id : "";
    }

    @Override
    public int amount() {
        return Math.min(capacity(), buffer.amount() + (available(fluid()) ? BUCKET : 0));
    }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        if (amount <= 0 || !("Water".equals(id) || "Lava".equals(id))
                || buffer.amount() > 0 && !id.equals(buffer.fluid()) || !canFill(id)) {
            return 0;
        }
        int accepted = Math.min(BUCKET - buffer.amount(), amount);
        if (!simulate) {
            if (buffer.amount() + accepted < BUCKET) {
                return buffer.insert(id, accepted, false);
            }
            if (!Fluids.set(world, x, tip(), z, id + "_Source", 1) || !id.equals(source())) {
                return 0;
            }
            buffer.set("", 0);
        }
        return accepted;
    }

    @Override
    public int extract(@Nonnull String id, int amount, boolean simulate) {
        if (amount <= 0 || id.isBlank() || !id.equals(fluid()) || !clear()) {
            return 0;
        }
        int held = buffer.amount();
        if (amount <= held || !available(id)) {
            return buffer.extract(id, amount, simulate);
        }
        int drawn = Math.min(amount, Math.min(capacity(), held + BUCKET));
        if (!simulate) {
            if ("Lava".equals(id) && !pool.consume(world)) {
                return 0;
            }
            buffer.set(id, held + BUCKET - drawn);
        }
        return drawn;
    }

    @Override
    public HosePulley clone() {
        HosePulley copy = new HosePulley();
        copy.depth = depth;
        copy.buffer.set(buffer.fluid(), buffer.amount());
        return copy;
    }
}
