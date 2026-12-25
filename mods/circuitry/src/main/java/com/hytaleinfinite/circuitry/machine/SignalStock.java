package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PipeConnections;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import javax.annotation.Nullable;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Isolated, single-item parts with no links, pending work, custom settings or stored items. */
enum SignalStock {
    LOGIC("InfiniteSignalLogic"),
    INVERSE("InfiniteSignalLogic", "Gate4"),
    LATCH("InfiniteSignalLogic", "Gate8"),
    TORCH("InfiniteSignalLogic", "High"),
    DAYLIGHT("InfiniteSignalLogic"),
    TIMER("InfiniteSignalLogic"),
    OBSERVER("InfiniteSignalLogic"),
    CONSTANT("InfiniteSignalTimer"),
    AUTOMATIC("InfiniteSignalControl", "Closed"),
    DOOR("InfiniteSignalControl", "Closed"),
    TARGET("InfiniteSignalControl"),
    PISTON("InfiniteSignalPiston"),
    SENSOR("InfiniteSignalSensor"),
    VIBRATION("InfiniteSignalSensor"),
    LINK("InfiniteSignalSensor"),
    SURFACE("SignalsSurfaceWire", "F1_15"),
    PLATE("InfiniteSignalLogic"),
    WEIGHTED("InfiniteSignalSensor"),
    GATE("InfiniteSignalTimer"),
    JUNCTION("InfiniteTube"),
    INLINE("InfiniteTube"),
    DROPPER("InfiniteTube"),
    HOPPER("InfiniteTube"),
    DISPENSER("InfiniteSignalControl");

    private final String component;
    @Nullable private final String rest;

    SignalStock(String component) { this(component, null); }

    SignalStock(String component, @Nullable String rest) {
        this.component = component;
        this.rest = rest;
    }

    @Nullable
    static SignalStock of(String id) {
        return switch (id) {
            case "Signals_AND", "Signals_AND3", "Signals_Bundled_Gate", "Signals_Comparator",
                 "Signals_Data_Latch", "Signals_Data_Register", "Signals_Diode", "Signals_Multiplexer",
                 "Signals_OR", "Signals_OR3", "Signals_Pulse_Extender", "Signals_Pulse_Gate",
                 "Signals_Repeater", "Signals_Toggle_Gate", "Signals_XOR" -> LOGIC;
            case "Signals_NAND", "Signals_NAND3", "Signals_NOR", "Signals_NOR3", "Signals_XNOR",
                "Signals_NOT" -> INVERSE;
            case "Signals_Latch" -> LATCH;
            case "Signals_Torch" -> TORCH;
            case "Signals_Daylight_Sensor" -> DAYLIGHT;
            case "Signals_Timer" -> TIMER;
            case "Signals_Observer" -> OBSERVER;
            case "Signals_Constant" -> CONSTANT;
            case "Signals_Automatic_Gate" -> AUTOMATIC;
            case "Signals_Automatic_Door" -> DOOR;
            case "Signals_Target_Pad" -> TARGET;
            case "Signals_Piston", "Signals_Sticky_Piston" -> PISTON;
            case "Signals_Tripwire_Hook", "Signals_Trapped_Reader" -> SENSOR;
            case "Signals_Vibration_Sensor" -> VIBRATION;
            case "Signals_Wire_Post", "Signals_Wire_Relay" -> LINK;
            case "Signals_Surface_Wire" -> SURFACE;
            case "Signals_Pressure_Plate", "Signals_Wooden_Pressure_Plate" -> PLATE;
            case "Signals_Light_Weighted_Pressure_Plate", "Signals_Heavy_Weighted_Pressure_Plate" -> WEIGHTED;
            case "Signals_Gate", "Signals_Trapdoor" -> GATE;
            case "Signals_Dropper" -> DROPPER;
            case "Signals_Hopper" -> HOPPER;
            case "Signals_Utility_Dispenser" -> DISPENSER;
            case "Signals_Filter_Tube", "Signals_Loading_Tube" -> INLINE;
            case "Signals_Distributor", "Signals_Item_Tube", "Signals_Item_Tube_Black", "Signals_Item_Tube_Blue",
                 "Signals_Item_Tube_Brown", "Signals_Item_Tube_Cyan", "Signals_Item_Tube_Gray", "Signals_Item_Tube_Green",
                 "Signals_Item_Tube_Light_Blue", "Signals_Item_Tube_Light_Gray", "Signals_Item_Tube_Lime",
                 "Signals_Item_Tube_Magenta", "Signals_Item_Tube_Orange", "Signals_Item_Tube_Pink",
                 "Signals_Item_Tube_Purple", "Signals_Item_Tube_Red", "Signals_Item_Tube_White",
                 "Signals_Item_Tube_Yellow" -> JUNCTION;
            default -> null;
        };
    }

