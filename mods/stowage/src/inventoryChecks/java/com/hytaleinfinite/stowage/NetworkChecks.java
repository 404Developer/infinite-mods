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

    static void run(String ore, String torch) {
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
            && !child.showAmount(0) && !child.showFill(0) && restored.links().connected() && restored.links().radius() == 16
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
    }
}
