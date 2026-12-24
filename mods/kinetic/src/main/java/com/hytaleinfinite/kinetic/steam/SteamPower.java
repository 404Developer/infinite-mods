package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.steam.SteamPart.Engine;
import com.hytaleinfinite.kinetic.steam.SteamPart.Gauge;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.kinetic.steam.SteamPart.Whistle;
import java.util.List;
import javax.annotation.Nullable;

/** Controls and instrumentation for fittings mounted on a fluid tank. */
public final class SteamPower {
    public static final String ENGINE = "Kinetic_Steam_Engine";
    public static final String EXTENSION = "Kinetic_Whistle_Extension";
    public static final String WHISTLE = "Kinetic_Steam_Whistle";
    public static final String GAUGE = "Kinetic_Boiler_Gauge";

    private SteamPower() {}

    public static void setup(KineticPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticWhistleUse", WhistleUse.class, WhistleUse.CODEC);
        var chunks = plugin.getChunkStoreRegistry();
        Engine.type = chunks.registerComponent(Engine.class, "KineticSteamEngine", Engine.CODEC);
        Whistle.type = chunks.registerComponent(Whistle.class, "KineticSteamWhistle", Whistle.CODEC);
        MountedControl.register(WHISTLE, MountedControl.Kind.WHISTLE);
        Gauge.type = chunks.registerComponent(Gauge.class, "KineticBoilerGauge", Gauge.CODEC);
        IdleStock.register(Gauge.type, false, part -> part.detached() && part.vessel == null && part.load == null, GAUGE);
        IdleStock.register(Whistle.type, false, part -> part.detached() && part.vessel == null && part.load == null
            && part.length == 0 && !part.triggered && !part.blowing && part.soundDelay == 0, WHISTLE);
        SignalInputs.register(ENGINE);
        SignalInputs.register(WHISTLE, (world, x, y, z, previous, level) -> {
            // A short pulse can rise and fall between two firing steps.
            if (previous == 0 && level > 0) {
                Whistle whistle = BlockEntities.get(Whistle.type, world, x, y, z);
                if (whistle != null) {
                    whistle.triggered = true;
                }
            }
        });
        SignalOutputs.register(GAUGE, SteamPower::output);
        for (String block : List.of(ENGINE, WHISTLE, GAUGE)) {
            SignalReadings.register(block, SteamPower::read);
        }
        Inspector.register(SteamPower::inspect);
        WrenchInteraction.register((world, buffer, player, pos) -> {
            var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
            var states = movement == null ? null : movement.getMovementStates();
            String change = adjust(world, pos.x, pos.y, pos.z, states != null && states.crouching);
            if (change == null) {
                return false;
            }
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref != null) {
                ref.sendMessage(Message.raw(change));
            }
            return true;
        });
    }

    public static void start(KineticPlugin plugin) {
        BlockTracker engines = new BlockTracker(Engine.type) {};
        BlockTracker whistles = new BlockTracker(Whistle.type) {};
        BlockTracker gauges = new BlockTracker(Gauge.type) {};
        var chunks = plugin.getChunkStoreRegistry();
        chunks.registerSystem(engines);
        chunks.registerSystem(whistles);
        chunks.registerSystem(gauges);
        plugin.getEntityStoreRegistry().registerSystem(new SteamPlacement());
        WorldTicks.register(new BoilerRoom(engines, whistles, gauges)::tick);
    }

    static Direction front(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    @Nullable
    public static SteamPart at(World world, int x, int y, int z) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (base == null) {
            return null;
        }
        return switch (base.getId()) {
            case ENGINE -> BlockEntities.get(Engine.type, world, x, y, z);
            case WHISTLE -> BlockEntities.get(Whistle.type, world, x, y, z);
            case GAUGE -> BlockEntities.get(Gauge.type, world, x, y, z);
            default -> null;
        };
    }

    /** Used by the wrench on the world thread. The next firing step applies the new control. */
    @Nullable
    public static String adjust(World world, int x, int y, int z, boolean backwards) {
        SteamPart part = at(world, x, y, z);
        if (part == null) {
            return WhistlePipes.piece(world, x, y, z) ? WhistlePipes.adjust(world, x, y, z) : null;
        }
        if (part instanceof Whistle whistle) WhistlePipes.listen(world, x, y, z, whistle);
        String change = part.adjust(backwards);
        BlockEntities.markChanged(world, x, y, z);
        return change;
    }

    @Nullable
    public static String changeRegister(World world, int x, int y, int z, boolean backwards) {
        if (!(at(world, x, y, z) instanceof Whistle whistle)) return null;
        WhistlePipes.listen(world, x, y, z, whistle);
        String change = whistle.changeRegister(backwards);
        BlockEntities.markChanged(world, x, y, z);
        return change;
    }

    private static SignalOutputs.Output output(World world, int x, int y, int z) {
        Direction face = front(world, x, y, z);
        Gauge gauge = BlockEntities.get(Gauge.type, world, x, y, z);
        int signal = gauge == null || gauge.vessel == null || gauge.vessel.port().capacity() == 0
            ? 0 : gauge.boiler.reading(gauge.mode).level();
        return new SignalOutputs.Output(signal, face);
    }

    @Nullable
    private static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        SteamPart part = at(world, x, y, z);
        if (part == null || part.vessel == null || part.vessel.port().capacity() == 0) {
            return null;
        }
        return switch (kind) {
            case ACTIVITY -> part.boiler.reading(Gauge.PRESSURE);
            case FLUID -> part.boiler.reading(Gauge.WATER);
            default -> null;
        };
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        if (WhistlePipes.piece(world, x, y, z)) {
            lines.add("Whistle Extension · " + ("Short".equals(Blocks.state(world, x, y, z)) ? "Half" : "Full"));
            lines.add("Wrench the last section to change its length.");
            return;
        }
        SteamPart part = at(world, x, y, z);
        if (part == null) {
            return;
        }
        Boiler boiler = part.boiler;
        if (part instanceof Engine engine) {
            int throttle = Boiler.throttle(SignalInputs.level(world, x, y, z));
            lines.add((engine.reversed ? "Reverse" : "Forward") + " · "
                + (throttle == 0 ? "Throttle closed by signal" : "Throttle up to " + throttle + " RPM"));
            lines.add("Wrench to reverse the crank.");
        } else if (part instanceof Whistle whistle) {
            String state = whistle.blowing ? "Sounding"
                : SignalInputs.level(world, x, y, z) == 0 ? "Waiting for a signal" : "Waiting for heat";
            lines.add(whistle.pitch() + " · " + state);
            lines.add(whistle.length > 0
                ? "Wrench the end to tune. Use the base to change register."
                : "Use to change register. Wrench to tune. Crouch to reverse either control.");
        } else if (part instanceof Gauge gauge) {
            var reading = boiler.reading(gauge.mode);
            lines.add(gauge.label() + " " + reading.percent() + "% · Front signal " + reading.level() + " / 15");
            lines.add("Wrench to read pressure, water or heat.");
        }
        if (boiler == Boiler.DETACHED) {
            lines.add("Fit the back against a regular Fluid Tank.");
            return;
        }
        int size = Boiler.sizeLimit(boiler.sections());
        lines.add("Pressure " + boiler.reading(Gauge.PRESSURE).percent() + "% · Boiler level " + boiler.level()
            + " · " + boiler.sections() + " tank sections");
        lines.add("Water " + Format.number(boiler.water()) + " mB · " + (boiler.passive()
            ? "Passive heat · 2,048 SU maximum" : "Heat " + boiler.heat() + (size > 0 ? " / " + size : "")));
        if (part instanceof Whistle) {
            lines.add("Heat the tank and supply a signal. A whistle needs no water.");
            return;
        }
        boolean fresh = boiler.freshFeed();
        if (part instanceof Engine engine) {
            if (com.hytaleinfinite.kinetic.KineticSettings.current().boilerNeedsFlow()) {
                lines.add("Server setting · Continuous feed required");
            } else if (engine.freshFeed) {
                lines.add("Continuous feed · Crouch and wrench to allow stored water");
            } else {
                lines.add(fresh ? "Another engine requires a continuous feed." : "Stored water · Crouch and wrench to require fresh water");
            }
        }
        if (size == 0) {
            lines.add("Join at least four tank sections to make a boiler.");
        } else if (boiler.wrongFluid()) {
            lines.add("Drain this tank and fill it with water.");
        } else if (part.load == null) {
            lines.add("Attach an engine to raise steam.");
        } else if (fresh && boiler.speed() == 0) {
            lines.add(boiler.water() >= boiler.sections() * KineticTank.capacityPerSection()
                ? "Drain some water to leave room for the pump." : "Supply a continuous flow of water from a pump.");
        } else if (!fresh && boiler.water() == 0) {
            lines.add("Supply water to keep the boiler running.");
        } else if (!boiler.heated()) {
            lines.add("Put a Burner or another heat source under the tank.");
        } else if (boiler.speed() == 0) {
            lines.add("Engines start at 25% pressure.");
        } else {
            var load = part.load;
            lines.add(load.engines() + (load.engines() == 1 ? " engine" : " engines") + " · " + load.rpm()
                + " RPM total · " + Format.number(load.waterPerSecond()) + " mB/s steam use");
            if (boiler.passive()) lines.add("Fuel a Burner for full output.");
            if (load.engines() > boiler.level() && boiler.level() < Boiler.MAX_LEVEL) {
                lines.add(size <= boiler.heat() ? "Allow four tank sections per engine for full speed."
                    : "Add heat below the tank for full speed.");
            }
        }
    }
}
