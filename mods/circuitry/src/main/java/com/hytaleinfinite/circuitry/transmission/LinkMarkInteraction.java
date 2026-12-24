package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.transmission.LinkTool.Result;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Primary saves a destination on the tool itself. The secondary two-click selection is independent. */
public final class LinkMarkInteraction extends BlockInteraction {
    public static final String ID = "CircuitryLinkMark";
    public static final BuilderCodec<LinkMarkInteraction> CODEC = BuilderCodec
        .builder(LinkMarkInteraction.class, LinkMarkInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Save or apply a laser, drone or transmission target.").build();

    @Override
    public boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        if (ref == null || ItemStack.isEmpty(held) || !TOOL.equals(held.getItemId())) return false;
        var bar = entities.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var player = entities.getComponent(ref, PlayerRef.getComponentType());
        var body = entities.getComponent(ref, TransformComponent.getComponentType());
        if (bar == null || player == null || body == null || context.getHeldItemSlot() != bar.getActiveSlot()
                || bar.getInventory() != context.getHeldItemContainer()
                || !(body.getPosition().distanceSquared(block.x + .5, block.y + .5, block.z + .5) <= 144)) return false;
        var move = entities.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean clear = move != null && move.getMovementStates() != null && move.getMovementStates().crouching;
        long hit = BlockPos.pack(block.x, block.y, block.z);
        long pos = base(world, hit);
        var type = Blocks.withoutState(Blocks.type(world, block.x, block.y, block.z));
        var lens = MiningMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        short slot = bar.getActiveSlot();
        // UseBlockEvent.Pre must run outside the current interaction's command buffer.
        world.execute(() -> {
            if (pos == base(world, hit) && lens == MiningMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
                    && type == Blocks.withoutState(Blocks.type(world,
                    BlockPos.x(hit), BlockPos.y(hit), BlockPos.z(hit)))) use(world, player, slot, held, hit, clear);
        });
        return true;
    }

    /** Check the live hand at action time and again after permission hooks and remote replies. */
    public static void use(World world, PlayerRef player, short slot, ItemStack held, long hit, boolean clear) {
        if (!world.isInThread() || ItemStack.isEmpty(held) || !TOOL.equals(held.getItemId())) return;
        var ref = ChargeStations.live(world, player);
        if (ref == null) return;
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || slot < 0 || slot >= bar.getInventory().getCapacity()) return;
        var hand = bar.getInventory();
        var id = player.getUuid();
        long pos = base(world, hit);
        BooleanSupplier valid = () -> ref.equals(ChargeStations.live(world, player))
            && bar == ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType())
            && slot == bar.getActiveSlot() && hand == bar.getInventory() && held.equals(hand.getItemStack(slot))
            && LinkMarks.near(world, id, hit) && pos == base(world, hit);
        if (!valid.getAsBoolean()) return;
        var mark = LinkMarks.read(held);
        if (clear) {
            if (mark != null) hand.setItemStackForSlot(slot, LinkMarks.write(held, null), false);
            player.sendMessage(Message.translation("circuitry.link.forgotten"));
            return;
        }
        var pad = station(world, pos);
        var tower = pole(world, pos);
        var laser = MiningMachines.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (mark != null && mark.line() != null && tower != null) {
            var result = LinkMarks.connectLine(world, hit, pos, tower, mark, id, valid);
            if (result == Result.LINKED && valid.getAsBoolean())
                hand.replaceItemStackInSlot(slot, held, LinkMarks.write(held, null));
            report(world, pos, player, result);
            return;
        }
        if (mark != null && mark.pad() != null && pad != null) {
            if (pos != hit && !LinkMarks.use(world, hit, pos, id, STATION)) {
                report(world, pos, player, Result.BLOCKED);
                return;
            }
            LinkMarks.apply(world, pos, pad, held, id, valid, result -> report(world, pos, player, result));
            return;
        }
        if (mark != null && laser != null && laser.kind() == MiningMachine.Kind.LASER) {
            boolean aimed = mark.here(world) && pos != mark.base() && ready(world, pos)
                && LaserLink.allowed(world, id, laser, hit, pos, mark.cell(), mark.base(), valid)
                && (mark.pad() == null || mark.stationAt(world) != null)
                && (mark.line() == null || mark.lineAt(world) != null)
                && QuarryWork.aim(world, id, laser, pos, mark.cell());
            report(world, pos, player, aimed ? Result.AIMED : Result.BLOCKED);
            return;
        }
        var type = Blocks.type(world, BlockPos.x(hit), BlockPos.y(hit), BlockPos.z(hit));
        String product = tower != null ? (tower.terminal() ? TERMINAL : POLE) : pad == null ? MiningMachines.LASER : STATION;
        if (type == null || type == BlockType.EMPTY || (pad != null || tower != null) && !ready(world, pos)
                || !LinkMarks.use(world, hit, pos, id, product) || !valid.getAsBoolean()
                || pad != station(world, pos) || tower != pole(world, pos)
                || (pad != null || tower != null) && !ready(world, pos)) {
            report(world, pos, player, Result.BLOCKED);
            return;
        }
        if (pad != null && pad.waypoint == null) {
            pad.waypoint = UUID.randomUUID();
            changed(world, pos);
        }
        if (tower != null && tower.waypoint == null) {
            tower.waypoint = UUID.randomUUID();
            changed(world, pos);
        }
        var saved = new LinkMarks.Mark(world.getWorldConfig().getUuid(), world.getName(), hit, pos,
            pad == null ? null : pad.waypoint, tower == null ? null : tower.waypoint);
        hand.setItemStackForSlot(slot, LinkMarks.write(held, saved), false);
        player.sendMessage(Message.translation(tower != null ? "circuitry.link.socket"
                : pad == null ? "circuitry.link.marked" : "circuitry.link.station")
            .param("position", BlockPos.toString(hit)));
        sound(world, pos, "Transmission_Link");
    }

    private static void report(World world, long pos, PlayerRef player, Result result) {
        if (ChargeStations.live(world, player) == null) return;
        player.sendMessage(Message.translation("circuitry.link." + result.name().toLowerCase(Locale.ROOT)));
        if (result.changed()) sound(world, pos, "Transmission_Link");
    }
}
