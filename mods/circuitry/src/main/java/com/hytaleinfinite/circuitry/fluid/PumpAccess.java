package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import java.util.Objects;
import java.util.UUID;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The same builder and product are used for every contact along one intake route. */
record PumpAccess(World world, @Nullable UUID builder, PumpIntake tip) {
    boolean oilSand() { return tip.end() == PumpIntake.End.OIL; }
    String fluid() { return tip.fluid(); }

    /** Recheck both the controller and the open shaft after external events. */
    boolean current(long controller, FluidPump pump) {
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        return FluidPump.at(world, x, y, z) == pump && Objects.equals(builder, pump.builder)
            && SignalInputs.level(world, x, y, z) == 0 && pump.canCollect(fluid())
            && tip.equals(PumpIntake.trace(world, x, y, z, pump.extension));
    }

    boolean permits(long pos, BlockType block) {
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || oilSand() && !rules.isBlockBreakingAllowed(block)) return false;
        if (!MachinePermissions.registered()) return true;
        var contact = new MachinePermissions.Contact(world, builder, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
            Direction.DOWN, oilSand() ? MachinePermissions.Kind.BREAK : MachinePermissions.Kind.USE,
            Pumps.PUMP, block, ItemStack.EMPTY, fluid());
        return MachinePermissions.check(contact) != MachinePermissions.Decision.DENY;
    }

    /** Resolve one identity per stroke. Surveying a lake never fires events for unselected branches. */
    boolean consult(Predicate<LongPredicate> route) {
        return builder == null || MachineActor.consult(world, builder, "Fluid Pump", user -> {
            var ref = user.getReference();
            return ref != null && route.test(pos -> contact(ref, pos)) && ref.isValid() && ref == user.getReference();
        });
    }

    private boolean contact(Ref<EntityStore> player, long pos) {
        if (!player.isValid()) return false;
        if (!oilSand()) return MachineActor.use(world, player, pos, InteractionType.Secondary, ItemStack.EMPTY);
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null || !PumpIntake.OIL_SAND.equals(block.getId())) return false;
        var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(at), block);
        BlockBreaks.consult(player, event);
        return player.isValid() && !event.isCancelled() && at.equals(event.getTargetBlock())
            && event.getChunkGrid() == world.getChunkStore() && event.getBlockType() == block;
    }
}
