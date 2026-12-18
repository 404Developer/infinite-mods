package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.instruments.WorkshopSign;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.PostedClipboard;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** A local snapshot for the person writing the tag. No network directories or private stock records. */
public final class AddressBook {
    private static final int LIMIT = 256;
    private final LinkedHashMap<String, String> names = new LinkedHashMap<>();

    private AddressBook() {}

    public static List<String> collect(PlayerRef reader, short current) {
        var ref = reader.getReference();
        if (ref == null || !ref.isValid()) return List.of();
        var book = new AddressBook();
        var inventory = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (short i = 0; i < inventory.getCapacity() && book.names.size() < LIMIT; i++) {
            var item = inventory.getItemStack(i);
            if (i == current || ItemStack.isEmpty(item)) continue;
            if (Parcel.TAG.equals(item.getItemId())) book.add(Parcel.destination(item));
            else book.read(item);
        }
        if (book.names.size() < LIMIT) PostedClipboard.nearby(reader, book::read);
        return List.copyOf(book.names.values());
    }

    /** Read a sign or an active # line on a board attached to this press. Never change its saved tag. */
    static String press(World world, long pos, Freight machine) {
        for (var face : Direction.ALL) {
            int x = BlockPos.x(pos) + face.dx, y = BlockPos.y(pos) + face.dy, z = BlockPos.z(pos) + face.dz;
            String sign = WorkshopSign.facing(world, x, y, z, face);
            if (!sign.isEmpty()) return sign;
            var board = PostedClipboard.at(world, x, y, z);
            if (board == null || board.item() == null
                || Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0)) != face) continue;
            for (var line : ClipboardBook.lines(board.item(), false)) {
                String text = line.text().strip();
                if (line.done() || !text.startsWith("#")) continue;
                String address = Parcel.clean(text.substring(1).strip());
                if (!address.isEmpty()) return address;
            }
        }
        return machine.kind() == Freight.REPACKAGER && !machine.addressed() ? "" : machine.destination();
    }

    /** Suggest only stops which actually feed a nearby parcel input. A sending port goes the other way. */
    static String suggest(World world, long origin, java.util.UUID player) {
        long best = 16L * 16 + 1;
        String address = "";
        for (int kind : new int[]{Freight.PACKAGER, Freight.REPACKAGER}) {
            for (long press : FreightSystem.nearby(world, origin, kind)) {
                long distance = FreightSystem.distanceSquared(origin, press);
                if (distance >= best) break;
                var machine = FreightSystem.at(world, press);
                if (machine == null || !machine.accessible(player) || machine.relay()) continue;
                var tray = com.hytaleinfinite.kinetic.conveyor.ChainNode.at(world,
                    BlockPos.x(press), BlockPos.y(press) + 1, BlockPos.z(press));
                if (tray != null && tray.station() && tray.receiving() && !tray.loose() && !tray.destination().isBlank()) {
                    best = distance;
                    address = tray.destination();
                    continue;
                }
                for (var side : com.hytaleinfinite.api.world.Direction.ALL) {
                    long box = BlockPos.offset(press, side);
                    var post = FreightSystem.at(world, box);
                    if (post == null || post.kind() != Freight.POSTBOX || FreightSystem.front(world, box) != side.opposite()) continue;
                    best = distance;
                    address = post.destination();
                    break;
                }
            }
        }
        return address;
    }

    /** Public mail stops only. An unfiltered intake takes every address. */
    public static String at(World world, int x, int y, int z) {
        var station = Freight.at(world, x, y, z);
        if (station != null) return switch (station.kind()) {
            case Freight.PORT -> station.addressed() ? station.destination() : "*";
            case Freight.POSTBOX -> station.destination();
            case Freight.PACKAGER, Freight.REPACKAGER -> press(world, BlockPos.pack(x, y, z), station);
            default -> "";
        };
        var node = ChainNode.at(world, x, y, z);
        return node != null && node.station() ? node.destination() : "";
    }

    /** Apply only the same address field as a hand-held tag, never a network identity or owner. */
    public static boolean apply(World world, int x, int y, int z, java.util.UUID player, String address) {
        if (!world.isInThread() || Parcel.clean(address).isEmpty()) return false;
        var station = Freight.at(world, x, y, z);
        if (station == null) return com.hytaleinfinite.kinetic.conveyor.ChainUse.address(world, BlockPos.pack(x, y, z), address);
        if (!station.accessible(player) || station.kind() == Freight.LINK
                || station.kind() == Freight.REQUESTER && !station.configurable(player)) return false;
        station.address(address);
        FreightSystem.changed(world, BlockPos.pack(x, y, z));
        return true;
    }

    public static String readable(World world, int x, int y, int z, java.util.UUID player) {
        var station = Freight.at(world, x, y, z);
        if (station != null) {
            if (!station.accessible(player)) return "";
            if (station.kind() == Freight.REQUESTER) return station.configurable(player) ? station.destination() : "";
        }
        return at(world, x, y, z);
    }

    public static ItemStack record(ItemStack board, String address) {
        if (Parcel.clean(address).isEmpty()) return board;
        var notes = new ArrayList<>(ClipboardBook.lines(board, false));
        if (notes.size() >= ClipboardBook.limit(false)) return board;
        for (var line : notes) {
            String text = line.text().strip();
            if (text.startsWith("#") && text.substring(1).strip().equalsIgnoreCase(address)) return board;
        }
        notes.add(new ClipboardBook.Line("#" + address, false));
        return ClipboardBook.write(board, false, notes);
    }

    private void read(ItemStack board) {
        for (var line : ClipboardBook.lines(board, false)) {
            String text = line.text().strip();
            if (text.startsWith("#")) add(Parcel.clean(text.substring(1).strip()));
        }
    }

    private void add(String value) {
        if (!value.isEmpty() && names.size() < LIMIT) names.putIfAbsent(value.toLowerCase(Locale.ROOT), value);
    }
}