    boolean supported(BlockType block) {
        var registry = ChunkStore.REGISTRY.getData();
        var type = registry.getComponentType(component);
        if (WireFaces.provider() == null || !SignalInputs.hasDriver() || type == null
                || !block.getBlockEntity().getArchetype().contains(type) || registry.getComponentCodec(type) == null)
            return false;
        var gathering = block.getGathering();
        var drop = gathering == null ? null : gathering.getBreaking();
        if (this == SURFACE) {
            // The signals provider refunds each fitted face. There must be no second
            // item in the native break table or unsupported third component.
            var part = registry.getComponentType("InfiniteSignalPart");
            var loot = HarvestLoot.digging(block, 0);
            return part != null && registry.getComponentCodec(part) != null
                && block.getBlockEntity().getArchetype().contains(part)
                && drop != null && drop.getItemId() == null && "Empty".equals(drop.getDropListId())
                && loot != null && loot.maximum().isEmpty();
        }
        if (drop == null || drop.getQuantity() > 1 || drop.getDropListId() != null
                || drop.getItemId() != null && !block.getId().equals(drop.getItemId())) return false;
        return switch (this) {
            case WEIGHTED, SENSOR, TARGET -> SignalOutputs.source(block) != null;
            case VIBRATION -> SignalOutputs.source(block) instanceof SignalOutputs.Listener;
            case CONSTANT -> SignalOutputs.source(block) != null && BlockMotion.registered(block.getId());
            case LINK -> SignalOutputs.source(block) != null && SignalInputs.receiver(block) != null;
            case AUTOMATIC, DOOR, PISTON -> SignalInputs.receiver(block) != null;
            case DROPPER, DISPENSER -> BlockMotion.activeStorage(block.getId()) != null
                && BlockMotion.storageCapacity(block) == 9 && SignalInputs.receiver(block) != null;
            case GATE, HOPPER -> SignalInputs.receiver(block) != null;
            case INLINE -> !"Signals_Loading_Tube".equals(block.getId()) || SignalInputs.receiver(block) != null;
            default -> true;
        };
    }

    /** A newly placed inverter is high. Only accept the precise authored resting appearance,
     * with the full saved logic checked separately. Daylight output follows the sky. */
    static boolean resting(BlockType base, BlockType raw) {
        var stock = of(base.getId());
        if (stock == DAYLIGHT) {
            for (int i = 1; i <= SignalInputs.MAX; i++) {
                if (raw == base.getBlockForState("Level" + i)) return true;
            }
            return false;
        }
        return stock != null && stock.rest != null && raw == base.getBlockForState(stock.rest);
    }

    /** Also authorize empty contacts. A free output can be high, face a live sensor,
     * watch a change or see a pending stroke before its next electrical sample. */
    boolean checkFaces() {
        return switch (this) {
            case INVERSE, LATCH, TORCH, DAYLIGHT, OBSERVER, CONSTANT, AUTOMATIC, TARGET, PISTON, SENSOR, LINK,
                SURFACE, DOOR, VIBRATION, TIMER -> true;
            default -> false;
        };
    }

    /** A solid cap blocks both kinds of hopper pickup. Neither end can be a port. */
    static boolean sealed(World world, Cell pad, Direction side) {
        return side.dy != 0 && !Blocks.isClear(pad.block()) && !StorageTransfer.moving(world, pad.pos())
            && ItemLookup.find(world, pad.x(), pad.y(), pad.z(), null) == null
            && ItemLookup.find(world, pad.x(), pad.y(), pad.z(), side.opposite()) == null
            && PipeConnections.at(world, pad.x(), pad.y(), pad.z(), side.opposite()) == null;
    }

    /** Pressure plates sample loose items as well as creatures. A plate with a pending
     * contact must remain in place even in the interval before the next sensor tick. */
    boolean site(World world, Cell at, Direction backing) {
        if (StorageTransfer.moving(world, at.pos()) || BlockMotion.occupied(world, at.pos())) return false;
        if (checkFaces()) {
            // Default gates only drive straight ahead or behind. Their normal stays clear.
            if (this == INVERSE || this == LATCH || this == SURFACE) return true;
            if (this == TORCH) return backing != Direction.UP;
            if (backing != Direction.DOWN) return false;
            if (this == VIBRATION) {
                var sensor = BlockType.getAssetMap().getAsset("Signals_Vibration_Sensor");
                return SignalOutputs.source(sensor) instanceof SignalOutputs.Listener listener
                    && listener.quiet(world, at.x(), at.y(), at.z());
            }
            // Include the target's full item-tracking region between samples.
            return this != TARGET || DroppedItems.within(world,
                new Vector3d(at.x() - 1.5, at.y() - 1, at.z() - 1.5),
                new Vector3d(at.x() + 2.5, at.y() + 2, at.z() + 2.5)).isEmpty();
        }
        if (this == GATE || this == DISPENSER) return backing == Direction.DOWN;
        if (this != PLATE && this != WEIGHTED && this != HOPPER) return true;
        return backing == Direction.DOWN && DroppedItems.within(world,
            new Vector3d(at.x() - .2, at.y() - .1, at.z() - .2),
            new Vector3d(at.x() + 1.2, at.y() + (this == HOPPER ? 1.7 : 1.25), at.z() + 1.2)).isEmpty();
    }

