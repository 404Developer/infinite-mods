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
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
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
        .documentation("Liquid between the socket and the nozzle.").add()
        .append(new KeyedCodec<>("Basin", Codec.BOOLEAN), (h, value) -> h.basin = value, HosePulley::basin)
        .documentation("Move finite buckets through a connected basin.").add()
        .append(new KeyedCodec<>("Spread", Codec.BOOLEAN), (h, value) -> h.spread = value, HosePulley::spread)
        .documentation("Allow open filling outwards and down from the nozzle.").add()
        .afterDecode(h -> { if (h.basin) h.spread = false; }).build();

    private final FluidStore buffer = new FluidStore(1_500);
    private double depth;
    private boolean basin;
    private boolean spread;
    private HoseSpread front;
    private World world;
    private int x, y, z;
    private Direction socket;
    private boolean settled;
    private HosePool pool;
    private HoseBasin.Target fill;
    private String filling;
    private long checkAt;
    private long soundAt;

    @Nullable
    public static HosePulley at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public double depth() { return depth; }
    public int buffered() { return buffer.amount(); }
    public boolean basin() { return basin; }
    public boolean spread() { return spread; }
    String stored() { return buffer.fluid(); }
    Direction socket() { return socket; }
    boolean settled() { return settled; }
    public boolean endless() {
        return settled && (pool != null ? pool.endless() : "Water".equals(source()) && !survey("Water"));
    }

    boolean searching() { return pool != null && !pool.ready(); }

    void toggleBasin() {
        basin = !basin;
        spread = false;
        front = null;
        pool = null;
        fill = null;
    }

    void toggleSpread() {
        spread = !spread;
        basin = false;
        front = null;
        pool = null;
        fill = null;
    }

    String fillStatus() {
        if (fill == null) return "";
        return switch (fill.result()) {
            case SEARCHING -> "Surveying the fill area";
            case FULL -> spread ? "No reachable space below the nozzle" : "Full up to the nozzle";
            case OPEN -> "Seal the floor and walls with full blocks. Check for other liquids.";
            case TOO_LARGE -> spread ? "Open fill limit reached" : "Check for a leak or use a smaller basin.";
            case OCCUPIED -> "Waiting for the next cell to clear";
            case READY -> "Filling at Y " + BlockPos.y(fill.pos());
        };
    }

    void detach() {
        world = null;
        front = null;
        socket = null;
        settled = false;
        pool = null;
        fill = null;
    }

    boolean tick(World world, int x, int y, int z, float speed) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        socket = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        double before = depth;
        double travel = speed * 20.0 / (512.0 * Math.max(1, world.getTps()));
        double target = Math.clamp(speed == 0 ? Math.round(depth) : depth + travel, 0, Math.min(KineticSettings.current().hoseRange(), y));
        // The hose is part of the controller model. Nothing is placed or destroyed along its path.
        for (int step = 1; step <= Math.ceil(target); step++) {
            BlockType type = Blocks.type(world, x, y - step, z);
            if (type == null) {
                // A section still loading must not shorten a saved hose.
                settled = false;
                pool = null;
                fill = null;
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
        if (changed || !settled) {
            front = null;
            pool = null;
            fill = null;
        }
        String liquid = settled ? source() : "";
        if (liquid.isEmpty() || !survey(liquid)) {
            pool = null;
        } else {
            long nozzle = BlockPos.pack(x, tip(), z);
            if (pool == null || !pool.connected(world)) pool = new HosePool(world, nozzle, liquid, basin);
            pool = pool.survey(world, nozzle, liquid, basin);
        }
        return changed;
    }

    static boolean air(@Nullable BlockType type) {
        return WorldLiquids.permeable(type);
    }

    int tip() {
        return y - (int) Math.round(depth);
    }

    private boolean clear() {
        if (!settled || world == null || !world.isInThread() || at(world, x, y, z) != this) {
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
        return WorldLiquids.liquid(Fluids.fluid(world, x, tip(), z));
    }

    private boolean survey(String id) {
        var settings = KineticSettings.current();
        return basin || !"Water".equals(id) || !settings.endlessWater() || !settings.singleSourceWater()
            || !WorldLiquids.source(Fluids.fluid(world, x, tip(), z));
    }

    /** A nozzle can place only a supported source outside Basin mode. */
    private boolean supported(String id) {
        if (tip() <= 0 || Fluids.fluid(world, x, tip(), z) != null) return false;
        BlockType floor = Blocks.type(world, x, tip() - 1, z);
        var below = Fluids.fluid(world, x, tip() - 1, z);
        if (below != null) {
            return WorldLiquids.sourceId(id).equals(below.getId());
        }
        return floor != null && floor.getMaterial() == BlockMaterial.Solid;
    }

    private boolean available(String id) {
        return settled && !id.isEmpty() && id.equals(source()) && (!survey(id)
            || pool != null && pool.supplies(world));
    }

    private void splash(String id) {
        if (world.getTick() >= soundAt) {
            soundAt = world.getTick() + Math.max(1, world.getTps() / 4);
            HosePulleys.splash(world, x, tip(), z);
            FillingStations.splash(world, x, tip() + .78, z, id);
        }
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

    /**
     * Two hoses can touch the same column. Taking a source can remove the very support
     * the receiving nozzle just checked. Keep the paid liquid inside the receiving hose
     * in that case so reversing the pump always recovers it.
     */
    int receive(FluidPort source, String id, int limit) {
        int offered = source.extract(id, Math.min(limit, source.amount()), true);
        int agreed = insert(id, offered, true);
        if (agreed <= 0) return 0;
        int taken = source.extract(id, agreed, false);
        if (taken <= 0) return 0;
        int delivered = insert(id, taken, false);
        if (delivered < taken) delivered += buffer.insert(id, taken - delivered, false);
        BlockEntities.markChanged(world, x, y, z);
        return delivered;
    }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        if (amount <= 0 || !WorldLiquids.hasSource(id)
                || buffer.amount() >= BUCKET || buffer.amount() > 0 && !id.equals(buffer.fluid()) || !clear()) {
            return 0;
        }
        var settings = KineticSettings.current();
        if (settings.hoseDisposal() && buffer.amount() == 0 && endless() && available(id)) {
            if (!simulate) splash(id);
            return Math.min(BUCKET, amount);
        }
        if (!settings.placeFluidSources()) return 0;
        int accepted = Math.min(BUCKET - buffer.amount(), amount);
        boolean complete = buffer.amount() + accepted == BUCKET;
        long target = BlockPos.pack(x, tip(), z);
        if (spread) {
            var atTip = Fluids.fluid(world, x, tip(), z);
            if (atTip != null && !id.equals(WorldLiquids.liquid(atTip))) {
                front = null;
                fill = null;
                return 0;
            }
            if (front == null || !front.matches(target, id)) front = new HoseSpread(target, id);
            fill = front.find(world);
            if (!fill.ready()) return 0;
            target = fill.pos();
        } else if (basin) {
            // Incomplete buckets can share a short-lived survey. Recheck every wall before placing a source.
            if (fill == null || complete || !id.equals(filling) || world.getTick() >= checkAt) {
                fill = HoseBasin.find(world, target, id);
                filling = id;
                checkAt = world.getTick() + Math.max(1, world.getTps() / 5);
            }
            if (!fill.ready()) return 0;
            target = fill.pos();
        } else if (!supported(id) || BlockMotion.occupied(world, target)) {
            return 0;
        }
        if (complete && !Fluids.writeReady(world, BlockPos.x(target), BlockPos.y(target), BlockPos.z(target),
                WorldLiquids.sourceId(id))) return 0;
        if (!simulate) {
            if (!complete) {
                return buffer.insert(id, accepted, false);
            }
            if (!Fluids.set(world, BlockPos.x(target), BlockPos.y(target), BlockPos.z(target), WorldLiquids.sourceId(id), 1)) {
                return 0;
            }
            buffer.set("", 0);
            fill = null;
            pool = null;
            splash(id);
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
            if (survey(id) && !pool.consume(world)) {
                return 0;
            }
            buffer.set(id, held + BUCKET - drawn);
            front = null;
            fill = null;
            splash(id);
        }
        return drawn;
    }

    @Override
    public HosePulley clone() {
        HosePulley copy = new HosePulley();
        copy.depth = depth;
        copy.basin = basin;
        copy.spread = spread;
        copy.buffer.set(buffer.fluid(), buffer.amount());
        return copy;
    }
}
