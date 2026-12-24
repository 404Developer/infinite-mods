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
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import java.util.Locale;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Wrench settings include shutoffs, joints and valve adjustment in addition to the bare controls. */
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

    static void click(World world, Vector3i block) {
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
            if (face.axis() != 1) {
                String attached = adjustHost(world, x, y, z, face, inReach);
                if (attached != null) return attached;
            }
            return adjustSplitter(world, pos, splitter, face, false);
        }
        ItemPipe pipe = ItemPipe.at(world, x, y, z);
        if (pipe == null) {
            return adjustHost(world, x, y, z, hit.face(), inReach);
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

        return adjustEnd(world, pos, pipe, side, inventory, inReach);
    }

    static String adjustSplitter(World world, long pos, ItemSplitter splitter, Direction face, boolean crouching) {
        if (face.axis() == 1 || crouching) {
            splitter.cycle();
            Transport.changed(world, pos);
            return "circuitry.routing." + splitter.mode().name().toLowerCase(Locale.ROOT);
        }
        splitter.setOutput(face, !splitter.output(face));
        Transport.changed(world, pos);
        return splitter.output(face) ? "circuitry.routing.output" : "circuitry.routing.input";
    }

    /** A machine click selects only the joint on that face, even if the arm is retracted.
     * Locate the pipe from the touched cell before resolving a multiblock's backing port. */
    @Nullable
    private static String adjustHost(World world, int x, int y, int z, Direction face, LongPredicate inReach) {
        int px = x + face.dx, py = y + face.dy, pz = z + face.dz;
        ItemPipe item = ItemPipe.at(world, px, py, pz);
        FluidPipe fluid = item == null ? FluidPipe.at(world, px, py, pz) : null;
        if (item == null && fluid == null) {
            return null;
        }
        long base = Blocks.base(world, x, y, z);
        var type = Blocks.withoutState(Blocks.type(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)));
        // Preserve other mods' actions, module slot selection and the global storage valve.
        if (type == null || !type.getId().startsWith("Circuitry_") || MachineModule.at(world, x, y, z) != null
                || StorageUse.flow(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) != null) {
            return null;
        }
        if (fluid != null) {
            return FluidPipeInteraction.adjustHost(world, x, y, z, face, fluid, inReach);
        }
        ItemFilter.End inventory = ItemFilter.resolve(world, BlockPos.pack(x, y, z), face);
        if (inventory == null) {
            return null;
        }
        long pos = BlockPos.pack(px, py, pz);
        return inReach.test(pos) ? adjustEnd(world, pos, item, face.opposite(), inventory, inReach)
            : "circuitry.routing.unavailable";
    }

    private static String adjustEnd(World world, long pos, ItemPipe pipe, Direction side,
                                    ItemFilter.End inventory, LongPredicate inReach) {
        long base = inventory.base();
        SideMode flow = StorageUse.flow(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        ItemSplitter other = ItemSplitter.at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        boolean configurable = other != null && inventory.side().axis() != 1;
        boolean insert = inventory.port().canInsert();
        boolean extract = inventory.port().canExtract();
        pipe.followPort(side, flow, extract, configurable && other.output(inventory.side()));
        if (flow == SideMode.OFF) {
            return "circuitry.routing.sealed";
        }
        if (!insert && !extract && !configurable) {
            return "circuitry.routing.unavailable";
        }
        SideMode current = !pipe.open(side) ? SideMode.OFF : pipe.pulls(side) ? SideMode.EXPORT : SideMode.IMPORT;
        boolean switchStorage = flow == SideMode.IMPORT && current == SideMode.IMPORT;
        if (switchStorage && (!inReach.test(base)
                || !StorageUse.setFlow(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base), SideMode.BOTH))) {
            return "circuitry.routing.unavailable";
        }
        SideMode next = switchStorage ? SideMode.EXPORT : current.next(configurable || insert, configurable || extract, false);
        if (configurable) {
            if (!inReach.test(base)) {
                return "circuitry.routing.unavailable";
            }
            other.setOutput(inventory.side(), next.out());
            pipe.followPort(side, flow, next.out(), true);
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
