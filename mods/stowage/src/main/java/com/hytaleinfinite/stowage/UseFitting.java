package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import org.joml.Vector3i;

/** Deliberate secondary use on a nearby store or placed pack, with the same checks as its screen. */
public final class UseFitting extends BlockInteraction {
    static final BuilderCodec<UseFitting> CODEC = BuilderCodec.builder(UseFitting.class, UseFitting::new,
        SimpleBlockInteraction.CODEC).build();

    @Override protected boolean interact(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                                         ItemStack held, Vector3i block) {
        var entity = context.getEntity();
        var player = buffer.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || FittingRule.read(held) == null) return false;
        var carry = Carry.of(world, player);
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()
                || !held.equals(carry.hand().get()) || carry.at().distanceSquared(block.x+.5,block.y+.5,block.z+.5) > 36) return false;
        var hit = BlockHit.of(world, buffer, entity, block);
        if (hit == null) return false;
        return install(world,player,block,held);
    }

    /** Choose a compatible socket on the exact block. Never forward installation through a controller. */
    public static boolean install(World world, PlayerRef player, Vector3i block, ItemStack held) {
        var carry = Carry.of(world,player);
        if (carry == null || block == null || FittingRule.read(held) == null || !held.equals(carry.hand().get())
                || carry.at().distanceSquared(block.x+.5,block.y+.5,block.z+.5) > 36) return false;
        var pos = BlockPos.pack(block.x,block.y,block.z);
        var wall = Wall.open(world,pos,null,player.getUuid());
        if (wall != null) return !wall.root.controller() && StoreGear.install(wall,carry,carry.hand());
        var placed = com.hytaleinfinite.api.world.BlockEntities.get(PlacedPack.type,world,block.x,block.y,block.z);
        if (placed != null) return placed.live(world,pos,null,player.getUuid()) && Pack.fitting(held)
            && carry.load(placed.slot(),carry.hand(),1,false,null,() -> Refit.near(carry,pos)
                && placed.live(world,pos,null,player.getUuid())) == 1;
        var tank = Cistern.at(world,pos);
        if (tank == null || !tank.intact() || tank.spec().drawer()) return false;
        var body = tank.body(0);
        if (body == null) return false;
        var order = TankOrder.capture(body,carry.hand().get());
        if (!order.valid(carry,false)) return false;
        var owner = body.owner();
        var gear = owner.gear() != null ? owner.gear() : new TankGear(owner.spec().sockets());
        for (int socket = 0; socket < gear.width(); socket++) {
            if (!ItemStack.isEmpty(gear.get(socket))) continue;
            var next = gear.install(socket,order.held());
            if (next == null) return false;
            order.equip(carry,next,true,null,() -> Refit.near(carry,pos));
            return owner.gear() == next;
        }
        return false;
    }
}
