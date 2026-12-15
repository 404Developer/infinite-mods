package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.forge.AtomicForge;
import com.hytaleinfinite.circuitry.forge.AtomicForge.Status;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.forge.ForgeRecipe;
import com.hytaleinfinite.circuitry.machine.Cores;

import static com.hytaleinfinite.api.world.Direction.*;

/** One physical fixture per recipe, including machines interrupted in the middle of a real batch. */
record ForgeTests(SelfTest test, World world, int x, int y, int z) {
    private static final int COLUMNS = 5;
    private static final int ROWS = 4;
    private static final String PRISM = "Circuitry_Core_Prism";
    private static final String SILICON = "Circuitry_Silicon";

    private int cx(int i) { return x + 3 + 5 * (i % COLUMNS); }
    private int cz(int i) { return z + 3 + 5 * (i / COLUMNS); }
    private AtomicForge forge(int i) { return AtomicForges.at(world, cx(i), y, cz(i)); }
    private String state(int i) { return Blocks.state(world, cx(i), y, cz(i)); }
    private SignalReadings.Reading reading(int i, Kind kind) {
        return SignalReadings.read(world, cx(i) - 1, y, cz(i), kind);
    }

    int schedule() {
        int rate = world.getTps(), start = 3 * rate + 40;
        test.step(0, this::clear);
        test.step(6, this::place);
        for (int row = 0; row < ROWS; row++) {
            int first = row * COLUMNS;
            test.step(12 + 2 * row, () -> assemble(first));
        }
        test.step(16, this::sealed);
        test.step(16 + rate, () -> test.expect(Assembly.UNFOLD.equals(state(0)),
            "the forge opens its induction chamber after fitting the ring"));
        test.step(start - 8, this::ports);
        test.step(start - 5, this::load);
        test.step(start - 1, this::starved);
        int highest = ForgeRecipe.ALL.stream().mapToInt(ForgeRecipe::energy).max().orElseThrow();
        for (int paid = 0; paid < highest; paid += 4096) {
            int offset = paid;
            test.step(start + paid / 4096, () -> charge(offset));
        }
        test.step(start + 8, this::heating);
        test.step(start + 10, this::interrupt);
        test.step(start + 23, this::stalled);
        test.step(start + 32, this::resume);
        test.step(start + 4 * rate / 3, this::cooling);
        test.step(start + 38, () -> test.place(cx(6) - 1, y, cz(6), "air", UP));
        test.step(start + 45, this::apart);
        test.step(start + 58, () -> test.place(cx(6) - 1, y, cz(6), PRISM, UP));
        test.step(start + 70 + 3 * rate, this::refitted);
        int end = start + 65 + 12 * rate;
        for (int row = 0; row < ROWS; row++) {
            int first = row * COLUMNS;
            test.step(end - ROWS + row, () -> verify(first));
        }
        test.step(end, this::clear);
        return end;
    }

