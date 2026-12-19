package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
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
    public static final int CAPTURE_COST = 5_000;
    static final Set<String> BLOCKS = Set.of(LOOM, HATCHERY, ARCHIVE);
    static final Set<String> STONES = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Marble");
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
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(type) {});
        registry.registerSystem(new KeepEnergy<>(type, BLOCKS, ArcaneMachine::setEnergy) {});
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

    private static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var machine = at(world, x, y, z);
        if (machine == null) return;
        String idle = Assemblies.idleState(world, x, y, z);
        boolean vault = machine.kind() == Kind.VAULT;
        machine.begin(vault && idle != null ? Cores.quality(world, x, y, z) : 1,
            idle == null || SignalInputs.level(world, x, y, z) > 0);
        if (idle == null) {
            machine.offer = "";
            return;
        }
        if (vault) {
            if (!machine.offer.isEmpty() && !offered(world, x, y, z, machine)) machine.offer = "";
            long given = EnergyLookup.pushToNeighbours(world, x, y, z, machine.extract(5000, true));
            if (given > 0) {
                machine.extract(given, false);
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

    /** Called after a successful placement on the lid, never by a client-supplied page action. */
    public static boolean offer(World world, int x, int y, int z, UUID user) {
        var machine = at(world, x, y, z);
        if (machine == null || machine.kind() != Kind.VAULT || !machine.owner(user)
                || !machine.captured().isEmpty() || !Assemblies.isReady(world, x, y, z)) return false;
        var block = Blocks.type(world, x, y + 1, z);
        if (block == null || !STONES.contains(block.getId())) return false;
        machine.offer = block.getId();
        machine.expiry = world.getTick() + 60L * world.getTps();
        return true;
    }

    private static boolean offered(World world, int x, int y, int z, ArcaneMachine machine) {
        var block = Blocks.type(world, x, y + 1, z);
        return !machine.offer.isEmpty() && world.getTick() <= machine.expiry && block != null && machine.offer.equals(block.getId())
            && block.getBlockEntity() == null && !block.isState() && block.getItem() != null
            && machine.offer.equals(block.getItem().getId());
    }

    /** Only take a loose, freshly offered stone. Leave all other terrain, fixtures and block entities alone. */
    public static boolean capture(World world, int x, int y, int z, UUID user) {
        var machine = at(world, x, y, z);
        if (machine == null || machine.kind() != Kind.VAULT || !machine.owner(user)
                || !machine.captured().isEmpty() || !Assemblies.isReady(world, x, y, z)
                || machine.getAmount() < CAPTURE_COST || SignalInputs.level(world, x, y, z) != 0
                || !offered(world, x, y, z, machine)) return false;
        long pos = BlockPos.pack(x, y + 1, z);
        if (!BlockMotion.movable(world, pos) || BlockMotion.occupied(world, pos)) return false;
        for (var face : Direction.ALL) {
            if (face != Direction.DOWN && !BlockMotion.clear(world, BlockPos.offset(pos, face.dx, face.dy, face.dz))) {
                return false;
            }
        }
        String stone = machine.offer;
        if (!Blocks.place(world, x, y + 1, z, "air", Direction.UP)) return false;
        machine.capture(stone);
        BlockEntities.markChanged(world, x, y, z);
        ChargeStations.sound(world, "Transfer", x + .5, y + 1, z + .5, .4f, .72f);
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var machine = at(world, x, y, z);
        if (machine == null) return;
        lines.add(switch (machine.kind()) {
            case RUNE -> "F · Fit tools or armour and Rune Crystals. Recover returns one crystal per rank.";
            case HATCH -> "F · Project friendly animals. Leave two clear cells above and stay within 16 blocks.";
            case VAULT -> machine.captured().isEmpty()
                ? "F · Claim the safe, place Stone on the clear lid and capture it within a minute."
                : "Stone held · " + Format.number(machine.fittedCapacity()) + " E capacity from cores and incoming power.";
        });
        String ports = !machine.pipes() ? "Pipes closed · owner can enable with F"
            : machine.kind() == Kind.HATCH ? "Pipes open · feed crystals above or beside"
            : "Pipes open · feed above or beside, collect below";
        lines.add(ports + " · Signal pauses work");
        if (machine.kind() == Kind.HATCH) {
            lines.add(machine.species() + " · 1 crystal and 12,000 E each · Six nearby creatures stop hatching");
        } else if (machine.kind() == Kind.VAULT) {
            lines.add((machine.shared() ? "Shared" : "Private") + " · 8 E per piped item · Wrench sets power sides");
        }
        if (machine.kind() != Kind.VAULT && machine.remaining() > 0) {
            lines.add(machine.remaining() + " queued · " + Math.round(machine.progress() * 100) + "% · "
                + Format.number(machine.cost()) + " E per cycle");
        }
    }
}
