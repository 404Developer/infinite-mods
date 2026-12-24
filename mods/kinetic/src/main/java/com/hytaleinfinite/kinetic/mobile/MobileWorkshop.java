package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.kinetic.blueprint.MobileDrawing;
import com.hytaleinfinite.kinetic.blueprint.ScrollPage;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.belt.FunnelTransit;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.power.Windmills;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

/** Mobile tools share one job and storage implementation on moving builds. */
public final class MobileWorkshop {
    public static final String CAR = "Kinetic_Work_Carriage";
    public static final String DRILL = "Kinetic_Mobile_Drill";
    public static final String SAW = "Kinetic_Mobile_Saw";
    public static final String HARVESTER = "Kinetic_Mobile_Harvester";
    public static final String DEPLOYER = "Kinetic_Mobile_Deployer";
    public static final String PLOUGH = "Kinetic_Mobile_Plough";
    public static final String ROLLER = "Kinetic_Mobile_Roller";
    public static final String CHEST = "Kinetic_Mobile_Chest";
    public static final String TANK = "Kinetic_Mobile_Tank";
    public static final String ITEMS = "Kinetic_Portable_Item_Interface";
    public static final String FLUID = "Kinetic_Portable_Fluid_Interface";
    private static final Set<String> TOOLS = Set.of(DRILL, SAW, HARVESTER, DEPLOYER, PLOUGH, ROLLER, ITEMS, FLUID);

    private MobileWorkshop() {}

    public static boolean socket(String name) { return ITEMS.equals(name) || FLUID.equals(name); }
    public static boolean tool(String name) { return TOOLS.contains(name); }
    public static boolean cargo(String name) { return CHEST.equals(name) || TANK.equals(name); }
    public static boolean attachment(String name) { return tool(name) || cargo(name); }

    /** Block-based carriers retain shaft machines in their original form, including their settings. */
    public static boolean head(String name) { return tool(MountedMachines.operation(name)); }
    public static boolean worker(String name) { return head(name) || FunnelTransit.funnel(name) || BlockMotion.activeStorage(name) != null; }
    public static boolean mounted(String name) { return worker(name) || cargo(name); }

    /** Translate a preflighted load. The carrier finalizes the visit only after fitting its head. */
    public static boolean translate(World world, long[] payload, Direction way) {
        return HoldMove.translate(world, payload, way, false);
    }

    /** Finish the same visit after an indexed turn as after a straight move. */
    public static boolean rotate(World world, long[] payload, Map<Long, Long> moves, Direction axis, int step) {
        return rotate(world, payload, moves, axis, step, Map.of());
    }

    public static boolean rotate(World world, long[] payload, Map<Long, Long> moves, Direction axis, int step,
                                 Map<Long, Long> platforms) {
        return rotate(world, payload, moves, axis, step, platforms, Set.of());
    }

    public static boolean rotate(World world, long[] payload, Map<Long, Long> moves, Direction axis, int step,
                                 Map<Long, Long> platforms, Set<Long> swept) {
        if (moves.size() != payload.length) return false;
        for (long pos : payload) if (moves.get(pos) == null) return false;
        if (!HoldMove.transfer(world, payload, moves::get, axis, step, true, platforms, swept)) return false;
        long[] arrived = new long[payload.length];
        for (int i = 0; i < arrived.length; i++) arrived[i] = moves.get(payload[i]);
        WorkshopStep.arrived(world, arrived, payload);
        return true;
    }

