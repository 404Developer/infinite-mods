package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.companion.SkyCocoon;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.CompostBin;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A charged portable battery can travel exactly once. Try replacing it during placement and charging it during Dig. */
final class ConstructionPowerTests {
    private static final String ID = Batteries.HIGH_CAPACITY;
    private static final long CHARGE = 763_501, CAPACITY = 1_000_000;
    private static volatile ConstructionPowerTests watching;
    private final SelfTest test;
    private final World world;
    private final Rig rig;
    private final BatteryObserverTests observers;
    private final ItemStack stock = packed(CHARGE);
    private final AtomicBoolean replaced = new AtomicBoolean();

    ConstructionPowerTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        rig = survey.new Rig(144, ID);
        observers = new BatteryObserverTests(survey);
    }

    private static ItemStack packed(long amount) {
        return ItemEnergy.with(new ItemStack(ID), amount, CAPACITY);
    }

    static void interrupt(World world, PlaceBlockEvent event) {
        var check = watching;
        if (check == null || check.world != world || !check.stock.equals(event.getItemInHand())) return;
        var r = check.rig;
        var pos = event.getTargetBlock();
        if (pos != null && pos.equals(r.px, r.py, r.pz) && check.replaced.compareAndSet(false, true)) {
            check.test.place(r.px, r.py, r.pz, ID, Direction.UP);
        }
    }

    private boolean retained() {
        return stock.equals(rig.placer().input().getItemStack((short) 0)) && rig.placer().getAmount() == 400;
    }

    private boolean empty() { return Blocks.type(world, rig.px, rig.py, rig.pz) == BlockType.EMPTY; }

    void run(PretendPlayer visitor, Runnable done) {
        Runnable next = () -> observers.run(visitor, done);
        rig.build(visitor);
        test.later(6, rig::frame);
        test.when(rig::ready, 8 * world.getTps(), () -> {
            int x = rig.px, y = rig.py, z = rig.pz;
            test.place(x, y - 1, z, "air", Direction.UP);
            test.expect(!rig.placer().takes(stock.withQuantity(2)) && !rig.placer().takes(packed(Long.MAX_VALUE)),
                "a doubled or oversized portable charge cannot enter the Placer");
            var port = ItemLookup.find(world, x, y, z - rig.reach, Direction.UP);
            if (!test.expect(port != null && port.insert(stock, false) == 1, "one charged portable battery enters the Placer")) {
                next.run();
                return;
            }
            rig.placer().setEnergy(400);
            test.later(2 * world.getTps(), () -> {
                test.expect(retained() && empty(), "a missing support preserves the portable charge and the Placer budget");
                var policy = MachinePermissions.register(contact -> contact.world() == world && contact.x() == x
                        && contact.y() == y && contact.z() == z && contact.kind() == MachinePermissions.Kind.PLACE
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                test.place(x, y - 1, z, "Rock_Stone", Direction.UP);
                test.later(2 * world.getTps(), () -> {
                    policy.close();
                    test.expect(retained() && empty(), "denied placement does not move the stored charge into the world");
                    watching = this;
                });
            });
            test.later(6 * world.getTps(), () -> {
                watching = null;
                var other = Batteries.at(world, x, y, z);
                test.expect(replaced.get() && retained() && other != null && other.getAmount() == 0,
                    "a replacement after native approval gets none of the packed energy even ten ticks later");
                if (other != null) test.place(x, y, z, "air", Direction.UP);
            });
            test.later(9 * world.getTps(), () -> extract(next));
        });
    }

    private void extract(Runnable next) {
        int x = rig.px, y = rig.py, z = rig.pz;
        var battery = Batteries.at(world, x, y, z);
        if (!test.expect(battery != null && battery.getAmount() == CHARGE && rig.placer().input().isEmpty()
                && rig.placer().getAmount() == 0, "one 400 E stroke restores exactly 763,501 E")) {
            next.run();
            return;
        }
        var bin = rig.breaker().output();
        for (short i = 0; i < bin.getCapacity(); i++) bin.setItemStackForSlot(i, new ItemStack("Rock_Stone"), false);
        rig.breaker().setEnergy(5240);
        test.later(3 * world.getTps(), () -> {
            test.expect(battery.getAmount() == CHARGE && rig.breaker().getAmount() == 5240,
                "a full tray preserves the portable battery and all Dig energy");
            var guard = BreakGuard.observe(world, new Vector3i(x, y, z), () -> battery.setEnergy(battery.getAmount() + 1));
            bin.clear();
            test.later(4 * world.getTps(), () -> {
                guard.close();
                long current = battery.getAmount();
                test.expect(current > CHARGE && Batteries.at(world, x, y, z) == battery && bin.isEmpty()
                        && rig.breaker().getAmount() == 5240,
                    "charging the target inside the native break hook invalidates the old recovery quote");
                test.later(4 * world.getTps(), () -> {
                    var loose = DroppedItems.within(world, new Vector3d(x - 1, y - 1, z - 1), new Vector3d(x + 2, y + 2, z + 2));
                    test.expect(empty() && rig.breaker().getAmount() == 0 && Containers.stacks(bin).equals(List.of(packed(current)))
                            && loose.isEmpty(), "Dig returns the exact new portable charge once with no loose copy");
                    if (empty()) cocoon(next);
                    else next.run();
                });
            });
        });
    }

    private void cocoon(Runnable next) {
        int x = rig.px, y = rig.py, z = rig.pz;
        rig.breaker().output().clear();
        var visitor = rig.operator;
        var ref = visitor.ref().getReference();
        var start = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        visitor.stand(x - 1.5, y, z + .5);
        var input = ItemLookup.find(world, x, y, z - rig.reach, Direction.UP);
        test.expect(input != null && input.insert(new ItemStack(SkyCocoon.ID), false) == 1,
            "offer one fresh Sky Cocoon to a nearby builder's Placer");
        rig.placer().setEnergy(400);
        test.later(2 * world.getTps(), () -> {
            var shell = SkyCocoon.at(world, x, y, z);
            test.expect(shell != null && shell.seconds() == 0 && rig.placer().getAmount() == 0
                    && !SkyCocoon.CODEC.encode(shell, new ExtraInfo()).asDocument().isString("Keeper"),
                "an automated Sky Cocoon stays unclaimed until Use even beside the builder");
            test.expect(SkyCocoon.tend(world, visitor.ref(), x, y, z), "the builder claims the installed shell");
            visitor.stand(start.x, start.y, start.z);
            rig.breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> {
                test.expect(shell != null && shell == SkyCocoon.at(world, x, y, z)
                        && rig.breaker().output().isEmpty() && rig.breaker().getAmount() == 5240,
                    "Dig cannot reset a claimed shell, even with zero incubation and the same builder");
                rig.breaker().setEnergy(0);
                test.place(x, y, z, "air", Direction.UP);
                compost(next);
            });
        });
    }

    private void compost(Runnable next) {
        int x = rig.px, y = rig.py, z = rig.pz;
        rig.breaker().output().clear();
        test.place(x, y, z, CompostBin.ID, Direction.UP);
        var feed = ItemLookup.find(world, x, y, z, Direction.UP);
        test.expect(feed != null && feed.insert(new ItemStack("Circuitry_Biomass"), false) == 1,
            "start a compost layer in the shaft");
        rig.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            var bin = CompostBin.at(world, x, y, z);
            test.expect(bin != null && !bin.empty() && rig.breaker().output().isEmpty() && rig.breaker().getAmount() == 5240,
                "Dig leaves an unfinished compost layer and all its energy intact");
            next.run();
        });
    }
}
