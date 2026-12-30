package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;
import static com.hytaleinfinite.api.world.BlockPos.pack;

@SuppressWarnings("deprecation")
final class NetworkChecks {
    static Cabinet create(String id) {
        var tray = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(id)));
        tray.id = UUID.randomUUID();
        return tray;
    }

    private static void settings() {
        var old = StowageSettings.current();
        try {
            StowageSettings.use(StowageSettings.CODEC.decode(new BsonDocument()));
            var original = create(Cabinet.CONTROLLER);
            var hub = Cabinet.CODEC.decode(Cabinet.CODEC.encode(original));
            check(!hub.links().connected() && StoreLinks.freshController().connected()
                && NetworkNode.reach() == 15 && hub.links().radius() == 8,
                "Missing Network is legacy adjacent, only new controllers discover");
            var legacy = hub.links().boost(3);
            hub.links(legacy);
            var restored = Cabinet.CODEC.decode(Cabinet.CODEC.encode(hub));
            check(restored.available() && restored.links().range() == 3 && !restored.links().connected()
                && restored.links().radius() == 64 && restored.links().boost(-2).radius() == 64
                && Packed.drops(restored).equals(List.of(new ItemStack(NetworkNode.RANGE, 3))),
                "Every paid legacy fitting is retained and recoverable");
            var tray = create(Cabinet.DRAWER);
            check(tray.links().priority() == 0 && !StoreLinks.CODEC.encode(StoreLinks.EMPTY).asDocument().containsKey("Priority"),
                "Old stock and shared receipt encodings stay neutral");
            tray.links(tray.links().priority(Integer.MAX_VALUE).visibility(32).bind(new StoreLinks.Point(2, hub.id())));
            var child = Cabinet.CODEC.decode(Cabinet.CODEC.encode(tray));
            check(child.available() && child.links().reset().priority() == Integer.MAX_VALUE && !child.showFill(0)
                && !child.links().priority(-1).valid(false) && !legacy.priority(1).valid(true), "Priority validation and migration");
            StowageSettings.use(StowageSettings.CODEC.decode(BsonDocument.parse(
                "{ ConnectedDiscovery: false, ControllerRange: 6, DrawerRange: 3, FittedDrawerRange: 19 }")));
            check(!StoreLinks.freshController().connected() && NetworkNode.reach() == 6
                && legacy.radius() == 19 && legacy.boost(-3).radius() == 3 && legacy.range() == 3,
                "Independent range and discovery policies preserve paid fittings");
            StowageSettings.use(StowageSettings.CODEC.decode(BsonDocument.parse(
                "{ ControllerRange: -5, DrawerRange: 500, FittedDrawerRange: -1 }")));
            check(NetworkNode.reach() == 4 && legacy.radius() == 64 && StoreLinks.EMPTY.radius() == 64,
                "A fitting cannot shrink the base range");
            StowageSettings.use(StowageSettings.CODEC.decode(BsonDocument.parse(
                "{ ControllerRange: 99, DrawerRange: 0, FittedDrawerRange: 999 }")));
            check(NetworkNode.reach() == 64 && legacy.radius() == 64 && StoreLinks.EMPTY.radius() == 1,
                "All range policy bounds");
        } finally {
            StowageSettings.use(old);
        }
    }

    static void run(String ore, String torch) {
        settings();
        for (var node : NetworkNode.values()) {
            var empty = create(node.id);
            check(empty.available() && !empty.hub() && empty.node() == node && empty.slots() == 0
                && empty.put(new ItemStack(ore), false) == 0, "Endpoint is never storage / " + node);
        }
        var hub = create(Cabinet.CONTROLLER);
        var tray = create(Cabinet.DRAWER);
        var chest = create(Cabinet.CHEST);
        var spare = create("Stowage_Field_Barrel");
        long home = pack(-143, 0, 527), far = pack(-159, 4, 523);
        hub.links(hub.links().expand().boost(1).edit(far, tray.id()));
        tray.links(tray.links().bind(new StoreLinks.Point(home, hub.id())).visibility(1).visibility(2).visibility(32));
        var restored = Cabinet.CODEC.decode(Cabinet.CODEC.encode(hub));
        var child = Cabinet.CODEC.decode(Cabinet.CODEC.encode(tray));
        check(Routes.attached(restored, home, far, child.id(), child.links()) && child.hidden(0)
            && !child.showAmount(0) && !child.showFill(0) && restored.links().connected() && restored.links().radius() == 64
            && Routes.distance(home, far) == 16, "Save region, reciprocal placements, range and display");
        check(!Routes.attached(restored, home, far, UUID.randomUUID(), child.links())
            && !Routes.attached(restored, home + 1, far, child.id(), child.links()), "Reject moved or replaced endpoints");
        check(!hub.links().edit(home, tray.id()).valid(true) && !hub.links().boost(3).valid(true)
            && !child.links().valid(true) && !child.links().visibility(128).valid(false), "Invalid graph settings");
        var links = StoreLinks.EMPTY.edit(1, UUID.randomUUID()).edit(2, UUID.randomUUID()).edit(3, UUID.randomUUID());
        var trimmed = links.edit(2, null);
        check(links.size() == 3 && trimmed.size() == 2 && trimmed.get(1).pos() == 3
            && trimmed.edit(3, UUID.randomUUID()).size() == 2, "Stable link order and immutable snapshots");
        var sample = new ItemStack(ore, 10);
        chest.plan("Remember", 15, sample);
        check(tray.toggleLock(0, sample.withQuantity(1)), "Dedicated stock");
        var stores = List.of(spare, chest, tray);
        check(Wall.distribute(stores, sample, true, true) == 10 && tray.count(0) == 0
            && Wall.distribute(stores, sample, true, false) == 10 && tray.count(0) == 10
            && chest.contents().isEmpty() && spare.contents().isEmpty(), "Dedicated front first, even when empty");
        check(Wall.distribute(stores, new ItemStack(torch), true, false) == 0 && spare.contents().isEmpty(),
            "Match-only routing leaves unassigned space alone");
        check(Wall.distribute(List.of(spare, chest), sample, true, false) == 10 && chest.items().getItemStack((short) 15) != null
            && Wall.distribute(stores, new ItemStack(torch), false, false) == 1 && spare.contents().size() == 1,
            "Remembered sample and stable first free member");
        for (var type : List.of(Cabinet.DRAWER + "_2", "Stowage_Field_Limited_Barrel_4")) {
            var divided = create(type);
            var other = create(Cabinet.DRAWER);
            var unit = sample.withQuantity(1);
            check(divided.toggleLock(0,unit) && other.toggleLock(0,unit), "Two dedicated destinations " + type);
            int n = divided.capacity(0);
            check(divided.receive(0, unit, n-1) == n-1 && Wall.inputRank(divided,unit)==0
                && Wall.inputLimit(divided,unit,0,10)==1 && Wall.inputLimit(divided,unit,0,Integer.MAX_VALUE)==1,
                "A scoped input cannot spill to its free front ahead of another lock " + type);
            check(Wall.distribute(List.of(divided,other),sample,false,true)==10 && divided.count(0)==n-1
                && Wall.distribute(List.of(divided,other),sample,false,false)==10 && divided.count(0)==n
                && divided.count(1)==0 && other.count(0)==9 && Wall.inputRank(divided,unit)==2
                && Wall.inputLimit(divided,unit,0,10)==0, "Rank changes after the final available place " + type);
            var variant = new ItemStack(ore,1,new BsonDocument("Origin",new BsonString("Highland")));
            check(Wall.inputRank(divided,variant)==2 && Wall.distribute(List.of(divided,other),variant,true,false)==0
                && divided.count(1)==0, "Match-only respects the precise item metadata " + type);
        }
    }
}
