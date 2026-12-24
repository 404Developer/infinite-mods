package com.hytaleinfinite.kinetic.control;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.control.ControlLogic.Kind;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Floor controls read the last settled inputs and publish the next output together. */
public final class Controls {
    private static final Map<String, Kind> KINDS = new HashMap<>();
    public static final int MAX_STEPS = ControlLogic.MAX_STEPS;
    private static final int STEPS_PER_SECOND = 20;

    private Controls() {}

    public static void setup(KineticPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticLatch", LatchUse.class, LatchUse.CODEC);
        Control.type = plugin.getChunkStoreRegistry().registerComponent(Control.class, Control.ID, Control.CODEC);
        var stock = new IdleStock<>(Control.type) {
            @Override protected boolean idle(World world, long pos, Control control) {
                Kind kind = kind(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
                return kind != null && kind != Kind.TIMER && control.logic.output(kind) == 0;
            }
        };
        for (Kind kind : Kind.values()) {
            KINDS.put(kind.block, kind);
            // An isolated oscillator may be installed. Its saved phase always vetoes idle recovery above.
            stock.register(kind.block);
            MountedControl.register(kind.block, MountedControl.Kind.SWITCH);
            if (kind == Kind.POWERED_LATCH || kind == Kind.TOGGLE_LATCH)
                MachineControls.register(kind.block, Controls::flip);
            if (kind != Kind.LEVER) {
                SignalInputs.registerDirectional(kind.block, kind == Kind.POWERED_LATCH);
            }
            SignalOutputs.register(kind.block, (world, x, y, z) -> sample(kind, world, x, y, z));
        }
        Inspector.register(Controls::inspect);
    }

    public static void start(KineticPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new ControlPlacement());
        // A standalone timer still flashes when there is no wiring driver to sample it.
        BlockTracker controls = new BlockTracker(Control.type) {};
        plugin.getChunkStoreRegistry().registerSystem(controls);
        WorldTicks.register(world -> {
            if (SignalInputs.hasDriver()) {
                return;
            }
            int rate = Math.max(1, world.getTps());
            int tick = Math.floorMod(world.getTick(), rate);
            int steps = (tick + 1) * STEPS_PER_SECOND / rate - tick * STEPS_PER_SECOND / rate;
            if (steps == 0) {
                return;
            }
            for (long pos : controls.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                Kind kind = kind(Blocks.type(world, x, y, z));
                if (kind == null) {
                    continue;
                }
                for (int i = 0; i < steps; i++) {
                    sample(kind, world, x, y, z);
                }
            }
        });
    }

    @Nullable
    static Kind kind(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null ? null : KINDS.get(base.getId());
    }

