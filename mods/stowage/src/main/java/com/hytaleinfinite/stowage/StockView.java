package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A read-only snapshot of loaded Stowage stock. Combine views in the same world by member ID.
 * The caller must re-query before use. Snapshots confer no transfer or reservation authority.
 */
public record StockView(UUID endpoint, List<Member> members, int unavailable) {
    public record Member(UUID id, long revision, int slots, List<Balance> stock) {}
    public record Balance(ItemStack example, long quantity) {}

    public static StockView read(World world, long pos, Direction face, UUID actor) {
        var port = Wall.open(world, pos, face, actor, true);
        if (port == null) return null;
        var route = port.route();
        var members = route.members().stream().filter(Wall.Member::outlet).map(m -> snapshot(m.store())).toList();
        return new StockView(port.root.id(), members, route.unavailable());
    }

    static Member snapshot(Cabinet store) {
        var stock = new ArrayList<Balance>();
        store.report((sample, count) -> stock.add(new Balance(sample, count)));
        return new Member(store.id(), store.revision(), store.slots(), List.copyOf(stock));
    }
}
