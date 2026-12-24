package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import org.joml.Vector3d;

/** Inventory listeners run synchronously after a successful debit and before the arm writes. */
final class PlacerPaymentTests {
    private enum Change {
        JOINT, SHOULDER, TARGET, MODE, STAMP, POWER, SOCKET, PAUSE, HEAD, REFILL, CLAIM,
        BATTERY, REMAINDER, FLOOR, OUTPUT, LATE_POLICY, PATH, MARKER
    }
    private static final String RAIL = "Kinetic_Rail";
    private static final String STONE = "Rock_Stone";
    private static final ItemStack PACKED = ItemEnergy.with(new ItemStack(Batteries.HIGH_CAPACITY), 76_321, 1_000_000);
    private final SelfTest test;
    private final World world;
    private final EnumMap<Change, Rig> rigs = new EnumMap<>(Change.class);
    private final EnumSet<Change> debited = EnumSet.noneOf(Change.class);
    private final List<Runnable> unregister = new ArrayList<>();
    private ItemStack removed;
    private boolean policy;

    PlacerPaymentTests(ConstructionCatalogueTests plot) {
        world = plot.world();
        test = plot.test();
        for (var change : Change.values()) {
            String id = switch (change) {
                case SHOULDER -> "Kinetic_Wide_Rail";
                case BATTERY -> Batteries.HIGH_CAPACITY;
                case TARGET -> STONE;
                default -> RAIL;
            };
            rigs.put(change, plot.new Rig(change.ordinal(), id, 122));
        }
    }

