package com.hytaleinfinite.stowage;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.Peripherals;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Optional, read-only Glyph peripheral. All writes still use the limited, sided inventory methods. */
final class GlyphStock {
    private GlyphStock() {}

    private record Key(String name, String variant) {}
    private static final Comparator<Key> ORDER = Comparator.comparing(Key::name).thenComparing(Key::variant);

    static void register() {
        var registration = Peripherals.registerInventory((world,x,y,z,face) -> {
            long pos = pack(x,y,z);
            var port = Wall.open(world,pos,face,null,true);
            // Keep a permitted controller's address stable while members go offline or lose access.
            // A fresh read below still omits every unavailable or denied source.
            if (port == null || (port.closed() & 2) != 0) return null;
            return new Peripherals.Device("stowage", Map.of(
                "getStockPage", (id,args) -> page(world,pos,face,args),
                "getStockCount", (id,args) -> count(world,pos,face,args)));
        });
        Registrations.undo(registration::close);
    }

    // Never keep a previous catalogue. A claim or channel can change while a Lua wrapper is held.
    private static StockView read(World world, long pos, Direction face) {
        var snapshot = StockView.read(world,pos,face,null);
        if (snapshot == null) throw new IllegalArgumentException("Storage is no longer available");
        return snapshot;
    }

    private static int integer(JsonArray args, int index, int fallback, int limit) {
        if (args.size()<=index || args.get(index).isJsonNull()) return fallback;
        var arg = args.get(index);
        if (arg.isJsonPrimitive() && arg.getAsJsonPrimitive().isNumber()) {
            double n = arg.getAsDouble();
            if (n >= 1 && n <= limit && n == Math.rint(n)) return (int)n;
        }
        throw new IllegalArgumentException("Expected a whole number from 1 to " + limit);
    }

    private static String text(JsonArray args, int index) {
        var arg = args.get(index);
        if (arg.isJsonPrimitive() && arg.getAsJsonPrimitive().isString()) return arg.getAsString();
        throw new IllegalArgumentException("Expected an item name or variant string");
    }

    private static JsonArray page(World world, long pos, Direction face, JsonArray args) {
        if (args.size()>2) throw new IllegalArgumentException("Expected getStockPage([page [, size]])");
        int page = integer(args,0,1,Integer.MAX_VALUE);
        int limit = integer(args,1,16,32);
        long start = (long)(page-1)*limit;
        var stock = new TreeMap<Key,Long>(ORDER);
        for (var member : read(world,pos,face).members()) {
            for (var balance : member.stock()) {
                var stack = balance.example();
                stock.merge(new Key(stack.getItemId(),Peripherals.itemVariant(stack)),balance.quantity(),Long::sum);
            }
        }
        var rows = new JsonArray();
        int index = 0;
        for (var entry : stock.entrySet()) {
            if (index++ < start) continue;
            if (rows.size() == limit) break;
            var row = new JsonObject();
            row.addProperty("name",entry.getKey().name());
            row.addProperty("nbt",entry.getKey().variant());
            row.addProperty("count",entry.getValue());
            rows.add(row);
        }
        var data = new JsonObject();
        data.addProperty("page",page);
        data.addProperty("hasMore",start+rows.size()<stock.size());
        data.addProperty("variants",stock.size());
        data.add("rows",rows);
        var result = new JsonArray();
        result.add(data);
        return result;
    }

    private static JsonArray count(World world, long pos, Direction face, JsonArray args) {
        if (args.isEmpty() || args.size()>2) throw new IllegalArgumentException("Expected getStockCount(name [, nbt])");
        String name = text(args,0);
        if (name.isBlank()) throw new IllegalArgumentException("Expected an item name");
        String variant = args.size()<2 || args.get(1).isJsonNull() ? null : text(args,1);
        long total = 0;
        for (var member : read(world,pos,face).members()) {
            for (var balance : member.stock()) {
                var stack = balance.example();
                if (name.equals(stack.getItemId()) && (variant == null || variant.equals(Peripherals.itemVariant(stack))))
                    total += balance.quantity();
            }
        }
        var result = new JsonArray();
        result.add(total);
        return result;
    }
}
