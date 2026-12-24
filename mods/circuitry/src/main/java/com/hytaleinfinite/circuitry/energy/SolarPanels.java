package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.circuitry.CircuitryPlugin;
import javax.annotation.Nullable;

/** Panels share a world clock, but each needs its own clear column above it. */
public final class SolarPanels {
    private static final String PANEL = "Circuitry_Solar_Panel";
    static final String OPENING = "Opening";
    static final String CLOSING = "Closing";
    static final String OPEN = "On";
    private static ComponentType<ChunkStore, SolarPanel> type;

    private SolarPanels() {}

    public static void setup(CircuitryPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SolarPanel.class, SolarPanel.ID, SolarPanel.CODEC);
        CarriedComponent.register(PANEL, type);
        EnergyLookup.registerComponent(type);
        SignalReadings.register(PANEL, (world, x, y, z, kind) -> {
            SolarPanel panel = kind == SignalReadings.Kind.ACTIVITY ? at(world, x, y, z) : null;
            return panel == null || !Assemblies.isReady(world, x, y, z)
                ? null : new SignalReadings.Reading(kind, panel.generating() ? 1 : 0, 1);
        });
        Inspector.register((world, x, y, z, lines) -> {
            SolarPanel panel = at(world, x, y, z);
            if (panel != null && Assemblies.isReady(world, x, y, z)) {
                panel.inspect(lines, Blocks.state(world, x, y, z), world.getTps());
            }
        });
    }

    public static void start(CircuitryPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new KeepEnergy<>(type, PANEL, SolarPanel::setEnergy) {});
        BlockTracker panels = new BlockTracker(type) {};
        registry.registerSystem(panels);
        WorldTicks.register(world -> tick(world, panels.positions(world)));
    }

    @Nullable
    public static SolarPanel at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public static boolean daylight(World world) {
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return SolarPanel.daylight(time.getGameDateTime().toLocalTime().toSecondOfDay());
    }

    private static void tick(World world, long[] panels) {
        if (panels.length == 0) {
            return;
        }
        boolean day = daylight(world);
        long now = world.getTick();
        for (long pos : panels) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            SolarPanel panel = at(world, x, y, z);
            if (panel == null) {
                continue;
            }
            if (!Assemblies.isReady(world, x, y, z)) {
                // The assembly system owns the base model and the initial build animation.
                panel.stop();
                continue;
            }
            if (now >= panel.nextSkyCheck) {
                panel.covered = covered(world, x, y, z);
                panel.nextSkyCheck = now + Math.max(1, world.getTps() / 4);
            }
            boolean deployed = updateWings(world, x, y, z, panel, day && !panel.covered, now);
            long before = panel.getAmount();
            boolean fractionChanged = panel.collect(day, deployed, Cores.quality(world, x, y, z), world.getTps());
            long offer = Math.min(panel.getAmount(), SolarPanel.MAX_TRANSFER);
            panel.sent(EnergyLookup.distribute(world, x, y, z, offer, panel,
                () -> at(world, x, y, z) == panel && Assemblies.isReady(world, x, y, z)));
            if (at(world, x, y, z) != panel) continue;
            if (fractionChanged || panel.getAmount() != before) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }

    static long travelTicks(World world) {
        return 2L * Math.max(world.getTps(), 1);
    }

    /** Finish a stroke before reversing. A full reserve leaves the wings open in sunlight. */
    private static boolean updateWings(World world, int x, int y, int z, SolarPanel panel, boolean sunny, long now) {
        String state = Blocks.state(world, x, y, z);
        if (OPENING.equals(state) || CLOSING.equals(state)) {
            if (now < panel.movingUntil) {
                return false;
            }
            // A chunk loaded in mid-stroke resumes at the corresponding end stop.
            state = OPENING.equals(state) ? OPEN : Assembly.BUILT;
            Blocks.setState(world, x, y, z, state);
        }
        boolean deployed = OPEN.equals(state);
        if (deployed == sunny) {
            return deployed;
        }
        if (Blocks.setState(world, x, y, z, sunny ? OPENING : CLOSING)) {
            panel.movingUntil = now + travelTicks(world);
            String cue = sunny ? "SFX_Circuitry_Solar_Open" : "SFX_Circuitry_Solar_Close";
            int sound = SoundEvent.getAssetMap().getIndexOrDefault(cue, -1);
            if (sound >= 0) {
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + 0.5, y + 1.5, z + 0.5,
                    world.getEntityStore().getStore());
            }
        }
        return false;
    }

    /** Read the loaded column directly so artificial light cannot power a panel indoors. */
    private static boolean covered(World world, int x, int y, int z) {
        // The cell directly above the controller belongs to this array. Scan from its roof up.
        y++;
        int own = ChunkUtil.chunkCoordinate(y);
        BlockSection here = Blocks.section(world, x, y, z);
        if (here == null || shades(here, x, z, y + 1, ChunkUtil.maxBlock(own))) {
            return true;
        }
        var grid = world.getChunkStore();
        var store = grid.getStore();
        for (var ref : grid.getLoadedSectionReferences(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(z))) {
            if (ref == null || !ref.isValid()) {
                continue;
            }
            ChunkSection section = store.getComponent(ref, ChunkSection.getComponentType());
            if (section == null || section.getY() <= own) {
                continue;
            }
            BlockSection blocks = store.getComponent(ref, BlockSection.getComponentType());
            if (blocks != null && !blocks.isSolidAir()
                && shades(blocks, x, z, ChunkUtil.minBlock(section.getY()), ChunkUtil.maxBlock(section.getY()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean shades(BlockSection blocks, int x, int z, int low, int high) {
        for (int h = low; h <= high; h++) {
            int id = blocks.get(x, h, z);
            if (id == BlockType.EMPTY_ID) {
                continue;
            }
            BlockType block = BlockType.getAssetMap().getAsset(id);
            // Panel models leave gaps around the frame, but the cells shade other panels.
            if (block == null || block.getOpacity() == Opacity.Solid) {
                return true;
            }
            String base = Blocks.withoutState(block).getId();
            if (PANEL.equals(base) || "Circuitry_Solar_Cell".equals(base)) {
                return true;
            }
        }
        return false;
    }
}
