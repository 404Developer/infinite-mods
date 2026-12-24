package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticSpans;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.conveyor.ChainNode.SIDES;

/** The overhead line and the ports hanging from it. Changes are confined to the owning world thread. */
public final class ChainConveyors extends BlockTracker {
    public static final String WHEEL = "Kinetic_Chain_Conveyor";
    public static final String JUNCTION = "Kinetic_Chain_Junction";
    public static final String STATION = "Kinetic_Chain_Station";
    public static final String SPOOL = "Kinetic_Chain_Spool";
    public static final int RANGE = 32;

    private static ChainConveyors tracker;

    private ChainConveyors() { super(ChainNode.type); }

    public static void setup(JavaPlugin plugin) {
        ChainNode.type = plugin.getChunkStoreRegistry().registerComponent(ChainNode.class, ChainNode.ID, ChainNode.CODEC);
        new IdleStock<>(ChainNode.type) {
            @Override protected String emptyState(String id, ChainNode node) { return "ReadyReceive"; }
            @Override protected boolean idle(World world, long pos, ChainNode node) {
                return node.station() && !node.anchored() && !node.preparing() && node.mountToken == 0
                    && node.inbox.isEmpty() && node.outbox.isEmpty() && node.hooks.isEmpty()
                    && node.rpm == 0 && node.driveLinks.isEmpty() && node.missingStop;
            }
        }.register(STATION);
        for (String id : List.of(WHEEL, JUNCTION)) {
            KineticSpans.register(id, (world, x, y, z) -> {
                var node = ChainNode.at(world, x, y, z);
                return node == null ? LongList.of() : node.driveLinks;
            });
        }
        ChainRiders.setup(plugin);
        ChainUse.register(plugin);
        WrenchInteraction.register(ChainUse::wrench);
        Inspector.register(ChainConveyors::inspect);
        ItemLookup.registerProvider(ChainPort::find);
        for (String id : List.of(WHEEL, JUNCTION, STATION)) {
            SignalInputs.register(id);
            SignalReadings.register(id, ChainConveyors::reading);
        }
    }

    public static void start(JavaPlugin plugin) {
        tracker = new ChainConveyors();
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(tracker);
        registry.registerSystem(new ScatterOnBreak<>(ChainNode.type, ChainNode::contents) {});
        WorldTicks.register(tracker::tick);
    }

    static long[] positionsIn(World world) { return tracker.positions(world); }

    private void tick(World world) {
        ChainPlatform.clear(world);
        long[] positions = positions(world);
        if (positions.length == 0) {
            ChainDisplays.keep(world, positions);
            ChainRiders.tick(world);
            return;
        }
        Arrays.sort(positions);
        new ChainLine(world, positions).tick();
        ChainRiders.tick(world);
    }

    record Site(World world, long pos, ChainNode node) {
        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }
        boolean live() { return ChainNode.at(world, x(), y(), z()) == node; }
        void save() { BlockEntities.markChanged(world, x(), y(), z()); }
        boolean paused() { return SignalInputs.level(world, x(), y(), z()) > 0; }
        void state(String value) { Blocks.setState(world, x(), y(), z(), value); }

        void sound() {
            int id = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Chain_Dock", -1);
            if (id >= 0) SoundUtil.playSoundEvent3d(id, SoundCategory.SFX, x() + .5, y() + .5, z() + .5,
                world.getEntityStore().getStore());
        }

