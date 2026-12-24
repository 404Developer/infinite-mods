package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.ArrayList;

import static com.hytaleinfinite.api.world.Direction.*;

/** A full physical rack, including two interactive fittings five extenders away from the base. */
record DroneRackTests(SelfTest test, World world, int x, int y, int z) {
    private static final String EXTENDER = "Circuitry_Extender_Module";
    private static final String SPEED = "Circuitry_Speed_Module";

    void schedule() {
        test.step(3, () -> {
            test.place(x, y, z, Transmission.STATION, UP);
            for (var part : Assemblies.of(world).missing(x, y, z)) {
                var pos = part.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "Circuitry_Core_Prism", UP);
            }
        });
        int ready = 5 * world.getTps() + 32;
        test.step(ready, this::extend);
        test.step(ready + 8, this::check);
    }

    private boolean attach(long support, Direction face, String id) {
        var site = BlockPos.offset(support, face);
        int a = BlockPos.x(site), b = BlockPos.y(site), c = BlockPos.z(site);
        var back = face.opposite();
        return Blocks.isClear(Blocks.type(world, a, b, c)) && ModulePlacement.support(world, a, b, c, id, back) == back
            && Blocks.place(world, a, b, c, id, ModulePlacement.rotation(back));
    }

    private void extend() {
        var base = BlockPos.pack(x, y, z);
        int count = 0;
        for (int i = 1; i <= 6; i++) {
            long support = BlockPos.pack(x, y + 1 - i, z);
            test.expect(attach(support, DOWN, EXTENDER), "fit a physical station extender at depth " + i);
            for (Direction face : new Direction[]{WEST, EAST, SOUTH, NORTH}) {
                String id = i == 5 && face == WEST ? "Circuitry_Inventory_Module"
                    : i == 5 && face == EAST ? "Circuitry_Control_Module" : SPEED;
                if (attach(BlockPos.offset(support, DOWN), face, id)) count++;
            }
        }
        var supports = new ArrayList<Long>();
        supports.add(base);
        for (long part : Assemblies.parts(world, base)) supports.add(part);
        for (var part : supports) for (Direction face : Direction.ALL) {
            if (count < 31 && attach(part, face, SPEED)) count++;
        }
        test.expect(count == 31, "fit one more than the maximum across frames and extenders, got " + count);
    }

    private void check() {
        var pad = Transmission.at(world, x, y, z);
        int b = y - 5;
        var control = MachineModule.at(world, x + 1, b, z);
        var fitting = MachineModule.at(world, x - 1, b, z);
        var light = SignalOutputs.source(Blocks.type(world, x + 1, b, z));
        if (!test.expect(pad != null && pad.modules() == 30 && control != null && fitting != null && light != null
                && control.select(world, x + 1, b, z, ControlMode.INPUT_15)
                && fitting.route(world, x - 1, b, z, 14, false),
            "a fully expanded station activates exactly 30 fittings and both remote selectors, got "
                + (pad == null ? "no station" : pad.modules()))) return;
        var pipe = ItemLookup.find(world, x - 1, b, z, WEST);
        var item = new ItemStack("Ingredient_Stick", 9);
        test.expect(pipe != null && pipe.insert(item, false) == 9 && item.equals(pad.input().getItemStack((short) 14))
                && light.sample(world, x + 1, b, z).level() > 0, "feed and measure slot fifteen through five extenders");
        test.place(x, y - 1, z, "air", UP);
        test.expect(pipe != null && pipe.extract(9, s -> true, false) == null && light.sample(world, x + 1, b, z).level() == 0
                && item.equals(pad.input().getItemStack((short) 14)),
            "breaking the root extender immediately disconnects both remote selectors without losing cargo");
    }
}
