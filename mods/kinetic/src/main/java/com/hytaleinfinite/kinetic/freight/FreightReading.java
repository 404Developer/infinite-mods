package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;
import javax.annotation.Nullable;

/** Read local station state only. A hover must never enumerate a network or expose a private order. */
public record FreightReading(String state, String detail, @Nullable String warning) {
    private static final FreightReading PRIVATE = new FreightReading("Private", "Owner access required", null);

    @Nullable public static FreightReading read(World world, long pos, UUID player) {
        var box = FreightSystem.at(world, pos);
        if (box == null) return gauge(world, pos, player);
        if (!box.accessible(player)) return PRIVATE;
        String issue = box.blocked.isEmpty() ? null : box.blocked;
        String detail = switch (box.kind()) {
            case Freight.PORT -> (box.addressed() ? "Address " + box.destination() : "All addresses")
                + " · Range " + FreightSystem.deliveryRange();
            case Freight.POSTBOX -> "Inbox " + box.cargo.size() + " / " + Freight.MAIL_SLOTS
                + " · Outgoing " + box.outgoing.size();
            case Freight.LINK, Freight.REQUESTER -> (box.locked() ? "Private" : "Public") + " network " + box.networkLabel();
            case Freight.PACKAGER -> "Supply from " + FreightSystem.front(world, pos).opposite();
            default -> "Send to " + FreightSystem.front(world, pos);
        };
        if (box.paused()) issue = null;
        else if (issue == null) {
            if (box.kind() == Freight.LINK) issue = connection(world, pos, box);
            if (box.kind() == Freight.REQUESTER && box.sample() == null) issue = "Use F with a sample or shopping list";
            if (box.kind() == Freight.POSTBOX && box.cargo.size() >= Freight.MAIL_SLOTS) issue = "Inbox full · collect a delivery";
        }
        return new FreightReading(box.status(), detail, issue);
    }

    @Nullable private static String connection(World world, long pos, Freight link) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var side = Direction.of(Blocks.rotate(rotation, 0, -1, 0));
        long target = BlockPos.offset(pos, side);
        var press = FreightSystem.at(world, target);
        if (press == null || press.kind() != Freight.PACKAGER) return "Mount the Stock Link on a Packager";
        if (!press.accessible(link.owner())) return "Check Packager access";
        var face = FreightSystem.front(world, target).opposite();
        var source = FreightSystem.adjacent(world, target, face, true);
        return source == null || !source.canExtract() ? "Check Packager supply on " + face : null;
    }

    @Nullable private static FreightReading gauge(World world, long pos, UUID player) {
        var gauge = StockMarket.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (gauge == null || gauge.kind() != StockMarket.GAUGE) return null;
        if (!gauge.editable(player)) return PRIVATE;
        String issue = gauge.paused() ? null : gauge.incomplete() ? "Network unloaded"
            : !gauge.blocked.isEmpty() ? gauge.blocked : gauge.sample() == null ? "Choose an item for the gauge" : null;
        return new FreightReading(gauge.status(), gauge.scope() + " · " + gauge.current() + " / " + gauge.target()
            + " · Pending " + gauge.pending(), issue);
    }
}
