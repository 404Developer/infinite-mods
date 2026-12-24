package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import java.util.List;
import org.joml.Vector3d;

/** Exercise real placement and recovery independently. A rejected offer does not hide a broken Dig path. */
record ConstructionFixtureTests(SelfTest test, World world, int x, int y, int z) {
    static final List<String> DEVICES = List.of(
        "Fluid_Pump", "Item_Filter", "Pipe_Booster", "Cable", "Fluid_Tank",
        "Fluid_Pipe", "Item_Pipe", "Item_Splitter", "Deep_Drill", "Pulverizer",
        "Transmission_Pole", "Drone_Station", "Steam_Boiler", "Fertilizer", "Charge_Station",
        "Mining_Laser", "Block_Breaker", "Block_Placer", "Battery", "Fuel_Generator");

    void run() {
        for (int i = 0; i < DEVICES.size(); i++) {
            new Rig(x + 3 + 5 * (i % 5), z + 3 + 5 * (i / 5), "Circuitry_" + DEVICES.get(i)).build();
        }
    }

    private final class Rig {
        final int px, pz;
        final String id;
        final boolean boiler;
        Rig(int px, int pz, String id) {
            this.px = px;
            this.pz = pz;
            this.id = id;
            boiler = id.equals("Circuitry_Steam_Boiler");
        }

        void frame(int x, int y, int z) {
            for (var part : Assemblies.of(world).missing(x, y, z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        }

        void build() {
            test.place(px, y - 1, pz, "Rock_Stone", Direction.UP);
            test.place(px, y, pz - 1, FieldMachines.PLACER, Direction.UP);
            test.place(px, y + 3, pz - 1, FieldMachines.BREAKER, Direction.UP);
            if (boiler) test.place(px - 1, y, pz, "Circuitry_Bio_Generator", Direction.UP);
            test.later(6, () -> {
                frame(px, y + 3, pz - 1);
                if (boiler) frame(px - 1, y, pz);
            });
            test.when(() -> Assemblies.isReady(world, px, y + 3, pz - 1)
                    && (!boiler || Assemblies.isReady(world, px - 1, y, pz)), 8 * world.getTps(), this::offer);
        }

        void offer() {
            var stack = new ItemStack(id);
            var placer = FieldMachines.at(world, px, y, pz - 1);
            var breaker = FieldMachines.at(world, px, y + 3, pz - 1);
            var port = ItemLookup.find(world, px, y, pz - 1, Direction.UP);
            boolean accepted = stack.isValid() && port != null && port.insert(stack, false) == 1;
            test.expect(accepted, "offer one default " + id + " through the Placer inlet");
            if (accepted) placer.setEnergy(400);
            else Blocks.place(world, px, y, pz, id, boiler ? ModulePlacement.rotation(Direction.WEST) : RotationTuple.NONE);
            test.later(2 * world.getTps(), () -> {
                var type = Blocks.withoutState(Blocks.type(world, px, y, pz));
                test.expect(type != null && id.equals(type.getId()) && placer.input().isEmpty() && placer.getAmount() == 0,
                    "install " + id + " on its support, got " + (type == null ? null : type.getId()) + " " + placer.status());
                if (boiler) test.expect(ModulePlacement.rotation(Direction.WEST).equals(Blocks.rotation(world, px, y, pz)),
                    "the boiler's pad faces its burner");
                if (breaker.crops()) breaker.toggleCrops();
                breaker.cycleMode();
                breaker.cycleMode();
                breaker.setEnergy(5240);
            });
            test.later(6 * world.getTps(), () -> {
                var drops = Containers.stacks(breaker.output());
                test.expect(Blocks.type(world, px, y, pz) == BlockType.EMPTY && breaker.getAmount() == 0
                        && drops.equals(List.of(stack)) && DroppedItems.within(world, new Vector3d(px - 1, y - 2, pz - 1),
                            new Vector3d(px + 2, y + 3, pz + 2)).isEmpty(),
                    "recover exactly one " + id + " without a loose copy, got " + breaker.status() + " " + drops);
            });
        }
    }
}
