package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.Tube.Kind;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Active ends of a line. Ordinary tubes never take items from a neighbouring stockpile on their own. */
final class TubeDevices {
    private TubeDevices() {}

    static void signal(World world, int x, int y, int z, int previous, int level) {
        Tube tube = Tube.at(world, x, y, z);
        if (tube == null || tube.powered == (level != 0)) {
            return;
        }
        tube.powered = level != 0;
        tube.retry = 0;
        long pos = pack(x, y, z);
        Tubes.changed(world, pos);
        // A new receiver can be sent a steady high input on load. Use the persisted latch above.
        if (tube.kind == Kind.DROPPER && tube.powered) {
            pulse(world, pos, tube);
        }
    }

    static void load(World world, long pos, Tube tube) {
        Direction rear = tube.output(world, pos).opposite();
        long input = offset(pos, rear);
        tube.retry = 4;
        tube.blocked = false;
        if (Tube.at(world, input) != null) {
            return; // Another device has its own output cadence.
        }
        ItemPort source = TubeRoutes.port(world, input, rear.opposite());
        if (source == null || !source.canExtract()) {
            return;
        }
        long origin = TubeRoutes.base(world, input);
        // Scan past an unroutable first slot. The port calls the predicate on its full stacks.
        ItemStack item = source.outputsOnly().extract(1, stack -> {
            String route = TubeRoutes.find(world, pos, tube, rear, origin, stack.withQuantity(1));
            if (route.isEmpty()) {
                tube.blocked = true;
                return false;
            }
            tube.route = route;
            return true;
        }, false);
        if (ItemStack.isEmpty(item)) {
            tube.route = "";
            return;
        }
        tube.receive(item, origin, rear, tube.route);
        Tubes.changed(world, pos);
        LeverInteraction.sound(world, x(pos), y(pos), z(pos), "Load");
    }

    static void hopper(World world, long pos, Tube hopper) {
        if (hopper.receivedAt == SignalNetwork.of(world).stepCount()) {
            return; // This step may have already visited the hopper on the opposite run.
        }
        if (hopper.cooldown > 0) {
            hopper.cooldown--;
            Tubes.changed(world, pos);
            if (hopper.cooldown != 0) {
                return;
            }
        }
        Direction out = hopper.output(world, pos);
        boolean moved = send(world, pos, hopper.inventory(), out, false);
        hopper.blocked = !moved && !hopper.inventory().isEmpty();
        // From above whichever way it points, and then from straight behind.
        boolean filled = out != Direction.UP && fill(world, pos, hopper, Direction.UP)
            || out != Direction.DOWN && fill(world, pos, hopper, out.opposite());
        if (moved || filled) {
            hopper.cooldown = Tube.INTERVAL;
            Tubes.changed(world, pos);
            if (moved) {
                LeverInteraction.sound(world, x(pos), y(pos), z(pos), "Load");
            }
        } else {
            hopper.retry = 4;
        }
    }

    private static void pulse(World world, long pos, Tube dropper) {
        Direction out = dropper.output(world, pos);
        if (dropper.inventory().isEmpty()) {
            fill(world, pos, dropper, out.opposite());
        }
        if (dropper.inventory().isEmpty()) {
            dropper.blocked = false;
            return;
        }
        dropper.blocked = !send(world, pos, dropper.inventory(), out, true);
        if (!dropper.blocked) {
            LeverInteraction.sound(world, x(pos), y(pos), z(pos), "Drop");
        }
    }