    /** Require the live provider's own view of every socket, tray and pulse. */
    boolean idle(World world, Cell at) {
        // Even between pulses a free-running timer has a saved next transition.
        if (this == TIMER) return false;
        int x = at.x(), y = at.y(), z = at.z();
        if (rest != null && !resting(Blocks.withoutState(at.block()), at.block())) return false;
        if (this == SURFACE) {
            var provider = WireFaces.provider();
            int face = 1 << Direction.DOWN.toWorld(at.rotation()).ordinal();
            return provider != null && new WireFaces.State(face, 0).equals(provider.read(world, new Vector3i(x, y, z)));
        }
        if (this == JUNCTION || this == INLINE) {
            if (ItemLookup.find(world, x, y, z, null) == null) return false;
            var axis = Direction.UP.toWorld(at.rotation()).axis();
            for (var side : Direction.ALL) {
                var end = PipeConnections.at(world, x, y, z, side);
                if (end != (this == JUNCTION || side.axis() == axis ? PipeConnections.Kind.ITEM : null)) return false;
            }
        }
        if (this == HOPPER) {
            if (StorageTransfer.moving(world, at.pos())) return false;
            var intake = ItemLookup.find(world, x, y, z, Direction.UP);
            var outlet = ItemLookup.find(world, x, y, z, Direction.DOWN);
            var fill = SignalReadings.read(world, x, y, z, SignalReadings.Kind.ITEMS);
            var activity = SignalReadings.read(world, x, y, z, SignalReadings.Kind.ACTIVITY);
            return fill != null && fill.capacity() == 5 && fill.amount() == 0
                && activity != null && activity.amount() == 0
                && intake != null && intake.canInsert() && outlet != null && outlet.canExtract();
        }
        if (this != DROPPER && this != DISPENSER) return true;
        var storage = BlockMotion.activeStorage(Blocks.withoutState(at.block()).getId());
        if (storage == null || !storage.validSetting(0) || StorageTransfer.moving(world, at.pos())
                || BlockMotion.storageSetting(world, at.pos()) != 0) return false;
        var slots = storage.slots(world, x, y, z);
        return slots != null && slots.getCapacity() == 9 && slots.isEmpty();
    }

    boolean pristine(Cell at, BsonValue expected, BsonValue actual) {
        if (!expected.isDocument() || !actual.isDocument()) return false;
        var defaults = expected.asDocument();
        var saved = actual.asDocument();
        switch (this) {
            case LOGIC, PLATE, WEIGHTED, INVERSE, LATCH, TORCH, DAYLIGHT, SENSOR, LINK, VIBRATION -> {
                if (!BsonBoolean.FALSE.equals(defaults.get("Mounted"))) return false;
                defaults.put("Mounted", BsonBoolean.TRUE);
            }
            default -> { }
        }
        // Derive only the provider's initial sample. Compare every other field, including
        // delay, latch memory, pending strikes, travel, targets, wire links and pulse clocks.
        if (this == INVERSE || this == TORCH) {
            defaults.put("Output", new BsonInt32(SignalInputs.MAX));
            defaults.put("Target", new BsonInt32(SignalInputs.MAX));
        } else if (this == DAYLIGHT) {
            if (!saved.isInt32("Output")) return false;
            int level = saved.getInt32("Output").getValue();
            var base = Blocks.withoutState(at.block());
            if (level < 0 || level > SignalInputs.MAX
                || at.block() != (level == 0 ? base : base.getBlockForState("Level" + level))) return false;
            defaults.put("Output", new BsonInt32(level));
            // The light it stands in is a measurement too.
            if (saved.isInt32("Light")) defaults.put("Light", saved.get("Light"));
        } else if (this == OBSERVER) {
            var eye = Direction.UP.toWorld(at.rotation());
            if (eye == Direction.DOWN || defaults.containsKey("Observation")) return false;
            defaults.put("Observation", new BsonDocument()
                .append("Face", new BsonInt32(eye.ordinal()))
                .append("Block", new BsonString(BlockType.EMPTY_KEY))
                .append("Rotation", new BsonInt32(0)).append("Filler", new BsonInt32(0))
                .append("Sending", BsonBoolean.FALSE));
        }
        // The provider creates these trays lazily. Compare the full encoded trays
        // with fresh containers as well as checking the live slots above.
        if (this == DROPPER) tray(defaults, "Storage", 9);
        if (this == HOPPER) tray(defaults, "Storage", 5);
        if (this == DISPENSER) {
            tray(defaults, "Supply", 6);
            tray(defaults, "Returns", 3);
        }
        return saved.equals(defaults);
    }

    private static void tray(BsonDocument defaults, String key, int size) {
        defaults.putIfAbsent(key, SimpleItemContainer.CODEC.encode(new SimpleItemContainer((short) size), new ExtraInfo()));
    }
}
