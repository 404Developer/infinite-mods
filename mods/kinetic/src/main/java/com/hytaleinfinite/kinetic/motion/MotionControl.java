package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** The panel's saved block state is the brake. Its back face selects the mechanism or cargo. */
public final class MotionControl extends BlockInteraction {
    static final String PAUSED = "Paused";
    static final String SLIDING_PAUSED = "SlidingPaused";
    private static final String KEYS = "kinetic.motion.";
    static final String STOP = "Motion control paused";
    public static final BuilderCodec<MotionControl> CODEC = BuilderCodec
        .builder(MotionControl.class, MotionControl::new, SimpleBlockInteraction.CODEC)
        .documentation("Stop or restart the assembly behind a motion control.").build();

    static void setup(KineticPlugin plugin) {
        BlockMotion.registerRebuildable(CONTROL);
        plugin.getCodecRegistry(Interaction.CODEC).register(CONTROL, MotionControl.class, CODEC);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        if (entity == null) return false;
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144) {
            return false;
        }
        var message = adjust(world, BlockPos.pack(at.x, at.y, at.z), false);
        if (message == null) return false;
        player.sendMessage(message);
        return true;
    }

    static boolean paused(World world, long pos) {
        if (!CONTROL.equals(id(world, pos))) return false;
        String state = Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return PAUSED.equals(state) || SLIDING_PAUSED.equals(state);
    }

    static boolean brakes(World world, long base) {
        for (Direction side : Direction.ALL) {
            long panel = BlockPos.offset(base, side);
            if (paused(world, panel) && facing(world, panel) == side) return true;
        }
        return false;
    }

    static boolean fitted(World world, long base) {
        for (Direction side : Direction.ALL) {
            long panel = BlockPos.offset(base, side);
            if (CONTROL.equals(id(world, panel)) && facing(world, panel) == side) return true;
        }
        return false;
    }

    private static long mount(World world, long panel) {
        return BlockPos.offset(panel, facing(world, panel).opposite());
    }

    static boolean fixed(World world, long panel) {
        String support = id(world, mount(world, panel));
        return isActuator(support) || GANTRY.equals(support);
    }

    @Nullable
    static Message adjust(World world, long panel, boolean dismantle) {
        if (!CONTROL.equals(id(world, panel))) return null;
        boolean stopped = paused(world, panel);
        if (dismantle) {
            long base = mount(world, panel);
            String name = id(world, base);
            if (!isActuator(name)) return Message.translation(KEYS + "panelMount");
            if (!stopped) return Message.translation(KEYS + "panelFirst");
            LinearDrive drive = LinearDrive.at(world, base);
            if (drive != null && drive.travel != 0) return Message.translation(KEYS + "panelSettling");
            if (drive == null || !Stroke.dismantle(world, base, name, drive)) {
                return Message.translation(KEYS + "panelBlocked");
            }
            sound(world, panel);
            return Message.translation(KEYS + "panelRemoved");
        }
        // Keep the real button clickable while its picture finishes the current paid step.
        boolean moving = GantryDisplays.hidden(world, panel) || GantryDisplays.mounted(world, panel);
        String next = stopped ? Blocks.DEFAULT_STATE : PAUSED;
        if (moving) next = stopped ? GantryDisplays.SLIDING : SLIDING_PAUSED;
        if (!Blocks.setState(world, BlockPos.x(panel), BlockPos.y(panel), BlockPos.z(panel), next)) return null;
        sound(world, panel);
        return Message.translation(KEYS + (stopped ? "panelRun" : "panelStop"));
    }

    static void inspect(World world, long panel, List<String> lines) {
        boolean stopped = paused(world, panel);
        lines.add(stopped ? "Paused · F to assemble and resume" : "Enabled · F to pause and edit");
        String support = id(world, mount(world, panel));
        if (isActuator(support)) {
            lines.add("Drive brake · crouch and wrench while paused to remove the arm or cable");
        } else if (GANTRY.equals(support)) {
            lines.add("Shaft brake · stops every carriage on this screw");
        } else {
            lines.add("Load brake · attach the back to cargo or a carriage");
        }
    }
}
