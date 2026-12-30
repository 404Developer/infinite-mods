package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.ArrayList;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** World-thread changes that involve a physical block or a second inventory. */
final class Workshop {
    private static final String[] BARRELS = {Blocks.DEFAULT_STATE, "Flat", "Cedar", "CedarFlat"};

    private Workshop() {}

    /** Rendering never owns the pairing or the stock. A missing counterpart may be unloaded. */
    static void appearance(World world, long p, Cabinet store) {
        if (Cabinet.at(world, p) != store || store.spec() == null) return;
        String state = Blocks.DEFAULT_STATE;
        if (store.spec().family() == StoreKind.Family.BARREL) state = BARRELS[store.style()];
        else if (store.spec().family() == StoreKind.Family.CHEST && store.partner() != null) {
            var side = store.side().toLocal(Blocks.rotation(world, x(p), y(p), z(p)));
            state = side == Direction.EAST ? "JoinEast" : "JoinWest";
        }
        Blocks.setState(world, x(p), y(p), z(p), state);
        if (!store.finish().equals(Blocks.finish(world, x(p), y(p), z(p)))) {
            Blocks.setFinish(world, x(p), y(p), z(p), store.finish());
        }
    }

    static String style(Wall wall, Carry carry, int change) {
        var store = wall.root;
        if (store.spec().family() != StoreKind.Family.BARREL || !editable(carry, wall.pos)
                || !wall.live()) return "Cannot refinish this block.";
        int style = store.style() ^ change;
        long p = wall.pos;
        if (!Blocks.setState(wall.world, x(p), y(p), z(p), BARRELS[style])) return "Finish unavailable.";
        store.style(style);
        dirty(wall);
        return (style < 2 ? "Oiled oak" : "Smoked cedar") + ((style & 1) == 0 ? " with an inset head." : " with a flat head.");
    }

    static void dirty(Wall wall) {
        BlockEntities.markChanged(wall.world, x(wall.pos), y(wall.pos), z(wall.pos));
    }

    static String pair(Wall wall, Carry carry) {
        var chest = wall.root;
        long pos = wall.pos;
        var world = wall.world;
        if (chest.spec().family() != StoreKind.Family.CHEST || !wall.live()) return "Choose a chest.";
        if (!Linking.allowed(carry, pos) || !wall.live()) return "Cannot edit this chest.";
        if (chest.partner() != null) {
            long neighbour = offset(pos, chest.side());
            if (Blocks.sectionRef(world, x(neighbour), y(neighbour), z(neighbour)) == null) return "Load both halves to split.";
            var peer = Cabinet.at(world, neighbour);
            if (peer != null && chest.partner().equals(peer.id()) && chest.id().equals(peer.partner())) {
                if (!Linking.allowed(carry, neighbour) || !peer.available() || Cabinet.at(world, neighbour) != peer
                        || !wall.live() || !peer.id().equals(chest.partner()) || !chest.id().equals(peer.partner()))
                    return "Other half unavailable.";
                peer.pair(null, null);
                appearance(world, neighbour, peer);
                BlockEntities.markChanged(world, x(neighbour), y(neighbour), z(neighbour));
            }
            chest.pair(null, null);
            appearance(world, pos, chest);
            dirty(wall);
            return "Split. Each half keeps its own stock.";
        }
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        var east = Direction.EAST.toWorld(rotation);
        for (var side : new Direction[] {east, east.opposite()}) {
            long next = offset(pos, side);
            var peer = Wall.open(world, next, null, wall.actor);
            if (peer == null || peer.root.channel() || peer.root.spec() != chest.spec() || peer.root.partner() != null
                    || !peer.clearLid() || chest.id().equals(peer.root.id())
                    || !rotation.equals(Blocks.rotation(world, x(next), y(next), z(next)))) continue;
            if (!Linking.allowed(carry, next) || !peer.live() || !wall.live() || chest.partner() != null
                    || peer.root.partner() != null) return "Cannot edit the other half.";
            chest.pair(peer.root.id(), side);
            peer.root.pair(chest.id(), side.opposite());
            appearance(world, pos, chest);
            appearance(world, next, peer.root);
            dirty(wall);
            dirty(peer);
            return "Joined. Use Other half to switch trays.";
        }
        return "Place a matching chest beside this one, facing the same way with a clear lid.";
    }

