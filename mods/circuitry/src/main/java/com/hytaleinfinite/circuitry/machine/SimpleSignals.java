package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;

/** Isolated fixtures and single parts. The optional signal provider owns their operating lifecycle. */
final class SimpleSignals {
    private SimpleSignals() {}

    private static boolean button(String id) { return id.equals("Signals_Button") || id.equals("Signals_Wooden_Button"); }

    static boolean control(String id) {
        return id.equals("Signals_Lever") || button(id);
    }

    /** Every entry has exactly one paid item, one supporting face and one saved part.
     * A folded surface wire can hold several items and issues its own break refunds. */
    static boolean wire(String id) {
        return switch (id) {
            case "Signals_Wire", "Signals_Bundled_Wire", "Signals_Crossing", "Signals_Junction",
                 "Signals_Channel_Tap", "Signals_Ribbon_Display",
                 "Signals_Insulated_Black", "Signals_Insulated_Blue", "Signals_Insulated_Brown",
                 "Signals_Insulated_Cyan", "Signals_Insulated_Gray", "Signals_Insulated_Green",
                 "Signals_Insulated_Light_Blue", "Signals_Insulated_Light_Gray", "Signals_Insulated_Lime",
                 "Signals_Insulated_Magenta", "Signals_Insulated_Orange", "Signals_Insulated_Pink",
                 "Signals_Insulated_Purple", "Signals_Insulated_Red", "Signals_Insulated_White",
                 "Signals_Insulated_Yellow" -> true;
            default -> false;
        };
    }

    static boolean secured(String id) { return wire(id) || SignalStock.of(id) != null; }

    static boolean candidate(String id) {
        return switch (id) {
            case "Signals_Lamp", "Signals_Toggle_Lamp", "Signals_Display", "Signals_Note_Block", "Signals_Bell",
                 "Signals_Lever", "Signals_Button", "Signals_Wooden_Button" -> true;
            default -> secured(id);
        };
    }

    /** Require both the provider's opt-in and the exact authored component set. An incomplete
     * installation must never turn an unknown component into apparently ordinary building stock. */
    static boolean supported(BlockType block) {
        var id = block.getId();
        var stock = SignalStock.of(id);
        if (!candidate(id) || block.getBlockEntity() == null || block.getMaterial() != BlockMaterial.Solid
                || block.isState() || !HarvestLoot.specimen(block)
                || stock != SignalStock.DOOR && !FieldWork.single(block)) return false;
        var schema = block.getBlockEntity().getArchetype();
        var registry = ChunkStore.REGISTRY.getData();
        boolean lever = id.equals("Signals_Lever"), button = button(id);
        if (schema.count() != (button || stock == SignalStock.SURFACE ? 2 : 1)) return false;
        if (stock != null) return stock.supported(block);
        if (wire(id)) {
            var part = registry.getComponentType("InfiniteSignalPart");
            return WireFaces.provider() != null && SignalInputs.hasDriver()
                && part != null && schema.contains(part) && registry.getComponentCodec(part) != null;
        }
        if (!BlockMotion.registered(id)) return false;
        if (!lever) {
            var timer = registry.getComponentType("InfiniteSignalTimer");
            if (timer == null || !schema.contains(timer) || registry.getComponentCodec(timer) == null) return false;
        }
        if (lever || button) {
            var part = registry.getComponentType("InfiniteSignalPart");
            return part != null && schema.contains(part) && registry.getComponentCodec(part) != null
                && SignalFittings.control(id) != null;
        }
        if (SignalInputs.receiver(block) == null) return false;
        // The lamps and the Display are the indicators explicitly registered as rebuildable.
        // Other moving fittings carry data through a different API and cannot be inferred safe.
        return switch (id) {
            case "Signals_Lamp", "Signals_Toggle_Lamp", "Signals_Display" -> BlockMotion.fitting(id) == null;
            default -> SignalFittings.voice(id) != null;
        };
    }

    static boolean idle(World world, Cell at) {
        var id = Blocks.withoutState(at.block()).getId();
        var voice = SignalFittings.voice(id);
        if (voice != null && voice.pitch(world, at.pos()) != 0) return false;
        var control = SignalFittings.control(id);
        return control == null || control.read(world, at.pos()) == 0;
    }
}
