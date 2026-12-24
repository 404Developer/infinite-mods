package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldDetector;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidPipeInteraction;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Empty-hand Use of the visible control. Only the wrench can cut joints or change a storage valve. */
public final class DirectControl extends BlockInteraction {
    public static final BuilderCodec<DirectControl> CODEC = BuilderCodec
        .builder(DirectControl.class, DirectControl::new, SimpleBlockInteraction.CODEC)
        .documentation("Set a connected pipe end, splitter or field channel by hand.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        if (ref == null || !ItemStack.isEmpty(held)) return false;
        var player = buffer.getComponent(ref, PlayerRef.getComponentType());
        var bar = buffer.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var motion = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        var hit = BlockHit.of(world, buffer, ref, block);
        if (player == null || bar == null || bar.getActiveSlot() < 0 || !ItemStack.isEmpty(bar.getActiveItem())
                || motion == null || motion.getMovementStates() == null || hit == null) return false;
        boolean crouch = motion.getMovementStates().crouching;
        long pos = BlockPos.pack(block.x, block.y, block.z);
        var target = select(world, player, pos, hit);
        if (target == null) {
            player.sendMessage(Message.translation("circuitry.routing.selectEnd"));
            return false;
        }
        short slot = bar.getActiveSlot();
        // Native Use callbacks may run commands, replace a block or put an item in the player's hand.
        world.execute(() -> {
            if (!live(world, player, ref, slot, pos) || !target.equals(select(world, player, pos, hit))) return;
            for (var entry : target.contacts.entrySet()) {
                if (!allowed(entry.getValue()) || !MachineActor.use(world, ref, entry.getKey(), InteractionType.Use, ItemStack.EMPTY)) {
                    return;
                }
            }
            if (!target.contacts.values().stream().allMatch(DirectControl::allowed)
                    || !live(world, player, ref, slot, pos) || !target.equals(select(world, player, pos, hit))) return;
            String result = target.apply(world, pos, crouch);
            if (result == null) {
                player.sendMessage(Message.translation("circuitry.routing.fixedEnd"));
                return;
            }
            player.sendMessage(Message.translation(result));
            PipeInteraction.click(world, new Vector3i(x(pos), y(pos), z(pos)));
        });
        return true;
    }

