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
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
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
        for (String id : List.of(WHEEL, JUNCTION)) {
            KineticSpans.register(id, (world, x, y, z) -> {
                var node = ChainNode.at(world, x, y, z);
                return node == null ? LongList.of() : node.driveLinks;
            });
        }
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

    private void tick(World world) {
        long[] positions = positions(world);
        if (positions.length == 0) {
            ChainDisplays.keep(world, positions);
            return;
        }
        Arrays.sort(positions);
        new ChainLine(world, positions).tick();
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
            boolean refund = node.links[side] > 0;
            node.detach(side);
            save();
            if (refund) {
                world.execute(() -> DroppedItems.scatter(world, refundAt.x(), refundAt.y(), refundAt.z(),
                    List.of(new ItemStack(SPOOL, 1))));
            }
        }
    }

    @Nullable
    static Site site(World world, long pos) {
        var node = ChainNode.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return node == null ? null : new Site(world, pos, node);
    }

    /** Validate both sockets, the path and the actual hand before spending a spool. */
    public static String link(World world, long from, long to, ItemContainer hand, short slot) {
        Site a = site(world, from), b = site(world, to);
        if (a == null || b == null || a.node.station() || b.node.station()) return "Select two loaded wheels";
        int dx = b.x() - a.x(), dz = b.z() - a.z();
        int length = Math.abs(dx) + Math.abs(dz);
        if (a.y() != b.y() || dx != 0 && dz != 0 || length < 2 || length > RANGE)
            return "Line wheels up at one height, 2 to " + RANGE + " blocks apart";
        Direction d = Direction.of(Integer.signum(dx), 0, Integer.signum(dz));
        int side = index(d), back = side ^ 2;
        if (a.node.links[side] != 0 || b.node.links[back] != 0) return "That side already has a chain";
        if (a.node.full() || b.node.full()) return "All four sockets on a wheel are in use";
        if (!clear(a, side, length)) return "Clear a two-block-high path for the chain and cargo";
        if (crosses(world, a, b)) return "Use a junction where two chains cross";
        var stack = hand == null || slot < 0 || slot >= hand.getCapacity() ? null : hand.getItemStack(slot);
        if (ItemStack.isEmpty(stack) || !SPOOL.equals(stack.getItemId())
            || !hand.removeItemStackFromSlot(slot, stack, 1).succeeded()) return "Hold a chain spool";
        long token = ThreadLocalRandom.current().nextLong(1, 1L << 57) << 6 | length;
        a.node.links[side] = token;
        b.node.links[back] = -token;
        a.save();
        b.save();
        a.sound();
        return "Linked " + length + " blocks " + d + " · Reverse the shaft to send back";
    }

    static int index(Direction d) {
        for (int i = 0; i < 4; i++) {
            if (d == SIDES[i]) return i;
        }
        return -1;
    }

    /** A straight, level overhead span occupies the row and needs headroom for its load below. */
    static boolean clear(Site a, int side, int length) {
        Direction d = SIDES[side];
        for (int i = 1; i < length; i++) {
            int x = a.x() + d.dx * i, z = a.z() + d.dz * i;
            if (!Blocks.isClear(Blocks.type(a.world, x, a.y(), z))
                || !Blocks.isClear(Blocks.type(a.world, x, a.y() - 1, z))) return false;
        }
        return true;
    }

    private static boolean crosses(World world, Site a, Site b) {
        // Check perpendicular spans only at build time. Parallel overlap would contain a solid wheel.
        int minX = Math.min(a.x(), b.x()), maxX = Math.max(a.x(), b.x());
        int minZ = Math.min(a.z(), b.z()), maxZ = Math.max(a.z(), b.z());
        for (long pos : tracker.positions(world)) {
            if (BlockPos.y(pos) != a.y()) continue;
            int x = BlockPos.x(pos), z = BlockPos.z(pos);
            if (x > minX && x < maxX && Math.abs(z - minZ) < RANGE
                || z > minZ && z < maxZ && Math.abs(x - minX) < RANGE) {
                var other = site(world, pos);
                if (other == null) continue;
                int across = minX != maxX ? minZ - z : minX - x;
                int side = minX != maxX ? (across > 0 ? 2 : 0) : (across > 0 ? 1 : 3);
                if (other.node.length(side) > Math.abs(across)) return true;
            }
        }
        return false;
    }

    public static String unlink(World world, long pos, Direction d) {
        var a = site(world, pos);
        int side = index(d);
        if (a == null || side < 0 || a.node.links[side] == 0) return "No chain on that side";
        var b = site(world, a.node.other(pos, side));
        if (b == null) return "Bring the other wheel into view first";
        if (b.node.links[side ^ 2] == -a.node.links[side]) b.detach(side ^ 2, a);
        a.detach(side, a);
        a.sound();
        return "Chain released · Collect the spool here";
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, int x, int y, int z, SignalReadings.Kind kind) {
        var c = ChainNode.at(world, x, y, z);
        if (c == null) return null;
        return switch (kind) {
            case ITEMS -> !c.station() ? new SignalReadings.Reading(kind, c.loadCount(), ChainNode.CAPACITY)
                : new SignalReadings.Reading(kind, c.cargo == null ? 0 : c.cargo.getQuantity(),
                c.cargo != null && c.cargo.getItem() != null && !Parcel.box(c.cargo) ? c.cargo.getItem().getMaxStack() : 1);
            case ACTIVITY -> new SignalReadings.Reading(kind, c.station() ? (c.stroke > 0 ? 1 : 0) : c.rpm == 0 ? 0 : 1, 1);
            default -> null;
        };
    }

    static String setting(ChainNode c) {
        if (c.station()) return (c.sending ? "Send" : "Receive") + (c.loose ? " items · " : " parcels · ")
            + (c.sending && !c.loose ? "Use box labels" : "Address " + c.destination());
        String exits = c.kind == ChainNode.JUNCTION ? c.branch < 0 ? " · Auto" : " · Exit " + c.branch() : "";
        return c.connections() + " links · " + Format.number(c.rpm) + " RPM" + exits;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var c = ChainNode.at(world, x, y, z);
        if (c == null) return;
        lines.add(setting(c));
        lines.add(c.status);
        if (!c.station()) lines.add("Hooks · " + c.loadCount() + " / " + ChainNode.CAPACITY);
        if (c.station()) {
            lines.add("Wrench to swap direction · Crouch + wrench for cargo type");
            lines.add("F with a tag sets address · Inventory below");
        } else {
            for (int i = 0; i < 4; i++) {
                if (c.links[i] != 0) lines.add(SIDES[i] + " · " + c.length(i) + " blocks · "
                    + ((c.links[i] > 0) == (c.rpm >= 0) ? "Out" : "In"));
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