    void run(PretendPlayer owner, Runnable next) {
        var first = rigs.get(Change.JOINT);
        var ready = PeerWorld.prepare(world, first.px, first.py, first.pz, () -> true);
        test.when(ready::isDone, 30 * world.getTps(), () -> {
            if (!test.expect(ready.getNow(false), "load the inventory settlement fixtures")) {
                next.run();
                return;
            }
            rigs.values().forEach(r -> r.build(owner));
            test.later(6, () -> rigs.values().forEach(Rig::frame));
            test.when(() -> rigs.values().stream().allMatch(Rig::ready), 20 * world.getTps(), () -> load(owner, () -> boundary(owner, first, next)));
        });
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private BlockType block(Rig r) { return Blocks.withoutState(Blocks.type(world, r.px, r.py, r.pz)); }

    private void put(Rig r, int dx, int dy, int dz, String id) {
        test.place(r.px + dx, r.py + dy, r.pz + dz, id, Direction.UP);
    }

    private List<ItemStack> drops(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 3, r.pz - r.reach - 2),
                new Vector3d(r.px + 3, r.py + 3, r.pz + 2)).stream()
            .map(ref -> ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack()).toList();
    }

    private static ItemStack item(Change change, Rig r) {
        return change == Change.BATTERY ? PACKED : new ItemStack(r.id);
    }

    /** The payer stays awake on the near side. A sleeping target would be reloaded
     * without the paid installation context, losing the new machine's builder. */
    private void boundary(PretendPlayer owner, Rig first, Runnable next) {
        int far = (first.pz & ~31) + 32;
        var plot = new ConstructionCatalogueTests(test, world, first.px - 2, far - 2);
        var pre = plot.new Rig(0, FieldMachines.PLACER, 119);
        var post = plot.new Rig(1, FieldMachines.PLACER, 119);
        var loaded = PeerWorld.prepare(world, pre.px, pre.py, pre.pz, () -> true);
        test.when(loaded::isDone, 30 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "wake the far side of the payment boundary")) {
                next.run();
                return;
            }
            for (var rig : List.of(pre, post)) {
                for (int i = 0; i <= rig.reach; i++) put(rig, 0, 0, -i, "air");
                rig.build(owner);
            }
            test.later(6, () -> {
                pre.frame();
                post.frame();
                sleepAtContact(owner, pre, true, () -> sleepAtContact(owner, post, false,
                    () -> TreeSettlementTests.run(test, world, pre.px + 12, 119, far + 14, next)));
            });
        });
    }

    private void sleepAtContact(PretendPlayer owner, Rig r, boolean before, Runnable next) {
        var machine = r.placer();
        var section = Blocks.sectionRef(world, r.px, r.py, r.pz);
        var stock = new ItemStack(r.id);
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        var asleep = new boolean[1];
        var charges = new int[1];
        Runnable sleep = () -> {
            if (asleep[0]) return;
            asleep[0] = true;
            section.getStore().ensureAndGetComponent(section, sleeping);
        };
        var claim = MachinePermissions.register(c -> {
            if (before && c.world() == world && c.kind() == MachinePermissions.Kind.PLACE
                    && BlockPos.pack(c.x(), c.y(), c.z()) == pos(r) && machine.progressShare() >= .999f) sleep.run();
            return MachinePermissions.Decision.PASS;
        });
        machine.input().setItemStackForSlot((short) 0, stock);
        var listener = machine.input().registerChangeEvent(event -> {
            if (!machine.input().isEmpty()) return;
            charges[0]++;
            if (!before) sleep.run();
        });
        machine.setEnergy(400);
        test.when(() -> asleep[0], 4 * world.getTps(), () -> test.later(2, () -> {
            listener.unregister();
            claim.close();
            section.getStore().tryRemoveComponent(section, sleeping);
            test.expect(asleep[0] && charges[0] == (before ? 0 : 1) && block(r) == BlockType.EMPTY
                    && machine.getAmount() == 400 && Containers.stacks(machine.input()).equals(List.of(stock)) && drops(r).isEmpty(),
                "stop a sleeping installation " + (before ? "before" : "after") + " debit · "
                    + charges[0] + " debits, " + block(r).getId() + " " + machine.getAmount() + " E " + machine.status()
                    + " sleeping " + asleep[0] + " stock " + Containers.stacks(machine.input()));
            test.later(3 * world.getTps(), () -> {
                var child = FieldMachines.at(world, r.px, r.py, r.pz);
                var data = child == null ? null : FieldMachine.CODEC.encode(child, new ExtraInfo()).asDocument();
                test.expect(data != null && data.isString("Builder")
                        && owner.ref().getUuid().toString().equals(data.getString("Builder").getValue())
                        && machine.input().isEmpty() && machine.getAmount() == 0 && drops(r).isEmpty(),
                    "the resumed paid Placer has its builder after " + (before ? "early" : "late") + " sleep");
                next.run();
            });
        }));
    }

    private void load(PretendPlayer owner, Runnable next) {
        var claims = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.PLACER.equals(c.action()) || c.kind() != MachinePermissions.Kind.PLACE)
                return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(rigs.get(Change.CLAIM)) && debited.contains(Change.CLAIM)) return MachinePermissions.Decision.DENY;
            var late = rigs.get(Change.LATE_POLICY);
            if (cell == pos(late) && debited.contains(Change.LATE_POLICY) && !policy) {
                policy = true;
                put(late, 0, 0, 1, RAIL);
            }
            return MachinePermissions.Decision.PASS;
        });
        unregister.add(claims::close);
        rigs.forEach((change, r) -> {
            var machine = r.placer();
            var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            var stock = item(change, r).withQuantity(change == Change.REMAINDER ? 3 : 1);
            test.expect(port != null && port.insert(stock, false) == stock.getQuantity(), "load " + change);
            if (change == Change.REFILL || change == Change.HEAD) put(r, 0, -1, -r.reach, STONE);
            var watcher = machine.input().registerChangeEvent(event -> {
                if (!debited.add(change)) return;
                switch (change) {
                    case JOINT -> put(r, 0, 0, 1, RAIL);
                    case SHOULDER -> put(r, 1, 0, 0, STONE);
                    case TARGET -> put(r, 0, 0, 0, "Rock_Stone_Cobble");
                    case MODE -> machine.toggleBridge();
                    case STAMP -> {
                        var head = BlockModule.getBlockEntity(world, r.px, r.py, r.pz - r.reach);
                        head.getStore().putComponent(head, PlacedByInteractionComponent.getComponentType(),
                            new PlacedByInteractionComponent(owner.ref().getUuid()));
                    }
                    case POWER -> machine.setEnergy(0);
                    case SOCKET -> test.expect(Blocks.place(world, r.px + 1, r.py, r.pz - r.reach,
                        "Circuitry_Speed_Module", ModulePlacement.rotation(Direction.WEST)), "add a speed module during debit");
                    case PAUSE -> put(r, 1, 0, -r.reach, "Signals_Constant");
                    case HEAD -> put(r, 0, 0, -r.reach, "air");
                    case REFILL -> machine.input().setItemStackForSlot((short) 0, new ItemStack(STONE));
                    case BATTERY -> put(r, 0, 0, 0, r.id);
                    case REMAINDER -> {
                        removed = machine.input().getItemStack((short) 0);
                        machine.input().removeItemStackFromSlot((short) 0);
                        put(r, 0, 0, 1, RAIL);
                    }
                    case FLOOR -> put(r, 0, -1, 0, "air");
                    case PATH -> put(r, 0, 0, -2, STONE);
                    case MARKER -> put(r, 0, 0, -2, "Circuitry_Area_Marker");
                    default -> { }
                }
            });
            unregister.add(watcher::unregister);
            machine.setEnergy(400);
        });
        test.when(() -> debited.size() == rigs.size(), 3 * world.getTps(), () -> test.later(4, () -> settle(next)));
    }

    private void settle(Runnable next) {
        unregister.forEach(Runnable::run);
        test.expect(debited.size() == rigs.size() && policy, "recheck claims even when an inventory listener changes the claim");
        for (var entry : rigs.entrySet()) {
            var change = entry.getKey();
            var r = entry.getValue();
            var machine = r.placer();
            var stock = item(change, r);
            var loose = drops(r);
            if (change == Change.HEAD) {
                test.expect(machine == null && block(r) == BlockType.EMPTY && loose.equals(List.of(stock)),
                    "refund one item at a removed head and never write its target · " + loose);
                continue;
            }
            if (change == Change.OUTPUT) {
                test.expect(block(r).getId().equals(r.id) && machine.getAmount() == 0 && machine.input().isEmpty() && loose.isEmpty(),
                    "unchanged debit installs exactly one rail");
                continue;
            }
            boolean intact = switch (change) {
                case BATTERY -> Batteries.at(world, r.px, r.py, r.pz) != null
                    && Batteries.at(world, r.px, r.py, r.pz).getAmount() == 0;
                case TARGET -> "Rock_Stone_Cobble".equals(block(r).getId());
                default -> block(r) == BlockType.EMPTY;
            };
            var input = Containers.stacks(machine.input());
            test.expect(debited.contains(change) && intact && machine.getAmount() == (change == Change.POWER ? 0 : 400)
                    && input.equals(List.of(change == Change.REFILL ? new ItemStack(STONE) : stock))
                    && loose.equals(change == Change.REFILL ? List.of(stock) : List.of()),
                "refund only the paid item after " + change + " got " + block(r).getId() + " " + machine.getAmount()
                    + " E, inlet " + input + " loose " + loose);
            machine.setEnergy(0);
        }
        test.expect(new ItemStack(RAIL, 2).equals(removed), "the separate withdrawal keeps precisely the other two rails");
        var paid = rigs.get(Change.OUTPUT);
        var output = paid.breaker().output();
        var taken = new ArrayList<ItemStack>();
        var listener = output.registerChangeEvent(event -> {
            if (!taken.isEmpty() || output.isEmpty()) return;
            taken.add(output.getItemStack((short) 0));
            output.setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"));
        });
        var retry = List.of(Change.JOINT, Change.SHOULDER, Change.MODE, Change.STAMP, Change.POWER,
            Change.PAUSE, Change.CLAIM, Change.BATTERY, Change.REMAINDER, Change.FLOOR,
            Change.LATE_POLICY, Change.PATH, Change.MARKER);
        for (var change : retry) {
            var r = rigs.get(change);
            switch (change) {
                case JOINT, REMAINDER, LATE_POLICY -> put(r, 0, 0, 1, "air");
                case SHOULDER -> put(r, 1, 0, 0, "air");
                case PAUSE -> put(r, 1, 0, -r.reach, "air");
                case BATTERY -> put(r, 0, 0, 0, "air");
                case FLOOR -> put(r, 0, -1, 0, STONE);
                case PATH, MARKER -> put(r, 0, 0, -2, "air");
                default -> { }
            }
            r.placer().setEnergy(400);
        }
        paid.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            listener.unregister();
            for (var change : retry) {
                var r = rigs.get(change);
                test.expect(r.id.equals(block(r).getId()) && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                        && drops(r).isEmpty() && (change != Change.BATTERY
                            || Batteries.at(world, r.px, r.py, r.pz).getAmount() == ItemEnergy.get(PACKED)),
                    "one paid retry after " + change + " got " + block(r).getId() + " " + r.placer().status());
            }
            test.expect(block(paid) == BlockType.EMPTY && paid.breaker().getAmount() == 0 && drops(paid).isEmpty()
                    && taken.equals(List.of(new ItemStack(RAIL))) && Containers.stacks(output).equals(List.of(new ItemStack("Ingredient_Stick"))),
                "a listener which took the recovered item gets no second refund");
            recover(next);
        });
    }

    /** A tray listener may change inventory, recharge, stop the head or reuse the cut cell.
     * Replacing the head synchronously at the world write must never feed a detached tray. */
    private void recover(Runnable next) {
        var reused = rigs.get(Change.JOINT);
        var paid = reused.breaker();
        var newStock = new ItemStack("Ingredient_Stick");
        var taken = new ArrayList<ItemStack>();
        long[] seen = {-1, -1, -1, -1, -1};
        var pickup = paid.output().registerChangeEvent(e -> {
            if (!taken.isEmpty() || paid.output().isEmpty()) return;
            seen[0] = paid.getAmount();
            paid.setEnergy(0);
            taken.add(paid.output().getItemStack((short) 0));
            paid.output().setItemStackForSlot((short) 0, newStock);
            put(reused, 0, 0, 0, "Rock_Stone_Cobble");
        });

        var reload = rigs.get(Change.POWER);
        var recharged = reload.breaker();
        var charge = recharged.output().registerChangeEvent(e -> {
            if (seen[1] >= 0 || recharged.output().isEmpty()) return;
            seen[1] = recharged.getAmount();
            recharged.setEnergy(0);
            recharged.insert(77, false);
            recharged.toggleCrops();
        });

        var battery = rigs.get(Change.BATTERY);
        var old = battery.breaker();
        var moved = new java.util.concurrent.atomic.AtomicReference<Runnable>(() -> {
            seen[2] = old.getAmount();
            put(battery, 0, 5, -1, "air");
            put(battery, 0, 5, -1, FieldMachines.BREAKER);
        });
        var target = pos(battery);
        var instance = new java.lang.ref.WeakReference<>(world);
        Blocks.onReplaced((w, cell) -> {
            if (cell != target || moved.get() == null || w != instance.get()) return;
            var change = moved.getAndSet(null);
            if (change != null) change.run();
        });
        var bed = rigs.get(Change.PAUSE);
        put(bed, 0, 0, 0, "air");
        put(bed, 0, -1, 0, "Soil_Grass");
        put(bed, 0, 0, -1, FieldMachines.FERTILIZER);
        test.later(6, () -> bed.frame(bed.px, bed.py, bed.pz - 1));
        var fertilizer = FieldMachines.at(world, bed.px, bed.py, bed.pz - 1);
        var bag = new ItemStack("Tool_Fertilizer").withDurability(3);
        fertilizer.toggleFaces();
        fertilizer.input().setItemStackForSlot((short) 0, bag);
        fertilizer.inlet().insert("Water", FieldMachine.DOSE, false);
        var topUp = fertilizer.input().registerChangeEvent(e -> {
            if (seen[3] >= 0) return;
            seen[3] = fertilizer.getAmount();
            seen[4] = fertilizer.inlet().extract("Water", FieldMachine.DOSE, false);
            fertilizer.inlet().insert("MineralSlurry", FieldMachine.DOSE, false);
            fertilizer.setEnergy(77);
        });
        fertilizer.setEnergy(2640);
        paid.setEnergy(5240);
        recharged.setEnergy(5240);
        old.setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            moved.set(null);
            pickup.unregister();
            charge.unregister();
            topUp.unregister();
            test.expect(seen[3] == 0 && seen[4] == 0 && fertilizer.getAmount() == 77
                    && fertilizer.inlet().amount() == FieldMachine.DOSE && "MineralSlurry".equals(fertilizer.inlet().fluid())
                    && "Plant_Grass_Lush_Tall".equals(block(bed).getId()) && bag.withDurability(2).equals(fertilizer.input().getItemStack((short) 0)),
                "pay the pulse before bag wear releases a fresh delivery · " + seen[3] + " then "
                    + fertilizer.getAmount() + " E, drained " + seen[4] + " mB, " + fertilizer.inlet().amount()
                    + " mB left, " + block(bed).getId());
            test.expect(seen[0] == 0 && paid.getAmount() == 0 && taken.equals(List.of(new ItemStack(RAIL)))
                    && Containers.stacks(paid.output()).equals(List.of(newStock))
                    && "Rock_Stone_Cobble".equals(block(reused).getId()) && drops(reused).isEmpty(),
                "pay for the cut before the tray is harvested and its cell reused · " + seen[0] + " then " + paid.getAmount() + " E");
            test.expect(seen[1] == 0 && recharged.getAmount() == 77 && recharged.crops()
                    && Containers.stacks(recharged.output()).equals(List.of(new ItemStack(RAIL)))
                    && block(reload) == BlockType.EMPTY && drops(reload).isEmpty(),
                "a reconfigured Breaker keeps the new deposit out of the previous bill · " + seen[1] + " then "
                    + recharged.getAmount() + " E");
            var fresh = battery.breaker();
            var loose = drops(battery);
            test.expect(seen[2] == 0 && old.getAmount() == 0 && old.output().isEmpty() && fresh != null && fresh != old
                    && fresh.getAmount() == 0 && fresh.output().isEmpty() && block(battery) == BlockType.EMPTY
                    && loose.equals(List.of(PACKED)),
                "reserve the bill and release one charged item at its original site if the Breaker was replaced · "
                    + seen[2] + " then " + old.getAmount() + " E, stale tray " + Containers.stacks(old.output()) + " loose " + loose);
            next.run();
        });
    }
}
