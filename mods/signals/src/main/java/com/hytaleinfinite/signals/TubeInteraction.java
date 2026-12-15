package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.Tube.Kind;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The wrench changes connections. Use sets an example, loads a device or recovers its contents. */
public final class TubeInteraction extends BlockInteraction {
    static final String ID = "Signals_Tube_Use";
    public static final BuilderCodec<TubeInteraction> CODEC = BuilderCodec
        .builder(TubeInteraction.class, TubeInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Uses a tube or changes its item filter.").build();

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        if (Tube.at(world, block.x, block.y, block.z) == null) {
            return false;
        }
        BlockHit hit = BlockHit.of(world, buffer, player, block);
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (hit == null || ref == null) {
            return false;
        }
        String feedback = adjust(world, block.x, block.y, block.z, hit);
        if (feedback == null) {
            return false;
        }
        ref.sendMessage(Message.translation(feedback));
        LeverInteraction.sound(world, block.x, block.y, block.z, "Press");
        return true;
    }

    @Nullable
    public static String adjust(World world, int x, int y, int z, BlockHit hit) {
        long pos = pack(x, y, z);
        Tube tube = Tube.at(world, pos);
        if (tube == null) {
            return null;
        }
        if (!tube.junction()) {
            Direction aim = hit.face() == tube.output(world, pos) ? hit.face().opposite() : hit.face();
            var ref = Blocks.sectionRef(world, x, y, z);
            var section = Blocks.section(world, x, y, z);
            var type = Blocks.type(world, x, y, z);
            if (ref == null || section == null || type == null) {
                return null;
            }
            int rotation = Blocks.rotationFacing(tube.kind == Kind.HOPPER ? aim.opposite() : aim);
            // Only turn the existing single cell. Preserve the inventory and the pulse latch.
            int flags = SetBlockSettings.NO_UPDATE_STATE | SetBlockSettings.NO_DROP_ITEMS
                | SetBlockSettings.NO_FIRE_ON_BREAK | SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO;
            if (!BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, section.get(x, y, z),
                    type, rotation, FillerBlockUtil.NO_FILLER, flags)) {
                return null;
            }
            if (tube.cargo != null) {
                tube.route = "";
                tube.progress = Tube.CENTER;
            }
            tube.retry = 0;
            Tubes.changed(world, pos);
            SignalNetwork.of(world).changed(pos);
            return "signals.tube.aim";
        }
        Direction face = WrenchInteraction.nearestEnd(hit, d -> TubeRoutes.connects(world, pos, tube, d, true));
        if (face == null) {
            return "signals.tube.noEnd";
        }
        long adjacent = offset(pos, face);
        Tube next = Tube.at(world, adjacent);
        boolean paired = next != null && next.junction();
        boolean close = tube.open(face) && (!paired || next.open(face.opposite()));
        setEnd(world, pos, tube, face, close);
        if (paired) {
            setEnd(world, adjacent, next, face.opposite(), close);
        }
        return close ? "signals.tube.closed" : "signals.tube.open";
    }

    private static void setEnd(World world, long pos, Tube tube, Direction face, boolean close) {
        tube.closed = close ? tube.closed | Tube.bit(face) : tube.closed & ~Tube.bit(face);
        tube.refresh = 0;
        tube.retry = 0;
        Tubes.changed(world, pos);
    }

    public static boolean filter(World world, int x, int y, int z, @Nullable ItemStack example) {
        Tube tube = Tube.at(world, x, y, z);
        if (tube == null || tube.kind != Kind.FILTER) {
            return false;
        }
        tube.sample(example);
        Tubes.changed(world, pack(x, y, z));
        return true;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        long pos = pack(block.x, block.y, block.z);
        Tube tube = Tube.at(world, pos);
        if (entity == null || tube == null) {
            return false;
        }
        PlayerRef ref = buffer.getComponent(entity, PlayerRef.getComponentType());
        Player player = buffer.getComponent(entity, Player.getComponentType());
        if (ref == null || player == null) {
            return false;
        }
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        ItemStack actual = hand == null || slot < 0 || slot >= hand.getCapacity() ? null : hand.getItemStack(slot);
        if (ItemStack.isEmpty(held) ? !ItemStack.isEmpty(actual) : !held.equals(actual)) {
            return false;
        }
        Vector3d at = new Vector3d(block.x + .5, block.y + .75, block.z + .5);
        String message = null;
        boolean loaded = false;
        if (tube.kind == Kind.FILTER && (!ItemStack.isEmpty(actual) || tube.sample != null)) {
            filter(world, block.x, block.y, block.z, actual);
            if (tube.sample == null) {
                message = "clear";
            }
        } else if (ItemStack.isEmpty(actual)) {
            ItemStack item = tube.store()
                ? ContainerPort.of(tube.inventory()).extract(Integer.MAX_VALUE, s -> true, false) : tube.cargo;
            if (!ItemStack.isEmpty(item)) {
                tube.clear();
                Tubes.changed(world, pos);
                ItemUtils.interactivelyPickupItem(entity, item, at, buffer);
            }
        } else if (tube.kind == Kind.LOADER || tube.store()) {
            TubePort port = new TubePort(world, pos, null);
            int count = port.insert(actual, true);
            if (count <= 0) {
                message = tube.locked() ? "locked" : tube.store() ? "full" : "busy";
            } else {
                boolean creative = player.getGameMode() == GameMode.Creative;
                if (!creative) {
                    if (!hand.removeItemStackFromSlot(slot, count).succeeded()) {
                        return false;
                    }
                    context.setHeldItem(hand.getItemStack(slot));
                }
                int accepted = port.insert(actual.withQuantity(count), false);
                if (!creative && accepted < count) {
                    ItemUtils.interactivelyPickupItem(entity, actual.withQuantity(count - accepted), at, buffer);
                }
                loaded = accepted > 0;
            }
        }
        if (message == null) {
            List<String> lines = new ArrayList<>();
            Tubes.inspect(world, block.x, block.y, block.z, lines);
            ref.sendMessage(Message.raw(String.join("\n", lines)));
        } else {
            ref.sendMessage(Message.translation("signals.tube." + message));
        }
        LeverInteraction.sound(world, block.x, block.y, block.z, loaded ? "Load" : "Press");
        return true;
    }
}
