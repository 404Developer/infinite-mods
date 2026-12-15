package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidPipeInteraction;
import com.hytaleinfinite.circuitry.fluid.FluidTransport;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import java.util.Locale;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The Infinite Wrench is the only tool that changes pipe ends, joints and splitter ports. */
public final class PipeInteraction {
    private PipeInteraction() {}

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        if (!world.isInThread() || player == null || !player.isValid()
                || player.getStore().getExternalData().getWorld() != world) {
            return false;
        }
        BlockHit hit = BlockHit.of(world, buffer, player, block);
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        TransformComponent body = buffer.getComponent(player, TransformComponent.getComponentType());
        if (hit == null || ref == null || body == null) {
            return false;
        }
        // Changing a container through filters has the same reach limit as using the wrench on it.
        LongPredicate inReach = pos -> body.getPosition().distanceSquared(
            BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) <= 144;
        if (!inReach.test(BlockPos.pack(block.x, block.y, block.z))) {
            return false;
        }
        String result = adjust(world, block.x, block.y, block.z, hit, inReach);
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

    /** Called after a storage wrench change. The container owns the restriction, never the pipe save. */
    public static void storageChanged(World world, int x, int y, int z) {
        if (!world.isInThread()) {
            return;
        }
        PortableTank tank = PortableTank.at(world, x, y, z);
        if (tank != null) {
            FluidTransport.storageChanged(world, x, y, z, tank.valve());
        } else {
            SideMode flow = StorageUse.flow(world, x, y, z);
            if (flow != null) {
                Transport.storageChanged(world, BlockPos.pack(x, y, z), flow);
            }
        }
    }

    /** Right-click the end nearest the hit, including a disconnected end on either side of a gap. */
    @Nullable
    public static String adjust(World world, int x, int y, int z, BlockHit hit) {
        return adjust(world, x, y, z, hit, pos -> true);
    }

    @Nullable
    private static String adjust(World world, int x, int y, int z, BlockHit hit, LongPredicate inReach) {
        if (!world.isInThread() || Blocks.sectionRef(world, x, y, z) == null) {
            return null;
        }
        FluidPipe fluid = FluidPipe.at(world, x, y, z);
        if (fluid != null) {
            return FluidPipeInteraction.adjust(world, x, y, z, fluid, hit, inReach);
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
                || ItemFilter.resolve(world, next, d.opposite()) != null || Transport.sealed(world, next);
        });
        if (side == null) {
            return "circuitry.routing.none";
        }
        long adjacent = BlockPos.offset(pos, side);
        ItemFilter.End inventory = ItemFilter.resolve(world, adjacent, side.opposite());
        if (inventory == null) {
            if (Transport.sealed(world, adjacent)) {
                pipe.follow(side, SideMode.OFF);
                return "circuitry.routing.sealed";
            }
            return toggleConnection(world, pos, pipe, side) ? "circuitry.routing.open" : "circuitry.routing.closed";
        }

        long base = inventory.base();
        SideMode flow = StorageUse.flow(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        pipe.follow(side, flow);
        if (flow == SideMode.OFF) {
            return "circuitry.routing.sealed";
        }
        ItemSplitter other = ItemSplitter.at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        boolean configurable = other != null && inventory.side().axis() != 1;
        SideMode current = !pipe.open(side) ? SideMode.OFF : pipe.pulls(side) ? SideMode.EXPORT : SideMode.IMPORT;
        boolean switchStorage = flow == SideMode.IMPORT && current == SideMode.IMPORT;
        if (switchStorage && (!inReach.test(base)
                || !StorageUse.setFlow(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base), SideMode.BOTH))) {
            return "circuitry.routing.unavailable";
        }
        SideMode next = switchStorage ? SideMode.EXPORT : current.next(configurable || inventory.port().canInsert(),
            configurable || inventory.port().canExtract(), false);
        if (configurable) {
            other.setOutput(inventory.side(), next.out());
            Transport.changed(world, base);
        }
        pipe.setMode(side, next);
        Transport.changed(world, pos);
        if (switchStorage) {
            return "circuitry.routing.storagePull";
        }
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
            adjacent.setOpen(face.opposite(), true);
            Transport.changed(world, next);
            open = true;
        }
        pipe.setOpen(face, open);
        Transport.changed(world, pos);
        return open;
    }
}
