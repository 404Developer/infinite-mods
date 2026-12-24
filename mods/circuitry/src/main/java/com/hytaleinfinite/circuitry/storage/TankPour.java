package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Primary on a port draws into the carried tank. Crouch to pour through the targeted face. */
public final class TankPour extends BlockInteraction {
    public static final String ID = "CircuitryTankPour";
    public static final BuilderCodec<TankPour> CODEC = BuilderCodec
        .builder(TankPour.class, TankPour::new, SimpleBlockInteraction.CODEC)
        .documentation("Draw from a fluid port or crouch to pour into it.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        if (ref == null) return false;
        var hit = BlockHit.of(world, entities, ref, block);
        return hit != null && transfer(world, entities, ref, block, hit.face(), StorageUse.crouching(entities, ref), context);
    }

    public static boolean transfer(World world, Ref<EntityStore> ref, Vector3i block, Direction side, boolean pour) {
        return transfer(world, ref.getStore(), ref, block, side, pour, null);
    }

    private static boolean transfer(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> ref,
                                    Vector3i pos, Direction side, boolean pour, @Nullable InteractionContext context) {
        var player = StorageUse.nearby(world, entities, ref, pos);
        if (player == null || side == null) return false;
        var hand = StorageUse.Hand.active(entities, ref, context);
        var tank = hand == null ? null : PortableTank.unpack(hand.held());
        if (tank == null) return false;
        if (MachinePermissions.registered()) {
            long cell = BlockPos.pack(pos.x, pos.y, pos.z);
            long base = Blocks.base(world, pos.x, pos.y, pos.z);
            if (!allowed(world, player.getUuid(), cell, side, hand.held())
                    || cell != base && !allowed(world, player.getUuid(), base, side, hand.held())) return false;
        }
        int moved = 0;
        for (var port : FluidLookup.findAll(world, pos.x, pos.y, pos.z, side)) {
            // A failed slot replacement can alter the temporary tank. Only fall through
            // to another reservoir while selecting the port, before committing the hand.
            var from = pour ? tank : port;
            var to = pour ? port : tank;
            if (!from.canExtract() || !to.canInsert() || from.amount() == 0
                    || to.insert(from.fluid(), from.amount(), true) <= 0) continue;
            moved = exchange(hand, tank, port, pour);
            break;
        }
        hand.refresh(context);
        if (moved <= 0) {
            player.sendMessage(Message.translation("circuitry.storage.blocked"));
            return false;
        }
        IndustrialStorage.sound(world, pos.x, pos.y, pos.z, "Storage_Fluid");
        player.sendMessage(Message.raw(tank.describe()));
        return true;
    }

    private static boolean allowed(World world, UUID player, long at, Direction side, ItemStack tank) {
        int x = BlockPos.x(at), y = BlockPos.y(at), z = BlockPos.z(at);
        var type = Blocks.type(world, x, y, z);
        return type != null && MachinePermissions.check(new MachinePermissions.Contact(world, player, x, y, z,
            side.opposite(), MachinePermissions.Kind.USE, ID, type, tank, "")) != MachinePermissions.Decision.DENY;
    }

    /** Commit the hand first. A rejected replacement must never debit the block. */
    static int exchange(StorageUse.Hand hand, PortableTank tank, FluidPort port, boolean pour) {
        var from = pour ? tank : port;
        var to = pour ? port : tank;
        if (!from.canExtract() || !to.canInsert() || from.amount() <= 0) return 0;
        String id = from.fluid();
        int offered = from.extract(id, from.amount(), true);
        int accepted = offered <= 0 ? 0 : to.insert(id, offered, true);
        if (accepted <= 0 || !hand.held().equals(hand.items().getItemStack(hand.slot()))) return 0;

        if (pour) tank.extract(id, accepted, false);
        else tank.insert(id, accepted, false);
        ItemStack next = tank.write(hand.held());
        if (!hand.items().replaceItemStackInSlot(hand.slot(), hand.held(), next).succeeded()) return 0;

        // FluidPort promises its simulated quantity until this world thread changes the port.
        int actual = pour ? port.insert(id, accepted, false) : port.extract(id, accepted, false);
        if (actual != accepted) {
            var original = PortableTank.unpack(hand.held());
            if (pour) original.extract(id, actual, false);
            else original.insert(id, actual, false);
            tank.copyFrom(original);
            hand.items().replaceItemStackInSlot(hand.slot(), next, tank.write(hand.held()));
        }
        return actual;
    }
}
