package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import java.util.List;
import javax.annotation.Nullable;

/** The shaft turns freely through a valve. Its two pipe sockets face along one perpendicular axis. */
public final class FluidValves {
    public static final String BLOCK = "Kinetic_Fluid_Valve";

    private FluidValves() {}

    public static void setup(KineticPlugin plugin) {
        FluidValve.type = plugin.getChunkStoreRegistry().registerComponent(FluidValve.class, FluidValve.ID, FluidValve.CODEC);
        CarriedComponent.register(BLOCK, FluidValve.type);
        Inspector.register(FluidValves::inspect);
        WrenchInteraction.register((world, buffer, player, block) -> turn(world, block.x, block.y, block.z));
    }

    public static void start(KineticPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new FluidValvePlacement());
        BlockTracker valves = new BlockTracker(FluidValve.type) {};
        plugin.getChunkStoreRegistry().registerSystem(valves);
        WorldTicks.register(world -> {
            for (long pos : valves.positions(world)) {
                tick(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
        });
    }

    /** Both ends connect to a pipe even when the valve is shut. A missing valve has no pipe axis. */
    @Nullable
    public static Direction axis(World world, int x, int y, int z) {
        FluidValve valve = FluidValve.at(world, x, y, z);
        if (valve == null) {
            return null;
        }
        var rotation = Blocks.rotation(world, x, y, z);
        return Direction.of(valve.across ? Blocks.rotate(rotation, 0, 0, 1) : Blocks.rotate(rotation, 1, 0, 0));
    }

    /** An open valve admits flow either way along its pipe, never through the drive shaft. */
    public static boolean open(World world, int x, int y, int z) {
        FluidValve valve = FluidValve.at(world, x, y, z);
        return valve != null && valve.open();
    }

    public static boolean turn(World world, int x, int y, int z) {
        FluidValve valve = FluidValve.at(world, x, y, z);
        if (valve == null) {
            return false;
        }
        valve.across = !valve.across;
        BlockEntities.markChanged(world, x, y, z);
        show(world, x, y, z, valve);
        click(world, x, y, z, false);
        return true;
    }

    private static void tick(World world, int x, int y, int z) {
        FluidValve valve = FluidValve.at(world, x, y, z);
        if (valve == null) {
            return;
        }
        float rpm = KineticNetworks.of(world).speed(x, y, z);
        boolean wasOpen = valve.open();
        if (rpm != 0 && valve.advance(rpm, world.getTps())) {
            BlockEntities.markChanged(world, x, y, z);
        }
        // A new shaft direction can reset the generic spin state even at an end stop.
        show(world, x, y, z, valve);
        if (wasOpen != valve.open()) {
            click(world, x, y, z, valve.open());
        }
    }

    private static void show(World world, int x, int y, int z, FluidValve valve) {
        String old = Blocks.state(world, x, y, z);
        boolean reversed = old.startsWith(KineticAnimation.REVERSE_STATE);
        String state = valve.state(reversed);
        if (state.equals(old) || !Blocks.setState(world, x, y, z, state)) {
            return;
        }
        // Changing the pointer can rebuild the model in each player's game. Restore just this
        // shaft's phase, leaving the rest of the network undisturbed.
        var node = KineticNetworks.of(world).node(x, y, z);
        BlockAnimationModule module = BlockAnimationModule.get();
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
        if (node == null || module == null || front == null) {
            return;
        }
        float frame = KineticAnimation.frame(node, front, 0, reversed, false, KineticAnimation.seconds());
        float rate = Math.abs(node.speed()) / KineticAnimation.ANIMATION_RPM;
        if (module.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, rate, frame)
            && BlockAnimations.afterChange(world, x, y, z)) {
            module.setBlockAnimationPhase(world.getChunkStore(), x, y, z, frame);
            BlockAnimations.afterChange(world, x, y, z);
        }
    }

    private static void click(World world, int x, int y, int z, boolean open) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(open ? "SFX_Kinetic_Engage" : "SFX_Kinetic_Shift", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + 0.5, y + 0.5, z + 0.5, world.getEntityStore().getStore());
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        FluidValve valve = FluidValve.at(world, x, y, z);
        Direction pipe = axis(world, x, y, z);
        if (valve != null && pipe != null) {
            lines.add("Valve " + (valve.open() ? "open" : "closed") + " · pointer " + Math.round(90 * valve.travel()) + "°");
            lines.add("Pipe " + pipe + " / " + pipe.opposite());
        }
    }
}
