package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.record.RecordCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Immutable scope of an owner's Start. A saved run is checked against both the saved program
 * and the live installation. It never carries permission for a particular world edit. */
record LaserRun(Start start, UUID dimension, long pos, String facing, Program program, Plot plot,
                Optics optics, @Nullable Receiver receiver) {
    static final RecordCodec<LaserRun> CODEC = RecordCodec.builder(LaserRun.class)
        .append(new KeyedCodec<>("Start", Start.CODEC), LaserRun::start)
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), LaserRun::dimension)
        .append(new KeyedCodec<>("Controller", Codec.LONG), LaserRun::pos)
        .append(new KeyedCodec<>("Facing", Codec.STRING), LaserRun::facing)
        .append(new KeyedCodec<>("Program", Program.CODEC), LaserRun::program)
        .append(new KeyedCodec<>("Plot", Plot.CODEC), LaserRun::plot)
        .append(new KeyedCodec<>("Optics", Optics.CODEC), LaserRun::optics)
        .append(new KeyedCodec<>("Receiver", Receiver.CODEC), LaserRun::receiver)
        .build(LaserRun::new);

    record Start(UUID owner, UUID id) {
        static final RecordCodec<Start> CODEC = RecordCodec.builder(Start.class)
            .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), Start::owner)
            .append(new KeyedCodec<>("Id", Codec.UUID_STRING), Start::id)
            .build(Start::new);
    }

    // These optional fields keep legacy Starts valid only at their original full range.
    record Program(long aim, boolean power, String hunt, int depth, boolean repeat, boolean follow, @Nullable String huntRange) {
        static final RecordCodec<Program> CODEC = RecordCodec.builder(Program.class)
            .append(new KeyedCodec<>("Aim", Codec.LONG), Program::aim)
            .append(new KeyedCodec<>("Power", Codec.BOOLEAN), Program::power)
            .append(new KeyedCodec<>("Hunt", Codec.STRING), Program::hunt)
            .append(new KeyedCodec<>("Depth", Codec.INTEGER), Program::depth)
            .append(new KeyedCodec<>("Repeat", Codec.BOOLEAN), Program::repeat)
            .append(new KeyedCodec<>("Follow", Codec.BOOLEAN), Program::follow)
            .append(new KeyedCodec<>("HuntRange", Codec.STRING), Program::huntRange)
            .build(Program::new);
    }

    record Plot(boolean locked, long first, int width, int length) {
        static final RecordCodec<Plot> CODEC = RecordCodec.builder(Plot.class)
            .append(new KeyedCodec<>("Locked", Codec.BOOLEAN), Plot::locked)
            .append(new KeyedCodec<>("First", Codec.LONG), Plot::first)
            .append(new KeyedCodec<>("Width", Codec.INTEGER), Plot::width)
            .append(new KeyedCodec<>("Length", Codec.INTEGER), Plot::length)
            .build(Plot::new);
    }

    record Optics(int radius, boolean hunting, boolean harvest, boolean specimen, int yieldLevel, long[] mounts,
                  @Nullable Integer hunters) {
        static final RecordCodec<Optics> CODEC = RecordCodec.builder(Optics.class)
            .append(new KeyedCodec<>("Radius", Codec.INTEGER), Optics::radius)
            .append(new KeyedCodec<>("Hunting", Codec.BOOLEAN), Optics::hunting)
            .append(new KeyedCodec<>("Harvest", Codec.BOOLEAN), Optics::harvest)
            .append(new KeyedCodec<>("Specimen", Codec.BOOLEAN), Optics::specimen)
            .append(new KeyedCodec<>("Yield", Codec.INTEGER), Optics::yieldLevel)
            .append(new KeyedCodec<>("Mounts", Codec.LONG_ARRAY), Optics::mounts)
            .append(new KeyedCodec<>("Hunters", Codec.INTEGER), Optics::hunters)
            .build(Optics::new);

        boolean awaitingMounts(World world) {
            for (long mount : mounts) if (UpgradeRack.awaitingMount(world, mount)) return true;
            return false;
        }

        boolean matches(MiningMachine machine) {
            return radius == machine.radius() && hunting == machine.hunts() && harvest == machine.spareYoung()
                && specimen == machine.specimen() && yieldLevel == machine.yieldLevel()
                && (hunters == null || hunters == machine.hunters());
        }
    }

    /** The clicked frame and its underlying machine may be different blocks. Ignore working states. */
    record Receiver(long base, String controller, int rotation, String contact, @Nullable UUID identity) {
        static final RecordCodec<Receiver> CODEC = RecordCodec.builder(Receiver.class)
            .append(new KeyedCodec<>("Base", Codec.LONG), Receiver::base)
            .append(new KeyedCodec<>("Controller", Codec.STRING), Receiver::controller)
            .append(new KeyedCodec<>("Rotation", Codec.INTEGER), Receiver::rotation)
            .append(new KeyedCodec<>("Contact", Codec.STRING), Receiver::contact)
            .append(new KeyedCodec<>("Identity", Codec.UUID_STRING), Receiver::identity)
            .build(Receiver::new);

        Status check(World world, long hit) {
            int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
            var block = Blocks.withoutState(Blocks.type(world, bx, by, bz));
            if (block == null) return Status.UNLOADED;
            if (!block.getId().equals(controller)) return Status.BORDER_CHANGED;
            if (!Assemblies.isReady(world, bx, by, bz)) return Status.UNLOADED;
            var actual = read(world, hit, false);
            if (actual == null) return Status.UNLOADED;
            return equals(actual) ? Status.WORKING : Status.BORDER_CHANGED;
        }

        @Nullable
        static Receiver read(World world, long target, boolean bind) {
            int x = BlockPos.x(target), y = BlockPos.y(target), z = BlockPos.z(target);
            var contact = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (contact == null || contact.isUnknown()) return null;
            long base = Blocks.base(world, x, y, z);
            int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
            var block = Blocks.withoutState(Blocks.type(world, bx, by, bz));
            return block == null || block.isUnknown() ? null
                : new Receiver(base, block.getId(), Blocks.rotation(world, bx, by, bz).index(), contact.getId(),
                    LaserEndpoint.identity(world, base, bind));
        }
    }

    @Nullable
    static LaserRun start(World world, long controller, Direction front, MiningMachine m, PlayerRef operator) {
        var p = m.plan;
        Receiver receiver = null;
        var supply = QuarryWork.supply(world, controller, front, m);
        if (p.power && supply == null) return null;
        if (supply != null) {
            long target = supply.hit();
            var observed = Receiver.read(world, target, false);
            if (observed == null || !LaserTools.receiver(world, controller, target)) return null;
            long base = observed.base();
            var ref = supply.installation();
            var owner = p.owner;
            var program = p.program();
            int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
            // The installation marker is a world edit. Both the clicked port and its base must
            // still be the same authorized receiver after the normal protection callbacks.
            if (!FieldImpact.use(world, target, owner, MiningMachines.LASER, "Power")
                    || base != target && !FieldImpact.use(world, base, owner, MiningMachines.LASER, "Power")
                    || MiningMachines.at(world, x, y, z) != m || p != m.plan || m.running()
                    || !owner.equals(p.owner) || !program.equals(p.program()) || !Assemblies.isReady(world, x, y, z)
                    || !QuarryWork.present(world, operator, controller, 8) || !m.stillFitted(world, controller)
                    || WorkArea.find(world, controller, front, 2, MiningTargets.BORDER).present()
                    || front != Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1))
                    || ref != null && !ref.isValid() || !observed.equals(Receiver.read(world, target, false))
                    || !supply.equals(QuarryWork.supply(world, controller, front, m))) return null;
            receiver = Receiver.read(world, target, true);
            if (receiver == null || ref != null && receiver.identity == null) return null;
        }
        var start = new Start(p.owner, UUID.randomUUID());
        if (!LaserEndpoint.start(world, controller, start.id())) return null;
        if (supply != null && !p.power) {
            long hit = supply.hit();
            p.aim = BlockPos.pack(BlockPos.x(hit) - BlockPos.x(controller), BlockPos.y(hit) - BlockPos.y(controller),
                BlockPos.z(hit) - BlockPos.z(controller));
            p.power = true;
        }
        return new LaserRun(start, world.getWorldConfig().getUuid(), controller, front.name(),
            p.program(), p.plot(), new Optics(m.radius(), m.hunts(), m.spareYoung(), m.specimen(), m.yieldLevel(),
                m.mountPositions(), m.hunts() && m.huntRange() == MiningMachine.HuntRange.FITTINGS ? m.hunters() : null), receiver);
    }

    @Nullable
    Direction front() {
        for (var face : Direction.ALL) if (face.dy == 0 && face.name().equals(facing)) return face;
        return null;
    }

    boolean at(UUID world, long controller, Direction direction) {
        return dimension.equals(world) && pos == controller && direction != null && direction.name().equals(facing);
    }

    boolean matches(QuarryPlan p) {
        return start != null && start.id != null && start.owner != null && start.owner.equals(p.owner)
            && dimension != null && front() != null
            && p.program().equals(program) && p.plot().equals(plot) && optics != null
            // Two machine cells and at most seven extenders, each with six neighbours.
            && optics.mounts != null && optics.mounts.length <= 9 * Direction.ALL.length
            && (optics.hunting && p.huntRange == MiningMachine.HuntRange.FITTINGS
                ? optics.hunters != null && optics.hunters > 0 : optics.hunters == null)
            && optics.radius >= 0 && optics.radius <= MiningTargets.RANGE
            && p.power == (receiver != null) && (!p.power || p.aim != 0 && !p.locked())
            && (!p.locked() || p.width > 0 && p.width <= MiningTargets.BORDER - 2
                && p.length > 0 && p.length <= MiningTargets.BORDER - 2 && p.boundTo(dimension, pos, front()))
            && validFocus(p.focus);
    }

    /** Follow can legitimately keep cutting around a centre that is now air. Never accept
     * a saved centre that the original beam could not have acquired. */
    private boolean validFocus(long focus) {
        if (focus == 0) return true;
        if (!program.follow || optics.radius == 0 || optics.hunting || program.power || plot.locked
                || focus == pos || BlockPos.y(focus) < 1 || BlockPos.y(focus) >= ChunkUtil.HEIGHT) return false;
        long dx = BlockPos.x(focus) - BlockPos.x(pos), dy = BlockPos.y(focus) - BlockPos.y(pos);
        long dz = BlockPos.z(focus) - BlockPos.z(pos);
        if (dx * dx + dy * dy + dz * dz > MiningTargets.RANGE * MiningTargets.RANGE) return false;
        if (program.aim == 0) {
            var direction = front();
            return dy == 0 && dx * direction.dz == dz * direction.dx && dx * direction.dx + dz * direction.dz >= 2;
        }
        var from = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        var end = new Vector3d(BlockPos.x(program.aim), BlockPos.y(program.aim), BlockPos.z(program.aim))
            .normalize(MiningTargets.RANGE).add(from);
        return !MiningRay.clearPath(from, end, cell -> cell != focus);
    }
}
