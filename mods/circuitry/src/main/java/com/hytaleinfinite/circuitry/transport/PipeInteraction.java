package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidPipeInteraction;
import java.util.Locale;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The Infinite Wrench is the only tool that changes pipe ends, joints and splitter ports. */
public final class PipeInteraction {
    private PipeInteraction() {}

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        BlockHit hit = BlockHit.of(world, buffer, player, block);
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (hit == null || ref == null) {
            return false;
        }
        String result = adjust(world, block.x, block.y, block.z, hit);
        if (result == null) {
            return false;
        }
        ref.sendMessage(Message.translation(result));
        click(world, block);
        return true;
    }

    private static void click(World world, Vector3i block) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Route", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, block.x + .5, block.y + .5, block.z + .5,
                world.getEntityStore().getStore());
        }
    }

    /** Right-click the end nearest the hit, including a disconnected end on either side of a gap. */
    @Nullable
    public static String adjust(World world, int x, int y, int z, BlockHit hit) {
        FluidPipe fluid = FluidPipe.at(world, x, y, z);
        if (fluid != null) {
            return FluidPipeInteraction.adjust(world, x, y, z, fluid, hit);
        }
        long pos = BlockPos.pack(x, y, z);
        ItemSplitter splitter = ItemSplitter.at(world, x, y, z);
        if (splitter != null) {
            Direction face = hit.face();
            if (face.axis() == 1) {
                splitter.cycle();
                Transport.changed(world, pos);
                return "circuitry.routing." + splitter.mode().name().toLowerCase(Locale.ROOT);
            }
            splitter.setOutput(face, !splitter.output(face));
            Transport.changed(world, pos);
            return splitter.output(face) ? "circuitry.routing.output" : "circuitry.routing.input";
        }
        ItemPipe pipe = ItemPipe.at(world, x, y, z);
        if (pipe == null) {
            return null;
        }
        Direction side = WrenchInteraction.nearestEnd(hit, d -> {
            long next = BlockPos.offset(pos, d);
            int nx = x + d.dx, ny = y + d.dy, nz = z + d.dz;
            return ItemPipe.at(world, nx, ny, nz) != null
                || PipeBooster.at(world, nx, ny, nz) != null && Transport.facing(world, next) == d.opposite()
                || ItemFilter.resolve(world, next, d.opposite()) != null;
        });
        if (side == null) {
            return "circuitry.routing.none";
        }
        ItemFilter.End inventory = ItemFilter.resolve(world, BlockPos.offset(pos, side), side.opposite());
        if (inventory == null) {
            return toggleConnection(world, pos, pipe, side) ? "circuitry.routing.open" : "circuitry.routing.closed";
        }

        long base = inventory.base();
        ItemSplitter other = ItemSplitter.at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        boolean configurable = other != null && inventory.side().axis() != 1;
        SideMode current = !pipe.open(side) ? SideMode.OFF : pipe.pulls(side) ? SideMode.EXPORT : SideMode.IMPORT;
        SideMode next = current.next(configurable || inventory.port().canInsert(),
            configurable || inventory.port().canExtract(), false);
        if (configurable) {
            other.setOutput(inventory.side(), next.out());
            Transport.changed(world, base);
        }
        pipe.closed = next == SideMode.OFF ? pipe.closed | ItemPipe.bit(side) : pipe.closed & ~ItemPipe.bit(side);
        pipe.pull = next.out() ? pipe.pull | ItemPipe.bit(side) : pipe.pull & ~ItemPipe.bit(side);
        pipe.wake();
        Transport.changed(world, pos);
        if (next == SideMode.OFF) {
            return "circuitry.routing.closed";
        }
        return next.out() ? "circuitry.routing.pull" : "circuitry.routing.deliver";
    }

    /** The other side of a cut pipe joint can also reconnect it. */
    private static boolean toggleConnection(World world, long pos, ItemPipe pipe, Direction face) {
        long next = BlockPos.offset(pos, face);
        ItemPipe adjacent = ItemPipe.at(world, BlockPos.x(next), BlockPos.y(next), BlockPos.z(next));
        boolean open = !pipe.open(face);
        if (adjacent != null && !adjacent.open(face.opposite())) {
            adjacent.closed &= ~ItemPipe.bit(face.opposite());
            adjacent.wake();
            Transport.changed(world, next);
            open = true;
        }
        pipe.closed = open ? pipe.closed & ~ItemPipe.bit(face) : pipe.closed | ItemPipe.bit(face);
        pipe.wake();
        Transport.changed(world, pos);
        return open;
    }
}
