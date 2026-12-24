package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/** A live Link Tool contact. The same battery model at the same coordinates can be a different installation. */
record LaserLink(long cell, long base, BlockType contact, BlockType controller, int rotation,
                 @Nullable Ref<ChunkStore> installation) {
    @Nullable
    static LaserLink read(World world, long cell) {
        if (!Transmission.awake(world, cell)) return null;
        long base = Transmission.base(world, cell);
        if (!Transmission.awake(world, base)) return null;
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
        var contact = Blocks.withoutState(Blocks.type(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)));
        var controller = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (contact == null || contact == BlockType.EMPTY || contact.isUnknown()
                || controller == null || controller == BlockType.EMPTY || controller.isUnknown()) return null;
        return new LaserLink(cell, base, contact, controller, Blocks.rotation(world, x, y, z).index(),
            BlockModule.getBlockEntity(world, x, y, z));
    }

    /** Both controls consult the frame and its controller. Local reach applies to the current click. */
    static boolean allowed(World world, UUID player, MiningMachine lens, long hit, long source,
                           long target, long destination, BooleanSupplier present) {
        if (!lens.permits(player) || lens.running() || lens.locked() || !present.getAsBoolean()) return false;
        var from = read(world, hit);
        var to = hit == target ? from : read(world, target);
        if (from == null || to == null || from.base != source || to.base != destination) return false;
        if (!LinkMarks.use(world, hit, source, player, MiningMachines.LASER)) return false;
        if (hit != target && (!LinkMarks.use(world, target, destination, player, MiningMachines.LASER)
                || !LinkMarks.permitted(world, hit, source, player, MiningMachines.LASER))) return false;
        return present.getAsBoolean() && from.equals(read(world, hit)) && (from == to || to.equals(read(world, target)))
            && Transmission.ready(world, source) && lens.permits(player) && !lens.running() && !lens.locked()
            && lens == MiningMachines.at(world, BlockPos.x(source), BlockPos.y(source), BlockPos.z(source));
    }
}