    public static RotationTuple mountLever(Direction face) {
        for (var turn : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(turn, 0, 1, 0)) == face
                && (face.dy != 0 || front(turn) == Direction.UP)) return turn;
        }
        return RotationTuple.NONE;
    }

    static Direction front(RotationTuple rotation) {
        return Direction.of(Blocks.rotate(rotation, 0, 0, 1));
    }

    /** A lever level, an interval in twentieths of a second, or zero for a fixed control. */
    public static int setting(World world, int x, int y, int z) {
        Control control = Control.at(world, x, y, z);
        Kind kind = kind(Blocks.type(world, x, y, z));
        return control == null || kind == null ? 0 : control.logic.setting(kind);
    }

    public static void configure(World world, int x, int y, int z, int value) {
        Control control = Control.at(world, x, y, z);
        Kind kind = kind(Blocks.type(world, x, y, z));
        if (control != null && kind != null && control.logic.configure(kind, value)) {
            BlockEntities.markChanged(world, x, y, z);
            if (kind == Kind.LEVER) {
                show(world, x, y, z, kind, control.logic.output(kind));
            }
        }
    }

    public static boolean inverted(World world, int x, int y, int z) {
        Control control = Control.at(world, x, y, z);
        return control != null && control.logic.inverted;
    }

    public static boolean queue(World world, int x, int y, int z) {
        Control control = Control.at(world, x, y, z);
        return control != null && kind(Blocks.type(world, x, y, z)) == Kind.REPEATER && control.logic.queue;
    }

    public static void mode(World world, int x, int y, int z, boolean inverted, boolean queue) {
        Control control = Control.at(world, x, y, z);
        Kind kind = kind(Blocks.type(world, x, y, z));
        if (control == null || (kind != Kind.REPEATER && kind != Kind.EXTENDER && kind != Kind.TIMER)) return;
        control.logic.inverted = inverted;
        if (kind == Kind.REPEATER) control.logic.queue = queue;
        BlockEntities.markChanged(world, x, y, z);
        show(world, x, y, z, kind, control.logic.output(kind));
    }

    /** Safe to call from screens and the probe. Reading the output never advances the clock. */
    public static int output(World world, int x, int y, int z) {
        Control control = Control.at(world, x, y, z);
        Kind kind = kind(Blocks.type(world, x, y, z));
        return control == null || kind == null ? 0 : control.logic.output(kind);
    }

    public static boolean flip(World world, int x, int y, int z) {
        Kind kind = kind(Blocks.type(world, x, y, z));
        if (kind != Kind.POWERED_LATCH && kind != Kind.TOGGLE_LATCH) return false;
        Control control = Control.at(world, x, y, z);
        Direction front = front(Blocks.rotation(world, x, y, z));
        boolean rear = SignalInputs.level(world, x, y, z, front.opposite()) > 0;
        boolean reset = kind == Kind.POWERED_LATCH && resetLevel(world, x, y, z, front) > 0;
        if (control == null || !control.logic.flip(kind, rear, reset)) return false;
        BlockEntities.markChanged(world, x, y, z);
        show(world, x, y, z, kind, control.logic.output(kind));
        return true;
    }

    private static int resetLevel(World world, int x, int y, int z, Direction front) {
        Direction side = front.dx == 0 ? Direction.EAST : Direction.SOUTH;
        return Math.max(SignalInputs.level(world, x, y, z, side), SignalInputs.level(world, x, y, z, side.opposite()));
    }

    private static SignalOutputs.Output sample(Kind kind, World world, int x, int y, int z) {
        Direction face = kind == Kind.LEVER ? null : front(Blocks.rotation(world, x, y, z));
        Control control = Control.at(world, x, y, z);
        if (control == null) {
            return new SignalOutputs.Output(0, face);
        }
        if (face != null) {
            boolean rear = SignalInputs.level(world, x, y, z, face.opposite()) > 0;
            boolean reset = kind == Kind.POWERED_LATCH && resetLevel(world, x, y, z, face) > 0;
            if (control.logic.step(kind, rear, reset)) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
        int output = control.logic.output(kind);
        show(world, x, y, z, kind, output);
        Direction support = kind == Kind.LEVER
            ? Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, -1, 0)) : face;
        return new SignalOutputs.Output(output, face, 0, support);
    }

    private static void show(World world, int x, int y, int z, Kind kind, int output) {
        String state = output == 0 ? Blocks.DEFAULT_STATE : kind == Kind.LEVER ? "Level_" + output : "On";
        Blocks.setState(world, x, y, z, state);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        Control control = Control.at(world, x, y, z);
        if (control == null) {
            return;
        }
        Kind kind = kind(Blocks.type(world, x, y, z));
        if (kind == null) {
            return;
        }
        ControlLogic logic = control.logic;
        if (kind == Kind.LEVER) {
            lines.add("All faces · Output " + logic.output(kind) + " / 15");
            return;
        }
        Direction face = front(Blocks.rotation(world, x, y, z));
        Direction rear = face.opposite();
        int input = SignalInputs.level(world, x, y, z, rear);
        lines.add("Rear " + rear + " · " + input + " / 15");
        switch (kind) {
            case POWERED_LATCH -> lines.add("Side reset " + resetLevel(world, x, y, z, face) + " / 15");
            case TOGGLE_LATCH -> lines.add("Toggles on each rising edge");
            case TIMER -> lines.add(time("Interval", logic.setting(kind))
                + (input > 0 ? " · Reset" : " · " + (logic.setting(kind) - logic.phase) + " left"));
            case EXTENDER -> lines.add(time("Hold", logic.setting(kind))
                + (input == 0 && logic.active > 0 ? " · " + logic.active + " left" : ""));
            case REPEATER -> lines.add(time("Delay", logic.setting(kind))
                + (logic.queued() > 0 ? " · Queued " + logic.queued() : ""));
            default -> {}
        }
        if (logic.inverted) lines.add("Inverted");
        if (kind == Kind.REPEATER) lines.add(logic.queue ? "Queue every pulse" : "Ignore pulses while waiting");
        lines.add("Output " + face + " · " + logic.output(kind) + " / 15");
    }

    private static String time(String label, int steps) {
        return label + " " + steps + " steps · " + (double) steps / STEPS_PER_SECOND + " s";
    }
}
