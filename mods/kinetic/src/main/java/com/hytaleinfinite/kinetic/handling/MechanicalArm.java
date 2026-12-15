package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.Handling.Station;
import java.util.HashMap;
import java.util.StringJoiner;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** Each reach begins and ends folded. Only crossing the midpoint can transfer a stack. */
final class MechanicalArm {
    private static final String[] STATES = {"West", "East", "North", "South", "West2", "East2", "North2", "South2"};

    private MechanicalArm() {}

    static Direction direction(Station at, int index) {
        return switch (index % 4) {
            case 0 -> Direction.of(-at.front().dz, 0, at.front().dx);
            case 1 -> Direction.of(at.front().dz, 0, -at.front().dx);
            case 2 -> at.front().opposite();
            default -> at.front();
        };
    }

    private static int reach(int index) { return index < 4 ? 1 : 2; }

    static long position(Station at, int index) {
        var d = direction(at, index);
        return BlockPos.pack(at.x() + d.dx * reach(index), at.y(), at.z() + d.dz * reach(index));
    }

    static String ports(Station at, int mask) {
        var ports = new StringJoiner(", ");
        for (int i = 0; i < STATES.length; i++) {
            if ((mask & 1 << i) != 0) {
                ports.add(direction(at, i).name() + " " + reach(i));
            }
        }
        return mask == 0 ? "None" : ports.toString();
    }

    /** Give a port exactly one role. Selecting that role again removes it. */
    static String select(Station at, long target, boolean delivery) {
        var h = at.unit();
        if (h.stage != IDLE) {
            return "Wait for the arm to fold or recover its load first";
        }
        for (int i = 0; i < STATES.length; i++) {
            if (target != position(at, i)) {
                continue;
            }
            int bit = 1 << i;
            boolean adding = ((delivery ? h.outputs : h.inputs) & bit) == 0;
            if (adding) {
                ItemPort selected = port(at, i);
                if (selected == null) {
                    return "That block has no item port on top";
                }
                if (!delivery && !selected.canExtract()) {
                    return "That port cannot supply items · Crouch + F for delivery";
                }
            }
            if (delivery) {
                h.outputs ^= bit;
                h.inputs &= ~bit;
            } else {
                h.inputs ^= bit;
                h.outputs &= ~bit;
            }
            h.lastInput = h.lastOutput = -1;
            at.save();
            return (adding ? "Added " : "Removed ") + (delivery ? "delivery" : "pickup") + " · " + ports(at, bit);
        }
        return "Mark an inventory one or two blocks straight out at arm level";
    }

    @Nullable
    private static ItemPort port(Station at, int index) {
        long p = position(at, index);
        return Handling.target(at.world(), BlockPos.x(p), at.y(), BlockPos.z(p), UP);
    }

    private static boolean clear(Station at, int index) {
        Direction d = direction(at, index);
        for (int i = 0; i <= reach(index); i++) {
            for (int dy = 1; dy <= 2; dy++) {
                if (!Blocks.isClear(Blocks.type(at.world(), at.x() + d.dx * i, at.y() + dy, at.z() + d.dz * i))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int next(HandlingUnit h, int last, int step) {
        return h.order == HandlingUnit.Order.PRIORITY ? step : (last + 1 + step) % STATES.length;
    }

    private record Destination(int index, int space) {}

    @Nullable
    private static Destination receiver(Station at, ItemStack load, int source) {
        var h = at.unit();
        long from = source == -1 ? at.pos() : position(at, source);
        long origin = Blocks.base(at.world(), BlockPos.x(from), at.y(), BlockPos.z(from));
        for (int step = 0; step < STATES.length; step++) {
            int i = next(h, h.lastOutput, step);
            if ((h.outputs & 1 << i) == 0) {
                continue;
            }
            long to = position(at, i);
            if (origin != Blocks.base(at.world(), BlockPos.x(to), at.y(), BlockPos.z(to)) && clear(at, i)) {
                var output = port(at, i);
                int space = output == null || !output.canInsert() ? 0 : output.insert(load, true);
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
        // A blocked first slot must not hide a later stack that can actually be delivered.
        // Large vaults can hold many identical stacks. Probe each distinct offer at most once.
        var checked = new HashMap<ItemStack, Boolean>();
        ItemStack sample = source.extract(h.batchSize(), stack -> {
            if (!h.accepts(stack)) {
                return false;
            }
            var offer = stack.withQuantity(Math.min(h.batchSize(), stack.getQuantity()));
            return checked.computeIfAbsent(offer, candidate -> receiver(at, candidate, index) != null);
        }, true);
        if (simulate || ItemStack.isEmpty(sample)) {
            return sample;
        }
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
        if (h.outputs == 0 || (h.inputs == 0 && h.cargo == null)) {
            h.status = "Select ports with a Routing Wand";
            return false;
        }
        if (h.cargo != null) {
            Destination to = receiver(at, h.cargo, h.lastInput);
            if (to == null) {
                h.status = "Holding cargo · No clear delivery port";
                return false;
            }
            h.port = to.index;
            h.begin(DELIVERY);
            return true;
        }
        for (int step = 0; step < STATES.length; step++) {
            int i = next(h, h.lastInput, step);
            if ((h.inputs & 1 << i) == 0) {
                continue;
            }
            if (clear(at, i) && !ItemStack.isEmpty(take(at, i, true))) {
                h.port = i;
                h.begin(PICKUP);
                return true;
            }
            if (h.order == HandlingUnit.Order.STRICT) {
                break;
            }
        }
        h.status = "Waiting for matching cargo, space and clear reach";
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

    static void tick(Station at, boolean locked) {
        var h = at.unit();
        if (!locked) {
            double rate = Math.min(256, at.rpm()) * 20.0 / 1024;
            if (rate == 0) {
                h.status = "Needs rotation from below";
            } else if (h.stage != IDLE || at.due() && choose(at)) {
                if (clear(at, h.port)) {
                    h.status = h.stage == PICKUP ? "Picking up" : "Delivering";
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
                    h.status = "Reach blocked";
                }
            }
        }
        var frames = BlockFrames.of(at.world());
        if (h.stage == IDLE) {
            frames.letGo(at.x(), at.y(), at.z());
            at.state(Blocks.DEFAULT_STATE);
        } else {
            String state = STATES[h.port];
            boolean changed = !state.equals(Blocks.state(at.world(), at.x(), at.y(), at.z()));
            at.state(state);
            float frame = (float) (h.progress * 60);
            if (changed || frame != frames.frame(at.x(), at.y(), at.z())) {
                frames.hold(at.x(), at.y(), at.z(), frame);
            }
        }
    }

    /** Same reach curve as the fingers, measured at the underside of the held stack. */
    static Vector3d position(Station at) {
        var h = at.unit();
        double t = 2 * Math.min(h.progress, 1 - h.progress);
        double s = Math.clamp((t - .2) / .8, 0, 1);
        double r = reach(h.port) * s * s * (3 - 2 * s);
        var d = direction(at, h.port);
        double lift = Math.sin(Math.PI * t);
        return new Vector3d(at.x() + .5 + d.dx * r, at.y() + 1 + .375 * lift * lift, at.z() + .5 + d.dz * r);
    }
}