    private static boolean live(World world, PlayerRef player, Ref<EntityStore> ref, short slot, long pos) {
        if (ChargeStations.live(world, player) != ref || !RiftTransit.available(ref)) return false;
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        return bar != null && bar.getActiveSlot() == slot && ItemStack.isEmpty(bar.getActiveItem())
            && store.getComponent(ref, Player.getComponentType()).getPageManager().getActiveServersidePage() == null
            && body.getPosition().distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) <= 144;
    }

    private static boolean allowed(MachinePermissions.Contact contact) {
        return MachinePermissions.check(contact) != MachinePermissions.Decision.DENY;
    }

    private record Target(Object part, Direction side, Map<Long, MachinePermissions.Contact> contacts,
                          List<UpgradeRack.Contact> route) {
        @Nullable String apply(World world, long pos, boolean crouch) {
            if (part instanceof ItemSplitter splitter) {
                return PipeInteraction.adjustSplitter(world, pos, splitter, side, crouch);
            }
            if (part instanceof FieldDetector) {
                var channel = Accelerators.cycleChannel(world, x(pos), y(pos), z(pos));
                return channel == null ? null : Accelerators.channelSetting(channel);
            }
            if (part instanceof FluidPipe pipe) {
                return FluidPipeInteraction.toggleExtraction(world, x(pos), y(pos), z(pos), pipe, side);
            }
            var pipe = (ItemPipe) part;
            var end = ItemFilter.resolve(world, BlockPos.offset(pos, side), side.opposite());
            if (end == null || !pipe.open(side) || !end.port().canExtract()) return null;
            long base = end.base();
            var flow = StorageUse.flow(world, x(base), y(base), z(base));
            if (flow != null && flow != SideMode.BOTH || ItemSplitter.at(world, x(base), y(base), z(base)) != null) return null;
            pipe.followPort(side, flow, true, false);
            boolean pull = !pipe.pulls(side);
            pipe.setMode(side, pull ? SideMode.EXPORT : SideMode.IMPORT);
            Transport.changed(world, pos);
            return pull ? "circuitry.routing.pull" : "circuitry.routing.passive";
        }
    }

    /** Repeat the complete physical route after callbacks, including any intermediate filters and proxies. */
    @Nullable
    private static Target select(World world, PlayerRef player, long pos, BlockHit hit) {
        var part = part(world, pos);
        if (part == null) return null;
        var contacts = new LinkedHashMap<Long, MachinePermissions.Contact>();
        if (!add(world, player, pos, hit.face().opposite(), contacts)) return null;
        if (part instanceof ItemSplitter || part instanceof FieldDetector) return new Target(part, hit.face(), contacts, List.of());
        boolean liquid = part instanceof FluidPipe;
        var side = end(world, pos, hit, liquid);
        if (side == null) return null;
        long next = BlockPos.offset(pos, side);
        var face = side;
        while (!liquid && ItemFilter.at(world, x(next), y(next), z(next)) != null) {
            if (contacts.containsKey(next) || !add(world, player, next, face, contacts)) return null;
            face = Transport.facing(world, next);
            next = BlockPos.offset(next, face);
        }
        if (!add(world, player, next, face, contacts)) return null;
        long base = Blocks.base(world, x(next), y(next), z(next));
        if (!add(world, player, base, face, contacts)) return null;
        var module = MachineModule.at(world, x(base), y(base), z(base));
        long host = base;
        if (liquid) {
            if (FluidLookup.findAll(world, x(next), y(next), z(next), face.opposite()).isEmpty()) return null;
            if (module != null) {
                Long controller = module.fluidController();
                if (controller == null) return null;
                host = controller;
            }
        } else {
            var inventory = ItemFilter.resolve(world, next, face.opposite());
            if (inventory == null) return null;
            host = inventory.storage();
        }
        List<UpgradeRack.Contact> route = List.of();
        if (module != null && host != base) {
            route = UpgradeRack.contacts(world, base, host);
            if (route == null) return null;
            for (var cell : route) {
                if (!add(world, player, cell.pos(), cell.face(), contacts)) return null;
            }
        } else if (!add(world, player, host, face, contacts)) return null;
        return new Target(part, side, contacts, route);
    }

    private static boolean add(World world, PlayerRef player, long pos, Direction face,
                               Map<Long, MachinePermissions.Contact> contacts) {
        if (contacts.containsKey(pos)) return true;
        var type = Blocks.type(world, x(pos), y(pos), z(pos));
        if (type == null || type.isUnknown() || Blocks.isClear(type)) return false;
        contacts.put(pos, new MachinePermissions.Contact(world, player.getUuid(), x(pos), y(pos), z(pos), face,
            MachinePermissions.Kind.USE, "CircuitryDirectControl", type, ItemStack.EMPTY, ""));
        return true;
    }

    @Nullable
    private static Object part(World world, long pos) {
        int x = x(pos), y = y(pos), z = z(pos);
        var splitter = ItemSplitter.at(world, x, y, z);
        if (splitter != null) return splitter;
        var pipe = ItemPipe.at(world, x, y, z);
        if (pipe != null) return pipe;
        var fluid = FluidPipe.at(world, x, y, z);
        return fluid != null ? fluid : Accelerators.channel(world, x, y, z);
    }

    /** Aim along an arm or toward its edge on a covered pipe. A tie at the hub selects nothing. */
    @Nullable
    private static Direction end(World world, long pos, BlockHit hit, boolean liquid) {
        Direction best = null;
        double score = .12;
        for (var d : Direction.ALL) {
            double n = hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
            if (n < score - .01) continue;
            long p = BlockPos.offset(pos, d);
            if (liquid ? FluidPipe.at(world, x(p), y(p), z(p)) == null
                    && FluidLookup.find(world, x(p), y(p), z(p), d.opposite()) == null
                    : ItemPipe.at(world, x(p), y(p), z(p)) == null && ItemFilter.at(world, x(p), y(p), z(p)) == null
                    && ItemFilter.resolve(world, p, d.opposite()) == null) continue;
            best = n > score + .01 ? d : null;
            score = Math.max(n, score);
        }
        return best;
    }
}
