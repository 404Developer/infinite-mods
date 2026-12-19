package com.hytaleinfinite.kinetic.steam;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.steam.SteamPart.Engine;
import com.hytaleinfinite.kinetic.steam.SteamPart.Gauge;
import com.hytaleinfinite.kinetic.steam.SteamPart.Whistle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3d;

/** All work for one boiler settles together on the owning world's thread. */
record BoilerRoom(BlockTracker engines, BlockTracker whistles, BlockTracker gauges) {
    void tick(World world) {
        int rate = Math.max(1, world.getTps());
        int tick = Math.floorMod(world.getTick(), rate);
        int steps = (tick + 1) * Boiler.STEPS / rate - tick * Boiler.STEPS / rate;
        for (int step = 0; step < steps; step++) {
            Map<FluidPort, List<Fitting>> groups = new IdentityHashMap<>();
            collect(world, engines, Engine.type, groups);
            collect(world, whistles, Whistle.type, groups);
            collect(world, gauges, Gauge.type, groups);
            for (List<Fitting> group : groups.values()) {
                fire(world, group);
            }
        }
    }

    private static <T extends SteamPart> void collect(World world, BlockTracker tracker, ComponentType<ChunkStore, T> type,
                                                      Map<FluidPort, List<Fitting>> groups) {
        for (long pos : tracker.positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            SteamPart part = BlockEntities.get(type, world, x, y, z);
            if (part == null) {
                continue;
            }
            var front = SteamPower.front(world, x, y, z);
            boolean fits = front.dy == 0 || part instanceof Engine || part instanceof Whistle && front.dy > 0;
            part.vessel = fits ? Vessel.behind(world, x, y, z, front, part.vessel) : null;
            int signal = part instanceof Gauge ? 0 : SignalInputs.level(world, x, y, z);
            if (part instanceof Whistle whistle) WhistlePipes.listen(world, x, y, z, whistle);
            if (part instanceof Whistle whistle && whistle.triggered) {
                signal = Math.max(1, signal);
                whistle.triggered = false;
                whistle.soundDelay = 0;
            }
            Fitting fitting = new Fitting(pos, part, signal);
            if (part.vessel == null) {
                part.load = null;
                fitting.apply(world, Boiler.DETACHED, 0, 0, 1, false);
            } else {
                groups.computeIfAbsent(part.vessel.port(), ignored -> new ArrayList<>()).add(fitting);
            }
        }
    }

    private static void fire(World world, List<Fitting> group) {
        // Stable rounding prevents the last fraction of a drop bouncing between chunks.
        group.sort(Comparator.comparingLong(Fitting::pos));
        Vessel vessel = group.getFirst().part.vessel;
        int saved = 0, engines = 0;
        boolean whistle = false;
        boolean fresh = com.hytaleinfinite.kinetic.KineticSettings.current().boilerNeedsFlow();
        for (Fitting fitting : group) {
            saved += fitting.part.share;
            whistle |= fitting.part instanceof Whistle;
            if (fitting.part instanceof Engine engine) {
                engines++;
                fresh |= engine.freshFeed;
            }
        }
        Boiler boiler = Boiler.charge(vessel.port(), vessel.heat(world), saved, engines > 0, fresh);
        int requested = 0, open = 0;
        boolean throttled = false;
        for (Fitting fitting : group) {
            int request = fitting.request(boiler);
            requested += request;
            if (request > 0) {
                open++;
                throttled |= request < boiler.speed();
            }
        }
        int allocated = Math.min(requested, boiler.budget());
        float ratio = requested == 0 ? 0 : (float) allocated / requested;
        float factor = boiler.passive() ? .5f : 1;
        // Over-subscribed, wide-open engines share a common speed in 16 RPM steps.
        // Adjust their torque to preserve the same total power and water use at every ratio.
        if (requested > allocated && !throttled && boiler.speed() >= 16) {
            int step = Math.max(1, Math.round(allocated / (16f * open))) * 16;
            ratio = (float) step / boiler.speed();
            factor *= (float) allocated / (step * open);
        }
        Boiler.Load load = engines == 0 ? null : new Boiler.Load(engines, Math.round(requested * ratio), boiler.units(allocated));
        if (load != null || whistle) {
            // A whistle exposes the boiler panel without starting the engine's water draw.
            var display = load != null ? load : new Boiler.Load(0, 0, 0);
            KineticTank.report(vessel.port(), BoilerPanel.sample(world.getTick(), boiler, display, allocated));
        }
        int remaining = load == null ? boiler.pressure() : boiler.remaining(load);
        for (int i = 0; i < group.size(); i++) {
            Fitting fitting = group.get(i);
            fitting.part.load = load;
            int share = remaining / group.size() + (i < remaining % group.size() ? 1 : 0);
            boolean sounds = fitting.part instanceof Whistle && fitting.signal > 0 && boiler.heated();
            fitting.apply(world, boiler, share, fitting.request(boiler) * ratio, factor, sounds);
        }
    }

