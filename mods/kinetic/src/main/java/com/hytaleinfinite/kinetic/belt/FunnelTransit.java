package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.power.Windmills;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** A carried funnel works from the frame's combined inventory once per committed step. */
public final class FunnelTransit {
    private static final String PLAIN = "Kinetic_Funnel";
    private static final String FILTERED = "Kinetic_Filtered_Funnel";

    private FunnelTransit() {}

    public static boolean funnel(String id) {
        return PLAIN.equals(id) || FILTERED.equals(id);
    }

    public static boolean matches(String id, BeltGate gate) {
        return gate != null && (PLAIN.equals(id) && gate.kind() == BeltGate.Kind.FUNNEL
            || FILTERED.equals(id) && gate.kind() == BeltGate.Kind.FILTERED);
    }

    static void setup() {
        BlockMotion.registerFitting(PLAIN, FunnelTransit::capture);
        BlockMotion.registerFitting(FILTERED, FunnelTransit::capture);
    }

    static boolean inMotion(World world, long pos) {
        return GantryDisplays.hidden(world, pos) || Bearings.swinging(world, pos) || Windmills.carries(world, pos);
    }

    public static Direction socket(World world, long pos) {
        return BeltRouting.socket(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    public static BeltGate at(World world, long pos) {
        return BeltGate.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static BlockMotion.Settings capture(World world, long pos) {
        var current = at(world, pos);
        if (current == null || !current.funnel() || current.transferring) return null;
        var saved = current.clone();
        long ready = current.ready;
        return (where, to) -> {
            if (!restore(where, to, saved)) return false;
            at(where, to).ready = ready;
            return true;
        };
    }

    public static boolean restore(World world, long pos, BeltGate saved) {
        var gate = at(world, pos);
        if (gate == null || !gate.funnel() || gate.kind() != saved.kind()) return false;
        saved.copyTo(gate);
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return true;
    }

    public static boolean arrived(World world, long pos, ItemPort storage) {
        var gate = at(world, pos);
        if (gate == null || !gate.funnel()) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        boolean moved = visit(world, pos, gate, BeltRouting.socket(world, x, y, z), storage);
        if (moved) BeltRouting.pulse(world, x, y, z, gate);
        return moved;
    }

    public static boolean visit(World world, long pos, BeltGate gate, Direction socket, ItemPort storage) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!gate.funnel() || socket == null || SignalInputs.level(world, x, y, z) > 0) return false;
        gate.expire(world);
        boolean feed = gate.flow() == BeltGate.Flow.FEED || gate.flow() == BeltGate.Flow.AUTO && socket == Direction.UP;
        gate.feeding = feed;
        if (feed) {
            gate.ready = world.getTick() + BeltRouting.ticks(world, 8);
            if (!storage.canExtract() || !Blocks.isClear(Blocks.type(world, x - socket.dx, y - socket.dy, z - socket.dz)))
                return false;
            var mouth = new Vector3d(x + .5 - .75 * socket.dx, y + .4 - .75 * socket.dy, z + .5 - .75 * socket.dz);
            if (!DroppedItems.within(world, new Vector3d(mouth).sub(.45, .55, .45), new Vector3d(mouth).add(.45, .5, .45)).isEmpty())
                return false;
            return BeltRouting.transfer(gate, storage, new Outlet(world, mouth), world, x, y, z);
        }
        if (!storage.canInsert()) return false;
        return collect(world, gate, storage, x, y, z, socket);
    }

    static boolean collect(World world, BeltGate gate, ItemPort storage, int x, int y, int z, Direction socket) {
        var low = new Vector3d(x, y - .15, z);
        var high = new Vector3d(x + 1, y + 1, z + 1);
        low.add(Math.min(0, -.5 * socket.dx), Math.min(0, -.5 * socket.dy), Math.min(0, -.5 * socket.dz));
        high.add(Math.max(0, -.5 * socket.dx), Math.max(0, -.5 * socket.dy), Math.max(0, -.5 * socket.dz));
        return DroppedItems.collect(world, low, high, new Pickup(gate, storage, world)) > 0;
    }

    private record Outlet(World world, Vector3d mouth) implements ItemPort {
        @Override public int insert(@Nonnull ItemStack item, boolean simulate) {
            return simulate || DroppedItems.spawn(world, new Vector3d(mouth), new Vector3d(), item) != null
                ? item.getQuantity() : 0;
        }
        @Override public ItemStack extract(int max, @Nonnull Predicate<ItemStack> allowed, boolean simulate) { return null; }
        @Override public boolean canExtract() { return false; }
    }

    private record Pickup(BeltGate gate, ItemPort storage, World world) implements ItemPort {
        @Override public int insert(@Nonnull ItemStack item, boolean simulate) {
            return BeltRouting.receive(world, gate, storage, item, simulate);
        }
        @Override public ItemStack extract(int max, @Nonnull Predicate<ItemStack> allowed, boolean simulate) { return null; }
        @Override public boolean canExtract() { return false; }
    }
}