    /** Pull one from a real port. A hopper may also catch loose stacks crossing its clear mouth. */
    private static boolean fill(World world, long pos, Tube device, Direction rear) {
        long input = offset(pos, rear);
        ContainerPort storage = ContainerPort.of(device.inventory());
        boolean above = device.kind == Kind.HOPPER && rear == Direction.UP;
        Tube other = Tube.at(world, input);
        if (other != null) {
            // An open hopper pointing down keeps its own pace. So does a tube. Leave an item that
            // arrived on this very step, or the order of the two hoppers would matter.
            return above && other.store() && other.receivedAt != SignalNetwork.of(world).stepCount()
                && (other.kind != Kind.HOPPER || other.locked() || other.output(world, input) != Direction.DOWN)
                && draw(world, pos, storage, new TubePort.Open(world, input, other));
        }
        ItemPort source = TubeRoutes.port(world, input, rear.opposite());
        if (source != null && source.canExtract() && draw(world, pos, storage, source.outputsOnly())) {
            return true;
        }
        if (above) {
            // The bottom of a dispenser gives converted containers first, then whatever it holds.
            ItemPort stock = Dispenser.port(world, x(input), y(input), z(input), null);
            if (stock != null) return draw(world, pos, storage, stock);
        }
        if (device.kind != Kind.HOPPER || !Blocks.isClear(Blocks.type(world, x(input), y(input), z(input)))) {
            return false;
        }
        Vector3d mouth = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5)
            .add(.65 * rear.dx, .65 * rear.dy, .65 * rear.dz);
        return DroppedItems.collect(world, new Vector3d(mouth).sub(.47, .47, .47),
            new Vector3d(mouth).add(.47, .47, .47), storage) > 0;
    }

    private static boolean draw(World world, long pos, ContainerPort storage, ItemPort source) {
        ItemStack item = source.extract(1, s -> storage.insert(s.withQuantity(1), true) == 1, false);
        if (ItemStack.isEmpty(item)) return false;
        if (storage.insert(item, false) == 0) {
            DroppedItems.scatter(world, x(pos), y(pos), z(pos), java.util.List.of(item));
        }
        return true;
    }

    /** A movement pulse uses the carried inventory only. The rear intake is for installed signal pulses. */
    static final class Carriage implements BlockMotion.ActiveStorage {
        @Override public ItemContainer slots(World world, int x, int y, int z) {
            var d = Tube.at(world, x, y, z);
            return d != null && d.kind == Kind.DROPPER && d.cargo == null && d.sample == null
                && d.inventory().getCapacity() == 9 ? d.inventory() : null;
        }

        @Override public int setting(World world, int x, int y, int z) {
            var d = Tube.at(world, x, y, z);
            return d == null || d.kind != Kind.DROPPER ? -1 : d.powered ? 1 : 0;
        }

        @Override public boolean validSetting(int setting) { return setting == 0 || setting == 1; }

        @Override public boolean restore(World world, int x, int y, int z, int setting) {
            var d = Tube.at(world, x, y, z);
            if (d == null || d.kind != Kind.DROPPER || !validSetting(setting)) return false;
            d.powered = setting == 1;
            return true;
        }

        @Override public Direction outlet(RotationTuple rotation) {
            return Direction.of(Blocks.rotate(rotation, 0, 1, 0));
        }

        @Override public boolean refill(int setting, ItemContainer slots, Iterable<ItemContainer> stores) {
            if (!validSetting(setting) || !slots.isEmpty()) return false;
            for (var store : stores) {
                if (store == slots) continue;
                for (short i = 0; i < store.getCapacity(); i++) {
                    if (Containers.move(store, i, slots, (short) 0, 1) == 1) return true;
                }
            }
            return false;
        }

        @Override public void pass(World world, long pos, Direction front, int setting, ItemContainer slots) {
            if (validSetting(setting) && send(world, pos, slots, front, true))
                LeverInteraction.sound(world, x(pos), y(pos), z(pos), "Drop");
        }

        @Override public void arrived(World world, long pos) {
            var d = Tube.at(world, pos);
            if (d == null || d.kind != Kind.DROPPER) return;
            d.blocked = !d.inventory().isEmpty() && !send(world, pos, d.inventory(), d.output(world, pos), true);
            Tubes.changed(world, pos);
        }
    }

    /** A blocked outlet retains the item. Only a dropper facing loaded air can create a loose stack. */
    private static boolean send(World world, long pos, ItemContainer stock, Direction out, boolean dropper) {
        if (stock.isEmpty()) {
            return false;
        }
        long destination = offset(pos, out);
        Tube next = Tube.at(world, destination);
        ItemPort target = next != null && next.store() ? new TubePort.Open(world, destination, next)
            : TubeRoutes.port(world, destination, out.opposite());
        boolean air = dropper && target == null
            && Blocks.isClear(Blocks.type(world, x(destination), y(destination), z(destination)));
        for (short slot = 0; slot < stock.getCapacity(); slot++) {
            ItemStack held = stock.getItemStack(slot);
            if (ItemStack.isEmpty(held)) {
                continue;
            }
            if (!air) {
                if (target != null && target.canInsert() && Containers.move(stock, slot, target, 1) == 1) {
                    return true;
                }
                continue;
            }
            if (!stock.removeItemStackFromSlot(slot, 1).succeeded()) {
                return false;
            }
            Vector3d mouth = new Vector3d(x(pos) + .5 + out.dx * .9, y(pos) + .5 + out.dy * .9, z(pos) + .5 + out.dz * .9);
            if (DroppedItems.spawn(world, mouth, new Vector3d(), held.withQuantity(1)) == null) {
                stock.setItemStackForSlot(slot, held, false);
                return false;
            }
            return true;
        }
        return false;
    }
}
