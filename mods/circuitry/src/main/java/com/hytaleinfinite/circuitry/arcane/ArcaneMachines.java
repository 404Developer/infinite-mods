package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine.Kind;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.Cores;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Work, ownership checks, payment and block capture all run on the loaded controller's world thread. */
public final class ArcaneMachines {
    public static final String LOOM = "Circuitry_Rune_Loom";
    public static final String HATCHERY = "Circuitry_Hatchery";
    public static final String ARCHIVE = "Circuitry_Archive";
    public static final String GRAND = "Circuitry_Grand_Archive";
    public static final int CAPTURE_COST = 0;
    static final Set<String> BLOCKS = Set.of(LOOM, HATCHERY, ARCHIVE, GRAND);
    static final java.util.Map<String, Long> STONES = java.util.Map.of(
        "Rock_Stone", 60_000_000L, "Rock_Basalt", 65_000_000L, "Rock_Marble", 75_000_000L,
        "Rock_Quartzite", 100_000_000L, "Rock_Crystal_Purple_Block", 150_000_000L,
        "Rock_Crystal_Cyan_Block", 200_000_000L, "Rock_Crystal_Void_Block", 250_000_000L,
        "Rock_Crystal_Red_Block", 60_000_000L, "Circuitry_Prism_Dust_Block", 75_000_000L);
    private static ComponentType<ChunkStore, ArcaneMachine> type;

