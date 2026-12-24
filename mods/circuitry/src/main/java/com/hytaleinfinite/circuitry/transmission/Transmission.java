package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.ui.TransmissionPage;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Registration and world-thread access to overhead power lines and drone networks. */
public final class Transmission {
    public static final String POLE = "Circuitry_Transmission_Pole";
    public static final String TERMINAL = "Circuitry_Transmission_Terminal";
    public static final String STATION = "Circuitry_Drone_Station";
    public static final String TOOL = "Circuitry_Link_Tool";
    public static final int RANGE = 1000;

    private static ComponentType<ChunkStore, TransmissionPole> poles;
    private static ComponentType<ChunkStore, DroneStation> stations;

    private Transmission() {}

    public static void register(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        LineGrid.register(plugin);
        Zipline.register(plugin);
        BlockScreen.register(POLE, TransmissionPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, TransmissionPage.class, TERMINAL, TransmissionPage::terminal);
        poles = registry.registerComponent(TransmissionPole.class, TransmissionPole.ID, TransmissionPole.CODEC);
        stations = registry.registerComponent(DroneStation.class, DroneStation.ID, DroneStation.CODEC);
        StationContents.register();
        plugin.getCodecRegistry(Interaction.CODEC).register(LinkTool.ID, LinkTool.class, LinkTool.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(LinkMarkInteraction.ID, LinkMarkInteraction.class, LinkMarkInteraction.CODEC);
        EnergyLookup.registerComponent(poles);
        EnergyLookup.registerComponent(stations);
        ItemLookup.registerComponent(stations);
        FluidLookup.registerComponent(stations);
        Inspector.register(Transmission::inspect);
        for (String block : List.of(POLE, TERMINAL, STATION)) {
            SignalInputs.register(block);
            SignalReadings.register(block, Transmission::reading);
        }
    }

    public static void start(JavaPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(new BlockConfigSync<>(poles) {});
        registry.registerSystem(new BlockConfigSync<>(stations) {});
        registry.registerSystem(new KeepEnergy<>(poles, Set.of(POLE, TERMINAL), TransmissionPole::setEnergy) {});
        registry.registerSystem(new StationContents(stations));
        registry.registerSystem(new ScatterOnBreak<>(stations, DroneStation::scatter) {});
        var lines = new BlockTracker(poles) {};
        var pads = new BlockTracker(stations) {
            @Override
            public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                       @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> commandBuffer) {
                var pos = BlockEntities.position(ref, commandBuffer);
                if (pos != null) {
                    var world = commandBuffer.getExternalData().getWorld();
                    var pad = commandBuffer.getComponent(ref, stations);
                    if (pad != null) DroneExchange.close(world, BlockPos.pack(pos.x, pos.y, pos.z), pad, reason == RemoveReason.REMOVE);
                    BlockFrames.of(world).letGo(pos.x, pos.y, pos.z);
                }
                super.onEntityRemove(ref, reason, store, commandBuffer);
            }
        };
        registry.registerSystem(lines);
        registry.registerSystem(pads);
        WorldTicks.register(world -> {
            long[] towers = lines.positions(world);
            long[] docks = pads.positions(world);
            Arrays.sort(towers);
            Arrays.sort(docks);
            LinkTool.expire(world);
            var displays = TransmissionDisplays.of(world);
            displays.begin();
            PowerLines.tick(world, towers, displays);
            Zipline.tick(world);
            DroneRoutes.tick(world, docks, displays);
            displays.finish(world);
        });
    }

    @Nullable
    public static DroneStation at(World world, int x, int y, int z) {
        return station(world, Blocks.base(world, x, y, z));
    }

    @Nullable
    public static TransmissionPole poleAt(World world, int x, int y, int z) {
        return pole(world, Blocks.base(world, x, y, z));
    }

    @Nullable
    static DroneStation station(World world, long pos) {
        return get(world, pos, stations);
    }

    @Nullable
    static TransmissionPole pole(World world, long pos) {
        return get(world, pos, poles);
    }

    @Nullable
    private static <T extends Component<ChunkStore>> T get(World world, long pos, ComponentType<ChunkStore, T> type) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Toggle a specific pair, resolving a click on a completed frame to its own controller. */
    public static boolean link(World world, long from, long to) {
        return LinkTool.connect(world, base(world, from), base(world, to)).changed();
    }

