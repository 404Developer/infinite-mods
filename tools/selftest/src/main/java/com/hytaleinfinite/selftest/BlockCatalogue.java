package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.io.VarInt;
import com.hypixel.hytale.protocol.packets.assets.UpdateBlockTypes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.world.Blocks;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Headless players skip this part of login. Count the real wire entries without allocating a packet-sized buffer. */
final class BlockCatalogue {
    private BlockCatalogue() {}

    static void verify(boolean lattice, BiConsumer<Boolean, String> check, Consumer<String> log) {
        var assets = BlockType.getAssetMap();
        long bytes = UpdateBlockTypes.VARIABLE_BLOCK_START;
        int count = 0, stores = 0, cables = 0;
        for (int i = 0; i < assets.getNextIndex(); i++) {
            var block = assets.getAsset(i);
            if (block == null) continue;
            var packet = block.toPacket();
            bytes += Integer.BYTES + (long) packet.computeSize();
            count++;
            String id = block.getId();
            boolean cable = id.startsWith("*Lattice_") && id.contains("_Cable_State_Definitions_");
            if (!cable && !(id.startsWith("*Stowage_") && id.contains("_State_Definitions_"))) continue;
            var base = Blocks.withoutState(block);
            String current = block.getCurrentInteractionState();
            if (base == block || current == null || packet.states == null || packet.states.size() != 2
                    || !id.equals("*" + base.getId() + "_State_Definitions_" + current)
                    || base.getBlockForState(current) != block || Blocks.variant(block, current) != block
                    || Blocks.variant(block, Blocks.DEFAULT_STATE) != base || Blocks.variant(block, "Missing") != null)
                throw new AssertionError("Invalid visual state or repeated catalogue in " + id);
            var sibling = base.getState().getStateNames().stream()
                .filter(name -> !name.equals(current) && !name.equals(Blocks.DEFAULT_STATE)).findFirst().orElseThrow();
            if (Blocks.variant(block, sibling) != base.getBlockForState(sibling))
                throw new AssertionError("Missing sibling " + sibling + " from " + id);
            if (cable) cables++;
            else stores++;
        }
        bytes += VarInt.size(count);
        log.accept("Login block catalogue " + bytes + " of " + UpdateBlockTypes.MAX_SIZE + " bytes, "
            + count + " blocks, " + stores + " store appearances, " + cables + " cable appearances");
        check.accept(bytes <= UpdateBlockTypes.MAX_SIZE, "Client login fits the Hytale UpdateBlockTypes limit");
        check.accept(stores == 11771, "Every store appearance resolves its siblings and original ID");
        if (lattice) check.accept(cables == 5 * 3705, "Every cable appearance resolves its siblings and original ID");
    }
}