    private void clear() {
        for (int i = 0; i < ROWS * COLUMNS; i++) {
            clear(cx(i), y + 1, cz(i));
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    clear(cx(i) + dx, y, cz(i) + dz);
                }
            }
        }
    }

    private void clear(int bx, int by, int bz) {
        if (Blocks.type(world, bx, by, bz) != BlockType.EMPTY) {
            Blocks.place(world, bx, by, bz, "air", UP);
        }
    }

    private void place() {
        test.expect(ForgeRecipe.ALL.size() == ROWS * COLUMNS
            && ForgeRecipe.ALL.stream().map(ForgeRecipe::id).distinct().count() == ROWS * COLUMNS,
            "twenty forge recipes have distinct, persistent IDs");
        for (int i = 0; i < ROWS * COLUMNS; i++) {
            test.place(cx(i), y, cz(i), AtomicForges.ID, UP);
        }
    }

    private void assemble(int first) {
        for (int i = first; i < first + COLUMNS; i++) {
            if (i == 0) {
                var outlines = Assemblies.of(world).missing(cx(i), y, cz(i));
                test.expect(outlines.size() == 8 && outlines.stream().allMatch(spot -> Cores.FRAME.equals(spot.part())
                    && BlockPos.y(spot.pos()) == y && spot.accepts(PRISM)), "flat forge ring outlines eight graded frames");
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx != 0 || dz != 0) {
                        boolean prism = i == 3 || i == 2 && dx == 1 && dz == 1;
                        test.place(cx(i) + dx, y, cz(i) + dz, prism ? PRISM : Cores.FRAME, UP);
                    }
                }
            }
        }
    }

    private void sealed() {
        test.expect(Assembly.FIT.equals(state(0)) && !Assemblies.isReady(world, cx(0), y, cz(0))
            && EnergyLookup.find(world, cx(0), y, cz(0), UP) == null
            && FluidLookup.find(world, cx(0), y, cz(0), EAST) == null
            && ItemLookup.find(world, cx(0) - 1, y, cz(0), DOWN) == null,
            "the forge seals all three interfaces during fitting");
    }

    private void ports() {
        int bx = cx(0), bz = cz(0);
        var station = forge(0);
        var supply = EnergyLookup.find(world, bx + 1, y, bz, EAST);
        var top = ItemLookup.find(world, bx, y, bz - 1, UP);
        var bottom = ItemLookup.find(world, bx, y, bz + 1, DOWN);
        var side = FluidLookup.find(world, bx - 1, y, bz, WEST);
        test.expect(AtomicForges.at(world, bx - 1, y, bz + 1) == station && Assembly.BUILT.equals(state(0))
            && station.speedFactor() == 1 && forge(2).speedFactor() == 1.075f && forge(3).speedFactor() == 1.6f,
            "cores share storage and mixed grades accelerate the forge proportionally");
        test.expect(supply != null && supply.insert(Long.MAX_VALUE, true) == 4096 && supply.getAmount() == 0
            && !supply.canExtract() && BlockSides.nextEnergy(world, bx + 1, y, bz, EAST) == SideMode.OFF
            && EnergyLookup.find(world, bx, y, bz, EAST) == null
            && BlockSides.nextEnergy(world, bx, y, bz, EAST) == SideMode.IMPORT,
            "forge energy simulation, isolation and shared wrench settings");
        test.expect(top != null && top.canInsert() && !top.canExtract() && bottom != null && !bottom.canInsert()
            && bottom.canExtract() && ItemLookup.find(world, bx, y, bz, SOUTH) == null
            && top.insert(new ItemStack("Circuitry_Plastic"), false) == 0
            && top.insert(new ItemStack(SILICON, 2), true) == 2 && station.input().isEmpty(),
            "only the upper trays receive recipe ingredients, simulations leave them empty");
        test.expect(side != null && side.canInsert() && !side.canExtract() && side.insert("Lava", 1, false) == 0
            && side.insert("Water", Integer.MAX_VALUE, true) == 4000 && station.water() == 0
            && FluidLookup.find(world, bx, y, bz, UP) == null && FluidLookup.find(world, bx, y, bz, DOWN) == null,
            "only horizontal faces accept water and none drain it");
    }

    private void load() {
        for (int i = 0; i < ROWS * COLUMNS; i++) {
            var f = forge(i);
            var r = ForgeRecipe.ALL.get(i);
            var items = ItemLookup.find(world, cx(i) - 1, y, cz(i), UP);
            boolean fed = f.select(i) && f.recipe() == r;
            for (int slot = 0; slot < 3; slot++) {
                if (i == 0 && slot > 0) {
                    // A player can deposit both silicon pieces into a single tray in one click.
                    if (slot == 1) {
                        fed &= f.input().addItemStackToSlot((short) 1, new ItemStack(SILICON, 2), false, true).succeeded();
                    }
                } else {
                    var stack = new ItemStack(r.ingredient(slot), r.quantity(slot));
                    fed &= items != null && items.insert(stack, false) == r.quantity(slot);
                }
            }
            var bath = FluidLookup.find(world, cx(i), y, cz(i) + 1, SOUTH);
            int amount = r.water() - (i == 4 ? 1 : 0);
            test.expect(fed && bath != null && bath.insert("Water", amount, false) == amount,
                "load the full charge for " + r.id());
        }
    }

    private void starved() {
        test.expect(forge(0).status() == Status.NO_ENERGY && !forge(0).select(1)
            && forge(0).input().getItemStack((short) 1).getQuantity() == 1
            && forge(0).input().getItemStack((short) 2).getQuantity() == 1
            && forge(1).status() == Status.NO_ENERGY && forge(4).status() == Status.NEED_WATER,
            "a split stack or two single inserts fills both identical trays and locks incompatible choices");
    }

    private void charge(int paid) {
        boolean accepted = true;
        for (int i = 0; i < ROWS * COLUMNS; i++) {
            int amount = Math.min(4096, ForgeRecipe.ALL.get(i).energy() - paid);
            if (amount > 0) {
                var supply = EnergyLookup.find(world, cx(i) + 1, y, cz(i), EAST);
                accepted &= supply != null && supply.insert(amount, false) == amount;
            }
        }
        if (!accepted || paid == 0) {
            test.expect(accepted && forge(0).insert(1, false) == 0,
                "all forge faces share a 4,096 E/t budget at payment " + paid);
        }
    }

    private static AtomicForge restore(AtomicForge f) {
        return AtomicForge.CODEC.decode(AtomicForge.CODEC.encode(f, new ExtraInfo()), new ExtraInfo());
    }

    private void heating() {
        var f = forge(0);
        test.expect(f.status() == Status.HEATING && f.busy() && f.working() && !f.canCancel()
            && !f.select(1) && f.inPerTick() > 0 && f.usedPerTick() > 0 && f.heatShare() > 0
            && "Working".equals(state(0)) && reading(0, Kind.ACTIVITY).level() == 15
            && reading(0, Kind.ITEMS).level() > 0 && reading(0, Kind.FLUID).amount() == f.requiredWater()
            && reading(0, Kind.ENERGY).amount() == f.getAmount()
            && Inspector.inspect(world, cx(0) + 1, y, cz(0)).stream().anyMatch(line -> line.contains("Heating")),
            "heating, Probe, rates and all comparator modes agree on a fitted core");
        var partial = forge(1);
        for (var copy : new AtomicForge[]{partial.clone(), restore(partial)}) {
            test.expect(copy.progressShare() == partial.progressShare() && copy.getAmount() == partial.getAmount()
                && copy.selected() == 1 && copy.water() == partial.water() && copy.input() != partial.input()
                && copy.input().removeItemStackFromSlot((short) 0).succeeded() && copy.cancel() && !copy.busy()
                && copy.getAmount() == partial.getAmount() && copy.water() == partial.water() && partial.busy()
                && !ItemStack.isEmpty(partial.input().getItemStack((short) 0)),
                "venting a separate restored batch keeps materials and never refunds paid heat");
        }
    }

    private void interrupt() {
        test.place(cx(1), y + 1, cz(1), "Signals_Constant", UP);
        var jam = forge(5);
        var one = new ItemStack(jam.recipe().product());
        jam.output().setItemStackForSlot((short) 0, one.withQuantity(one.getItem().getMaxStack() - jam.recipe().count() + 1), false);
        forge(7).input().removeItemStackFromSlot((short) 1);
    }

    private void stalled() {
        var dry = forge(4);
        test.expect(dry.status() == Status.NEED_WATER && !dry.busy() && dry.getAmount() == dry.cost()
            && FluidLookup.find(world, cx(4), y, cz(4) + 1, SOUTH).insert("Water", 1, false) == 1,
            "one missing mB prevents heating and topping up admits the batch");
        for (int i : new int[]{1, 5, 7}) {
            var f = forge(i);
            Status expected = i == 1 ? Status.PAUSED : i == 5 ? Status.FULL : Status.NEED_ITEMS;
            float work = f.progressShare();
            test.expect(f.status() == expected && f.busy() && !f.working() && Assembly.BUILT.equals(state(i))
                && reading(i, Kind.ACTIVITY).level() == 0 && !f.select(0), "forge halts safely on " + expected);
            test.later(6, () -> test.expect(forge(i).progressShare() == work && forge(i).water() == f.requiredWater(),
                "forge keeps paid work and the entire bath on " + expected));
        }
    }

    private void resume() {
        test.place(cx(1), y + 1, cz(1), "air", UP);
        var out = ItemLookup.find(world, cx(5), y, cz(5), DOWN);
        var feed = ItemLookup.find(world, cx(7), y, cz(7), UP);
        var r = forge(7).recipe();
        test.expect(out.extract(1, stack -> true, false) != null
            && feed.insert(new ItemStack(r.ingredient(1), r.quantity(1)), false) == r.quantity(1),
            "free one space for the whole yield and replace a withdrawn ingredient");
    }

    private void cooling() {
        var f = forge(0);
        var copy = restore(f);
        test.expect(f.status() == Status.COOLING && "Cooling".equals(state(0)) && f.heatShare() > 0
            && f.heatShare() < 1 && copy.heatShare() == f.heatShare() && copy.getAmount() == 0
            && copy.water() == 125 && !copy.input().isEmpty() && copy.output().isEmpty(),
            "cooling retains the full charge until commit and requires no extra energy");
    }

    private void apart() {
        var f = forge(6);
        float progress = f.progressShare();
        long energy = f.getAmount();
        test.expect(progress > 0 && f.status() == Status.PAUSED && !Assemblies.isReady(world, cx(6), y, cz(6))
            && ItemLookup.find(world, cx(6), y, cz(6), DOWN) == null, "a lost frame disconnects the forge");
        test.later(8, () -> test.expect(forge(6).progressShare() == progress && forge(6).getAmount() == energy
            && !forge(6).input().isEmpty(), "the incomplete frame spends nothing and keeps its charge"));
    }

    private void refitted() {
        var f = forge(6);
        test.expect(f.status() == Status.HEATING && f.speedFactor() == 1.075f && f.busy(),
            "a higher grade replacement continues the same batch");
    }

    private void verify(int first) {
        for (int i = first; i < first + COLUMNS; i++) {
            var f = forge(i);
            var saved = restore(f);
            var r = ForgeRecipe.ALL.get(i);
            int expected = i == 5 ? new ItemStack(r.product()).getItem().getMaxStack() : r.count();
            var out = ItemLookup.find(world, cx(i), y, cz(i) + 1, DOWN);
            var preview = out.extract(expected, stack -> r.product().equals(stack.getItemId()), true);
            var stack = out.extract(expected, item -> true, false);
            test.expect(saved.selected() == i && !saved.busy() && saved.getAmount() == 0 && saved.water() == 0
                && saved.input().isEmpty() && !saved.output().isEmpty() && preview != null && preview.getQuantity() == expected
                && stack != null && r.product().equals(stack.getItemId()) && stack.getQuantity() == expected
                && out.extract(1, item -> true, false) == null && f.output().isEmpty(),
                r.id() + " costs exactly " + r.energy() + " E and " + r.water() + " mB and delivers once (" + f.status() + ")");
        }
    }
}
