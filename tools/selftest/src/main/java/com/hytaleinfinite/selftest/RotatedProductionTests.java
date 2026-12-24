package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.InputMode;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise the exposed faces, including the frame that covers one compass side and the piston on top. */
record RotatedProductionTests(SelfTest test, World world, int x, int z) {
    private static final List<Direction> COMPASS = List.of(NORTH, EAST, SOUTH, WEST);

    int schedule() {
        var alloys = MachineRecipes.of(PoweredMachine.FOUNDRY).stream()
            .filter(r -> r.getId().startsWith("Circuitry_")).toList();
        var array = MachineRecipes.of(PoweredMachine.ASSEMBLER).stream()
            .filter(r -> r.getId().equals("Circuitry_Assembling_Prism_Array")).findFirst().orElseThrow();
        int first = 8 * world.getTps() + 30, last = first, pos = 0;
        for (var face : COMPASS) for (var mode : List.of(InputMode.ORDERED, InputMode.EVEN, InputMode.SIDED)) {
            for (int lane = 0; lane < 4; lane++, pos++) {
                var base = new Vector3i(x + 3 + pos % 6 * 5, 154 + pos / 36 * 16, z + 3 + pos / 6 % 6 * 5);
                var rig = new Rig(base, face, mode, lane == 3 ? "Assembler" : "Foundry");
                test.step(0, rig::clear);
                test.step(4, rig::place);
                test.step(12, rig::assemble);
                int next = first;
                if (lane == 3) next = rig.run(array, next);
                else for (int i = lane; i < alloys.size(); i += 3) next = rig.run(alloys.get(i), next);
                test.step(next, rig::clear);
                last = Math.max(last, next);
            }
        }
        return last + 1;
    }

    private final class Rig {
        final Vector3i p;
        final Direction face;
        final InputMode mode;
        final String machine;
        long energy;

        Rig(Vector3i p, Direction face, InputMode mode, String machine) {
            this.p = p;
            this.face = face;
            this.mode = mode;
            this.machine = machine;
        }

        void clear() {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 1; dy >= 0; dy--) {
                if (!Blocks.isClear(Blocks.type(world, p.x + dx, p.y + dy, p.z + dz))) {
                    test.place(p.x + dx, p.y + dy, p.z + dz, "air", UP);
                }
            }
        }

        void place() {
            if (!Blocks.place(world, p.x, p.y, p.z, "Circuitry_" + machine, SignalPlacement.along(face.dx, face.dz))) {
                test.fail("cannot rotate " + machine + " to " + face);
            }
        }

        void assemble() {
            AssemblyCard.parts(machine, p, face).forEach((pos, id) ->
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), id, UP));
        }

        ItemPort port(Direction side) {
            int a = p.x + side.dx, h = p.y + side.dy, b = p.z + side.dz;
            if (Blocks.base(world, a, h, b) == BlockPos.pack(p.x, p.y, p.z)) return ItemLookup.find(world, a, h, b, side);
            return ItemLookup.find(world, p.x, p.y, p.z, side);
        }

        int run(CraftingRecipe recipe, int start) {
            int ticks = (int) Math.ceil(Math.round(recipe.getTimeSeconds() * 1000) * world.getTps() / 1000.0);
            String which = recipe.getId() + " facing " + face + " in " + mode;
            test.step(start, () -> {
                var m = PoweredMachines.at(world, p.x, p.y, p.z);
                for (int i = 0; i < 3 && m.inputMode() != mode; i++) m.cycleInputMode();
                var top = port(UP);
                var below = port(DOWN);
                boolean ok = m.inputMode() == mode && m.contents().isEmpty() && top != null && below != null
                    && top.canInsert() && below.canExtract() && top.canExtract() == (mode != InputMode.SIDED)
                    && below.canInsert() == (mode != InputMode.SIDED);
                var needs = MachineRecipes.ingredients(recipe);
                // First deliver one of each kind. Then complete the larger bills, even with four distinct inputs.
                int rounds = needs.stream().mapToInt(need -> need.getQuantity()).max().orElseThrow();
                for (int n = 0; n < rounds; n++) for (int i = 0; i < needs.size(); i++) {
                    var need = needs.get(i);
                    if (need.getQuantity() <= n) continue;
                    var item = new ItemStack(need.getItemId());
                    int target = (i + n * needs.size()) % m.inputSlots();
                    var in = mode == InputMode.SIDED ? port(COMPASS.get(target)) : top;
                    ok &= in != null && in.insert(item, true) == 1 && in.insert(item, false) == 1;
                    if (mode == InputMode.SIDED) ok &= item.isStackableWith(m.input().getItemStack((short) target));
                }
                if (needs.size() == 1 && needs.getFirst().getQuantity() == 2) {
                    ok &= m.input().getItemStack((short) 0).getQuantity() == (mode == InputMode.ORDERED ? 2 : 1);
                }
                test.expect(ok, "supply " + which);
                m.setEnergy(m.getCapacity());
                energy = m.getAmount();
            });
            test.step(start + ticks + 1, () -> {
                var m = PoweredMachines.at(world, p.x, p.y, p.z);
                var take = port(DOWN);
                var product = MachineRecipes.possible(recipe).getFirst();
                test.expect(take != null && product.equals(take.extract(100, s -> true, true))
                        && product.equals(take.extract(100, s -> true, false)) && m.contents().isEmpty()
                        && m.inputMode() == mode && energy - m.getAmount() == Math.round(recipe.getTimeSeconds() * 2560),
                    "collect and pay once for " + which);
            });
            return start + ticks + 4;
        }
    }
}