    static boolean editable(Carry carry, long p) {
        return editable(carry,p,carry.hand().get());
    }

    private static boolean editable(Carry carry, long p, ItemStack hand) {
        var world = carry.world();
        var entity = carry.player().getReference();
        var block = Blocks.type(world, x(p), y(p), z(p));
        if (entity == null || !entity.isValid() || block == null
                || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(block)) return false;
        for (var d : Direction.ALL) {
            var contact = new MachinePermissions.Contact(world, carry.player().getUuid(), x(p), y(p), z(p), d,
                MachinePermissions.Kind.BREAK, block.getId(), block, ItemStack.isEmpty(hand) ? ItemStack.EMPTY : hand, "");
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
        }
        var event = new BreakBlockEvent(world.getChunkStore(), hand, new Vector3i(x(p), y(p), z(p)), block);
        BlockBreaks.consult(entity, event);
        return !event.isCancelled() && event.getBlockType() == block && event.getChunkGrid() == world.getChunkStore()
            && new Vector3i(x(p), y(p), z(p)).equals(event.getTargetBlock())
            && Blocks.type(world, x(p), y(p), z(p)) == block;
    }

    static boolean pay(ReturnTrip.Slot hand, ItemStack shown, int count) {
        return hand.get() == shown && Cargo.allowed(shown)
            && hand.container().removeItemStackFromSlot(hand.index(), shown, count, true, true).succeeded();
    }

    static String upgrade(Wall wall, Carry carry) {
        var hand = carry.hand();
        var kit = hand.get();
        var route = wall.route();
        int count = route.members().size();
        if (count == 0 || wall.root.channel() || wall.root.controller() || route.unavailable() != 0) return "Load both halves and check permissions.";
        var target = Refit.kit(kit) ? wall.root.spec().upgrade(kit.getItemId()) : null;
        if (target == null || kit.getQuantity() < count) return count == 2
            ? "Hold two kits of the same higher tier." : "Hold a kit of a higher tier.";
        long policy = FittingProviders.revision();
        var plans = new ArrayList<Cabinet>(count);
        for (var member : route.members()) {
            if (!editable(carry, member.pos())) return "Cannot edit this block.";
            var next = member.store().resized(target);
            if (next == null) return "Unable to resize the tray safely.";
            plans.add(next);
        }
        if (!route.equals(wall.route()) || !wall.clearLid()) return "Store changed. Try again.";
        if (!pay(hand, kit, count)) return "Kits moved. No change.";
        // Payment can run inventory listeners. Never install yesterday's snapshot over their work.
        boolean success = false;
        int changed = 0;
        try {
            if (!Refit.current(carry) || !route.equals(wall.route())) return "Store changed. Kits returned.";
            for (var member : route.members()) {
                if (!editable(carry,member.pos(),kit)) return "Access changed. Kits returned.";
            }
            if (!Refit.near(carry,wall.pos) || !wall.clearLid() || !route.equals(wall.route())
                    || policy != FittingProviders.revision()) return "Store changed. Kits returned.";
            for (int i = 0; i < count; i++) {
                if (route.members().get(i).store().revision() + 1 != plans.get(i).revision()) return "Stock changed. Kits returned.";
            }
            for (var m : route.members()) m.store().busy = true;
            for (var member : route.members()) {
                if (!changeSkin(wall, member, target)) return "Cannot change both shells. Kits returned.";
                changed++;
            }
            for (int i = 0; i < count; i++) {
                var member = route.members().get(i);
                member.store().adopt(plans.get(i));
                appearance(wall.world, member.pos(), member.store());
                member.changed(wall.world);
            }
            success = true;
            return target.tier() + " fitted. " + (target.capacity() * count) + " slots total.";
        } finally {
            if (!success) {
                for (int i = 0; i < changed; i++) {
                    var m = route.members().get(i);
                    changeSkin(wall, m, m.store().spec());
                    appearance(wall.world, m.pos(), m.store());
                }
            }
            for (var m : route.members()) m.store().busy = false;
            if (!success) carry.recover(kit.withQuantity(count));
        }
    }

