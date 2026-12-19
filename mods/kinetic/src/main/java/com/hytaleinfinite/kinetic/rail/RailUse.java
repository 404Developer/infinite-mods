package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors;
import com.hytaleinfinite.kinetic.conveyor.ChainUse;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Validate player reach and the actual hand before changing the track or a wagon. */
public final class RailUse extends BlockInteraction {
    public static final BuilderCodec<RailUse> CODEC = BuilderCodec
        .builder(RailUse.class, RailUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Operate a freight railway.").build();

    @Nullable
    static PlayerRef nearby(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var pose = entities.getComponent(entity, TransformComponent.getComponentType());
        return pose == null || pose.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144
            ? null : entities.getComponent(entity, PlayerRef.getComponentType());
    }

    private static boolean crouching(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity) {
        var motion = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    static void report(PlayerRef player, Rail rail, RailOrders.Result result) {
        int line = rail.occupied() ? rail.wagonLine() : rail.line();
        player.sendMessage(Message.translation("kinetic.rail." + result.name().toLowerCase(Locale.ROOT))
            .param("line", line).param("seconds", Format.number(rail.dwell() / 30f))
            .param("frames", Train.frameLimit()).param("rails", Train.lengthLimit())
            .param("fuel", Railways.fuelLabel(KineticSettings.current().railFuelDistance())));
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        long here = BlockPos.pack(at.x, at.y, at.z);
        long pos = RailPost.target(world, here);
        Rail rail = Railways.at(world, pos);
        PlayerRef player = rail == null ? null : nearby(entities, entity, at);
        if (player == null) return false;
        boolean live = pos != here && rail.occupied() && !(rail.kind() == Rail.SIGNAL && rail.mode() && !crouching(entities, entity));
        report(player, rail, live ? RailOrders.Result.BUSY
            : RailOrders.wrench(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), crouching(entities, entity)));
        return true;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        Rail rail = Rail.at(world, at.x, at.y, at.z);
        PlayerRef player = entity == null ? null : nearby(entities, entity, at);
        if (player == null) return false;
        if (RailSeatTargets.intercept(entities, context, at)) return true;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        boolean post = rail == null;
        if (post) {
            rail = RailPost.linked(world, pos);
            if (rail == null) return MovingUse.allowBlock(entities, context, at)
                    && RailRiders.useSeat(world, entity, pos);
            pos = RailPost.target(world, pos);
        }
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (ItemStack.isEmpty(held)) {
            var hotbar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
            if (hotbar == null) return false;
            hand = hotbar.getInventory();
            slot = hotbar.getActiveSlot();
        }
        if (hand == null || slot < 0 || slot >= hand.getCapacity()) return false;
        ItemStack actual = hand.getItemStack(slot);
        if (ItemStack.isEmpty(held) ? !ItemStack.isEmpty(actual) : !held.equals(actual)) return false;
        boolean crouch = crouching(entities, entity);
        if (rail.kind() == Rail.STOP && !ItemStack.isEmpty(actual) && ChainConveyors.SPOOL.equals(actual.getItemId())) {
            player.sendMessage(Message.raw(ChainUse.selectStop(world, BlockPos.pack(at.x, at.y, at.z), player.getUuid(), crouch)));
            return true;
        }
        if (!post && crouch && ItemStack.isEmpty(actual) && rail.kind() == Rail.ASSEMBLER
            && rail.gauge() == Rail.COMPACT && !rail.occupied()) {
            long clamp = pos;
            Rail before = rail;
            world.execute(() -> {
                if (player.isValid() && entity.equals(player.getReference())) {
                    boolean parked = Railways.at(world, clamp) == before && CartWorks.receive(world, clamp, player);
                    player.sendMessage(Message.translation(parked ? "kinetic.rail.parked" : "kinetic.rail.noKart"));
                }
            });
            return true;
        }
        if (post) {
            if (rail.kind() == Rail.STOP && RailDispatch.open(world, entities, entity, at, actual, crouch)) return true;
            // A remote control may never pick up stock or put a train on the line.
            if (rail.occupied() || !ItemStack.isEmpty(actual) && (CartWorks.frame(actual.getItemId())
                || CartWorks.CASING.equals(actual.getItemId()) || PackedCart.ID.equals(actual.getItemId()))) {
                report(player, rail, RailOrders.Result.BUSY);
                return true;
            }
            report(player, rail, RailOrders.use(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), hand, slot, crouch, player));
            context.setHeldItem(hand.getItemStack(slot));
            return true;
        }
        if (!ItemStack.isEmpty(actual) && RailPost.role(actual.getItemId()) >= 0) return Trackside.select(world, player, pos, crouch);
        if (!ItemStack.isEmpty(actual) && !CartWorks.matches(actual.getItemId(), rail.gauge())) {
            String key = switch (rail.gauge()) {
                case Rail.STANDARD -> "standard";
                case Rail.WIDE -> "wide";
                default -> "compact";
            };
            player.sendMessage(Message.translation("kinetic.rail.bogie." + key));
            return true;
        }
        if (TrackBuilder.use(world, player, pos, actual, crouch)) {
            context.setHeldItem(hand.getItemStack(slot));
            return true;
        }
        if (RailDispatch.open(world, entities, entity, at, held, crouch)) return true;
        if (!rail.spacer() && RailRiders.useCar(world, entity, player, pos, rail, hand, slot, actual, crouch)) {
            context.setHeldItem(hand.getItemStack(slot));
            return true;
        }
        var result = RailOrders.use(world, at.x, at.y, at.z, hand, slot, crouch, player);
        context.setHeldItem(hand.getItemStack(slot));
        report(player, rail, result);
        return true;
    }
}