        void detach(int side, Site refundAt) {
            int refund = node.links[side] > 0 ? node.spans[side].cost() : 0;
            node.detach(side);
            save();
            if (refund > 0) {
                world.execute(() -> DroppedItems.scatter(world, refundAt.x(), refundAt.y(), refundAt.z(),
                    List.of(new ItemStack(SPOOL, refund))));
            }
        }
    }

    @Nullable
    static Site site(World world, long pos) {
        var node = ChainNode.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return node == null ? null : new Site(world, pos, node);
    }

    /** The wheel may own several spans. Attach to the closest point, keeping the original token. */
    public static boolean decorate(World world, long pos, ItemStack held) {
        if (!world.isInThread() || ItemStack.isEmpty(held)
                || !com.hytaleinfinite.kinetic.workshop.WorkshopKit.GOGGLES.equals(held.getItemId())) return false;
        var tray = site(world, pos);
        if (tray == null || !tray.node().station()) return false;
        tray.node().goggles = !tray.node().goggles;
        tray.save();
        tray.sound();
        return true;
    }

    public static String anchor(World world, long wheel, long station) {
        Site source = site(world, wheel), tray = site(world, station);
        if (source == null && tray != null && ChainPlatform.stop(world, wheel) != null) return ChainPlatform.bind(wheel, tray);
        if (source == null || tray == null) return "Select a loaded wheel or train stop and a station";
        return ChainStop.bind(source, tray);
    }

    /** Validate both sockets, slope, length and the entire payment before changing either end. */
    public static String link(World world, long from, long to, ItemContainer hand, short slot) {
        Site a = site(world, from), b = site(world, to);
        if (a == null || b == null || a.node.station() || b.node.station()) return "Select two loaded wheels";
        var span = ChainSpan.between(b.x() - a.x(), b.y() - a.y(), b.z() - a.z());
        if (span == null) return "Space wheels 2.5 to " + RANGE + " blocks apart · At most a 45° climb";
        if (a.node.linkedTo(from, to) || b.node.linkedTo(to, from)) return "Already linked";
        int side = a.node.socket(span.dx(), span.dz()), back = b.node.socket(-span.dx(), -span.dz());
        if (side < 0 || back < 0) return "All four sockets on a wheel are in use";
        var stack = hand == null || slot < 0 || slot >= hand.getCapacity() ? null : hand.getItemStack(slot);
        int cost = span.cost();
        if (ItemStack.isEmpty(stack) || !SPOOL.equals(stack.getItemId()) || stack.getQuantity() < cost
            || !hand.removeItemStackFromSlot(slot, stack, cost).succeeded()) return "Hold " + cost + " chain spools";
        long token = span.token();
        a.node.setLink(side, token);
        b.node.setLink(back, -token);
        a.save();
        b.save();
        a.sound();
        return "Linked " + Format.number((float) span.length()) + " blocks · " + span.label() + " · " + cost + " spools";
    }

    static int index(Direction d) {
        for (int i = 0; i < 4; i++) {
            if (d == SIDES[i]) return i;
        }
        return -1;
    }

    public static String unlink(World world, long pos, Direction d) {
        return unlink(world, pos, index(d));
    }

    static String unlink(World world, long pos, int side) {
        var a = site(world, pos);
        if (a == null || side < 0 || a.node.links[side] == 0) return "No chain on that side";
        var b = site(world, a.node.other(pos, side));
        if (b == null) return "Bring the other wheel into view first";
        int back = b.node.paired(a.node.links[side]);
        if (back >= 0 && b.node.other(b.pos, back) == pos) b.detach(back, a);
        a.detach(side, a);
        a.sound();
        return "Chain released · Collect the spools here";
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, int x, int y, int z, SignalReadings.Kind kind) {
        var c = ChainNode.at(world, x, y, z);
        if (c == null) return null;
        return switch (kind) {
            case ITEMS -> !c.station() || !c.loose ? new SignalReadings.Reading(kind, c.loadCount(), c.capacity())
                : new SignalReadings.Reading(kind, c.cargo() == null ? 0 : c.cargo().getQuantity(),
                c.cargo() != null && c.cargo().getItem() != null ? c.cargo().getItem().getMaxStack() : 1);
            case ACTIVITY -> new SignalReadings.Reading(kind, c.station() ? (c.stroke > 0 || c.sendStroke > 0 ? 1 : 0) : c.rpm == 0 ? 0 : 1, 1);
            default -> null;
        };
    }

    static String setting(ChainNode c) {
        if (c.station()) return (c.both ? "Both" : c.sending ? "Send" : "Receive") + (c.loose ? " items · " : " parcels · ")
            + (c.sending && !c.loose ? "Use box labels" : "Address " + c.destination());
        String exits = c.kind == ChainNode.JUNCTION ? c.branch < 0 ? " · Auto" : " · Exit " + (c.spans[c.branch] == null ? c.branch() : c.spans[c.branch].label()) : "";
        return c.connections() + " links · " + Format.number(c.rpm) + " RPM" + exits;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var c = ChainNode.at(world, x, y, z);
        if (c == null) return;
        lines.add(setting(c));
        lines.add(c.status);
        if (!c.station()) lines.add("Hooks · " + c.loadCount() + " / " + c.capacity());
        if (c.station()) {
            if (c.preparing()) lines.add("Incoming · Catch tray raised");
            if (!c.inbox.isEmpty() && ChainPort.blocked(site(world, BlockPos.pack(x, y, z)))) {
                lines.add("Storage below is full or filtered");
            }
            if (c.anchored()) lines.add((c.atTrain() ? "Train stop at " : c.onSpan() ? "Span from " : "Wheel at ")
                + BlockPos.x(c.mount) + ", " + BlockPos.y(c.mount) + ", " + BlockPos.z(c.mount));
            if (!c.loose) lines.add("Mail · " + c.loadCount() + " / " + c.capacity() + " · " + c.inbox.size()
                + " received · " + c.outbox.size() + " to send");
            lines.add("Wrench to change mode · Crouch + wrench for cargo type");
            lines.add("F with a tag sets address · Inventory below");
        } else {
            for (int i = 0; i < 4; i++) {
                if (c.links[i] != 0) lines.add(c.spans[i].label() + " · " + Format.number((float) c.length(i)) + " blocks · "
                    + (c.branch < 0 || c.branch == i ? "Both ways" : "In"));
            }
            if (c.connections() == 0) lines.add("Use a spool on this wheel, then another");
            if (c.exit() != null) lines.add("Towards " + c.exit() + " · " + Math.round(100 * c.distance()
                / c.length(index(c.exit()))) + "%");
        }
        if (c.cargo() != null) {
            lines.add(Format.items(c.cargo()) + " · Address " + c.destination(c.cargo()));
            lines.add("Crouch + F with an empty hand to recover");
        }
        lines.add("Transfers · " + Format.number(c.transfers));
    }
}
