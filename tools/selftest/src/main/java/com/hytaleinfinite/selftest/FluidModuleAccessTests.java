package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A direct tank, a cached pipe, a filter and a hand control all cross the same extender. */
record FluidModuleAccessTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FLUID = "Circuitry_Fluid_Module";
    private static final String FILTER = "Circuitry_Item_Filter";

    private void put(int dx, String id) { test.place(x - dx, y, z, id, UP); }
    private FluidPort find(int dx) { return FluidLookup.find(world, x - dx, y, z, dx == 3 ? EAST : WEST); }
    private PoweredMachine host() { return PoweredMachines.at(world, x, y, z); }
    private int water() { return host().feed(world, x, y, z).inlet().amount(); }
    private boolean reverse() { return InventoryModule.wrench(world, x - 2, y, z) != null; }

    void run(PretendPlayer player, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var look = new Rotation3f(head.getRotation());
        var old = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        player.stand(x - 4.5, y, z + 2);
        put(0, PoweredMachine.CENTRIFUGE);
        test.later(6, () -> {
            for (var part : Assemblies.of(world).missing(x, y, z)) {
                long pos = part.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.part(), UP);
            }
            test.when(() -> Assemblies.isReady(world, x, y, z), 240, () -> {
                test.expect(Blocks.place(world, x - 1, y, z, "Circuitry_Extender_Module", ModulePlacement.rotation(EAST)),
                    "extend a working Centrifuge toward the fluid coupling");
                test.later(8, () -> mount(player, FLUID, () -> intake(player, () -> {
                    for (int dx = 4; dx >= 1; dx--) put(dx, "air");
                    for (long pos : Assemblies.parts(world, BlockPos.pack(x, y, z))) {
                        test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "air", UP);
                    }
                    put(0, "air");
                    player.stand(old.x, old.y, old.z);
                    head.setRotation(look);
                    done.run();
                })));
            });
        });
    }

    private void mount(PretendPlayer player, String id, Runnable next) {
        test.expect(player.place(new ItemStack(id), new Vector3i(x - 2, y, z), ModulePlacement.rotation(EAST)),
            "the player pays for a mounted " + id + " on the extender");
        test.later(10, next);
    }

    private MachinePermissions.Registration protect(PretendPlayer player, String action, int distance, AtomicInteger seen) {
        var owner = player.ref().getUuid();
        return MachinePermissions.register(c -> {
            if (c.world() != world || c.kind() != MachinePermissions.Kind.USE || !action.equals(c.action())
                    || c.y() != y || c.z() != z || c.x() != x - distance) return MachinePermissions.Decision.PASS;
            if (owner.equals(c.builder())) seen.incrementAndGet();
            return MachinePermissions.Decision.DENY;
        });
    }

    private void intake(PretendPlayer player, Runnable done) {
        var saved = find(2);
        var body = FluidLookup.findAll(world, x, y, z, SOUTH).stream().filter(FluidPort::canInsert).findFirst().orElse(null);
        if (!test.expect(saved != null && body != null && saved.insert("Water", 1, true) == 1,
                "an admitted extender connects the pump and body inlet")) {
            done.run();
            return;
        }
        for (int distance = 0; distance <= 2; distance++) {
            var seen = new AtomicInteger();
            try (var veto = protect(player, FLUID, distance, seen)) {
                test.expect(saved.insert("Water", 1, true) == 0 && body.insert("Water", 1, false) == 0
                        && find(2) == null && !reverse() && seen.get() > 0 && water() == 0,
                    "fluid permissions close saved and new ports at route cell " + distance);
            }
        }
        put(3, FluidTank.BLOCK);
        test.later(6, () -> {
            var tank = find(3);
            test.expect(tank != null && tank.insert("Water", 250, false) == 250, "fill only the external tank");
            var seen = new AtomicInteger();
            var support = protect(player, FLUID, 1, seen);
            test.later(6, () -> {
                support.close();
                test.expect(seen.getAndSet(0) > 0 && tank.amount() == 250 && water() == 0,
                    "an extender claim prevents automatic fluid intake");
                var external = protect(player, FLUID, 3, seen);
                test.later(6, () -> {
                    external.close();
                    test.expect(seen.get() > 0 && tank.amount() == 250 && water() == 0,
                        "a tank claim prevents automatic fluid intake");
                    test.later(6, () -> discharge(player, done, tank, saved));
                });
            });
        });
    }

    private void discharge(PretendPlayer player, Runnable done, FluidPort tank, FluidPort old) {
        test.expect(tank.amount() == 0 && water() == 250 && reverse(), "the released pump conserves its full 250 mB intake");
        host().setEnergy(640);
        test.expect(host().port(UP).insert(new ItemStack("Circuitry_Biomass"), false) == 1,
            "pay for one protected Biofuel batch");
        var seen = new AtomicInteger();
        var external = protect(player, FLUID, 3, seen);
        test.later(world.getTps() + 12, () -> {
            external.close();
            var outlet = find(2);
            test.expect(seen.getAndSet(0) > 0 && tank.amount() == 0 && outlet != null
                    && outlet.extract("Biofuel", 100, true) == 100 && water() == 0,
                "a tank claim prevents automatic fluid discharge");
            var denied = protect(player, FLUID, 1, seen);
            test.later(6, () -> {
                test.expect(outlet != null && outlet.extract("Biofuel", 100, false) == 0 && seen.get() > 0 && tank.amount() == 0,
                    "an extender claim prevents cached and automatic discharge");
                denied.close();
                test.later(6, () -> {
                    test.expect(tank.amount() == 100 && tank.extract("Biofuel", 100, false) == 100
                            && outlet != null && outlet.amount() == 0, "release exactly one paid batch");
                    test.expect(reverse(), "return the pump to intake");
                    put(3, "air");
                    test.later(6, () -> {
                        test.expect(old.insert("Water", 1, true) == 0 && find(2).insert("Water", 1, true) == 1,
                            "two reversals never revive an old fluid handle");
                        test.expect(reverse(), "expose the outlet to a direct pipe control");
                        direct(player, true, () -> filtered(player, done));
                    });
                });
            });
        });
    }

    private void filtered(PretendPlayer player, Runnable done) {
        put(2, "air");
        test.later(5, () -> mount(player, InventoryModule.ID, () -> {
            var mount = MachineModule.at(world, x - 2, y, z);
            test.expect(mount.route(world, x - 2, y, z, host().inputSlots(), false), "select the first product slot");
            var sample = new ItemStack("Circuitry_Biomass", 2);
            host().output().setItemStackForSlot((short) 0, sample);
            test.expect(player.place(new ItemStack(FILTER), new Vector3i(x - 3, y, z), ModulePlacement.rotation(WEST)),
                "fit a paid filter to the inventory socket");
            test.later(8, () -> {
                test.expect(ItemFilter.at(world, x - 3, y, z).remember(sample), "request a matching product through the filter");
                var port = ItemLookup.find(world, x - 3, y, z, WEST);
                var filter = ItemFilter.at(world, x - 3, y, z);
                var user = player.ref().getUuid();
                boolean[] entered = {false}, exposed = {false};
                try (var inspect = MachinePermissions.register(c -> {
                    if (!entered[0] && c.world() == world && c.x() == x - 3 && c.y() == y && c.z() == z
                            && FILTER.equals(c.action())) {
                        entered[0] = true;
                        var fresh = ItemLookup.find(world, x - 3, y, z, WEST);
                        exposed[0] = port.canExtract() || fresh != null && fresh.canExtract()
                            || filter.canEdit(world, x - 3, y, z, user);
                    }
                    return MachinePermissions.Decision.PASS;
                })) {
                    test.expect(port != null && port.canExtract() && entered[0] && !exposed[0],
                        "a policy inspecting its own filter cannot use it before approval");
                }
                var seen = new AtomicInteger();
                try (var veto = protect(player, FILTER, 1, seen)) {
                    test.expect(port != null && port.extract(1, s -> true, false) == null && seen.get() > 0
                            && sample.equals(host().output().getItemStack((short) 0)),
                        "an extender claim specific to the filter blocks its withdrawal");
                }
                test.expect(port != null && sample.withQuantity(1).equals(port.extract(1, s -> true, false)),
                    "the allowed filter withdraws only one product");
                direct(player, false, done);
            });
        }));
    }

    private void direct(PretendPlayer player, boolean liquid, Runnable next) {
        int dx = liquid ? 3 : 4;
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        var held = bar.getInventory().getItemStack(slot);
        bar.getInventory().setItemStackForSlot(slot, null, false);
        double eye = BlockHit.eye(store, ref).y - store.getComponent(ref, TransformComponent.getComponentType()).getPosition().y;
        store.getComponent(ref, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(.001, 0, -1));
        player.stand(x - dx + .84, y + .5 - eye, z + 3.5);
        String id = liquid ? "Circuitry_Fluid_Pipe" : "Circuitry_Item_Pipe";
        put(dx, id);
        var click = new BareControlTests(test, world, player, bar, slot, new Vector3i(x - dx, y, z));
        int delay = Math.max(8, world.getTps() / 2 + 3);
        test.later(delay, () -> {
            var seen = new AtomicInteger();
            var claim = protect(player, "CircuitryDirectControl", 1, seen);
            test.expect(click.use(), "Use reaches a routed " + id);
            test.later(delay, () -> {
                claim.close();
                test.expect(!pulls(liquid) && seen.get() > 0, "a protected extender blocks bare Use of " + id);
                Runnable allowed = () -> {
                    test.expect(click.use(), "retry the routed " + id);
                    test.later(delay, () -> {
                        test.expect(pulls(liquid), "a permitted extender allows bare Use of " + id);
                        bar.getInventory().setItemStackForSlot(slot, held, false);
                        put(dx, "air");
                        next.run();
                    });
                };
                if (liquid) allowed.run();
                else changeSlot(click, delay, allowed);
            });
        });
    }

    private void changeSlot(BareControlTests click, int delay, Runnable done) {
        boolean[] changed = {false};
        var policy = MachinePermissions.register(c -> {
            if (!changed[0] && c.world() == world && c.x() == x && c.y() == y && c.z() == z
                    && "CircuitryDirectControl".equals(c.action())) {
                var module = MachineModule.at(world, x - 2, y, z);
                changed[0] = module.route(world, x - 2, y, z, 0, false)
                    && module.route(world, x - 2, y, z, host().inputSlots(), false);
            }
            return MachinePermissions.Decision.PASS;
        });
        test.expect(click.use(), "Use reaches the previous output before a route edit");
        test.later(delay, () -> {
            policy.close();
            test.expect(changed[0] && !pulls(false), "reselecting the same output cancels an earlier pipe edit");
            done.run();
        });
    }

    private boolean pulls(boolean liquid) {
        return liquid ? FluidPipe.at(world, x - 3, y, z).pulls(EAST) : ItemPipe.at(world, x - 4, y, z).pulls(EAST);
    }
}
