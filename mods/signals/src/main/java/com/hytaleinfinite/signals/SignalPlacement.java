package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Local +Y points away from a mount, or into the block being watched by an observer. */
public final class SignalPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    public SignalPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || SurfaceUse.checking(event)
                || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)) {
            return;
        }
        ItemStack item = event.getItemInHand();
        String key = item == null ? null : item.getBlockKey();
        Vector3i target = event.getTargetBlock();
        if (target == null || key == null) {
            return;
        }
        BlockType type = BlockType.getAssetMap().getAsset(key);
        SignalLogic logic = Blocks.template(type, SignalLogic.type);
        SignalPart part = SignalPart.of(type);
        if (logic != null && (logic.kind == SignalLogic.Kind.PLATE || logic.kind == SignalLogic.Kind.DAYLIGHT)) {
            event.setRotation(RotationTuple.NONE);
            return;
        }
        if (logic == null && part == null) {
            return;
        }
        World world = store.getExternalData().getWorld();
        Vector3i hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        BlockHit contact = hit != null && SurfaceWires.at(world, hit.x, hit.y, hit.z) != null
            ? BlockHit.of(world, buffer, chunk.getReferenceTo(index), hit) : null;
        var mount = hit == null ? RotationTuple.NONE : facing(world, target, hit, contact);
        if (logic != null && logic.directional() || part != null && part.selector()) {
            HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
            if (head != null) {
                var look = head.getDirection();
                event.setRotation(mounted(Direction.of(Blocks.rotate(mount, 0, 1, 0)), look.x(), look.y(), look.z()));
            } else {
                event.setRotation(mount);
            }
        } else if (logic != null && logic.kind == SignalLogic.Kind.OBSERVER) {
            Direction watch = hit == null ? null : Direction.of(hit.x - target.x, hit.y - target.y, hit.z - target.z);
            if (watch == null) {
                HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
                if (head == null) {
                    return;
                }
                var look = head.getDirection();
                watch = Math.abs(look.y()) >= Math.max(Math.abs(look.x()), Math.abs(look.z()))
                    ? (look.y() > 0 ? Direction.UP : Direction.DOWN)
                    : Direction.of(Blocks.rotate(along(look.x(), look.z()), 0, 0, 1));
            }
            event.setRotation(RotationTuple.get(Blocks.rotationFacing(watch)));
        } else if (hit != null) {
            event.setRotation(mount);
        }
        // A torch lights the block above it. Under a block it would switch itself off and on forever.
        if (logic != null && logic.kind == SignalLogic.Kind.TORCH
                && Direction.of(Blocks.rotate(event.getRotation(), 0, 1, 0)) == Direction.DOWN) {
            event.setCancelled(true);
        }
    }

    /** The tip marked on the top points away from the player, along local +Z. */
    public static RotationTuple along(double x, double z) {
        return mounted(Direction.UP, x, 0, z);
    }

    /** Project the player's look into the mounting plane. Face straight up on a head-on wall click. */
    public static RotationTuple mounted(Direction normal, double x, double y, double z) {
        if (normal.dx != 0) x = 0;
        if (normal.dy != 0) y = 0;
        if (normal.dz != 0) z = 0;
        Direction forward;
        if (normal.dy == 0 && Math.max(Math.abs(x), Math.abs(z)) <= Math.abs(y)) {
            forward = y < 0 ? Direction.DOWN : Direction.UP;
        } else if (Math.abs(x) > Math.abs(z)) {
            forward = x > 0 ? Direction.EAST : Direction.WEST;
        } else {
            forward = z > 0 ? Direction.SOUTH : Direction.NORTH;
        }
        for (RotationTuple r : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(r, 0, 1, 0)) == normal && Direction.of(Blocks.rotate(r, 0, 0, 1)) == forward) {
                return r;
            }
        }
        return RotationTuple.NONE;
    }

    private static boolean plate(BlockType type) {
        SignalLogic logic = Blocks.template(type, SignalLogic.type);
        SignalPart part = SignalPart.of(type);
        return logic != null && logic.directional() || part != null && part.selector();
    }

    static void registerParts() {
        var part = new WrenchInteraction.Part() {
            @Override public RotationTuple turn(BlockType type, RotationTuple before) {
                return plate(type) ? aroundNormal(before) : null;
            }

            @Override public void changed(World world, long pos) {
                SignalNetwork.of(world).changed(pos);
            }
        };
        for (String name : new String[] {"Wire", "Bundled_Wire", "Crossing", "Channel_Tap", "Junction",
                "Lever", "Button", "Constant", "Lamp", "Toggle_Lamp", "Display", "Ribbon_Display", "Note_Block", "Bell",
                "Gate", "Trapdoor", "Wire_Post", "Wire_Relay", "Tripwire_Hook", "Pressure_Plate", "Light_Weighted_Pressure_Plate", "Heavy_Weighted_Pressure_Plate",
                "Daylight_Sensor", "Target_Pad", "Vibration_Sensor", "Trapped_Reader", "Bundled_Gate",
                "Comparator", "Data_Latch", "Data_Register", "Diode", "Latch", "Multiplexer", "Observer",
                "Pulse_Extender", "Pulse_Gate", "Repeater", "Timer", "Toggle_Gate", "Torch",
                "Powered_Rail", "Detector_Rail", "Activator_Rail",
                "AND", "AND3", "NAND", "NAND3", "NOR", "NOR3", "NOT", "OR", "OR3", "XNOR", "XOR"}) {
            WrenchInteraction.registerPart("Signals_" + name, part);
        }
        for (String colour : new String[] {"Black", "Blue", "Brown", "Cyan", "Gray", "Green", "Light_Blue",
                "Light_Gray", "Lime", "Magenta", "Orange", "Pink", "Purple", "Red", "White", "Yellow"}) {
            WrenchInteraction.registerPart("Signals_Insulated_" + colour, part);
        }

        // Secondary use still edits ports and aims pistons. Primary pickup collects the real cargo.
        var machine = new WrenchInteraction.Part() {
            @Override public RotationTuple turn(BlockType type, RotationTuple before) { return null; }

            @Override public boolean canRemove(World world, long pos, boolean pickup) {
                if (!pickup) return false;
                String id = Controls.id(world, pos);
                if (Pistons.base(id)) return Pistons.idle(world, pos);
                if (Controls.DISPENSER.equals(id) || Controls.GATE.equals(id)) return Controls.at(world, pos) != null;
                return Tube.at(world, pos) != null;
            }

            @Override public void changed(World world, long pos) {
                SignalNetwork.of(world).changed(pos);
            }
        };
        for (String id : new String[] {Pistons.NORMAL, Pistons.STICKY, Controls.DISPENSER, Controls.GATE,
                "Signals_Item_Tube", "Signals_Filter_Tube", "Signals_Loading_Tube", "Signals_Distributor",
                "Signals_Hopper", "Signals_Dropper"}) WrenchInteraction.registerPart(id, machine);
        for (int i = 1; i < Tube.COLORS.length; i++) {
            WrenchInteraction.registerPart("Signals_Item_Tube_" + Tube.COLORS[i], machine);
        }
    }

    private static RotationTuple aroundNormal(RotationTuple before) {
        var across = Blocks.rotate(before, 1, 0, 0);
        var normal = Direction.of(Blocks.rotate(before, 0, 1, 0));
        return mounted(normal, across.x, across.y, across.z);
    }

    /** Turn around the face normal, keeping the programmed delay, mode and stored bits. */
    public static boolean turn(World world, int x, int y, int z) {
        var type = Blocks.type(world, x, y, z);
        if (type == null || !plate(type)) {
            return false;
        }
        var ref = Blocks.sectionRef(world, x, y, z);
        var section = Blocks.section(world, x, y, z);
        if (ref == null || section == null) {
            return false;
        }
        var before = Blocks.rotation(world, x, y, z);
        var after = aroundNormal(before);
        int flags = SetBlockSettings.NO_UPDATE_STATE | SetBlockSettings.NO_DROP_ITEMS
            | SetBlockSettings.NO_FIRE_ON_BREAK | SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO;
        if (!BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, section.get(x, y, z), type,
                after.index(), FillerBlockUtil.NO_FILLER, flags)) {
            return false;
        }
        SignalNetwork.of(world).changed(BlockPos.pack(x, y, z));
        LeverInteraction.sound(world, x, y, z, "Press");
        return true;
    }

    public static RotationTuple facing(World world, Vector3i target, Vector3i hit) {
        return facing(world, target, hit, null);
    }

    private static RotationTuple facing(World world, Vector3i target, Vector3i hit, @Nullable BlockHit contact) {
        Direction face = Direction.of(target.x - hit.x, target.y - hit.y, target.z - hit.z);
        BlockType base = Blocks.type(world, hit.x, hit.y, hit.z);
        if (face != null && base != null && (SignalPart.of(base) != null || plate(base))) {
            RotationTuple rotation = Blocks.rotation(world, hit.x, hit.y, hit.z);
            Direction normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            if (SurfaceWires.ITEM.equals(Blocks.withoutState(base).getId())) {
                // The original support may have been peeled off. Even without a precise
                // hit, follow a fitted plane with a backing in the destination cell.
                BlockHit aim = contact != null ? contact : new BlockHit(normal.opposite(), 0, 0, 0);
                Direction support = SurfacePlacement.extension(world, hit, target, aim);
                if (support != null) {
                    return RotationTuple.get(Blocks.rotationFacing(support.opposite()));
                }
            } else if (normal != null && normal.axis() != face.axis()) {
                return rotation; // Extend an existing floor, wall or ceiling run.
            }
        }
        return RotationTuple.get(Blocks.rotationFacing(face == null ? Direction.UP : face));
    }
}
