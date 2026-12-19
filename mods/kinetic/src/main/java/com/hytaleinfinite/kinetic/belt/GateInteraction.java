package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.workshop.FilterWheel;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Hands;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.ui.RoutingPage;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class GateInteraction extends BlockInteraction {
    static final String ID = "Kinetic_Funnel_Flow";
    static final BuilderCodec<GateInteraction> CODEC = BuilderCodec.builder(GateInteraction.class,
        GateInteraction::new, SimpleBlockInteraction.CODEC).documentation("Feed a funnel or adjust a routing filter.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return use(world, buffer, context, held, block);
    }

    public static boolean use(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                              @Nullable ItemStack held, Vector3i block) {
        var actor = context.getEntity();
        var gate = BeltGate.at(world, block.x, block.y, block.z);
        if (actor == null || gate == null || gate.kind() == BeltGate.Kind.TUNNEL) return false;
        var movement = buffer.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean crouch = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        boolean sorter = gate.kind() == BeltGate.Kind.SORTER;
        if (!ItemStack.isEmpty(held) && !Hands.holding(context, held)) return false;
        if (!ItemStack.isEmpty(held) && (sorter || gate.kind() == BeltGate.Kind.FILTERED)) {
            var hit = BlockHit.of(world, buffer, actor, block);
            boolean direct = sorter ? FilterWheel.window(hit, true) : FilterWheel.frame(world, block, hit);
            int side = sorter ? (hit == null ? -1 : BeltGate.SIDES.indexOf(hit.face())) : 0;
            if (side >= 0 && (crouch || direct || RoutingTools.card(held))) {
                gate.sample(side, held);
                BlockEntities.markChanged(world, block.x, block.y, block.z);
                var ref = buffer.getComponent(actor, PlayerRef.getComponentType());
                if (!sorter && ref != null) FilterWheel.begin(world, actor, block, held, gate, null);
                if (ref != null) ref.sendMessage(Message.translation(sorter ? "kinetic.gate.sample" : "kinetic.gate.scroll"));
                return true;
            }
        }
        if (sorter || ItemStack.isEmpty(held) || crouch) {
            return sorter || gate.kind() == BeltGate.Kind.FILTERED
                ? BlockScreen.open(RoutingPage.ID, actor, buffer.getStore(), world, block) : reverse(world, buffer, actor, block);
        }
        var receiver = BeltRouting.inlet(world, block.x, block.y, block.z, null);
        int sent = receiver == null ? 0 : receiver.insert(held, false);
        if (sent <= 0) return false;
        Hands.swap(buffer, context, actor, held, sent, List.of(), block);
        return true;
    }

    public static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        var gate = BeltGate.at(world, block.x, block.y, block.z);
        if (gate == null) return false;
        if (!gate.funnel()) {
            var hit = BlockHit.of(world, buffer, player, block);
            if (hit == null) return false;
            var rotation = Blocks.rotation(world, block.x, block.y, block.z);
            Direction side = Direction.UP;
            for (var local : BeltGate.SIDES) {
                if (Direction.of(Blocks.rotate(rotation, local.dx, 0, local.dz)) == hit.face()) {
                    side = local;
                    break;
                }
            }
            boolean open = gate.toggleWindow(side);
            BlockEntities.markChanged(world, block.x, block.y, block.z);
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref != null) ref.sendMessage(Message.translation(open ? "kinetic.gate.open" : "kinetic.gate.close"));
            return true;
        }
        var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching
                && Belts.ride(world, block.x, block.y - 1, block.z) != null && BeltRouting.socket(world, block.x, block.y, block.z).dy == 0) {
            gate.toggleOverhang();
            BlockEntities.markChanged(world, block.x, block.y, block.z);
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref != null) ref.sendMessage(Message.translation(gate.retracted() ? "kinetic.gate.retract" : "kinetic.gate.extend"));
            return true;
        }
        return reverse(world, buffer, player, block);
    }

    private static boolean reverse(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        BeltGate gate = BeltGate.at(world, block.x, block.y, block.z);
        if (gate == null || !gate.funnel()) {
            return false;
        }
        gate.cycleFlow();
        BlockEntities.markChanged(world, block.x, block.y, block.z);
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (ref != null) {
            ref.sendMessage(Message.translation(gate.flow() == BeltGate.Flow.FEED ? "kinetic.gate.feed" : "kinetic.gate.collect"));
        }
        return true;
    }
}
