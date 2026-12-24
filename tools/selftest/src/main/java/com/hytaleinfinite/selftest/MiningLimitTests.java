package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PressurePlate;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.QuarryWork.Action;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;
import org.joml.Vector3i;

/** Real TPS changes with live receivers, sheltered targets, players, a powered drill and a late claim callback. */
record MiningLimitTests(SelfTest test, World world, int x, int y, int z) {
    private static final int HUNT = 2, DRILL = 7, SEND = 12, STOP = 17, CUBE = 22;
    private static final List<Integer> RIGS = List.of(HUNT, DRILL, SEND, STOP, CUBE);
    private static final String NODE = "Circuitry_Resource_Node_BlueCrystal";
    private static final String TARGET = "Deco_Target";
    private static final String STONE = "Rock_Stone";
    private static final List<String> SCREENS = List.of("Plant_Grass_Lush", "Plant_Crop_Mushroom_Cap_Red", "Plant_Vine",
        PressurePlate.IDS.getFirst(), "Signals_Pressure_Plate", STONE, TARGET);
    private static final int[] MIXED = {20, 30, 60, 30, 60, 20, 20};
    private static final int PULSE_RESERVE = 17 * 1024; // Initial charge plus four at each of four one-second intervals.

    private MiningMachine machine(int dx) { return MiningMachines.at(world, x + dx, y, z); }
    private void put(int dx, int dy, int dz, String block) { test.place(x + dx, y + dy, z + dz, block, Direction.UP); }
    private BlockType block(int dx, int dy, int dz) { return Blocks.type(world, x + dx, y + dy, z + dz); }

