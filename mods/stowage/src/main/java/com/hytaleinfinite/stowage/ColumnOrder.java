package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One immutable offer on a world thread. No material or world mutation until the player confirms. */
final class ColumnOrder {
    private record Cell(long pos, Cistern source, long revision, BlockType type, RotationTuple turn) {
        boolean current(World world) {
            return Cistern.at(world, pos) == source && revision == source.revision()
                && type == Blocks.type(world, x(pos), y(pos), z(pos)) && turn.equals(Blocks.rotation(world, x(pos), y(pos), z(pos)));
        }
    }
    private record Cost(Slot slot, ItemStack item, int count) {
        boolean pay() {
            return slot.get() == item && slot.container().removeItemStackFromSlot(slot.index(), item, count, true, true).succeeded();
        }
    }

    private final World world;
    private final UUID actor;
    private final long anchor;
    private final Slot hand;
    private final ItemStack held;
    private final List<Cost> costs = new ArrayList<>();
    private final List<Cell> cells = new ArrayList<>();
    private final Cistern.Body body;
    private final BlockType support;
    private final ColumnCase load;
    private final ItemStack parcel;
    private boolean spent;
    String error = "";

    private ColumnOrder(Carry carry, long anchor, Cistern.Body body) {
        world = carry.world();
        actor = carry.player().getUuid();
        this.anchor = anchor;
        this.body = body;
        hand = carry.hand();
        held = hand.get();
        support = Blocks.type(world, x(anchor), y(anchor), z(anchor));
        if (body == null) {
            parcel = held;
            load = ColumnCase.read(parcel);
            if (load == null) error = "Unreadable Column Case.";
            else if (!free()) error = "Check the base, claims and all spaces above it.";
            costs.add(new Cost(hand, held, 1));
        } else {
            int size = body.members().size();
            var saved = new Cistern[size];
            var turns = new int[size];
            for (int i = 0; i < size; i++) {
                var c = body.members().get(i);
                long p = c.position();
                var type = Blocks.type(world, x(p), y(p), z(p));
                var rotation = Blocks.rotation(world, x(p), y(p), z(p));
                if (c.links().parent() != null) { error = "Unlink every section before packing."; break; }
                if (type == null || rotation == null || !c.intact() || Blocks.withoutState(type) == null
                        || !c.id().equals(Blocks.withoutState(type).getId()) || !c.finish().equals(Blocks.finish(world, x(p), y(p), z(p)))) {
                    error = "Check the loaded sections and their finishes.";
                    break;
                }
                saved[i] = c.clone();
                turns[i] = rotation.index();
                cells.add(new Cell(p, c, c.revision(), type, rotation));
            }
            parcel = error.isEmpty() ? ColumnCase.seal(saved, turns) : null;
            load = ColumnCase.read(parcel);
            if (error.isEmpty() && load == null) error = "Cannot seal this stack. Split it first.";
            if (error.isEmpty() && !sources()) error = "Load both ends and check every section.";
            if (error.isEmpty() && !tape(size,carry)) error = "Hold tape and carry " + size + " matching seals.";
        }
    }

    static ColumnOrder pack(Carry carry, long pos, Cistern.Body body) { return new ColumnOrder(carry, pos, body); }
    static ColumnOrder place(Carry carry, long pos) { return new ColumnOrder(carry, pos, null); }

    String summary() {
        if (load == null) return error;
        var first = load.section(0);
        long amount = 0;
        for (int i = 0; i < load.size(); i++) amount += load.volume(i);
        boolean tier = true, volume = true;
        if (body != null) for (var part : body.members()) {
            tier &= !part.links().hidden(8);
            volume &= !part.links().hidden(1);
        }
        String title = tier ? first.id().substring(8).replace('_',' ') : first.spec().drawer() ? "Drawer" : "Cistern";
        return load.size() + " × " + title + (volume ? "    /    " + amount + " mB" : "");
    }

    String preview() {
        return error.isEmpty() ? summary() + "    /    Confirm with " + cells.size() + " tape." : error;
    }

