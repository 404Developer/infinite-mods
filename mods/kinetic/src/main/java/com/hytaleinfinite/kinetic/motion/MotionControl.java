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
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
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
        IdleStock.register(SignalFittings.getComponentType(), false, panel -> true, CONTROL);
        SignalInputs.register(CONTROL);
        plugin.getCodecRegistry(Interaction.CODEC).register(CONTROL, MotionControl.class, CODEC);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        return MovingUse.allowBlock(entities, context, at) && use(world, entities, context, at);
    }

    public static boolean use(World world, CommandBuffer<EntityStore> entities, InteractionContext context, Vector3i at) {
        var held = context.getHeldItem();
        var entity = context.getEntity();
        if (entity == null) return false;
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null || !MovingUse.near(world, BlockPos.pack(at.x, at.y, at.z), transform.getPosition())) {
            return false;
        }
        long panel = BlockPos.pack(at.x, at.y, at.z);
        if (!ItemStack.isEmpty(held) && "Kinetic_Paper".equals(held.getItemId())) {
            if (!com.hytaleinfinite.kinetic.Hands.holding(context, held)) return false;
            String choice = placement(world, panel);
            if (choice != null) {
                player.sendMessage(Message.raw(choice));
                return true;
            }
        }
        var message = !ItemStack.isEmpty(held) && MobileWorkshop.head(held.getItemId())
            ? select(world, panel, held.getItemId()) : adjust(world, panel, false);
        if (message == null) return false;
        player.sendMessage(message);
        return true;
    }

    /** A paper sample changes only the stop setting, leaving the brake and stroke intact. */
    @Nullable
    public static String placement(World world, long panel) {
        if (!CONTROL.equals(id(world, panel))) return null;
        long base = mount(world, panel);
        String support = id(world, base);
        if (!isActuator(support) && !GANTRY.equals(support)) return null;
        var drive = LinearDrive.at(world, base);
        if (drive == null) return null;
        if (!configure(world, base, drive.stopMode.next())) return null;
        sound(world, panel);
        return drive.stopMode.label();
    }

    public static boolean configure(World world, long base, StopMode mode) {
        if (!world.isInThread() || mode == null) return false;
        String support = id(world, base);
        if (GANTRY.equals(support)) return Gantry.configure(world, base, mode);
        if (!isActuator(support)) return false;
        var drive = LinearDrive.at(world, base);
        if (drive == null) return false;
        if (drive.stopMode != mode) {
            drive.stopMode = mode;
            drive.placed = LinearDrive.FREE;
            changed(world, base);
        }
        return true;
    }

    static boolean paused(World world, long pos) {
        if (!CONTROL.equals(id(world, pos))) return false;
        String state = Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return PAUSED.equals(state) || SLIDING_PAUSED.equals(state);
    }

    // Signal power is a momentary interlock. Only the button belongs to the
    // saved state, including when the animation masks or unmasks this block.
    private static boolean stopped(World world, long panel) {
        return CONTROL.equals(id(world, panel)) && (signal(world, panel) || paused(world, panel));
    }

    /** A panel on cargo can switch all tools of one kind. Drive-mounted panels stay master brakes. */
    @Nullable
    public static Message select(World world, long panel, String sample) {
        if (!CONTROL.equals(id(world, panel)) || sample == null || !MobileWorkshop.head(sample)) return null;
        var saved = MotionSettings.of(world);
        if (saved == null || fixed(world, panel)) return Message.translation(KEYS + "panelCargo");
        if (paused(world, panel)) return Message.translation(KEYS + "panelEnable");
        sample = MountedMachines.operation(sample);
        sound(world, panel);
        if (sample.equals(saved.panels.get(panel))) {
            saved.panels.remove(panel);
            return Message.translation(KEYS + "panelAll");
        }
        saved.panels.put(panel, sample);
        return toolMessage("panelSelect", sample);
    }

    private static Message toolMessage(String key, String name) {
        return Message.translation(KEYS + key).param("tool", Message.translation("kinetic.items." + name + ".name"));
    }

    @Nullable
    private static String selection(World world, long panel) {
        var saved = MotionSettings.of(world);
        return saved == null ? null : saved.panels.get(panel);
    }

    @Nullable
    public static String disabledTool(World world, long panel) {
        return stopped(world, panel) ? selection(world, panel) : null;
    }

    static boolean stopsLoad(World world, long panel) {
        return stopped(world, panel) && selection(world, panel) == null;
    }

    static boolean brakes(World world, long base) {
        for (Direction side : Direction.ALL) {
            long panel = BlockPos.offset(base, side);
            if (stopped(world, panel) && facing(world, panel) == side) return true;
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
        String filter = selection(world, panel);
        if (filter != null) return toolMessage(stopped ? "toolRun" : "toolStop", filter);
        return Message.translation(KEYS + (stopped ? "panelRun" : "panelStop"));
    }

    static void inspect(World world, long panel, List<String> lines) {
        boolean stopped = stopped(world, panel);
        if (signal(world, panel)) {
            lines.add(paused(world, panel) ? "Signal and manual pause" : "Signal pause · resumes when power clears");
        }
        String filter = selection(world, panel);
        if (filter != null) {
            lines.add(filter.replace("Kinetic_", "").replace('_', ' ') + (stopped ? " · paused" : " · enabled"));
            lines.add("F switches only this kind of tool · use the same sample while enabled to clear");
            return;
        }
        lines.add(paused(world, panel) ? "Paused · F to release button" : "Button enabled · F to pause and edit");
        String support = id(world, mount(world, panel));
        if (isActuator(support)) {
            lines.add("Drive brake · crouch and wrench while paused to remove the arm or cable");
            var drive = LinearDrive.at(world, mount(world, panel));
            if (drive != null) lines.add(drive.stopMode.label() + " · F with Paper to change");
        } else if (GANTRY.equals(support)) {
            lines.add("Shaft brake · stops every carriage on this screw");
            var drive = LinearDrive.at(world, mount(world, panel));
            if (drive != null) lines.add(drive.stopMode.label() + " · F with Paper to change");
        } else {
            lines.add("Load brake · attach the back to cargo or a carriage");
            lines.add("F with a mobile tool or portable interface selects just that kind");
        }
    }
}