    /** These shells occupy exactly one cell. Preserve the native block entity and its listeners. */
    private static boolean changeSkin(Wall wall, Wall.Member member, StoreKind target) {
        var world = wall.world;
        long p = member.pos();
        return Cabinet.at(world, p) == member.store() && reface(world, p, target.id())
            && Cabinet.at(world, p) == member.store();
    }

    static boolean reface(World world, long p, String id) {
        var ref = Blocks.sectionRef(world, x(p), y(p), z(p));
        var block = BlockType.getAssetMap().getAsset(id);
        if (ref == null || block == null || block.isUnknown()) return false;
        var rotation = Blocks.rotation(world, x(p), y(p), z(p));
        int flags = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
            | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER | SetBlockSettings.NO_UPDATE_STATE;
        return BlockOperations.setBlock(world.getChunkStore(), ref, x(p), y(p), z(p),
            BlockType.getAssetMap().getIndex(id), block, rotation.index(), FillerBlockUtil.NO_FILLER, flags);
    }

    static String rotate(Wall wall, Carry carry) {
        long p = wall.pos;
        var world = wall.world;
        if (wall.root.spec().family() != StoreKind.Family.BARREL || !editable(carry, p) || !wall.live()) return "Cannot turn this block.";
        var direction = Direction.UP.toWorld(Blocks.rotation(world, x(p), y(p), z(p)));
        var next = switch (direction) {
            case UP -> Direction.NORTH;
            case NORTH -> Direction.EAST;
            case EAST -> Direction.SOUTH;
            case SOUTH -> Direction.WEST;
            default -> Direction.UP;
        };
        for (var rotation : RotationTuple.VALUES) {
            if (rotation.index() == Blocks.rotationFacing(next) && Blocks.reorient(world, x(p), y(p), z(p), rotation))
                return "Barrel top faces " + next + ".";
        }
        return "No room to turn.";
    }

    static String pack(Wall wall, Carry carry) {
        var store = wall.root;
        if (store.controller() || !wall.live()) return "Store unavailable.";
        if (store.partner() != null) return "Split the pair before packing.";
        if (store.links().parent() != null) return "Unlink this store before packing.";
        var hand = carry.hand();
        var tape = hand.get();
        boolean free = store.spec().family() == StoreKind.Family.TRUNK;
        if (!free && !Packed.tape(tape)) return "Hold packing tape first.";
        var before = store.revision();
        if (!editable(carry, wall.pos) || !wall.live() || before != store.revision()) return "Cannot remove this block.";
        long policy = FittingProviders.revision();
        var packed = Packed.write(store, new ItemStack(store.spec().id(), 1));
        if (packed == null) return "Cannot safely encode this store. Take some items out.";
        if (!free && !pay(hand, tape, 1)) return "Tape moved. No change.";
        boolean removed = false;
        try {
            long p = wall.pos;
            if (wall.live() && before == store.revision() && policy == FittingProviders.revision()) {
                store.busy = true;
                removed = StorageTransfer.during(wall.world, q -> q == p, () ->
                    Blocks.place(wall.world, x(p), y(p), z(p), "air", Direction.UP));
            }
        } finally {
            store.busy = false;
            if (!removed && !free) carry.recover(tape.withQuantity(1));
        }
        if (!removed) return "Store changed. Try again.";
        carry.recover(packed);
        return "Packed. Place to reopen.";
    }
}
