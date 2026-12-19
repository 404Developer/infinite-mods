package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** Wires rotation networks into the server. Called by the API plugin only. */
public final class Kinetics {
    private Kinetics() {}

    /** From the plugin's setup: before block assets load, so blocks can name the component. */
    public static void setup(JavaPlugin plugin) {
        DriveArchive.setup(plugin);
        KineticChain.type = plugin.getChunkStoreRegistry().registerComponent(KineticChain.class, KineticChain.ID, KineticChain.CODEC);
        KineticBlock.setComponentType(
            plugin.getChunkStoreRegistry().registerComponent(KineticBlock.class, KineticBlock.ID, KineticBlock.CODEC)
        );
        KineticSource.setComponentType(
            plugin.getChunkStoreRegistry().registerComponent(KineticSource.class, KineticSource.ID, KineticSource.CODEC)
        );
    }

    /** From the plugin's start. */
    public static void start(JavaPlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new KineticSystem());
        plugin.getChunkStoreRegistry().registerSystem(new KineticChunkSync());
        plugin.getEntityStoreRegistry().registerSystem(new KineticPlacement());
        WorldTicks.register(world -> KineticNetworks.of(world).tick());
        WorldTicks.register(world -> KineticSounds.of(world).tick());
        Inspector.register(Kinetics::inspect);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node node = networks.node(x, y, z);
        if (node == null) {
            return;
        }
        float speed = node.speed();
        var type = Blocks.type(world, x, y, z);
        KineticBlock block = KineticBlock.of(type);
        if (block != null && block.shape().isChain()) {
            var drive = KineticChain.read(world, x, y, z, block.shape(), Blocks.rotation(world, x, y, z));
            if (drive.axis() >= 0) {
                lines.add("Chain axis: " + "XYZ".charAt(drive.axis()));
            }
            if (block.shape() == KineticShape.ADJUSTABLE_CHAIN) {
                lines.add("Chain to shaft ratio: " + drive.teeth() + " / 16");
            }
        }
        if (block != null && block.shape().switchable()) {
            boolean shifted = KineticNetworks.isShifted(type);
            if (block.shape() == KineticShape.CLUTCH) {
                lines.add(shifted ? "Clutch: disconnected" : "Clutch: connected");
                Direction front = block.front(Blocks.rotation(world, x, y, z));
                if (shifted && front != null) {
                    long pos = BlockPos.pack(x, y, z);
                    for (Direction end : List.of(front, front.opposite())) {
                        float rpm = networks.endSpeed(pos, end, front);
                        lines.add(end + ": " + Format.number(Math.abs(rpm)) + " RPM");
                    }
                    return;
                }
            } else {
                lines.add(shifted ? "Gearshift: reversing" : "Gearshift: straight through");
            }
        }
        if (block != null && block.shape() == KineticShape.CONTROLLER) {
            int target = KineticControl.read(block.shape(), world, x, y, z).setting();
            lines.add(target == 0 ? "Cog disconnected" : "Target: " + target + " RPM");
        }
        if (block != null && block.shape() == KineticShape.SEQUENCER) {
            int multiplier = KineticControl.read(block.shape(), world, x, y, z).setting();
            if (multiplier == 0) {
                lines.add("Output disengaged");
                for (boolean end : new boolean[]{true, false}) {
                    float rpm = networks.endSpeed(x, y, z, end);
                    if (rpm != 0) {
                        lines.add("Drive: " + Format.number(Math.abs(rpm)) + " RPM");
                    }
                }
                return;
            }
            lines.add("Output: " + Format.number(Math.abs(speed) * multiplier) + " RPM relative to the drive");
        }
        boolean gearbox = block != null && block.shape() == KineticShape.GEARBOX;
        String direction = gearbox ? "" : speed > 0 ? " (counterclockwise from its front)" : speed < 0 ? " (clockwise from its front)" : "";
        DriveRules.Tier tier = DriveRules.current().tier(speed);
        lines.add("Speed: " + Format.number(Math.abs(speed)) + " RPM" + direction
            + (tier == DriveRules.Tier.NONE ? "" : " · " + tier.label()));
        Float own = KineticSource.get(world, x, y, z);
        if (own != null) {
            String way = own > 0 ? " counterclockwise from its front" : own < 0 ? " clockwise from its front" : "";
            lines.add("Drives at: " + Format.number(Math.abs(own)) + " RPM" + way);
        }
        if (node.stress() > 0) lines.add("Part demand · " + Format.number(node.stress()) + " SU");
        if (node.capacity() > 0) lines.add("Part supply · " + Format.number(node.capacity()) + " SU");
        KineticNetworks.Network network = node.network();
        String status = switch (network.status()) {
            case RUNNING -> "running";
            case IDLE -> "idle: nothing drives it";
            case OVERSTRESSED -> "overstressed: its machines need more than its sources give";
            case JAMMED -> "jammed: its parts disagree on direction or speed";
            case TOO_FAST -> "stopped: its gears would turn a block faster than " + Format.number(KineticSource.maxSpeed()) + " RPM";
            case TOO_LARGE -> "stopped: more than " + DriveRules.current().networkLimit() + " blocks";
        };
        lines.add("Network: " + status + ", " + network.size() + (network.size() == 1 ? " block" : " blocks"));
        if (network.capacity() > 0 || network.stress() > 0) {
            lines.add("Stress: " + Format.number(network.stress()) + " / " + Format.number(network.capacity()) + " SU");
        }
    }
}
