package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * The machines of one world that are built from parts (see {@link Assembly}). It puts each of them
 * together once all its parts are in place, and takes it apart when one's gone. While it's
 * together, a machine and its parts count as one block: see {@link Blocks#base}.
 *
 * <p>Whether a machine's built is told by the state of its block, so there's nothing more to save.
 * Runs on the world's thread.
 */
public final class Assemblies {
    /** Fallback reconciliation of loose blocks and machines without a placement event. */
    private static final int CHECK_EVERY = 30;
    private static final long[] NONE = {};

    private static final WorldCache<Assemblies> WORLDS = new WorldCache<>();

    private final World world;
    /** The machines that have been awake since their chunk was loaded, by where each has its place. */
    private final Long2ObjectOpenHashMap<Machine> machines = new Long2ObjectOpenHashMap<>();
    /** The place of the machine that each part's built into, by where the part is. */
    private final Long2LongOpenHashMap builtIn = new Long2LongOpenHashMap();
    /** Where there are parts, built in or not, that are awake. */
    private final LongOpenHashSet parts = new LongOpenHashSet();
    /** Parts outside loaded chunks when their machine was dismantled. */
    private final LongOpenHashSet releaseOnLoad = new LongOpenHashSet();
    private final AssemblyOutlines outlines;
    /** Whether a machine or a part has come or gone since they were last looked over. */
    private boolean changed;
    private long tick;

    private Assemblies(World world) {
        this.world = world;
        this.outlines = new AssemblyOutlines(this, world);
    }

    /** A machine, built or not. */
    private static final class Machine {
        /** Where its parts are, if it's built. */
        @Nullable
        long[] parts;
        /** Mean tier of the installed graded parts. Zero until all required spots can be verified. */
        float quality;
        /** How much longer it takes to unfold, in ticks. */
        int unfolding;
        /** Ticks left when the parts finish fitting together, or zero for a single animation. */
        int unfoldAt;
        /** Last observed block assets. These hold no chunk or block entity references. */
        @Nullable
        BlockType controller;
        @Nullable
        BlockType[] fitted;
        /** A saved assembly can span a chunk boundary. Wait for every part before running it. */
        boolean verified;
    }

    /**
     * A part that a machine still needs.
     *
     * @param pos where it goes, packed
     * @param part the id of the block that goes there
     * @param clear whether there's nothing in the way of it
     */
    public record Missing(long pos, @Nonnull String part, boolean clear) {
        /** True for the requested block itself or any of its registered tiers, even if the site is obstructed. */
        public boolean accepts(@Nullable String block) {
            return AssemblyPart.grade(part, block) >= 0;
        }
    }

    /** From the API plugin's setup: before block assets load, so blocks can name the components. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        Assembly.setComponentType(plugin.getChunkStoreRegistry().registerComponent(Assembly.class, Assembly.ID, Assembly.CODEC));
        AssemblyPart.setComponentType(plugin.getChunkStoreRegistry().registerComponent(AssemblyPart.class, AssemblyPart.ID, AssemblyPart.CODEC));
        plugin.getCodecRegistry(Interaction.CODEC).register(AssemblyInteraction.ID, AssemblyInteraction.class, AssemblyInteraction.CODEC);
        Inspector.register(Assemblies::inspect);
    }

    /** From the API plugin's start: before energy's, so that it finds machines as they are now. */
    public static void start(@Nonnull JavaPlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new AssemblySystem<>(Assembly.getComponentType()) {
            @Override
            protected void changed(Assemblies assemblies, long pos, boolean there) {
                if (there) {
                    assemblies.machines.computeIfAbsent(pos, p -> new Machine());
                }
                assemblies.changed = true;
            }
        });
        plugin.getChunkStoreRegistry().registerSystem(new AssemblySystem<>(AssemblyPart.getComponentType()) {
            @Override
            protected void changed(Assemblies assemblies, long pos, boolean there) {
                if (there) {
                    assemblies.parts.add(pos);
                } else {
                    assemblies.parts.remove(pos);
                }
                assemblies.changed = true;
            }
        });
        plugin.getEntityStoreRegistry().registerSystem(new AssemblyOutlines.PlacingSystem());
        WorldTicks.register(world -> {
            Assemblies assemblies = WORLDS.get(world);
            if (assemblies != null) {
                assemblies.tick();
            }
        });
    }

    @Nonnull
    public static Assemblies of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, Assemblies::new);
    }

    // --- for other code -----------------------------------------------------------------------

    /** Where the machine that the block at {@code pos} is built into has its place; {@code pos} itself, if it's built into none. */
    public static long base(@Nonnull World world, long pos) {
        Assemblies assemblies = WORLDS.get(world);
        return assemblies == null ? pos : assemblies.builtIn.getOrDefault(pos, pos);
    }

    /** Where the parts of the machine at {@code pos} are; none, if there's no machine there, or it isn't built. */
    @Nonnull
    public static long[] parts(@Nonnull World world, long pos) {
        Assemblies assemblies = WORLDS.get(world);
        Machine machine = assemblies == null ? null : assemblies.machines.get(pos);
        return machine == null || machine.parts == null ? NONE : machine.parts;
    }

    /** Average installed tier at a finished controller or one of its parts. Zero for no verified rating. */
    public static float quality(@Nonnull World world, long pos) {
        Assemblies assemblies = WORLDS.get(world);
        if (assemblies == null) {
            return 0;
        }
        Machine machine = assemblies.machines.get(assemblies.builtIn.getOrDefault(pos, pos));
        return machine == null || machine.parts == null || machine.unfolding > 0 ? 0 : machine.quality;
    }

    /**
     * Whether the block at x, y, z is ready to work, so far as its parts go: if it's a machine that's
     * built from any, whether it has them all and has unfolded.
     */
    public static boolean isReady(@Nonnull World world, int x, int y, int z) {
        BlockType block = Blocks.type(world, x, y, z);
        if (block == null) {
            return false;
        }
        if (Assembly.of(block) == null) {
            return true;
        }
        Assemblies assemblies = WORLDS.get(world);
        Machine machine = assemblies == null ? null : assemblies.machines.get(BlockPos.pack(x, y, z));
        return machine != null && machine.parts != null && machine.verified && machine.unfolding == 0;
    }

    /**
     * The state that the machine at x, y, z is in when it's not at work: {@link Assembly#BUILT} for
     * one that's built from parts, and {@link Blocks#DEFAULT_STATE} for any other. Null if it isn't
     * {@link #isReady ready}, so does nothing, and its state's not to be touched.
     */
    @Nullable
    public static String idleState(@Nonnull World world, int x, int y, int z) {
        if (!isReady(world, x, y, z)) {
            return null;
        }
        return Assembly.of(Blocks.type(world, x, y, z)) == null ? Blocks.DEFAULT_STATE : Assembly.BUILT;
    }

    /** Whether the machine at x, y, z has all its parts built in, though it may still be unfolding. */
    public boolean isBuilt(int x, int y, int z) {
        Machine machine = machines.get(BlockPos.pack(x, y, z));
        return machine != null && machine.parts != null;
    }

    /** The parts that the machine at x, y, z still needs, in the order to build them in. */
    @Nonnull
    public List<Missing> missing(int x, int y, int z) {
        Assembly assembly = Assembly.of(Blocks.type(world, x, y, z));
        if (assembly == null) {
            return List.of();
        }
        List<Missing> missing = new ArrayList<>();
        long pos = BlockPos.pack(x, y, z);
        RotationTuple rotation = Blocks.rotation(world, x, y, z);
        for (Blueprint.Spot spot : assembly.blueprint().spots()) {
            long at = spot.at(pos, rotation);
            BlockType there = type(at);
            if (there != null && gradeAt(there, at, spot.part(), pos) < 0) {
                // An empty collision model may still carry an active crop or belong to a
                // multi-cell fixture. Its contents and supporting block remain with its owner.
                int ax = BlockPos.x(at), ay = BlockPos.y(at), az = BlockPos.z(at);
                boolean clear = Blocks.isClear(there) && Blocks.origin(world, ax, ay, az) == at
                    && BlockModule.getBlockEntity(world, ax, ay, az) == null;
                missing.add(new Missing(at, spot.part(), clear));
            }
        }
        return missing;
    }

    /** The places of the machines that aren't built, and are awake. */
    @Nonnull
    List<Long> unbuilt() {
        List<Long> unbuilt = new ArrayList<>();
        machines.forEach((pos, machine) -> {
            if (machine.parts == null && isAwake(pos)) {
                unbuilt.add(pos);
            }
        });
        return unbuilt;
    }

    /** Shows a player, for a while, where the parts go that a machine still needs. */
    void showTo(@Nonnull PlayerRef player, long machine) {
        outlines.watch(player, machine);
    }

    @Nonnull
    AssemblyOutlines outlines() {
        return outlines;
    }

    /** Parts by number, as players read them: "10x Machine Frame, 6x Piston". */
    @Nonnull
    static String list(@Nonnull List<Missing> missing, @Nonnull String language, boolean alternatives) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        missing.forEach(part -> counts.merge(part.part, 1, Integer::sum));
        return counts.entrySet().stream()
            .map(count -> count.getValue() + "x " + AssemblyPart.name(count.getKey(), language, alternatives))
            .collect(Collectors.joining(", "));
    }

    // --- putting them together ----------------------------------------------------------------

    private void tick() {
        tick++;
        boolean review = changed || tick % CHECK_EVERY == 0;
        changed = false;
        for (var pending = releaseOnLoad.iterator(); pending.hasNext();) {
            long part = pending.nextLong();
            if (type(part) != null) {
                pending.remove();
                checkPart(part, false);
                review = true;
            }
        }
        long[] positions = machines.keySet().toLongArray();
        for (long pos : positions) {
            if (review || needsCheck(pos, machines.get(pos))) {
                check(pos);
            }
        }
        if (review) {
            for (long pos : parts.toLongArray()) {
                checkPart(pos, true);
            }
        }
        for (long pos : positions) {
            Machine machine = machines.get(pos);
            if (machine == null || !machine.verified || machine.unfolding == 0) {
                continue;
            }
            if (--machine.unfolding == 0) {
                setState(pos, Assembly.BUILT);
            } else if (machine.unfolding == machine.unfoldAt) {
                setState(pos, Assembly.UNFOLD);
            }
        }
        outlines.tick(tick);
    }

    /**
     * A break can precede its block entity notification. Compare the installed blocks on each
     * world tick so a missing part cannot leave a working model or finish an interrupted fit.
     */
    private boolean needsCheck(long pos, Machine machine) {
        if (type(pos) != machine.controller) {
            return true;
        }
        if (machine.parts != null) {
            for (int i = 0; i < machine.parts.length; i++) {
                if (type(machine.parts[i]) != machine.fitted[i]) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Puts a machine together if it has all its parts now, or takes it apart if it doesn't. */
    private void check(long pos) {
        Machine machine = machines.get(pos);
        BlockType type = type(pos);
        machine.controller = type;
        Assembly assembly = Assembly.of(type);
        if (assembly == null) {
            if (type == null) {
                // A visible end can still lose a part while its controller sleeps across a border.
                if (watchLoadedEnd(machine)) {
                    return;
                }
            } else {
                takeApart(machine); // It's been broken.
            }
            machines.remove(pos);
            return;
        }
        if (!isAwake(pos)) {
            machine.quality = 0;
            machine.verified = false;
            machine.controller = null; // Try again as soon as the block entity is available.
            return;
        }
        boolean whole = true;
        boolean certain = true;
        List<Blueprint.Spot> extensions = null;
        int sum = 0;
        int graded = 0;
        String current = state(pos);
        boolean shown = showsAssembly(current);
        RotationTuple rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        List<Blueprint.Spot> spots = assembly.blueprint().spots();
        // A replacement or turn between checks can change the ordered correspondence to the plan.
        if (machine.parts != null && (!shown || machine.parts.length != spots.size())) {
            takeApart(machine);
        }
        for (int i = 0; i < spots.size(); i++) {
            Blueprint.Spot spot = spots.get(i);
            long at = spot.at(pos, rotation);
            if (machine.parts != null && machine.parts[i] != at) {
                takeApart(machine);
            }
            if (!inBounds(at)) {
                whole = false;
                break;
            }
            BlockType there = type(at);
            if (there == null) {
                if (builtIn.getOrDefault(at, pos) != pos) {
                    whole = false;
                    break;
                }
                certain = false; // Not loaded.
                continue;
            }
            int grade = gradeAt(there, at, spot.part(), pos);
            if (grade < 0) {
                if (there == BlockType.EMPTY && AssemblyPart.integral(BlockType.getAssetMap().getAsset(spot.part()))
                        && !builtIn.containsKey(at) && !BlockMotion.occupied(world, at)) {
                    if (extensions == null) extensions = new ArrayList<>();
                    extensions.add(spot);
                    continue;
                }
                if (!replace(there, at, spot.part(), pos)) {
                    whole = false;
                    break;
                }
                grade = AssemblyPart.grade(spot.part(), spot.part());
            }
            if (grade > 0) {
                sum += grade;
                graded++;
            }
        }
        if (whole && extensions != null) {
            whole = certain && extend(pos, rotation, extensions);
        }
        if (!whole || (!shown && !certain)) {
            boolean saved = machine.parts == null && !Blocks.DEFAULT_STATE.equals(current);
            takeApart(machine);
            setState(pos, Blocks.DEFAULT_STATE);
            if (saved) {
                // No ownership map yet on load. Restore surviving parts of incomplete saves,
                // including old Fold animations, without taking a neighbour's fitted parts.
                for (Blueprint.Spot spot : spots) {
                    long at = spot.at(pos, rotation);
                    if (!inBounds(at)) {
                        continue;
                    }
                    BlockType there = type(at);
                    if (there == null) {
                        releaseOnLoad.add(at);
                    } else if (AssemblyPart.grade(spot.part(), Blocks.withoutState(there).getId()) >= 0) {
                        checkPart(at, false);
                    }
                }
            }
            return;
        }
        if (machine.parts != null && machine.verified != certain) {
            refresh(pos);
        }
        machine.verified = certain;
        // Never infer a bonus from just the loaded half of a machine across a chunk boundary.
        machine.quality = certain && graded > 0 ? (float) sum / graded : 0;
        putTogether(pos, machine, assembly, rotation, shown, AssemblyPart.builtState(Blocks.withoutState(type).getId()));
        machine.controller = type(pos);
    }

    /** Keep watching a partially loaded machine only while at least one fitted part is visible. */
    private boolean watchLoadedEnd(Machine machine) {
        if (machine.parts == null) {
            return false;
        }
        machine.verified = false;
        machine.quality = 0;
        boolean any = false;
        for (int i = 0; i < machine.parts.length; i++) {
            long part = machine.parts[i];
            BlockType there = type(part);
            machine.fitted[i] = there;
            if (there != null) {
                if (AssemblyPart.of(there) == null || !AssemblyPart.isBuiltState(state(part))) {
                    takeApart(machine);
                    return false;
                }
                any = true;
            }
        }
        if (!any) {
            forget(machine);
        }
        return any;
    }

    private static boolean showsAssembly(String state) {
        return !Blocks.DEFAULT_STATE.equals(state) && !Assembly.FOLD.equals(state);
    }

    /** Filler cells and parts claimed by another controller cannot satisfy this spot. */
    private int gradeAt(BlockType there, long at, String part, long machine) {
        int grade = AssemblyPart.grade(part, Blocks.withoutState(there).getId());
        if (grade < 0 || Blocks.origin(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)) != at) {
            return -1;
        }
        if (builtIn.containsKey(at)) {
            return builtIn.get(at) == machine ? grade : -1;
        }
        // The owner can unload before a part on the other side of a chunk boundary. Let it
        // reclaim its saved parts before a newly placed neighbour can take them.
        if (there.isState() && AssemblyPart.isBuiltState(state(at)) && !showsAssembly(state(machine)) && mayBeBuiltIn(at, true)) {
            return -1;
        }
        return grade;
    }

    /**
     * Puts in the part that goes where the machine itself is, if it was placed before it was built
     * from parts, and was bigger then. Returns whether it was.
     */
    private boolean replace(BlockType there, long at, String part, long machine) {
        BlockType self = Blocks.withoutState(type(machine));
        return self != null && self == Blocks.withoutState(there)
            && Blocks.origin(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)) == machine
            && Blocks.placeOver(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at), part, Direction.UP);
    }

    /** @param shown whether its block already shows it built, as it does if its chunk has just loaded */
    private void putTogether(long pos, Machine machine, Assembly assembly, RotationTuple rotation,
                             boolean shown, @Nullable AssemblyPart.BuiltState selector) {
        if (machine.parts == null) {
            machine.parts = assembly.blueprint().spots().stream().mapToLong(spot -> spot.at(pos, rotation)).toArray();
            machine.fitted = new BlockType[machine.parts.length];
            for (long part : machine.parts) {
                builtIn.put(part, pos);
            }
            if (!shown) {
                unfold(pos, machine, assembly);
            } else {
                String saved = state(pos);
                if (Assembly.UNFOLD.equals(saved) || Assembly.FIT.equals(saved)) {
                    setState(pos, Assembly.BUILT); // It was unfolding when it was last saved.
                }
            }
            refresh(pos);
        }
        // Check every loaded part, including older saves with plain Built and parts that just woke.
        List<Blueprint.Spot> spots = assembly.blueprint().spots();
        for (int i = 0; i < machine.parts.length; i++) {
            long part = machine.parts[i];
            if (type(part) == null) {
                machine.fitted[i] = null;
                continue;
            }
            String variant = Assembly.BUILT;
            if (selector != null) {
                RotationTuple placed = Blocks.rotation(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part));
                variant = selector.select(spots.get(i), rotation, placed);
            }
            if (!AssemblyPart.isBuiltState(variant) || !setState(part, variant)) {
                setState(part, Assembly.BUILT);
            }
            machine.fitted[i] = type(part);
        }
    }

    private void unfold(long pos, Machine machine, Assembly assembly) {
        int ticks = Math.round(assembly.unfoldTime() * world.getTps());
        int fit = Math.round(assembly.fitTime() * world.getTps());
        BlockType type = type(pos);
        boolean fitting = fit > 0 && fit < ticks && type != null && type.getBlockForState(Assembly.UNFOLD) != null
            && setState(pos, Assembly.FIT);
        if (fitting || ticks > 0 && setState(pos, Assembly.UNFOLD)) {
            machine.unfoldAt = fitting ? ticks - fit : 0;
            machine.unfolding = ticks;
        } else {
            setState(pos, Assembly.BUILT);
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(assembly.sound(), -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, BlockPos.x(pos) + 0.5, BlockPos.y(pos) + 0.5, BlockPos.z(pos) + 0.5, store);
        }
        if (!assembly.particles().isEmpty()) {
            for (long part : machine.parts) {
                Vector3d middle = new Vector3d(BlockPos.x(part) + 0.5, BlockPos.y(part) + 0.5, BlockPos.z(part) + 0.5);
                ParticleUtil.spawnParticleEffect(assembly.particles(), middle, store);
            }
        }
    }

    /** Leaves a machine's parts as blocks of their own again. */
    private void takeApart(Machine machine) {
        long[] were = forget(machine);
        // A neighbour checked earlier in this pass may have been waiting for these parts.
        if (were.length > 0) {
            changed = true;
        }
        for (long part : were) {
            if (type(part) == null) {
                releaseOnLoad.add(part);
            } else {
                show(part);
            }
        }
    }

    /** Forgets where a machine's parts are, and returns it. */
    private long[] forget(Machine machine) {
        long[] were = machine.parts == null ? NONE : machine.parts;
        machine.parts = null;
        machine.fitted = null;
        machine.verified = false;
        machine.quality = 0;
        machine.unfolding = 0;
        machine.unfoldAt = 0;
        long pos = 0;
        for (long part : were) {
            pos = builtIn.remove(part);
        }
        if (were.length > 0) {
            refresh(pos);
        }
        return were;
    }

    /**
     * A loose orphan may have an owner in an unloaded chunk. For a known dismantled plan we
     * need only check for another owner in view, so a nearby chunk edge cannot hide loose parts.
     */
    private void checkPart(long pos, boolean includeUnloaded) {
        if (!builtIn.containsKey(pos) && AssemblyPart.isBuiltState(state(pos)) && !mayBeBuiltIn(pos, includeUnloaded)) {
            show(pos);
        }
    }

    /** Whether a part that's hidden may be in a machine that hasn't been looked over: one asleep, or not loaded. */
    private boolean mayBeBuiltIn(long part, boolean includeUnloaded) {
        for (int dx = -Blueprint.REACH; dx <= Blueprint.REACH; dx++) {
            for (int dy = -Blueprint.REACH; dy <= Blueprint.REACH; dy++) {
                for (int dz = -Blueprint.REACH; dz <= Blueprint.REACH; dz++) {
                    long pos = BlockPos.offset(part, dx, dy, dz);
                    if (!inBounds(pos)) {
                        continue;
                    }
                    BlockType type = type(pos);
                    if (type == null && includeUnloaded) {
                        return true;
                    }
                    Assembly assembly = Assembly.of(type);
                    if (assembly == null || !showsAssembly(state(pos))) {
                        continue;
                    }
                    RotationTuple rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                    if (assembly.blueprint().spots().stream().anyMatch(spot -> spot.at(pos, rotation) == part)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Install only after the entire plan has been checked, and roll back a partial placement. */
    private boolean extend(long pos, RotationTuple rotation, List<Blueprint.Spot> extensions) {
        int placed = 0;
        for (var spot : extensions) {
            long at = spot.at(pos, rotation);
            if (type(at) != BlockType.EMPTY || !Blocks.place(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at),
                    spot.part(), Direction.UP)) {
                for (int i = 0; i < placed; i++) {
                    long undo = extensions.get(i).at(pos, rotation);
                    if (AssemblyPart.integral(type(undo))) withdraw(undo);
                }
                return false;
            }
            placed++;
        }
        return true;
    }

    private void withdraw(long part) {
        Blocks.place(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part), "air", Direction.UP);
    }

    private void show(long part) {
        if (AssemblyPart.of(type(part)) != null && AssemblyPart.isBuiltState(state(part))) {
            if (AssemblyPart.integral(type(part))) withdraw(part);
            else setState(part, Blocks.DEFAULT_STATE);
        }
    }

    // --- blocks -------------------------------------------------------------------------------

    /** Space below the floor or above the ceiling cannot hide a sleeping controller. */
    private boolean inBounds(long pos) {
        int y = BlockPos.y(pos);
        return y >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(BlockPos.x(pos)),
            ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(BlockPos.z(pos)));
    }

    /** Has the cables look again at what a machine fills. */
    private void refresh(long machine) {
        EnergyNetworks.of(world).refresh(BlockPos.x(machine), BlockPos.y(machine), BlockPos.z(machine));
    }

    private boolean isAwake(long machine) {
        ComponentType<ChunkStore, Assembly> type = Assembly.getComponentType();
        return BlockEntities.get(type, world, BlockPos.x(machine), BlockPos.y(machine), BlockPos.z(machine)) != null;
    }

    @Nullable
    private BlockType type(long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private String state(long pos) {
        return Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Puts a block in one of its states. Returns false if it hasn't got it. */
    private boolean setState(long pos, String state) {
        return Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), state);
    }

    /** What the probe says of a machine that isn't built. */
    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        Assemblies assemblies = WORLDS.get(world);
        if (assemblies == null || Assembly.of(Blocks.type(world, x, y, z)) == null || assemblies.isBuilt(x, y, z)) {
            return;
        }
        List<Missing> missing = assemblies.missing(x, y, z);
        if (!missing.isEmpty()) {
            // The Probe lists the basic kit. A contributor can explain upgrades on its own line.
            lines.add("Still needs: " + list(missing, I18nModule.DEFAULT_LANGUAGE, false));
        }
    }
}
