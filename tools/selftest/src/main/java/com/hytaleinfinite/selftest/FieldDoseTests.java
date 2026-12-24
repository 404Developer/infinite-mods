package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.ArrayList;
import java.util.List;

/** Different motor rates may affect completion time and power, never the fluid bill. */
record FieldDoseTests(SelfTest test, World world, int x, int y, int z) {
    private static final int[] RATES = {20, 30, 60, 60};
    private static final ItemStack BOOST = new ItemStack("Tool_Fertilizer").withMaxDurability(4).withDurability(4);

    void run(Runnable next) {
        int initial = world.getTps();
        batch(0, () -> {
            world.setTps(initial);
            tallBeds(next);
        });
    }

    /** Corn grows a filler before maturity. The same overhead head must find its root on
     * the next dose, without skipping the height limit, either claim or an obstruction. */
    private void tallBeds(Runnable next) {
        int row = z + 20;
        int[] depth = {0, 1, 2, 3, 1, 2};
        for (int i = 0; i < depth.length; i++) {
            int cx = x + 3 * i, root = y - depth[i];
            test.place(cx, y, row, FieldMachines.FERTILIZER, Direction.UP);
            test.place(cx, root - 1, row + 1, "Soil_Dirt_Tilled", Direction.UP);
            test.place(cx, root, row + 1, "Plant_Crop_Corn_Block", Direction.UP);
        }
        test.later(12, () -> {
            boolean[] denied = {false};
            var claim = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != x + 12 || c.y() != y || c.z() != row + 1
                        || c.kind() != MachinePermissions.Kind.USE || !FieldMachines.FERTILIZER.equals(c.action()))
                    return MachinePermissions.Decision.PASS;
                denied[0] = true;
                return MachinePermissions.Decision.DENY;
            });
            for (int i = 0; i < depth.length; i++) {
                int cx = x + 3 * i, root = y - depth[i];
                test.expect(Blocks.setState(world, cx, root, row + 1, i < 3 ? "Stage2" : "Stage3")
                        && (i < 3 || Blocks.origin(world, cx, root + 1, row + 1) == BlockPos.pack(cx, root, row + 1)),
                    "prepare an overhead corn bed at depth " + depth[i] + " in lane " + i);
                if (i == 5) test.place(cx, y, row + 1, "Rock_Stone", Direction.UP);
                var m = FieldMachines.at(world, cx, y, row);
                m.inlet().insert("Water", 480, false);
                m.setEnergy(5280);
            }
            test.later(5 * world.getTps(), () -> {
                claim.close();
                test.expect(denied[0], "the upper stalk needs permission as well as the root");
                for (int i = 0; i < depth.length; i++) {
                    int cx = x + 3 * i;
                    var m = FieldMachines.at(world, cx, y, row);
                    var state = Blocks.state(world, cx, y - depth[i], row + 1);
                    test.expect((i < 3 ? "StageFinal" : "Stage3").equals(state)
                            && m.inlet().amount() == (i < 3 ? 0 : 480) && m.getAmount() == (i < 3 ? 0 : 5280),
                        "overhead corn lane " + i + " at depth " + depth[i] + " got " + state + ", left "
                            + m.getAmount() + " E and " + m.inlet().amount() + " mB");
                }
                test.later(3 * world.getTps(), () -> {
                    var m = FieldMachines.at(world, x + 12, y, row);
                    test.expect("StageFinal".equals(Blocks.state(world, x + 12, y - 1, row + 1))
                            && m.getAmount() == 2640 && m.inlet().amount() == 240,
                        "releasing the upper stalk claim lets exactly one dose finish the corn");
                    next.run();
                });
            });
        });
    }

    private void batch(int index, Runnable next) {
        if (index == RATES.length) {
            next.run();
            return;
        }
        int rate = RATES[index];
        boolean mixed = index == RATES.length - 1;
        world.setTps(rate);
        int row = z + 5 * index;
        var rigs = new ArrayList<Rig>();
        for (String fit : List.of("", "Speed", "Efficiency", "Burst")) {
            for (String fluid : List.of("Water", "MineralSlurry")) {
                var rig = new Rig(x + rigs.size() * 3, row, fit, fluid, mixed ? "60→20→30" : Integer.toString(rate));
                rigs.add(rig);
                rig.build();
            }
        }
        test.later(10, () -> rigs.forEach(Rig::fill));
        test.later(rate + 10, () -> {
            test.expect(world.getTps() == rate, "start the real Fertilizer heads at " + rate + " TPS");
            rigs.forEach(Rig::start);
            if (mixed) {
                test.later(5, () -> world.setTps(20));
                test.later(12, () -> world.setTps(30));
            }
            test.later(3 * rate, () -> {
                rigs.forEach(Rig::verify);
                batch(index + 1, next);
            });
        });
    }

    private final class Rig {
        final int cx, cz;
        final String fit, fluid, label;
        Rig(int cx, int cz, String fit, String fluid, String rate) {
            this.cx = cx;
            this.cz = cz;
            this.fit = fit;
            this.fluid = fluid;
            this.label = (fit.isEmpty() ? "base" : fit) + " " + fluid + " at " + rate + " TPS";
        }

        FieldMachine head() { return FieldMachines.at(world, cx, y, cz); }
        BlockType tuft() { return Blocks.type(world, cx, y, cz + 1); }
        boolean bag() { return "Speed".equals(fit); }
        int strength() { return (bag() ? 2 : 1) * ("Water".equals(fluid) ? 1 : 2); }

        void build() {
            test.place(cx, y - 1, cz + 1, "Soil_Grass", Direction.UP);
            test.place(cx, y, cz, FieldMachines.FERTILIZER, Direction.UP);
        }

        void fill() {
            if (!fit.isEmpty()) {
                test.expect(Blocks.place(world, cx - 1, y, cz, "Circuitry_" + fit + "_Module", ModulePlacement.rotation(Direction.EAST)),
                    "mount the motor for " + label);
            }
            if (bag()) head().input().setItemStackForSlot((short) 0, BOOST, false);
            head().setEnergy(10_000);
            head().inlet().insert(fluid, 239, false);
        }

        void start() {
            var h = head();
            var saved = FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(h, new ExtraInfo()), new ExtraInfo());
            double speed = switch (fit) {
                case "Speed" -> 1.5;
                case "Burst" -> 8;
                default -> 1;
            };
            test.expect(tuft() == BlockType.EMPTY && h.status() == FieldMachine.Status.NEED_WATER
                    && h.speedFactor() == speed && h.usedSlots() == (fit.isEmpty() ? 0 : 1)
                    && h.getAmount() == 10_000 && h.inlet().amount() == 239 && h.strength() == strength()
                    && saved.inlet().fluid().equals(fluid) && saved.inlet().amount() == 239 && saved.strength() == strength(),
                "239 mB holds the dose on " + label + " speed " + h.speedFactor() + " status " + h.status());
            h.inlet().insert(fluid, 11, false);
        }

        void verify() {
            var h = head();
            long cost = switch (fit) {
                case "Speed" -> 3168;
                case "Efficiency" -> 2200;
                default -> 2640;
            };
            var tuft = tuft();
            test.expect(tuft != null && (strength() == 1 ? "Plant_Grass_Lush" : "Plant_Grass_Lush_Tall").equals(tuft.getId())
                    && h.getAmount() == 10_000 - cost && h.inlet().amount() == 10 && h.feedReturn().amount() == 10
                    && (!bag() || BOOST.withDurability(3).equals(h.input().getItemStack((short) 0))),
                "pay 240 mB and " + cost + " E once with " + label + ", left " + h.inlet().amount()
                    + " mB and " + h.getAmount() + " E on " + (tuft == null ? "unloaded" : tuft.getId()));
        }
    }
}