    void run(PretendPlayer owner, PretendPlayer witness, Runnable next) {
        int original = world.getTps();
        world.setTps(60);
        for (int dx : RIGS) put(dx, 0, 0, dx == DRILL ? MiningMachines.DRILL : MiningMachines.LASER);
        for (int dx : List.of(STOP, CUBE)) {
            put(dx, -1, 4, "Rock_Bedrock");
            put(dx, 0, 4, TARGET);
        }
        put(STOP, 0, 6, STONE);
        put(HUNT, -1, 4, "Soil_Dirt");
        put(HUNT - 1, 0, 4, STONE);
        put(HUNT + 1, 0, 4, STONE);
        put(DRILL, -3, -1, NODE);
        put(SEND, 0, 4, "Kinetic_Clear_Glass");
        put(SEND, 0, 7, "Circuitry_High_Capacity_Battery");
        test.later(6, () -> {
            for (int dx : RIGS) for (var part : Assemblies.of(world).missing(x + dx, y, z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        });
        test.later(14, () -> test.when(() -> RIGS.stream().allMatch(dx -> Assemblies.isReady(world, x + dx, y, z)),
            600, () -> {
                test.expect(Blocks.place(world, x + HUNT, y, z - 1, "Circuitry_Hunter_Module",
                    ModulePlacement.rotation(Direction.SOUTH)), "mount the Hunter");
                test.expect(Blocks.place(world, x + CUBE, y, z - 1, "Circuitry_Quarry_Module",
                    ModulePlacement.rotation(Direction.SOUTH)), "mount a survey lens");
                test.later(15, () -> drill(owner, witness, () -> transfer(owner, () -> repeat(owner, () -> hunt(owner, witness, () -> {
                    world.setTps(original);
                    next.run();
                })))));
            }));
    }

    private String survey(PretendPlayer player) {
        var page = MiningPage.drill(player.ref(), world, new Vector3i(x + DRILL, y, z - 1));
        if (page == null) return "";
        var snapshot = InstrumentSnapshot.read(page);
        var ref = player.ref().getReference();
        page.onDismiss(ref, ref.getStore());
        return snapshot.labels().getOrDefault("#Mode", "");
    }

    private void survey(PretendPlayer owner, PretendPlayer witness) {
        var m = machine(DRILL);
        owner.stand(x + DRILL + .5, y, z + 2);
        witness.surveyOutline = null;
        owner.surveyOutline = null;
        put(DRILL - 1, -1, 0, NODE);
        put(DRILL - 1, -2, 0, NODE); // covered by the top node
        put(DRILL + 1, -1, 0, STONE);
        put(DRILL + 1, -2, 0, NODE); // covered by a different solid
        put(DRILL - 1, -4, -2, NODE);
        put(DRILL + 1, -2, -2, "Circuitry_Seam_Iron");
        put(DRILL + 2, -2, -2, "Circuitry_Seam_Iron");
        put(DRILL + 1, -2, -3, "Circuitry_Seam_Iron");
        var blocked = new AtomicBoolean();
        try (var policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x + DRILL + 2 && c.y() == y - 2 && c.z() == z - 2
                    && c.kind() == MachinePermissions.Kind.USE && owner.ref().getUuid().equals(c.builder())) {
                blocked.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        })) {
            String mode = survey(owner);
            test.expect(blocked.get() && "Partial · 2 exposed".equals(mode),
                "a survey uses the viewer and withholds the seam when its supporting ore is denied · " + mode);
        }
        var veto = new DrillOwnerTests(test, world, x + DRILL, y - 3, z - 1, owner.ref().getUuid());
        test.expect(veto.vetoDuring(() -> test.expect("Partial · 2 exposed".equals(survey(owner)),
            "a native Use veto withholds just the third-deep node in the opening survey")),
            "the actual viewer consults the protected source once");
        m.output().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Crystal_Red", 1));
        String mode = survey(owner);
        test.expect("3 × 3 · 3 exposed".equals(mode) && m.getAmount() == 0 && m.progressShare() == 0
                && "None".equals(m.target()) && m.output().getItemStack((short) 0).equals(new ItemStack("Ingredient_Crystal_Red")),
            "F on an unpowered fitted frame surveys exposed nodes and the adjoining seam despite a blocked tray · " + mode);
        m.output().clear();
        var changed = new AtomicBoolean();
        try (var policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x + DRILL + 2 && c.y() == y - 2 && c.z() == z - 2
                    && c.kind() == MachinePermissions.Kind.USE && changed.compareAndSet(false, true)) {
                put(DRILL, -1, -1, STONE);
            }
            return MachinePermissions.Decision.PASS;
        })) {
            mode = survey(owner);
            test.expect(changed.get() && "Partial · 2 exposed".equals(mode) && STONE.equals(block(DRILL, -1, -1).getId()),
                "a late claim changing another bore never reports the stale opening · " + mode);
        }
        for (int[] p : new int[][]{{-1,-1,0}, {-1,-2,0}, {1,-1,0}, {1,-2,0}, {-1,-4,-2},
                {1,-2,-2}, {2,-2,-2}, {1,-2,-3}}) put(DRILL + p[0], p[1], p[2], "air");
        mode = survey(owner);
        test.expect("3 × 3 · No source".equals(mode), "a covered third-deep node cannot appear in an empty bore · " + mode);
        put(DRILL, -1, -1, "air");
        test.later(8, () -> test.expect(owner.surveyOutline != null && witness.surveyOutline == null,
            "only the viewer receives the exposed-source wireframes"));
    }

    /** The capacity is less than a complete extraction. A retry must not re-bill nineteen paid steps. */
    private void drill(PretendPlayer owner, PretendPlayer witness, Runnable next) {
        survey(owner, witness);
        var m = machine(DRILL);
        test.expect(m.inputLimit() == 20_000 && m.insert(20_001, true) == 20_000
                && m.insert(20_001, false) == 20_000 && m.insert(1, false) == 0,
            "20,000 E Deep Drill input and buffer limit on the first tick");
        test.later(1, () -> {
            test.expect(m.getAmount() == 544 && m.progressShare() == .95f && m.output().isEmpty(),
                "60 TPS leaves nineteen complete paid steps and 544 E · " + m.status() + " " + m.getAmount());
            var closed = new AtomicBoolean();
            var policy = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x + DRILL && c.y() == y - 3 && c.z() == z - 1
                        && c.action().equals(MiningMachines.DRILL) && c.kind() == MachinePermissions.Kind.USE
                        && closed.compareAndSet(false, true)) put(DRILL, -1, -1, STONE);
                return MachinePermissions.Decision.PASS;
            });
            world.setTps(20);
            test.expect(m.insert(480, false) == 480, "the last 480 E are available after one tick");
            test.later(1, () -> {
                policy.close();
                test.expect(closed.get() && m.status() == Status.PROTECTED && m.getAmount() == 1024
                        && m.progressShare() == .95f && m.output().isEmpty(),
                    "closing the live bore during permission retains the final step and all progress");
                put(DRILL, -1, -1, "air");
                world.setTps(30);
                test.when(() -> !m.output().isEmpty(), 30, () -> {
                    test.expect(Containers.stacks(m.output()).equals(List.of(new ItemStack("Ingredient_Crystal_Blue")))
                            && m.getAmount() == 0 && m.progressShare() == 0 && NODE.equals(block(DRILL, -3, -1).getId()),
                        "reopening the third-deep bore buys one unchanged node extraction for exactly 20,480 E");
                    m.output().clear();
                    put(DRILL, -3, -1, "air");
                    put(DRILL, -4, -1, NODE);
                    m.setEnergy(1024);
                    test.later(10, () -> {
                        test.expect(m.status() == Status.NO_NODE && m.getAmount() == 1024 && m.progressShare() == 0,
                            "a fourth-deep node never spends E");
                        replacingDrill(owner);
                        next.run();
                    });
                });
            });
        });
    }

    private void replacingDrill(PretendPlayer owner) {
        owner.stand(x + DRILL + .5, y, z + 2);
        put(DRILL, -3, -1, NODE);
        var original = machine(DRILL);
        original.setEnergy(0);
        var page = MiningPage.drill(owner.ref(), world, new Vector3i(x + DRILL, y, z));
        if (!test.expect(page != null, "open a drill before its installation changes")) return;
        var swapped = new AtomicBoolean();
        try (var policy = MachinePermissions.register(c -> {
            if (c.world() == world && c.x() == x + DRILL && c.y() == y - 3 && c.z() == z - 1
                    && c.kind() == MachinePermissions.Kind.USE && swapped.compareAndSet(false, true)) {
                var block = BlockModule.getBlockEntity(world, x + DRILL, y, z);
                @SuppressWarnings("unchecked")
                var type = (ComponentType<ChunkStore, MiningMachine>) ChunkStore.REGISTRY.getData().getComponentType(MiningMachine.ID);
                block.getStore().putComponent(block, type, original.clone());
            }
            return MachinePermissions.Decision.PASS;
        })) {
            var snapshot = InstrumentSnapshot.read(page);
            test.expect(swapped.get() && machine(DRILL) != original && snapshot.labels().isEmpty()
                    && !snapshot.controls().contains("#Output1"),
                "a replacement controller cannot inherit the opening survey, live display or tray access");
        } finally {
            var ref = owner.ref().getReference();
            page.onDismiss(ref, ref.getStore());
        }
    }

    private void act(int dx, PretendPlayer owner, Action action) {
        owner.stand(x + dx + .5, y, z - 1.5);
        test.expect(QuarryWork.configure(world, x + dx, y, z, owner.ref(), action), action + " at " + dx);
    }

    private void transfer(PretendPlayer owner, Runnable next) {
        world.setTps(60);
        var m = machine(SEND);
        var store = EnergyLookup.find(world, x + SEND, y, z + 7, null);
        m.setEnergy(7 * 1024 + 19);
        act(SEND, owner, Action.START);
        test.when(() -> store.getAmount() > 0, 60, () -> transferTick(owner, store::getAmount, 0, next));
    }

    private void transferTick(PretendPlayer owner, LongSupplier held, int tick, Runnable next) {
        long sent = Math.min((1 + tick) * 1024, 7 * 1024 + 19);
        test.expect(held.getAsLong() == sent && machine(SEND).getAmount() == 7 * 1024 + 19 - sent,
            "optical transfer through glass at " + world.getTps() + " TPS · " + sent + " E cumulative, got " + held.getAsLong());
        if (tick == MIXED.length) {
            act(SEND, owner, Action.STOP);
            transferUpgrade(owner, held, false, () -> transferUpgrade(owner, held, true, next));
        } else {
            world.setTps(MIXED[tick]);
            test.later(1, () -> transferTick(owner, held, tick + 1, next));
        }
    }

    private void transferUpgrade(PretendPlayer owner, LongSupplier held, boolean heart, Runnable next) {
        String speed = "Circuitry_Speed_Module";
        int expected = heart ? 2176 : 1088;
        String label = heart ? "18 Speed in a Heart" : "a Speed fitting";
        var stock = heart ? new ItemStack("Circuitry_Heart_Module").withMetadata("CircuitryFittings", Codec.STRING,
            String.join(",", Collections.nCopies(18, speed))) : new ItemStack(speed);
        var pos = new Vector3i(x + SEND + 1, y, z);
        test.expect(owner.place(stock, pos, ModulePlacement.rotation(Direction.WEST)), "power optics accept " + label);
        test.later(6, () -> {
            var m = machine(SEND);
            long initial = held.getAsLong();
            long deposit = expected * 2L + 37;
            m.setEnergy(deposit);
            test.expect(m.inputLimit() == 1024 && m.insert(4096, true) == 1024, label + " keeps the cable input limit");
            act(SEND, owner, Action.START);
            var page = MiningPage.laser(owner.ref(), world, new Vector3i(x + SEND, y, z));
            if (test.expect(page != null, "open the fitted power lens")) {
                String cost = InstrumentSnapshot.read(page).labels().getOrDefault("#Cost", "");
                test.expect(cost.equals("Up to " + Format.number(expected) + " E/t"),
                    "power display includes " + label + ", got " + cost);
                var ref = owner.ref().getReference();
                page.onDismiss(ref, ref.getStore());
            }
            test.when(() -> held.getAsLong() > initial, 60, () -> {
                long sent = held.getAsLong() - initial;
                test.expect(sent == expected && m.getAmount() == deposit - expected,
                    label + " sends " + expected + " E on one tick, got " + sent);
                test.later(1, () -> {
                    test.expect(held.getAsLong() == initial + 2L * expected && m.getAmount() == 37,
                        label + " pays a second tick at the displayed rate");
                    test.later(1, () -> {
                        test.expect(held.getAsLong() == initial + deposit && m.getAmount() == 0,
                            label + " sends the last 37 E without rounding up");
                        act(SEND, owner, Action.STOP);
                        m.setEnergy(0);
                        put(SEND + 1, 0, 0, "air");
                        test.later(6, next);
                    });
                });
            });
        });
    }

    private void repeat(PretendPlayer owner, Runnable next) {
        world.setTps(60);
        var m = machine(STOP);
        int cost = MiningMachine.laserCost(STONE);
        m.setEnergy(cost * 2);
        long source = BlockPos.pack(x + STOP, y, z);
        owner.stand(x + STOP + .5, y, z - 1.5);
        test.expect(QuarryWork.aim(world, owner.ref().getUuid(), m, source, BlockPos.offset(source, 0, 0, 4)),
            "the native training target accepts an explicit direction");
        act(STOP, owner, Action.REPEAT);
        act(STOP, owner, Action.START);
        machine(CUBE).setEnergy(20_000);
        act(CUBE, owner, Action.START);
        test.when(() -> m.status() == Status.COMPLETE, 90, () -> {
            test.expect(TARGET.equals(block(STOP, 0, 4).getId()) && STONE.equals(block(STOP, 0, 6).getId())
                    && m.getAmount() == cost * 2 && m.running() && m.output().isEmpty() && m.status() == Status.COMPLETE,
                "the target terminates the ray without being cut or billed · " + m.status() + " " + m.getAmount());
            put(STOP, 0, 4, "air");
            world.setTps(20);
            test.later(39, () -> {
                test.expect(m.progressShare() == 0 && m.getAmount() == cost * 2 && STONE.equals(block(STOP, 0, 6).getId()),
                    "the repeat head waits two seconds after its last survey despite the live TPS change");
                test.later(1 + Math.ceilDiv(cost, 128), () -> {
                    test.expect(block(STOP, 0, 6) == BlockType.EMPTY && m.getAmount() == cost && !m.output().isEmpty(),
                        "the repeat head reopens after two seconds and bills one real shot · " + m.status() + " " + m.getAmount());
                    test.expect(TARGET.equals(block(CUBE, 0, 4).getId()) && machine(CUBE).radius() == 2
                            && machine(CUBE).output().isEmpty() && machine(CUBE).getAmount() == 20_000,
                        "the survey skips a target at the centre of its cube · " + machine(CUBE).status());
                    if (m.running()) act(STOP, owner, Action.STOP);
                    lastPermission(owner, next);
                });
            });
        });
    }

    private void lastPermission(PretendPlayer owner, Runnable next) {
        String chest = "Furniture_Crude_Chest_Small";
        put(STOP, 0, 4, chest);
        test.later(5, () -> {
            var m = machine(STOP);
            m.setEnergy(20_000);
            var contacts = new AtomicInteger();
            var policy = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x + STOP && c.y() == y && c.z() == z + 4
                        && c.action().equals(MiningMachines.LASER) && c.kind() == MachinePermissions.Kind.BREAK
                        && contacts.incrementAndGet() == 2) act(STOP, owner, Action.STOP);
                return MachinePermissions.Decision.PASS;
            });
            act(STOP, owner, Action.START);
            test.later(12, () -> {
                policy.close();
                var block = BlockModule.getBlockEntity(world, x + STOP, y, z + 4);
                test.expect(contacts.get() == 2 && !m.running() && m.getAmount() == 20_000
                        && m.progressShare() == 0 && chest.equals(block(STOP, 0, 4).getId())
                        && block != null && block.getStore().getComponent(block, LaserEndpoint.getComponentType()) == null,
                    "a Stop during the last policy contact leaves the chest unmarked · " + contacts.get() + " contacts");
                next.run();
            });
        });
    }

    private void hunt(PretendPlayer owner, PretendPlayer witness, Runnable next) {
        world.setTps(60);
        var ref = witness.ref().getReference();
        var armor = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        short chest = (short) ItemArmorSlot.Chest.getValue();
        var old = armor.getItemStack(chest);
        armor.setItemStackForSlot(chest, Equipment.charged(new ItemStack(Equipment.PACK.id()), 0), false);
        witness.stand(x + HUNT + .5, y - 1, z + 7.5);
        var m = machine(HUNT);
        m.setEnergy(PULSE_RESERVE);
        act(HUNT, owner, Action.START);
        LongSupplier held = () -> Equipment.energy(armor.getItemStack(chest));
        test.when(() -> held.getAsLong() > 0, 60, () -> {
            test.expect(m.hunts() && held.getAsLong() == 1024, "the first Hunter pulse reaches the wearer");
            pulse(held, 0, 0, () -> {
                world.setTps(20);
                screen(held, 0, () -> {
                    act(HUNT, owner, Action.STOP);
                    armor.setItemStackForSlot(chest, old, false);
                    next.run();
                });
            });
        });
    }

    private void pulse(LongSupplier held, int tick, int elapsed, Runnable next) {
        if (elapsed >= 240) {
            next.run();
            return;
        }
        int rate = switch (elapsed / 60) {
            case 0 -> tick < MIXED.length ? MIXED[tick] : elapsed < 30 ? 20 : elapsed < 45 ? 30 : 60;
            case 1 -> 20;
            case 2 -> 30;
            default -> 60;
        };
        world.setTps(rate);
        test.later(1, () -> {
            int time = elapsed + 60 / rate;
            long expected = 1024L * (1 + time / 15);
            test.expect(held.getAsLong() == expected && machine(HUNT).getAmount() == PULSE_RESERVE - expected,
                "Hunter pulses at quarter seconds · " + time + "/60, " + rate + " TPS · " + held.getAsLong() + "/" + expected);
            pulse(held, tick + 1, time, next);
        });
    }

    private void screen(LongSupplier held, int index, Runnable next) {
        if (index == SCREENS.size()) {
            next.run();
            return;
        }
        var id = SCREENS.get(index);
        boolean pass = !STONE.equals(id) && !TARGET.equals(id);
        long before = held.getAsLong();
        if ("Plant_Vine".equals(id)) test.place(x + HUNT, y, z + 4, id, Direction.EAST);
        else put(HUNT, 0, 4, id);
        machine(HUNT).setEnergy(98);
        test.later(24, () -> {
            test.expect(held.getAsLong() == before + (pass ? 98 : 0) && machine(HUNT).getAmount() == (pass ? 0 : 98)
                    && id.equals(Blocks.withoutState(block(HUNT, 0, 4)).getId()),
                "Hunter line through " + id + " · received " + (held.getAsLong() - before) + " E, left " + block(HUNT, 0, 4).getId());
            put(HUNT, 0, 4, "air");
            screen(held, index + 1, next);
        });
    }
}
