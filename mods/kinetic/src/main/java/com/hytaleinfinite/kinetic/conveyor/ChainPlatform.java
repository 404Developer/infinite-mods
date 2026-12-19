package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailPost;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** The conveyor tick indexes only positions. Train routing rechecks the live tray and its signal. */
public final class ChainPlatform {
    private static final Map<World, Long2ObjectOpenHashMap<LongArrayList>> INDEX = Collections.synchronizedMap(new WeakHashMap<>());
    private final Site tray;

    private ChainPlatform(Site tray) { this.tray = tray; }

    @Nullable static Rail stop(World world, long point) {
        var rail = Rail.at(world, BlockPos.x(point), BlockPos.y(point), BlockPos.z(point));
        if (rail == null) rail = RailPost.linked(world, point);
        return rail != null && rail.kind() == Rail.STOP ? rail : null;
    }

    private static boolean nearby(Site tray, long point) {
        double dx = tray.x() - BlockPos.x(point), dy = tray.y() - BlockPos.y(point), dz = tray.z() - BlockPos.z(point);
        return dx * dx + dy * dy + dz * dz <= 25;
    }

    static String bind(long point, Site tray) {
        var node = tray.node();
        if (!node.station() || stop(tray.world(), point) == null) return "Select a train stop and a Chain Station";
        if (node.loadCount() != 0) return "Empty the tray before moving the connection";
        if (node.loose) return "Select parcel mode before linking a train stop";
        if (!nearby(tray, point)) return "Place the station within five blocks of the train stop";
        node.mount = point;
        node.mountToken = 0;
        node.train = true;
        tray.save();
        tray.sound();
        register(tray);
        return "Station linked to train stop";
    }

    static void clear(World world) {
        var index = INDEX.get(world);
        if (index != null) index.clear();
    }

    static boolean register(Site tray) {
        var point = tray.node().mount;
        if (point == null || !nearby(tray, point) || stop(tray.world(), point) == null) return false;
        var index = INDEX.computeIfAbsent(tray.world(), w -> new Long2ObjectOpenHashMap<>());
        var positions = index.computeIfAbsent(point.longValue(), key -> new LongArrayList());
        if (!positions.contains(tray.pos())) positions.add(tray.pos());
        return true;
    }

    public static List<ChainPlatform> at(World world, long point) {
        var index = INDEX.get(world);
        var positions = index == null ? null : index.get(point);
        if (positions == null || stop(world, point) == null) return List.of();
        var result = new ArrayList<ChainPlatform>(positions.size());
        for (long pos : positions) {
            var tray = ChainConveyors.site(world, pos);
            if (tray != null && tray.node().atTrain() && tray.node().mount == point && !tray.paused()) {
                result.add(new ChainPlatform(tray));
            }
        }
        return result;
    }

    public long position() { return tray.pos(); }
    public String address() { return tray.node().destination(); }

    /** Routing can ask about a destination without moving an item between world threads. */
    public boolean canReceive(String destination) {
        var node = tray.node();
        return node.readyToReceive() && !tray.paused() && tray.live() && node.atTrain()
            && Parcel.matches(address(), destination);
    }

    public boolean receive(ItemStack parcel, boolean simulate) {
        if (!canReceive(Parcel.destination(parcel)) || !ChainNode.accepts(parcel, false)) return false;
        if (!simulate) {
            tray.node().inbox.add(parcel);
            dock(false);
        }
        return true;
    }

    @Nullable public ItemStack collect(String filter, boolean simulate) {
        return sendMail(filter, simulate ? null : box -> true);
    }

    /** Keep the parcel in the tray until the train can accept it. */
    @Nullable public ItemStack sendMail(String filter, @Nullable Predicate<ItemStack> receiver) {
        var node = tray.node();
        if (!node.sending() || node.outbox.isEmpty() || tray.paused() || !tray.live() || !node.atTrain()) return null;
        for (int i = 0; i < node.outbox.size(); i++) {
            var parcel = node.outbox.get(i);
            if (!ChainNode.accepts(parcel, false) || !Parcel.matches(filter, Parcel.destination(parcel))) continue;
            if (receiver != null) {
                if (!receiver.test(parcel)) return null;
                node.outbox.remove(i);
                dock(true);
            }
            return parcel;
        }
        return null;
    }

    private void dock(boolean sending) {
        var node = tray.node();
        if ((sending ? node.sendStroke : node.stroke) == 0) tray.sound();
        node.transfers++;
        if (sending) node.sendStroke = ChainLine.STROKE;
        else node.stroke = ChainLine.STROKE;
        tray.save();
    }
}
