package com.hytaleinfinite.stowage;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Spectating;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Exchanges whole containers and source blocks. A partial world bucket is never created or charged. */
final class PackPumps {
    private static final int BUCKET = 1000;
    private static final List<Offset> RANGE = offsets();
    private static final System.Logger LOG = System.getLogger(PackPumps.class.getName());

    private record Offset(int dx, int dy, int dz) {
        int distance() { return dx*dx + dy*dy + dz*dz; }
    }

    private static List<Offset> offsets() {
        var result = new ArrayList<Offset>();
        for (int y=-4; y<=4; y++) for (int x=-4; x<=4; x++) for (int z=-4; z<=4; z++) {
            var at = new Offset(x,y,z);
            if (at.distance() <= 16) result.add(at);
        }
        result.sort(Comparator.comparingInt(Offset::distance));
        return List.copyOf(result);
    }

    // Opposite pumps must not endlessly refill the empty container just returned to the same hand.
    private final WorldCache<Map<UUID,ItemStack>> returned = new WorldCache<>();

    void tick(World world, BlockTracker tracker) {
        boolean hand = world.getTick()%3 == 0, area = world.getTick()%20 == 0;
        if (!hand && !area) return;
        var past = returned.computeIfAbsent(world, ignored -> new HashMap<>());
        var people = new ArrayList<Carry>();
        var present = new java.util.HashSet<UUID>();
        for (var player : world.getPlayerRefs()) {
            var carry = Carry.of(world,player);
            if (carry == null) continue;
            var ref = player.getReference();
            var store = ref.getStore();
            if (store.getComponent(ref,DeathComponent.getComponentType()) != null
                    || store.getComponent(ref,Spectating.getComponentType()) != null) continue;
            people.add(carry);
            present.add(player.getUuid());
            if (past.get(player.getUuid()) != carry.hand().get()) past.remove(player.getUuid());
            long pos = position(carry);
            for (var root : carry.packs()) {
                if (possible(root)) root.visit(slot -> run(world, pos, carry, null, slot, people, past, hand, area));
            }
        }
        past.keySet().retainAll(present);
        for (long pos : tracker.positions(world)) {
            var placed = BlockEntities.get(PlacedPack.type,world,x(pos),y(pos),z(pos));
            if (placed == null || !possible(placed.slot())) continue;
            placed.slot().visit(slot -> run(world,pos,null,placed,slot,people,past,hand,area));
        }
    }

    private static long position(Carry player) {
        var p = player.at();
        return pack((int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z));
    }

    private static boolean possible(Slot slot) {
        return Pack.hasModule(slot.get(), k -> k == Fitting.PUMP || k == Fitting.NEST);
    }

    private record Host(World world, long pos, Carry player, PlacedPack placed, Slot slot, ItemStack shell, long policy) {
        UUID actor() { return player == null ? null : player.player().getUuid(); }
        boolean current() {
            if (placed == null) {
                if (!Wall.permitted(world,pos,null,actor())) return false;
                var live = Carry.of(world,player.player());
                if (live == null || !live.owns(slot) || position(live) != pos) return false;
            } else if (!placed.live(world,pos,null,null)) return false;
            return slot.operational() && slot.get() == shell && FittingProviders.revision() == policy;
        }
        boolean pay(ItemStack changed) {
            if (changed == null || slot.get() != shell || FittingProviders.revision() != policy) return false;
            if (placed != null && slot == placed.slot()) return placed.updateLevels(shell, changed);
            if (!slot.replace(shell,changed)) return false;
            if (placed != null) BlockEntities.markChanged(world,x(pos),y(pos),z(pos));
            else player.changed(slot,shell,changed);
            return true;
        }
    }