    private record Fitting(long pos, SteamPart part, int signal) {
        int request(Boiler boiler) {
            return part instanceof Engine ? Math.min(boiler.speed(), Boiler.throttle(signal)) : 0;
        }

        void apply(World world, Boiler boiler, int share, float rpm, float factor, boolean blowing) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            part.boiler = boiler;
            if (part.share != share) {
                part.share = share;
                BlockEntities.markChanged(world, x, y, z);
            }
            if (part instanceof Engine engine) {
                KineticSource.set(world, x, y, z, engine.reversed ? -rpm : rpm, factor);
                float speed = Math.abs(KineticNetworks.of(world).speed(x, y, z));
                if (rpm > 0 && speed > 0) {
                    // Keep the exhaust beat in step with the crank through pressure and throttle changes.
                    engine.exhaust -= speed;
                    if (engine.exhaust <= 0) {
                        play(world, x, y, z, "SFX_Kinetic_Steam");
                        var front = SteamPower.front(world, x, y, z);
                        var top = Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0);
                        var jet = new Vector3d(x + .5 + .24 * front.dx + .4 * top.x,
                            y + .5 + .24 * front.dy + .4 * top.y, z + .5 + .24 * front.dz + .4 * top.z);
                        ParticleUtil.spawnParticleEffect("Kinetic_Whistle_Steam", jet, world.getEntityStore().getStore());
                        engine.exhaust += 60 * Boiler.STEPS;
                    }
                } else {
                    engine.exhaust = 0;
                }
            } else if (part instanceof Whistle whistle) {
                whistle.blowing = blowing;
                Blocks.setState(world, x, y, z, whistle.state());
                if (!blowing) {
                    whistle.soundDelay = 0;
                } else if (whistle.soundDelay == 0) {
                    if (whistle.length > 0) {
                        var axis = whistle.axis;
                        int offset = Math.ceilDiv(whistle.length, 2);
                        x += axis.dx * offset;
                        y += axis.dy * offset;
                        z += axis.dz * offset;
                        ParticleUtil.spawnParticleEffect("Kinetic_Whistle_Steam",
                            new Vector3d(x + .5, y + .5, z + .5).add(new Vector3d(axis.dx, axis.dy, axis.dz)
                                .mul((whistle.length & 1) == 0 ? .51 : .01)), world.getEntityStore().getStore());
                    }
                    play(world, x, y, z, whistle.tone());
                    whistle.soundDelay = 7;
                } else {
                    whistle.soundDelay--;
                }
            } else if (part instanceof Gauge gauge) {
                Blocks.setState(world, x, y, z, gauge.state());
            }
        }

        private static void play(World world, int x, int y, int z, String id) {
            int sound = SoundEvent.getAssetMap().getIndexOrDefault(id, -1);
            if (sound >= 0) {
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5,
                    world.getEntityStore().getStore());
            }
        }
    }
}