    public static void setup(KineticPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        MobileHold.type = registry.registerComponent(MobileHold.class, "KineticMobileHold", MobileHold.CODEC);
        MobileTool.type = registry.registerComponent(MobileTool.class, "KineticMobileTool", MobileTool.CODEC);
        var tools = new IdleStock<>(MobileTool.type) {
            @Override protected boolean idle(World world, long pos, MobileTool tool) {
                return tool.idle(world.getTick());
            }
        };
        var ports = new IdleStock<>(MobileTool.type) {
            @Override public boolean clear(World world, long pos) {
                // A moving peer can still dock across one or two open spaces.
                for (var side : Direction.ALL) {
                    if (side.dy != 0) continue;
                    for (int distance = 2; distance <= 3; distance++) {
                        long there = BlockPos.offset(pos, side.dx * distance, 0, side.dz * distance);
                        var near = Blocks.type(world, BlockPos.x(there), BlockPos.y(there), BlockPos.z(there));
                        if (near == null || near.isUnknown() || socket(Blocks.withoutState(near).getId())
                                || BlockMotion.occupied(world, there)) return false;
                    }
                }
                return true;
            }
            @Override protected boolean idle(World world, long pos, MobileTool tool) {
                return tool.idle(world.getTick());
            }
        };
        for (String cargo : List.of(CHEST, TANK)) {
            new IdleStock<>(MobileHold.type) {
                @Override public boolean suppliesDrop() { return TANK.equals(cargo); }
                @Override protected boolean idle(World world, long pos, MobileHold hold) {
                    return hold.tank() == suppliesDrop() && hold.canDismantle() && hold.viewed == null
                        && !hold.collectOnArrival && hold.amount() == 0 && hold.items.isEmpty();
                }
            }.register(cargo);
        }
        // HoldMove transfers head settings separately from the rebuilt blocks.
        for (String tool : TOOLS) {
            (socket(tool) ? ports : tools).register(tool);
            BlockMotion.registerRebuildable(tool);
        }
        MobileAccess.register(plugin);
        MobileSetting.register(plugin);
        ItemLookup.registerComponent(MobileHold.type);
        FluidLookup.registerComponent(MobileHold.type);
        ItemLookup.registerComponent(MobileTool.type);
        FluidLookup.registerComponent(MobileTool.type);
        SignalInputs.register(ITEMS);
        SignalInputs.register(FLUID);
        for (String socket : List.of(ITEMS, FLUID)) {
            SignalReadings.register(socket, (world, x, y, z, kind) -> {
                var tool = MobileTool.at(world, BlockPos.pack(x, y, z));
                if (tool == null) return null;
                if (kind == SignalReadings.Kind.ACTIVITY)
                    return new SignalReadings.Reading(kind, "Linked".equals(tool.action(world.getTick())) ? 1 : 0, 1);
                return tool.link == null ? null : tool.link.reading(kind);
            }, SignalReadings.Kind.ACTIVITY);
        }
        SignalReadings.register(CHEST, (world, x, y, z, kind) -> {
            var hold = MobileHold.at(world, x, y, z);
            return hold != null && kind == SignalReadings.Kind.ITEMS ? SignalReadings.inventory(hold.items) : null;
        });
        Inspector.register(MobileWorkshop::inspect);
        WrenchInteraction.register((world, buffer, entity, at) -> {
            var movement = buffer.getComponent(entity, MovementStatesComponent.getComponentType());
            var states = movement == null ? null : movement.getMovementStates();
            Message msg = adjust(world, at.x, at.y, at.z, states != null && states.crouching);
            if (msg == null) {
                return false;
            }
            var player = buffer.getComponent(entity, PlayerRef.getComponentType());
            if (player != null) {
                player.sendMessage(msg);
            }
            return true;
        });
    }