    private boolean tape(int left, Carry carry) {
        if (!Packed.tape(held) || !Cargo.same(held, new ItemStack(held.getItemId()))) return false;
        int n = Math.min(left,held.getQuantity());
        costs.add(new Cost(hand,held,n));
        left -= n;
        for (var bag : List.of(hand.container(), carry.pockets())) {
            for (short i = 0; i < bag.getCapacity() && left > 0; i++) {
                var slot = new Slot(bag,i);
                var item = slot.get();
                if (slot.equals(hand) || !Cargo.same(item, held)) continue;
                n = Math.min(item.getQuantity(),left);
                costs.add(new Cost(slot,item,n));
                left -= n;
            }
        }
        return left == 0;
    }

    private boolean loaded(long p) {
        return Blocks.sectionRef(world,x(p),y(p),z(p)) != null && !StorageTransfer.moving(world,p)
            && !BlockMotion.partOfLoad(world,p);
    }

    private boolean sources() {
        if (cells.isEmpty() || !body.permitted(actor,null) || cells.size() != body.members().size()) return false;
        if (!cells.getFirst().source.spec().drawer() && (!loaded(offset(cells.getFirst().pos, Direction.DOWN))
                || !loaded(offset(cells.getLast().pos, Direction.UP)))) return false;
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed()) return false;
        for (var cell : cells) {
            if (cell.source.busy || !cell.current(world) || !loaded(cell.pos) || !rules.isBlockBreakingAllowed(cell.type)
                    || !policy(cell.pos,cell.type,false,"")) return false;
        }
        return true;
    }

    private boolean policy(long pos, BlockType type, boolean place, String target) {
        if (!MachinePermissions.registered()) return true;
        for (var side : Direction.ALL) {
            var contact = new MachinePermissions.Contact(world,actor,x(pos),y(pos),z(pos),side,
                place ? MachinePermissions.Kind.PLACE : MachinePermissions.Kind.BREAK,
                place ? held.getItemId() : type.getId(), type, held, target);
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
        }
        return true;
    }

    private long at(int index) { return offset(anchor, 0, index + 1, 0); }

    private boolean vacant(int i) {
        long p = at(i);
        return y(p) == y(anchor) + i + 1 && loaded(p) && Blocks.type(world,x(p),y(p),z(p)) == BlockType.EMPTY
            && Fluids.fluid(world,x(p),y(p),z(p)) == null && !BlockMotion.occupied(world,p)
            && Blocks.base(world,x(p),y(p),z(p)) == p && BlockModule.getBlockEntity(world,x(p),y(p),z(p)) == null
            && Wall.permitted(world,p,null,actor) && policy(p,BlockType.EMPTY,true,load.section(i).id());
    }

    private boolean free() {
        if (support == null || Blocks.isClear(support) || Blocks.reservedPart(support)
                || !loaded(anchor) || support != Blocks.type(world,x(anchor),y(anchor),z(anchor))
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || !Wall.permitted(world,anchor,null,actor)) return false;
        for (int i = 0; i < load.size(); i++) if (!vacant(i)) return false;
        return true;
    }

    private boolean consent(Carry carry) {
        var ref = carry.player().getReference();
        if (ref == null || !ref.isValid()) return false;
        if (body != null) {
            for (var cell : cells) if (!Workshop.editable(carry,cell.pos)) return false;
        } else {
            for (int i = 0; i < load.size(); i++) {
                var proposed = new ItemStack(load.section(i).id());
                var p = at(i);
                var target = new Vector3i(x(p),y(p),z(p));
                var event = new PlaceBlockEvent(world.getChunkStore(), proposed, new Vector3i(target), load.turn(i));
                ref.getStore().invoke(ref,event);
                if (event.isCancelled() || event.getChunkGrid() != world.getChunkStore() || !event.isConsumeItem()
                        || !target.equals(event.getTargetBlock()) || !load.turn(i).equals(event.getRotation())
                        || !proposed.equals(event.getItemInHand())) return false;
            }
        }
        return true;
    }

    private boolean current(Carry carry, boolean paid) {
        if (carry == null || !actor.equals(carry.player().getUuid()) || world != carry.world() || !world.isInThread()) return false;
        var now = Carry.of(world,carry.player());
        return now != null && now.at().distanceSquared(x(anchor)+.5,y(anchor)+.5,z(anchor)+.5) <= 36
            && hand.equals(now.hand()) && (paid || hand.get() == held) && (body == null ? free() : sources());
    }

    boolean commit(Carry carry) {
        if (spent || !error.isEmpty()) return false;
        spent = true;
        error = "Check permissions, contents and space. Nothing spent.";
        if (!current(carry,false) || !consent(carry) || !current(carry,false)) return false;
        int paid = 0;
        boolean done = false;
        try {
            for (var cost : costs) {
                if (!cost.pay()) return false;
                paid++;
            }
            if (!current(carry,true)) return false;
            done = body == null ? erect() : lift(carry);
            return done;
        } finally {
            if (!done) for (int i = paid - 1; i >= 0; i--) {
                var cost = costs.get(i);
                var refund = cost.item.withQuantity(cost.count);
                if (!cost.slot.container().addItemStackToSlot(cost.slot.index(),refund,true,false).succeeded()) carry.recover(refund);
            }
        }
    }

    private boolean lift(Carry carry) {
        var removed = new ArrayList<Integer>();
        boolean done = false;
        cells.forEach(c -> c.source.busy = true);
        try {
            for (int i = cells.size() - 1; i >= 0; i--) {
                var cell = cells.get(i);
                long p = cell.pos;
                // Replacements can notify other systems between two removals.
                if (!cell.current(world) || !loaded(p) || !Wall.permitted(world,p,null,actor)
                        || !policy(p,cell.type,false,"") || !StorageTransfer.during(world, q -> q == p,
                            () -> Blocks.place(world,x(p),y(p),z(p),"air",Direction.UP))) return false;
                removed.add(i);
            }
            done = true;
        } finally {
            if (!done) {
                for (int i : removed.reversed()) {
                    long p = cells.get(i).pos;
                    var saved = load.section(i);
                    if (Blocks.type(world,x(p),y(p),z(p)) == BlockType.EMPTY && placeShell(p,i)) {
                        var restored = Cistern.at(world,p);
                        if (restored != null && saved.id().equals(restored.id())) {
                            restored.restore(saved);
                            Linking.dirty(world,p);
                            Blocks.setFinish(world,x(p),y(p),z(p),saved.finish());
                            continue;
                        }
                    }
                    for (var item : saved.drops()) carry.recover(item);
                }
            }
            cells.forEach(c -> c.source.busy = false);
        }
        carry.recover(parcel);
        return true;
    }

    private boolean placeShell(long p, int i) {
        return StorageTransfer.during(world, q -> q == p,
            () -> Blocks.place(world,x(p),y(p),z(p),load.section(i).id(),load.turn(i)));
    }

    /** First install only empty, locked-out shells. Publish the liquids after all shapes are accepted. */
    private boolean erect() {
        var made = new ArrayList<Cistern>();
        boolean done = false;
        try {
            for (int i = 0; i < load.size(); i++) {
                var saved = load.section(i);
                var p = at(i);
                var block = BlockType.getAssetMap().getAsset(saved.id());
                if (block == null || !vacant(i) || !PlacementSupport.valid(world,p,block,load.turn(i)) || !placeShell(p,i)) return false;
                var tank = Cistern.at(world,p);
                made.add(tank);
                if (tank == null || !saved.id().equals(tank.id()) || !tank.intact() || tank.volume() != 0) return false;
                tank.busy = true;
                if (!saved.finish().isEmpty() && !Blocks.setFinish(world,x(p),y(p),z(p),saved.finish())) return false;
            }
            for (int i = 0; i < made.size(); i++) {
                long p = at(i);
                if (Cistern.at(world,p) != made.get(i) || !load.turn(i).equals(Blocks.rotation(world,x(p),y(p),z(p)))
                        || !load.section(i).finish().equals(Blocks.finish(world,x(p),y(p),z(p)))) return false;
            }
            for (int i = 0; i < made.size(); i++) {
                made.get(i).restore(load.section(i));
                Linking.dirty(world,at(i));
            }
            done = true;
            return true;
        } finally {
            for (int i = made.size() - 1; i >= 0; i--) {
                long p = at(i);
                var tank = made.get(i);
                if (!done && Cistern.at(world,p) == tank && (tank != null
                        || Blocks.type(world,x(p),y(p),z(p)) == BlockType.getAssetMap().getAsset(load.section(i).id()))) {
                    StorageTransfer.during(world,q -> q == p, () -> Blocks.place(world,x(p),y(p),z(p),"air",Direction.UP));
                }
                if (tank != null) tank.busy = false;
            }
        }
    }
}