    static long base(World world, long pos) {
        return Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static int distance(long a, long b) {
        return Math.abs(BlockPos.x(a) - BlockPos.x(b)) + Math.abs(BlockPos.y(a) - BlockPos.y(b))
            + Math.abs(BlockPos.z(a) - BlockPos.z(b));
    }

    static boolean ready(World world, long pos) {
        if (!awake(world, pos) || !Assemblies.isReady(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) {
            return false;
        }
        for (long part : Assemblies.parts(world, pos)) {
            if (!awake(world, part)) {
                return false;
            }
        }
        return true;
    }

    static boolean awake(World world, long pos) {
        var ref = Blocks.sectionRef(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return ref != null && ref.getStore().getComponent(ref, ChunkStore.REGISTRY.getNonTickingComponentType()) == null;
    }

    /** Absence of a live component isn't proof of deletion. Only retire a loaded, replaced socket. */
    static boolean gone(World world, long pos, boolean pad) {
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return block != null && (pad ? !STATION.equals(block.getId())
            : !POLE.equals(block.getId()) && !TERMINAL.equals(block.getId()));
    }

    static boolean paused(World world, long pos) {
        return SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) > 0;
    }

    static boolean paused(World world, long pos, DroneStation pad) {
        return paused(world, pos) || pad.controlPaused();
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static void sound(World world, long pos, String id) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_" + id, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, BlockPos.x(pos) + .5, BlockPos.y(pos) + 1,
                BlockPos.z(pos) + .5, world.getEntityStore().getStore());
        }
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, int x, int y, int z, SignalReadings.Kind kind) {
        if (kind == SignalReadings.Kind.ITEMS) {
            var pad = at(world, x, y, z);
            return pad == null ? null : new SignalReadings.Reading(kind,
                SignalReadings.filledSlots(pad.input(), DroneStation.SLOTS)
                    + SignalReadings.filledSlots(pad.output(), DroneStation.SLOTS),
                2 * DroneStation.SLOTS);
        }
        if (kind == SignalReadings.Kind.FLUID) {
            var pad = at(world, x, y, z);
            if (pad != null && (pad.fluidEnabled() || pad.send.amount() > 0 || pad.take.amount() > 0)) {
                return new SignalReadings.Reading(kind, pad.send.amount() + pad.take.amount(),
                    pad.send.capacity() + pad.take.capacity());
            }
        }
        if (kind == SignalReadings.Kind.PROGRESS) {
            var pad = at(world, x, y, z);
            return pad == null ? null : new SignalReadings.Reading(kind, pad.progress(), 1,
                (int) (pad.progress() * SignalInputs.MAX));
        }
        if (kind == SignalReadings.Kind.ACTIVITY) {
            var pad = at(world, x, y, z);
            var tower = poleAt(world, x, y, z);
            boolean active = pad != null ? pad.departing() || pad.receiving() : tower != null && tower.working();
            return new SignalReadings.Reading(kind, active ? 1 : 0, 1);
        }
        return null;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var pad = at(world, x, y, z);
        if (pad != null) {
            String status = I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, pad.statusKey());
            lines.add("Drone station · Address " + pad.address() + " · " + (status == null ? pad.status() : status));
            lines.add("Filter · " + (pad.filter().isEmpty() ? "Any item" : pad.filter()));
            lines.add(pad.allFaces() ? "Cargo · load and collect on every face"
                : "Cargo · load above, collect below, both on the sides");
            lines.add(pad.landing() ? "Committed incoming load · " + Math.round(100 * pad.progress()) + "%"
                : pad.direct() ? "Direct dispatch · committed cargo lands even if the sender leaves"
                : "Paired flight · unlink to return an outbound load");
            pad.burst.inspect(lines);
            if (pad.linked()) {
                lines.add("Paired with " + BlockPos.toString(pad.target()) + (pad.foreign() ? " in " + pad.remoteWorld() : "")
                    + " · " + pad.distance() + " blocks");
                lines.add("Route " + (pad.selected() + 1) + " / " + pad.routes() + " · " + pad.modules() + " module slots used");
                if (pad.fluidEnabled() || pad.fluidCargo() > 0) {
                    lines.add("Send " + pad.send.amount() + " · Take " + pad.take.amount() + " · Flying " + pad.fluidCargo() + " mB");
                }
                lines.add("Flight · " + Format.number(pad.cost()) + " E · " + Format.number(pad.duration()) + " s");
                if (pad.cargoCount() > 0) {
                    lines.add("In transit · " + pad.cargoCount() + " items · " + Math.round(100 * pad.progress()) + "%");
                }
            } else {
                lines.add("Use the Link Tool on two assembled stations");
            }
            if (pad.linked() ? !pad.stowed() : pad.stowProgress() > 0) {
                float progress = pad.linked() ? pad.stowProgress() : 1 - pad.stowProgress();
                lines.add((pad.linked() ? "Into hangar" : "To deck") + " · " + Math.round(100 * progress) + "%");
            }
            lines.add("Load above · Collect below · Signal pauses both ends");
            return;
        }
        var node = poleAt(world, x, y, z);
        if (node == null) {
            return;
        }
        lines.add((node.terminal() ? "Terminal" : "Transmission pole") + " · " + node.connected()
            + " active connections of " + node.links() + " · " + node.status());
        if (node.networkSize() > 0) {
            lines.add("Line · " + node.networkSize() + " sites · " + Format.number(node.networkEnergy())
                + " / " + Format.number(node.networkCapacity) + " E");
            lines.add("Delivered · " + Format.number(node.delivered()) + " E this tick");
        }
        for (int i = 0; i < node.links(); i++) {
            long other = node.links.position(i);
            lines.add("Span · " + BlockPos.toString(other) + " · " + distance(BlockPos.pack(x, y, z), other) + " blocks");
        }
        lines.add("Link Tool · Select both ends again to disconnect");
    }
}