    public static void start(KineticPlugin plugin) {
        var holds = new HoldTracker();
        var tools = new BlockTracker(MobileTool.type) {};
        plugin.getChunkStoreRegistry().registerSystem(holds);
        plugin.getChunkStoreRegistry().registerSystem(tools);
        plugin.getEntityStoreRegistry().registerSystem(new TankPlacement());
        plugin.getEntityStoreRegistry().registerSystem(new WorkshopDrops());
        WorldTicks.register(world -> {
            holds.tick(world);
            for (long pos : tools.positions(world)) {
                MobileTool tool = MobileTool.at(world, pos);
                if (tool == null || tool.until < 0) {
                    continue;
                }
                // Motion has committed every frame by now. Never unmask a tool between
                // translating its real block and moving the display over it.
                if (!GantryDisplays.hidden(world, pos) && !GantryDisplays.mounted(world, pos) && !Bearings.swinging(world, pos)
                        && !Windmills.carries(world, pos)) {
                    Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), tool.pose(world.getTick()));
                }
                if (world.getTick() >= tool.until) {
                    if (tool.link != null) tool.link.close();
                    tool.until = -1;
                }
            }
        });
    }

    @Nullable
    public static Message adjust(World world, int x, int y, int z) {
        return adjust(world, x, y, z, false);
    }

    @Nullable
    public static Message adjust(World world, int x, int y, int z, boolean crouching) {
        long pos = BlockPos.pack(x, y, z);
        var hold = MobileHold.at(world, pos);
        if (hold != null && !hold.retired && !hold.inTransit) {
            if (!hold.tank && crouching) {
                hold.waitForSpace = !hold.waitForSpace;
                changed(world, pos);
                return Message.translation(hold.waitForSpace ? "kinetic.mobile.waitForSpace" : "kinetic.mobile.overflow");
            }
            hold.loading = !hold.loading;
            changed(world, pos);
            return Message.translation(hold.loading ? "kinetic.mobile.load" : "kinetic.mobile.unload");
        }
        String name = id(world, pos);
        if (tool(name)) {
            if (GantryDisplays.hidden(world, pos) || Bearings.swinging(world, pos)) {
                return Message.translation("kinetic.mobile.moving");
            }
            if (!BlockMotion.movable(world, pos)) {
                return null;
            }
            var before = MobileTool.at(world, pos);
            if (before == null) return null;
            if (socket(name) && crouching) {
                before.settings = before.settings.withMode(before.reverseSignal() ? "" : "REVERSE");
                changed(world, pos);
                return Message.translation(before.reverseSignal() ? "kinetic.mobile.reverseSignal" : "kinetic.mobile.disableSignal");
            }
            var settings = before.settings;
            Direction next = Direction.ALL[(face(world, pos).ordinal() + 1) % Direction.ALL.length];
            if (HoldMove.write(world, pos, name, Blocks.rotationFacing(next))) {
                MobileTool.restore(world, pos, settings, false);
                Bonds.rebind(world, pos);
                return Message.translation("kinetic.mobile.facing").param("direction", next.toString());
            }
        }
        return null;
    }

    /** A preset cannot transfer a builder identity, a pinned print or past place/break approvals. */
    public static boolean configure(World world, long pos, int[] data, @Nullable PlayerRef editor) {
        if (!world.isInThread() || GantryDisplays.hidden(world, pos) || Bearings.swinging(world, pos)) return false;
        var tool = MobileTool.at(world, pos);
        String name = id(world, pos);
        var selection = ToolSettings.parse(name, data);
        if (tool == null || selection == null) return false;
        if (DEPLOYER.equals(name) && editor != null) {
            var ref = editor.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
            selection = selection.withOperator(editor.getUuid());
        }
        tool.replaceSettings(world, pos, selection);
        return true;
    }

    /** Change an idle tool. Holding a sample copies its id only. An empty hand advances the mode. */
    @Nullable
    public static Message configure(World world, int x, int y, int z, @Nullable ItemStack held, boolean crouch) {
        return configure(world, x, y, z, held, crouch, null);
    }

    @Nullable
    public static Message configure(World world, int x, int y, int z, @Nullable ItemStack held, boolean crouch,
                                    @Nullable PlayerRef player) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        if (!ToolSettings.configurable(name)) return null;
        var tool = MobileTool.at(world, pos);
        if (tool == null) return null;
        if (GantryDisplays.hidden(world, pos) || Bearings.swinging(world, pos)) return Message.translation("kinetic.mobile.moving");
        var settings = tool.settings;
        MobileDrawing assigned = null;
        if (crouch && DEPLOYER.equals(name)) {
            settings = settings.withReach(!settings.extended());
        } else if (!ItemStack.isEmpty(held) && (ROLLER.equals(name) || DEPLOYER.equals(name))) {
            String wanted = held.getItemId();
            if (DEPLOYER.equals(name) && ScrollPage.ITEM.equals(wanted)) {
                var drawing = player == null ? null : MobileDrawing.bind(world, player, held);
                if (drawing == null) return Message.translation("kinetic.mobile.pin");
                assigned = drawing;
                settings = new ToolSettings(ToolSettings.Mode.PRINT.name(), wanted, settings.extended(), drawing);
            } else if (settings.sample().equals(wanted)) {
                settings = settings.withSample("");
            } else {
                var picked = WorkshopSupply.sample(name, settings, held);
                if (picked == null) return Message.translation("kinetic.mobile.invalidSample");
                settings = picked;
            }
        } else {
            settings = settings.next(name);
        }
        if (DEPLOYER.equals(name) && player != null) settings = settings.withOperator(player.getUuid());
        MobileTool.restore(world, pos, settings, false);
        if (assigned != null) {
            var drawing = assigned;
            drawing.review(world, player, () -> MobileTool.at(world, pos) == tool && tool.settings.drawing() == drawing,
                () -> changed(world, pos));
        }
        play(world, pos, "SFX_Kinetic_Mobile_Work");
        return Message.translation("kinetic.mobile.setting").param("choice", settings.describe(name))
            .param("hint", settings.mode(name).hint);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        if (cargo(name)) {
            var hold = MobileHold.at(world, pos);
            if (hold != null) {
                if (hold.tank) {
                    lines.add(hold.gauge() + " · F with canister");
                } else {
                    var contents = hold.contents();
                    lines.add(contents.size() + " / " + MobileHold.SLOTS + " stacks · F to load or take");
                    lines.add(hold.waitForSpace ? "Tools wait for space" : "Excess tool drops fall loose");
                    lines.add("Crouch + wrench to change overflow");
                    contents.stream().limit(3).map(Format::items).forEach(lines::add);
                }
                lines.add((hold.loading ? "Load at dock" : "Unload at dock") + " · wrench to reverse");
            }
        } else if (tool(name)) {
            lines.add("Facing " + face(world, pos) + (GantryDisplays.hidden(world, pos)
                ? " · stop the assembly to turn" : " · wrench to turn"));
            lines.add("Glue to a train, cart, piston, pulley, gantry, lift, bearing or windmill");
            lines.add("Take a Mobile Chest for supplies and drops");
            var tool = MobileTool.at(world, pos);
            if (tool != null && ToolSettings.configurable(name)) {
                lines.add(tool.settings.describe(name));
                lines.add(tool.settings.mode(name).hint);
                lines.add(ToolSettings.controls(name));
            } else {
                lines.add(switch (name) {
                    case DRILL -> "Cut breakable blocks · bring a Mobile Chest";
                    case HARVESTER -> "Gather ripe crops and berries · trim wild foliage";
                    default -> "Face a matching port across one or two air blocks · connect automation to the fixed port";
                });
            }
            if (socket(name)) {
                lines.add((tool != null && tool.reverseSignal() ? "Signal reverses transfer" : "Signal disables docking")
                    + " · crouch + wrench to change");
            }
            if (tool != null && !tool.status.isEmpty()) {
                lines.add(tool.status);
            }
        }
    }

    static String id(World world, long pos) {
        BlockType type = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return type == null ? "" : type.getId();
    }

    public static Direction face(World world, long pos) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return face(id(world, pos), rotation);
    }

    public static Direction face(String block, RotationTuple rotation) {
        if (com.hytaleinfinite.kinetic.assembly.Deployer.BLOCK.equals(block))
            return Direction.of(Blocks.rotate(rotation, 0, -1, 0));
        return Direction.of(MountedMachines.HARVESTER.equals(block)
            ? Blocks.rotate(rotation, 0, 0, 1) : Blocks.rotate(rotation, 0, 1, 0));
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Animation on the persistent carriage model, including the opening stroke of a dock. */
    public static String mountedAction(World world, long pos) {
        var tool = MobileTool.at(world, pos);
        return tool == null ? Blocks.DEFAULT_STATE : tool.animation(world.getTick());
    }

    /** Restore the current load or tool action, even if it changed while this block was masked. */
    public static String displayState(World world, long pos) {
        var hold = MobileHold.at(world, pos);
        if (hold != null) {
            return hold.filled() ? "Full" : Blocks.DEFAULT_STATE;
        }
        var tool = MobileTool.at(world, pos);
        return tool == null ? Blocks.DEFAULT_STATE : tool.pose(world.getTick());
    }

    static void play(World world, long pos, String event) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault(event, -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                BlockPos.z(pos) + .5, world.getEntityStore().getStore());
        }
    }
}
