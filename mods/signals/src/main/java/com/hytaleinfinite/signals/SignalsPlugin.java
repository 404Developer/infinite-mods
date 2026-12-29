package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.Config;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nonnull;

public final class SignalsPlugin extends JavaPlugin implements SignalInputs.Driver {
    static final String DISPLAY = "Signals_Display";
    private static final SignalOutputs.Output CONSTANT = new SignalOutputs.Output(SignalInputs.MAX, null);
    static final SignalOutputs.Source SOURCE = (world, x, y, z) -> CONSTANT;

    private final Registrations registrations = new Registrations();
    private List<Consumer<World>> ticks;

    public SignalsPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        // With withConfig the game would load this for us, but then it calls every reload of the mod a failure.
        var settings = new Config<>(getDataDirectory(), "Signals", SignalSettings.CODEC);
        SignalSettings.use(settings.load().join());
        settings.save().join();
        registrations.record(this::register);
    }

    /** A reload brings a new copy of this mod. When the server stops, its worlds still need this one. */
    @Override
    protected void shutdown() {
        if (HytaleServer.get().isShuttingDown()) return;
        registrations.close();
        SignalNetwork.leave();
        Sensors.leave();
    }

    private void register() {
        SignalPart.type = getChunkStoreRegistry().registerComponent(SignalPart.class, SignalPart.ID, SignalPart.CODEC);
        SignalLogic.type = getChunkStoreRegistry().registerComponent(SignalLogic.class, SignalLogic.ID, SignalLogic.CODEC);
        SignalTimer.type = getChunkStoreRegistry().registerComponent(SignalTimer.class, SignalTimer.ID, SignalTimer.CODEC);
        SignalBoundary.setup(this);
        SignalPlacement.registerParts();
        getCodecRegistry(Interaction.CODEC).register(SurfaceUse.ID, SurfaceUse.class, SurfaceUse.CODEC);
        WrenchInteraction.register((world, buffer, player, pos) -> {
            if (SignalPlacement.turn(world, pos.x, pos.y, pos.z)) {
                return true;
            }
            SignalPart part = SignalPart.of(Blocks.type(world, pos.x, pos.y, pos.z));
            return part != null && part.junction && SignalPart.adjust(world, pos.x, pos.y, pos.z,
                BlockHit.of(world, buffer, player, pos));
        });
        MachineControls.register("Signals_Lever", LeverInteraction::use);
        MachineControls.register("Signals_Button", LeverInteraction::use);
        MachineControls.register("Signals_Wooden_Button", LeverInteraction::use);
        SignalInputs.register("Signals_Lamp", SignalTimer::lamp);
        SignalFittings.registerSwitch("Signals_Lever", new SignalTimer.Travel(0));
        SignalFittings.registerSwitch("Signals_Button", new SignalTimer.Travel(SignalTimer.PULSE));
        SignalFittings.registerSwitch("Signals_Wooden_Button", new SignalTimer.Travel(SignalTimer.WOODEN));
        // These have no user settings or stock. A new position samples its own neighbours.
        BlockMotion.registerRebuildable("Signals_Lamp");
        BlockMotion.registerRebuildable(SignalFixtures.TOGGLE_LAMP);
        RailPower.setup();
        BlockMotion.registerRebuildable("Signals_Constant");
        BlockMotion.registerRebuildable(DISPLAY);
        Tubes.setup(this);
        Sensors.setup(this);
        Pistons.setup(this);
        SurfaceWires.setup(this);
        Controls.setup(this);
        SignalFixtures.setup();
        OperatorBlocks.setup(this);
        GameFixtures.setup(this);
        SignalPresets.setup();
        SignalOutputs.register("Signals_Constant", SOURCE);
        SignalInputs.register(DISPLAY, (world, x, y, z, before, level) ->
            Blocks.setState(world, x, y, z, level == 0 ? Blocks.DEFAULT_STATE : "Level" + level));
        getCodecRegistry(Interaction.CODEC).register(LeverInteraction.ID, LeverInteraction.class, LeverInteraction.CODEC);

        // Register systems before saved chunk stores start loading their archetypes.
        getChunkStoreRegistry().registerSystem(new SignalSystem());
        getChunkStoreRegistry().registerSystem(new WirePulse.ChunkSync());
        getEntityStoreRegistry().registerSystem(new SignalPlacement());
        var tubes = Tubes.systems(this);
        var sensors = Sensors.systems(this);
        var pistons = Pistons.systems(this);
        SurfaceWires.start(this);
        ticks = List.of(tubes, sensors, pistons, Controls.systems(this));
    }

    @Override
    protected void start() {
        registrations.record(() -> {
            SignalInputs.install(this);
            GameFixtures.register();
            ticks.forEach(WorldTicks::register);
            Inspector.register(SignalNetwork::inspect);
        });
    }

    @Override
    public void tick(World world) {
        SignalNetwork.of(world).tick(world);
    }

    @Override
    public boolean sampled(World world, long pos) {
        return SignalNetwork.of(world).sampled(pos);
    }

    @Override
    public int input(World world, long pos) {
        return SignalNetwork.of(world).input(pos);
    }

    @Override
    public int bundled(World world, long pos, Direction face) {
        return SignalNetwork.of(world).bundled(pos, face);
    }

    @Override
    public int input(World world, long pos, Direction face) {
        return SignalNetwork.of(world).input(pos, face);
    }
}
