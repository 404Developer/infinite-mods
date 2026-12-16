package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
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
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

/** A separate carriage keeps ordinary gantries and loose tools passive. */
public final class MobileWorkshop {
    public static final String CAR = "Kinetic_Work_Carriage";
    public static final String DRILL = "Kinetic_Mobile_Drill";
    public static final String SAW = "Kinetic_Mobile_Saw";
    public static final String HARVESTER = "Kinetic_Mobile_Harvester";
    public static final String DEPLOYER = "Kinetic_Mobile_Deployer";
    public static final String CHEST = "Kinetic_Mobile_Chest";
    public static final String TANK = "Kinetic_Mobile_Tank";
    public static final String ITEMS = "Kinetic_Portable_Item_Interface";
    public static final String FLUID = "Kinetic_Portable_Fluid_Interface";
    private static final Set<String> TOOLS = Set.of(DRILL, SAW, HARVESTER, DEPLOYER, ITEMS, FLUID);

    private MobileWorkshop() {}

    public static boolean socket(String name) { return ITEMS.equals(name) || FLUID.equals(name); }
    public static boolean tool(String name) { return TOOLS.contains(name); }
    public static boolean cargo(String name) { return CHEST.equals(name) || TANK.equals(name); }
    public static boolean attachment(String name) { return tool(name) || cargo(name); }

    public static void setup(KineticPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        MobileHold.type = registry.registerComponent(MobileHold.class, "KineticMobileHold", MobileHold.CODEC);
        MobileTool.type = registry.registerComponent(MobileTool.class, "KineticMobileTool", MobileTool.CODEC);
        // Only visual timers may be rebuilt. Loaded holds are never generally movable.
        for (String tool : TOOLS) {
            BlockMotion.registerRebuildable(tool);
        }
        MobileAccess.register(plugin);
        ItemLookup.registerComponent(MobileHold.type);
        FluidLookup.registerComponent(MobileHold.type);
        SignalInputs.register(ITEMS);
        SignalInputs.register(FLUID);
        SignalReadings.register(CHEST, (world, x, y, z, kind) -> {
            var hold = MobileHold.at(world, x, y, z);
            return hold != null && kind == SignalReadings.Kind.ITEMS ? SignalReadings.inventory(hold.items) : null;
        });
        Inspector.register(MobileWorkshop::inspect);
        WrenchInteraction.register((world, buffer, entity, at) -> {
            Message msg = adjust(world, at.x, at.y, at.z);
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
        plugin.getEntityStoreRegistry().registerSystem(holds.new Placing());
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
                if (!GantryDisplays.hidden(world, pos) && !GantryDisplays.mounted(world, pos)) {
                    Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), tool.pose(world.getTick()));
                }
                if (world.getTick() >= tool.until) {
                    tool.until = -1;
                }
            }
        });
    }

    @Nullable
    public static Message adjust(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        var hold = MobileHold.at(world, pos);
        if (hold != null && !hold.retired && !hold.inTransit) {
            hold.loading = !hold.loading;
            changed(world, pos);
            return Message.translation(hold.loading ? "kinetic.mobile.load" : "kinetic.mobile.unload");
        }
        String name = id(world, pos);
        if (tool(name)) {
            if (GantryDisplays.hidden(world, pos)) {
                return Message.translation("kinetic.mobile.moving");
            }
            if (!BlockMotion.movable(world, pos)) {
                return null;
            }
            Direction next = Direction.ALL[(face(world, pos).ordinal() + 1) % Direction.ALL.length];
            if (HoldMove.write(world, pos, name, Blocks.rotationFacing(next))) {
                return Message.translation("kinetic.mobile.facing").param("direction", next.toString());
            }
        }
        return null;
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
                    contents.stream().limit(3).map(Format::items).forEach(lines::add);
                }
                lines.add((hold.loading ? "Load at dock" : "Unload at dock") + " · wrench to reverse");
            }
        } else if (tool(name)) {
            lines.add("Facing " + face(world, pos) + (GantryDisplays.hidden(world, pos)
                ? " · stop the carriage to turn" : " · wrench to turn"));
            lines.add(switch (name) {
                case DRILL -> "Cut natural stone, soil and ore · bring a Mobile Chest";
                case SAW -> "Cut upright trunks · fit beside a tree lane";
                case HARVESTER -> "Point down over ripe crops · harvest and replant";
                case DEPLOYER -> "Lay building blocks or plant seeds from a Mobile Chest";
                default -> "Face a matching port across one air block · storage behind fixed port";
            });
            if (socket(name)) {
                lines.add("Power fixed port to reverse the hold's setting");
            }
            var tool = MobileTool.at(world, pos);
            if (tool != null && !tool.status.isEmpty()) {
                lines.add(tool.status);
            }
        }
    }

    static String id(World world, long pos) {
        BlockType type = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return type == null ? "" : type.getId();
    }

    static Direction face(World world, long pos) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), 0, 1, 0));
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Animation on the persistent carriage model, including the opening stroke of a dock. */
    public static String mountedAction(World world, long pos) {
        var tool = MobileTool.at(world, pos);
        return tool == null ? Blocks.DEFAULT_STATE : tool.action(world.getTick());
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
