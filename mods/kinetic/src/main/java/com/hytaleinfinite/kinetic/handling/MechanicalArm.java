package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.builtin.audio.components.MusicEmitterBlock;
import com.hypixel.hytale.builtin.audio.components.MusicPlayerBlock;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import java.util.BitSet;
import java.util.HashMap;
import java.util.StringJoiner;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** Each reach begins and ends folded. Only crossing the midpoint can transfer a stack. */
final class MechanicalArm {
    private MechanicalArm() {}

    static String ports(Station at, BitSet ports) {
        if (ports.isEmpty()) return "None";
        var names = new StringJoiner(", ");
        int count = 0;
        for (int i = ports.nextSetBit(0); i >= 0; i = ports.nextSetBit(i + 1)) {
            if (count++ == 4) {
                names.add("+" + (ports.cardinality() - 4) + " more");
                break;
            }
            names.add(ArmReach.label(at, i));
        }
        return names.toString();
    }

    /** Each target can be a source or a destination. Selecting its current role removes it. */
    static String select(Station at, long target, boolean delivery) {
        var h = at.unit();
        if (h.stage != IDLE) return "Wait for the arm to fold or recover its load first";
        int index = ArmReach.index(at, target);
        if (index < 0) return "Mark storage less than five blocks from the arm in any direction";
        var ports = delivery ? h.outputs : h.inputs;
        boolean adding = !ports.get(index);
        if (adding) {
            ItemPort selected = port(at, index);
            if (selected == null) return "That block has no reachable item port";
            if (!delivery && selected instanceof Belts.Grasp) h.watchingBelt = true;
            if (!delivery && !selected.canExtract()) return "That port cannot supply items · Crouch + F for delivery";
        }
        (delivery ? h.inputs : h.outputs).clear(index);
        ports.set(index, adding);
        h.lastInput = h.lastOutput = -1;
        at.save();
        return (adding ? "Added " : "Removed ") + (delivery ? "delivery" : "pickup") + " · " + ArmReach.label(at, index);
    }

    @Nullable
    private static ItemPort port(Station at, int index) {
        long p = ArmReach.position(at, index);
        int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
        return target(at.world(), x, y, z, at.pos(), at.vertical() < 0);
    }

    @Nullable
    static ItemPort target(World world, int x, int y, int z, long owner, boolean hanging) {
        if (Blocks.sectionRef(world, x, y, z) == null) return null;
        var belt = Belts.grasp(world, x, y, z, owner);
        if (belt != null) return belt;
        var selected = Handling.target(world, x, y, z, hanging ? DOWN : UP);
        if (selected == null && hanging) selected = Handling.target(world, x, y, z, UP);
        return selected;
    }

    /** Covered depots and machines under a tool remain addressable. Never force a target section to load. */
    private static boolean loaded(Station at, int index) {
        long p = ArmReach.position(at, index);
        return Blocks.sectionRef(at.world(), BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) != null;
    }

    private static int next(BitSet ports, int last) {
        int next = ports.nextSetBit(last + 1);
        return next >= 0 ? next : ports.nextSetBit(0);
    }

    private record Destination(int index, int space) {}

    @Nullable
    private static Destination receiver(Station at, ItemStack load, int source) {
        var h = at.unit();
        long from = source == -1 ? at.pos() : ArmReach.position(at, source);
        long origin = Blocks.base(at.world(), BlockPos.x(from), BlockPos.y(from), BlockPos.z(from));
        if (source >= 0) {
            var input = port(at, source);
            if (input != null) origin = input.storageBase(origin);
        }
        int i = next(h.outputs, h.order == HandlingUnit.Order.PRIORITY ? -1 : h.lastOutput);
        for (int left = h.outputs.cardinality(); left > 0; left--, i = next(h.outputs, i)) {
            long to = ArmReach.position(at, i);
            if (origin != Blocks.base(at.world(), BlockPos.x(to), BlockPos.y(to), BlockPos.z(to)) && loaded(at, i)) {
                var output = port(at, i);
                int space = output == null || output.storageBase(to) == origin || !output.canInsert()
                    ? 0 : output.insert(load, true);
                if (space > 0) {
                    return new Destination(i, space);
                }
            }
            if (h.order == HandlingUnit.Order.STRICT) {
                break;
            }
        }
        return null;
    }

    /** Recheck both ends on arrival. Another player or arm may have changed either one. */
    @Nullable
    private static ItemStack take(Station at, int index, boolean simulate) {
        ItemPort source = port(at, index);
        if (source == null || !source.canExtract()) {
            return null;
        }
        var h = at.unit();
        if (h.filter() == null) source = source.outputsOnly();
        // A blocked first slot must not hide a later stack that can actually be delivered.
        // Large vaults can hold many identical stacks. Probe each distinct offer at most once.
        if (source instanceof Belts.Grasp) h.watchingBelt = true;
        var checked = new HashMap<ItemStack, Boolean>();
        ItemStack sample = source.extract(h.batchSize(), stack -> {
            if (!h.accepts(stack)) {
                return false;
            }
            var offer = stack.withQuantity(Math.min(h.batchSize(), stack.getQuantity()));
            return checked.computeIfAbsent(offer, candidate -> receiver(at, candidate, index) != null);
        }, true);
        if (ItemStack.isEmpty(sample)) return null;
        if (source instanceof Belts.Grasp belt && !belt.hold(sample)) return null;
        if (simulate) return sample;
        Destination to = receiver(at, sample, index);
        if (to == null) {
            return null;
        }
        int amount = Math.min(to.space, sample.getQuantity());
        ItemStack one = sample.withQuantity(1);
        return source.extract(amount, stack -> stack.withQuantity(1).equals(one), false);
    }

