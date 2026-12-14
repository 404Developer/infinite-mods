package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.CircuitryPlugin;
import javax.annotation.Nullable;

/** Panels share a world clock, but each needs its own clear column above it. */
public final class SolarPanels {
    private static final String PANEL = "Circuitry_Solar_Panel";
    private static ComponentType<ChunkStore, SolarPanel> type;

    private SolarPanels() {}

    public static void setup(CircuitryPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SolarPanel.class, SolarPanel.ID, SolarPanel.CODEC);
        EnergyLookup.registerComponent(type);
        SignalReadings.register(PANEL, (world, x, y, z, kind) -> {
            SolarPanel panel = kind == SignalReadings.Kind.ACTIVITY ? at(world, x, y, z) : null;
            return panel == null ? null : new SignalReadings.Reading(kind, panel.generating() ? 1 : 0, 1);
        });
        Inspector.register((world, x, y, z, lines) -> {
            SolarPanel panel = at(world, x, y, z);
            if (panel != null) {
                panel.inspect(lines);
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
            if (now >= panel.nextSkyCheck) {
                panel.covered = covered(world, x, y, z);
                panel.nextSkyCheck = now + Math.max(1, world.getTps() / 4);
            }
            long before = panel.getAmount();
            panel.collect(day);
            long offer = Math.min(panel.getAmount(), SolarPanel.MAX_TRANSFER);
            panel.sent(EnergyLookup.pushToNeighbours(world, x, y, z, offer));
            if (panel.getAmount() != before) {
                BlockEntities.markChanged(world, x, y, z);
            }
            Blocks.setState(world, x, y, z, panel.generating() ? "On" : Blocks.DEFAULT_STATE);
        }
    }

    /** Read the loaded column directly so artificial light cannot power a panel indoors. */
    private static boolean covered(World world, int x, int y, int z) {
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
            if (block == null || block.getOpacity() == Opacity.Solid || PANEL.equals(Blocks.withoutState(block).getId())) {
                return true;
            }
        }
        return false;
    }
}