    private ArcaneMachines() {}

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(ArcaneMachine.class, "CircuitryArcane", ArcaneMachine.CODEC);
        for (var id : BLOCKS) CarriedComponent.register(id, type);
        EnergyLookup.registerComponent(type);
        ItemLookup.registerComponent(type);
        Inspector.register(ArcaneMachines::inspect);
        for (String id : BLOCKS) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                var station = at(world, x, y, z);
                if (station == null) return null;
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, station.working() ? 1 : 0, 1);
                    case ITEMS -> SignalReadings.inventory(station.kind() == Kind.RUNE ? station.output() : station.input());
                    default -> null;
                };
            });
        }
        ArcaneAccess.setup(plugin);
        ArcanePage.setup(plugin);
        SoulMachines.setup(plugin);
        SoulPage.setup(plugin);
    }

    public static void start(JavaPlugin plugin) {
        SoulMachines.start(plugin);
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, BLOCKS, ArcaneMachine::setEnergy) {
            @Override
            protected long restoreCapacity(ArcaneMachine block, EnergyStorage storage) {
                return block.portableCapacity();
            }
        });
        registry.registerSystem(new ScatterOnBreak<>(type, ArcaneMachine::contents, true) {});
        var tracker = new BlockTracker(type) {};
        registry.registerSystem(tracker);
        WorldTicks.register(world -> {
            long[] stations = tracker.positions(world);
            Arrays.sort(stations);
            for (long pos : stations) tick(world, pos);
            Runes.tick(world);
        });
    }

    /** The given position must be the actual controller, never another part of the same assembly. */
    @Nullable
    public static ArcaneMachine at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public static long laser(World world, int x, int y, int z, long amount, boolean simulate) {
        if (!world.isInThread() || amount <= 0) return 0;
        long base = Blocks.base(world, x, y, z);
        var machine = at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        return machine == null ? 0 : machine.illuminate(amount, simulate);
    }

    private static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var machine = at(world, x, y, z);
        if (machine == null) return;
        String idle = Assemblies.idleState(world, x, y, z);
        boolean vault = machine.kind() == Kind.VAULT;
        if (vault) machine.sample(world.getTps());
        machine.begin(vault && idle != null ? Cores.quality(world, x, y, z) : 1,
            idle == null || SignalInputs.level(world, x, y, z) > 0);
        if (idle == null) {
            machine.offer = null;
            return;
        }
        if (vault) {
            if (machine.offer != null && !offered(world, x, y, z, machine)) machine.offer = null;
            long given = EnergyLookup.distribute(world, x, y, z, machine.extract(machine.throughput(), true), machine,
                () -> at(world, x, y, z) == machine && Assemblies.isReady(world, x, y, z));
            if (at(world, x, y, z) != machine) return;
            if (given > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
        } else if (machine.step(() -> Habitat.hatch(world, machine, x, y, z))) {
            BlockEntities.markChanged(world, x, y, z);
            if (machine.state() == ArcaneMachine.State.DONE && !world.getPlayerRefs().isEmpty()) {
                boolean rune = machine.kind() == Kind.RUNE;
                ParticleUtil.spawnParticleEffect(rune ? "Circuitry_Rune_Glint" : "Circuitry_Hatchery_Bloom",
                    new Vector3d(x + .5, y + (rune ? .82 : 1.1), z + .5), world.getEntityStore().getStore());
                ChargeStations.sound(world, "Transfer", x + .5, y + .6, z + .5, .32f, rune ? 1.25f : .92f);
            }
        }
        Blocks.setState(world, x, y, z, machine.working() ? "Working" : idle);
    }

    private static int lid(World world, int x, int y, int z) {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        return y + (block != null && GRAND.equals(block.getId()) ? 2 : 1);
    }

    /** Called after a successful placement on the lid, never by a client-supplied page action. */
    public static boolean offer(World world, int x, int y, int z, UUID user) {
        if (!world.isInThread()) return false;
        var machine = at(world, x, y, z);
        if (machine == null || machine.kind() != Kind.VAULT || !machine.owner(user) || machine.transferring
                || !machine.captured().isEmpty() || !Assemblies.isReady(world, x, y, z)) return false;
        var block = Blocks.type(world, x, lid(world, x, y, z), z);
        if (block == null || !STONES.containsKey(block.getId())) return false;
        machine.offer = new ArcaneMachine.Offer(block.getId(), world.getTick() + 60L * world.getTps());
        return true;
    }

    private static boolean offered(World world, int x, int y, int z, ArcaneMachine machine) {
        var block = Blocks.type(world, x, lid(world, x, y, z), z);
        var offer = machine.offer;
        return offer != null && world.getTick() <= offer.expiry() && block != null && offer.item().equals(block.getId())
            && block.getBlockEntity() == null && !block.isState() && block.getItem() != null
            && offer.item().equals(block.getItem().getId());
    }

    /** Only take a loose, freshly offered stone. Leave all other terrain, fixtures and block entities alone. */
    public static boolean capture(World world, int x, int y, int z, UUID user) {
        if (!world.isInThread()) return false;
        var machine = at(world, x, y, z);
        if (machine == null || machine.transferring || !machine.owner(user)) return false;
        int top = lid(world, x, y, z);
        var offer = machine.offer;
        if (offer == null || !ready(world, x, y, z, machine, top)) return false;
        machine.transferring = true;
        try {
            if (!ArchiveAccess.approve(world, x, y, z, top, user) || machine != at(world, x, y, z)
                    || machine.offer != offer || !machine.owner(user) || !ready(world, x, y, z, machine, top)
                    || !Blocks.place(world, x, top, z, "air", Direction.UP)) return false;
            machine.capture(offer.item());
            BlockEntities.markChanged(world, x, y, z);
            ChargeStations.sound(world, "Transfer", x + .5, y + 1, z + .5, .4f, .72f);
            return true;
        } finally {
            machine.transferring = false;
        }
    }

    private static boolean ready(World world, int x, int y, int z, ArcaneMachine machine, int top) {
        if (machine.kind() != Kind.VAULT || !machine.captured().isEmpty() || !Assemblies.isReady(world, x, y, z)
                || top != lid(world, x, y, z) || SignalInputs.level(world, x, y, z) != 0
                || !offered(world, x, y, z, machine)) return false;
        long pos = BlockPos.pack(x, top, z);
        if (!BlockMotion.movable(world, pos) || !BlockMotion.intact(world, pos) || BlockMotion.occupied(world, pos)
                || !Blocks.finish(world, x, top, z).isEmpty()) return false;
        for (var face : Direction.ALL) {
            if (face != Direction.DOWN && !BlockMotion.clear(world, BlockPos.offset(pos, face.dx, face.dy, face.dz))) {
                return false;
            }
        }
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var machine = at(world, x, y, z);
        if (machine == null) return;
        lines.add(switch (machine.kind()) {
            case RUNE -> "F · Fit tools or armour and Rune Crystals. Recover returns one crystal per rank.";
            case HATCH -> "F · Project friendly animals. Leave two clear cells above and stay within 16 blocks.";
            case VAULT -> machine.captured().isEmpty()
                ? "F · Capture stone, a crystal block or a Prism Dust Block on the lid within a minute. No power needed."
                : "Pattern held · Lasers increase capacity";
        });
        String ports = !machine.pipes() ? "Pipes closed · owner can enable with F"
            : machine.itemFaces().all() ? "Pipes open · all faces"
            : machine.kind() == Kind.HATCH ? "Pipes open · feed crystals above or beside"
            : "Pipes open · feed above or beside, collect below";
        lines.add(ports + " · Signal pauses work");
        if (machine.kind() == Kind.HATCH) {
            lines.add(machine.species() + " · 1 crystal and 12,000 E each · Six nearby creatures stop hatching");
        } else if (machine.kind() == Kind.VAULT) {
            lines.add(Format.number(machine.fittedCapacity()) + " E · " + Format.number(machine.throughput()) + " E/t each way");
            lines.add((machine.shared() ? "Shared" : "Private") + " · 8 E per piped item · Wrench sets power sides");
        }
        if (machine.kind() != Kind.VAULT && machine.remaining() > 0) {
            lines.add(machine.remaining() + " queued · " + Math.round(machine.progress() * 100) + "% · "
                + Format.number(machine.cost()) + " E per cycle");
        }
    }
}