    private static boolean choose(Station at) {
        var h = at.unit();
        if (h.outputs.isEmpty() || (h.inputs.isEmpty() && h.cargo == null)) {
            h.status = "Select ports with a Routing Wand";
            return false;
        }
        if (h.cargo != null) {
            Destination to = receiver(at, h.cargo, h.lastInput);
            if (to == null) {
                h.status = "Holding cargo · No available delivery port";
                return false;
            }
            h.port = to.index;
            h.begin(DELIVERY);
            return true;
        }
        h.watchingBelt = false;
        int i = next(h.inputs, h.order == HandlingUnit.Order.PRIORITY ? -1 : h.lastInput);
        for (int left = h.inputs.cardinality(); left > 0; left--, i = next(h.inputs, i)) {
            if (loaded(at, i) && !ItemStack.isEmpty(take(at, i, true))) {
                h.port = i;
                h.begin(PICKUP);
                return true;
            }
            if (h.order == HandlingUnit.Order.STRICT) {
                break;
            }
        }
        h.status = "Waiting for matching cargo and space";
        return false;
    }

    private static void touch(Station at) {
        var h = at.unit();
        if (h.stage == PICKUP && h.cargo == null) {
            var picked = take(at, h.port, false);
            if (!ItemStack.isEmpty(picked)) {
                h.cargo = picked;
                h.lastInput = h.port;
                at.sound("SFX_Kinetic_Arm");
            }
        } else if (h.stage == DELIVERY && h.cargo != null) {
            var output = port(at, h.port);
            if (output != null && output.canInsert()) {
                int put = output.insert(h.cargo, false);
                if (put > 0) {
                    h.give(put);
                    h.lastOutput = h.port;
                }
            }
        }
    }

    /** Listen only to loaded player blocks on the delivery route, never a nearby ambient track. */
    private static boolean music(Station at) {
        var route = at.unit().outputs;
        World world = at.world();
        for (int i = route.nextSetBit(0); i >= 0; i = route.nextSetBit(i + 1)) {
            long p = ArmReach.position(at, i);
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            if (Blocks.sectionRef(world, x, y, z) == null) continue;
            if (BlockModule.getComponent(MusicPlayerBlock.getComponentType(), world, x, y, z) != null
                && BlockModule.getComponent(MusicEmitterBlock.getComponentType(), world, x, y, z) != null) return true;
        }
        return false;
    }

    static void tick(Station at, boolean locked) {
        var h = at.unit();
        if (!locked) {
            double rate = Math.min(256, at.rpm()) * 20.0 / 1024;
            if (rate == 0) {
                h.status = "Drive the base shaft or mesh a cog beside it";
            } else if (h.stage != IDLE || (h.watchingBelt || at.due()) && choose(at)) {
                if (loaded(at, h.port)) {
                    h.status = h.stage == PICKUP ? "Picking up" : "Delivering";
                    if (h.stage == PICKUP && h.progress < .5 && h.watchingBelt
                            && port(at, h.port) instanceof Belts.Grasp belt) belt.renew();
                    double before = h.progress;
                    h.progress += rate / at.world().getTps();
                    if (before < .5 && h.progress >= .5) {
                        h.progress = .5;
                        touch(at);
                    } else if (h.progress >= 1) {
                        h.begin(IDLE);
                        h.status = "Folded";
                    }
                    at.save();
                } else {
                    h.status = "Waiting for target section";
                }
            }
        }
        var frames = BlockFrames.of(at.world());
        if (h.stage == IDLE) {
            frames.letGo(at.x(), at.y(), at.z());
            if (locked || h.cargo != null || at.rpm() == 0 || h.outputs.isEmpty()) h.dancing = false;
            else if (at.due()) h.dancing = music(at);
            if (h.dancing) {
                h.status = "Dancing";
                at.state(h.goggles ? "GogglesDance" : "Dance");
            } else {
                at.state(h.goggles ? "Goggles" : Blocks.DEFAULT_STATE);
            }
        } else {
            h.dancing = false;
            String state = (h.goggles ? "Goggles" : "") + ArmReach.state(h.port);
            boolean changed = !state.equals(Blocks.state(at.world(), at.x(), at.y(), at.z()));
            at.state(state);
            float frame = ArmReach.frame(h.port, h.progress);
            if (changed || frame != frames.frame(at.x(), at.y(), at.z())) {
                frames.hold(at.x(), at.y(), at.z(), frame);
            }
        }
    }

    /** Same reach curve as the fingers, measured at the underside of the held stack. */
    static Vector3d position(Station at) {
        var h = at.unit();
        return ArmReach.load(at, h.port, h.progress);
    }
}