    private static void run(World world, long pos, Carry carry, PlacedPack placed, Slot slot, List<Carry> people,
                            Map<UUID,ItemStack> past, boolean hand, boolean area) {
        var shell = slot.get();
        if (!Pack.hasService(shell,true)) return;
        var host = new Host(world,pos,carry,placed,slot,shell,FittingProviders.revision());
        var bag = Pack.read(shell);
        var unit = PackUnit.of(bag,Fitting.TANK);
        if (unit == null) return;
        var rule = Fitting.PUMP.active(bag.sockets());
        if (rule == null) return;
        if (hand && rule.pipe.hand != 0) {
            if (carry != null) {
                if (exchange(host,bag,unit,rule,carry,past)) return;
            } else for (var nearby : people) {
                if (aims(nearby,pos) && exchange(host,bag,unit,rule,nearby,past)) return;
            }
        }
        if (!area || rule.pipe.area == 0 || slot.get() != shell) return;
        if (rule.pipe.area == 1) {
            if (!unit.input() || unit.capacity()-unit.stored < BUCKET
                    || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return;
            int radius = rule.pipe.radius;
            for (var off : RANGE) {
                if (off.distance() > radius*radius) break;
                int height = y(pos)+off.dy;
                if (height <= ChunkUtil.MIN_Y || height >= ChunkUtil.HEIGHT) continue;
                long cell = offset(pos,off.dx,off.dy,off.dz);
                var fluid = Fluids.fluid(world,x(cell),height,z(cell));
                if (!WorldLiquids.source(fluid) || !WorldLiquids.permeable(Blocks.type(world,x(cell),height,z(cell)))) continue;
                var id = WorldLiquids.liquid(fluid);
                if (unit.stored != 0 && !id.equals(unit.liquid) || !rule.pipe.fluid(rule,null,id)) continue;
                if (source(host,bag,unit,cell,id,fluid.getId(),Fluids.level(world,x(cell),height,z(cell)))) return;
            }
        } else {
            if (!unit.output() || unit.stored < BUCKET || !WorldLiquids.hasSource(unit.liquid)
                    || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return;
            for (var face : Direction.ALL) {
                if (face == Direction.UP || y(pos)+face.dy < 1 || !unit.allows(face)
                        || !rule.pipe.fluid(rule,face,unit.liquid)) continue;
                long cell = offset(pos,face);
                if (source(host,bag,unit,cell,unit.liquid,null,0)) return;
            }
        }
    }

    private static boolean aims(Carry carry, long pos) {
        if (carry.at().distanceSquared(x(pos)+.5,y(pos)+.5,z(pos)+.5)>9) return false;
        var ref = carry.player().getReference();
        if (ref == null || !ref.isValid()) return false;
        var movement = ref.getStore().getComponent(ref,MovementStatesComponent.getComponentType());
        if (movement == null || movement.getMovementStates()==null || !movement.getMovementStates().crouching) return false;
        var aim = TargetUtil.getTargetBlock(ref,4,ref.getStore());
        return aim != null && aim.x == x(pos) && aim.y == y(pos) && aim.z == z(pos)
            && Wall.permitted(carry.world(),pos,null,carry.player().getUuid());
    }

    private static boolean exchange(Host owner, Pack bag, PackUnit unit, FittingRule rule, Carry carry,
                                    Map<UUID,ItemStack> past) {
        var hand = carry.hand();
        var item = hand.get();
        var id = carry.player().getUuid();
        if (item == null || past.get(id)==item || !Cargo.allowed(item) || hand.equals(owner.slot.root())) return false;
        boolean into = rule.pipe.hand==1;
        if (into ? !unit.input() : !unit.output() || unit.stored==0) return false;
        var single = item.withQuantity(1);
        var move = into ? LiquidMeasure.drain(single) : LiquidMeasure.fill(single,unit.liquid);
        if (move == null || move.amount()<=0 || !rule.pipe.fluid(rule,null,move.liquid())
                || !Cargo.allowed(move.result()) || move.result().getQuantity()!=1
                || !bag.input(single) || !bag.output(move.result())
                || !owner.slot.accepts(single) || !owner.slot.releases(move.result())
                || unit.stored!=0 && !unit.liquid.equals(move.liquid())
                || move.amount() > (into ? unit.capacity()-unit.stored : unit.stored)) return false;
        if (item.getQuantity()>1 && carry.receiver().insert(move.result(),true)!=1) return false;
        var changed = adjust(owner,bag,unit,move.liquid(),into ? move.amount() : -move.amount());
        if (changed == null || !owner.current() || !stillHolding(carry,hand) || hand.get()!=item
                || !hand.container().removeItemStackFromSlot(hand.index(),item,1,true,true).succeeded()) return true;
        boolean paid = (owner.placed==null || aims(carry,owner.pos)) && owner.current()
            && stillHolding(carry,hand) && owner.pay(changed);
        var result = paid ? move.result() : single;
        if (!ItemStack.isEmpty(hand.get()) || !hand.container().addItemStackToSlot(hand.index(),result,true,true).succeeded())
            carry.recover(result);
        if (paid && result.equals(hand.get())) past.put(id,hand.get());
        return true;
    }

    private static boolean stillHolding(Carry carry, Slot hand) {
        var current = Carry.of(carry.world(),carry.player());
        return current != null && hand.equals(current.hand());
    }

    private static ItemStack adjust(Host host, Pack bag, PackUnit unit, String id, int delta) {
        unit.stored += delta;
        unit.liquid = unit.stored == 0 ? "" : id;
        return unit.save(bag) ? bag.write(host.shell) : null;
    }

    /** Return true as soon as a candidate has touched our detached copy, even when the payment was refused. */
    private static boolean source(Host owner, Pack bag, PackUnit unit, long cell, String id, String old, int level) {
        boolean into = old != null;
        var world = owner.world;
        var next = into ? null : WorldLiquids.sourceId(id);
        int x=x(cell), y=y(cell), z=z(cell);
        var block = Blocks.type(world,x,y,z);
        if (block == null || !into && (!BlockType.EMPTY_KEY.equals(block.getId()) || Fluids.fluid(world,x,y,z)!=null)
                || !Fluids.writeReady(world,x,y,z,next) || !Wall.permitted(world,cell,null,owner.actor())) return false;
        var kind = into ? MachinePermissions.Kind.BREAK : MachinePermissions.Kind.PLACE;
        for (var side : Direction.ALL) {
            var request = new MachinePermissions.Contact(world,owner.actor(),x,y,z,side,kind,"Stowage_Pump",
                block,owner.shell,id);
            if (MachinePermissions.check(request)==MachinePermissions.Decision.DENY) return false;
        }
        var changed = adjust(owner,bag,unit,id,into ? BUCKET : -BUCKET);
        if (changed == null || !owner.current() || Blocks.type(world,x,y,z)!=block) return true;
        var live = Fluids.fluid(world,x,y,z);
        if (into ? live==null || !old.equals(live.getId()) || Fluids.level(world,x,y,z)!=level : live!=null) return true;
        boolean renewable = into && Fluids.renewableWater(world,x,y,z);
        if (!renewable && !Fluids.set(world,x,y,z,next,into ? 0 : 1)) return true;
        if (!owner.pay(changed) && !renewable) {
            boolean restored = into ? Fluids.set(world,x,y,z,old,level) : Fluids.drain(world,x,y,z);
            if (!restored) LOG.log(System.Logger.Level.ERROR,"Stowage Pump could not restore " + id + " at " + cell);
        }
        return true;
    }
}
