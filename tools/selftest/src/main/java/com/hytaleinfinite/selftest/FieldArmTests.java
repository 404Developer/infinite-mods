package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;

/** The same field effects must follow their physical sockets through extenders and Hearts. */
final class FieldArmTests {
    private static final String WHEAT = "Plant_Crop_Wheat_Block", ONION = "Plant_Crop_Onion_Block";
    private static final String SEAM = "Circuitry_Seam_Diamond";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final boolean[] removed = new boolean[2];
    private boolean gated;
    private MachinePermissions.Registration changes;

    FieldArmTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void schedule(int armed, int rate) {
        test.step(3, this::build);
        test.step(11, this::frames);
        test.step(armed, this::mount);
        test.step(armed + 10, this::start);
        test.step(armed + rate, this::intercept);
        test.step(armed + 4 * rate, this::first);
        test.step(armed + 8 * rate, this::second);
        new FieldRecoveryTests(test, world, x, y, z).schedule(armed + 10, rate);
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private FieldMachine machine(int dx, int dz) { return FieldMachines.at(world, x + dx, y, z + dz); }

    private void build() {
        put(20, 0, 16, FieldMachines.BREAKER);
        put(20, 0, 17, SEAM);
        for (int i : List.of(4, 12)) {
            put(i, 0, 4, FieldMachines.BREAKER);
            put(i, -1, 5, "Soil_Dirt_Tilled");
            put(i, 0, 5, "Plant_Crop_Wheat_Block_Eternal");
            put(i, 0, 16, FieldMachines.BREAKER);
            put(i, 0, 17, SEAM);
            put(i, 0, 22, FieldMachines.PLACER);
            for (int dx = -2; dx <= 2; dx++) for (int dz = 1; dz <= 5; dz++) {
                if (Math.abs(dx) == 2 || dz == 1 || dz == 5) put(i + dx, 0, 22 + dz, WorkArea.MARKER);
            }
        }
        for (int i : List.of(20, 26)) put(i, 0, 4, FieldMachines.FERTILIZER);
    }

    private void frames() {
        put(19, 0, 16, "Circuitry_Machine_Frame");
        put(21, 0, 16, "Circuitry_Machine_Frame");
        for (int i : List.of(4, 12)) {
            for (int row : List.of(4, 16)) {
                put(i - 1, 0, row, "Circuitry_Machine_Frame");
                put(i + 1, 0, row, "Circuitry_Machine_Frame");
            }
            test.expect(Blocks.setState(world, x + i, y, z + 5, "StageFinal"), "ripen wheat for field arm " + i);
        }
    }

    private void add(int dx, int dz, String name, String... parts) {
        String id = "Circuitry_" + name + "_Module";
        var mount = Direction.SOUTH;
        var rotation = ModulePlacement.rotation(mount);
        var pos = new Vector3i(x + dx, y, z + dz);
        test.expect(ModulePlacement.support(world, pos.x, y, pos.z, id, mount) == mount,
            name + " accepts the field support at " + dx + "/" + dz);
        if (parts.length == 0) {
            test.expect(Blocks.place(world, pos.x, y, pos.z, id, rotation), "install field " + name + " " + dx + "/" + dz);
            return;
        }
        var heart = new ItemStack(id).withMetadata("CircuitryFittings", Codec.STRING, String.join(",", parts));
        var built = MachineActor.consult(world, new UUID(0xada, dx), "Field test builder",
            user -> PretendPlayer.place(user, heart, pos, rotation));
        test.expect(built, "install a packed " + name + " behind a field extender at " + dx + "/" + dz);
    }

    private void mount() {
        for (int i : List.of(4, 12, 20, 26)) add(i, 3, "Extender");
        add(4, 2, "Heart", "Circuitry_Harvest_Module", "Circuitry_Range_Module");
        add(12, 2, "Cultivation");
        add(20, 2, "Heart", "Circuitry_Fluid_Module", "Circuitry_Range_Module");
        add(26, 2, "Irrigation");
        add(4, 15, "Yield");
        add(12, 15, "Specimen");
        add(20, 15, "Control");
        for (int i : List.of(4, 12)) {
            machine(i, 22).cycleSize();
            add(i, 21, "Extender");
        }
        add(4, 20, "Heart", "Circuitry_Range_Module", "Circuitry_Efficiency_Module");
        add(12, 20, "Range");
    }

    private void start() {
        var control = MachineModule.at(world, x + 20, y, z + 15);
        test.expect(control != null && control.select(world, x + 20, y, z + 15, ControlMode.LOW),
            "start the third Dig under an enabled control");
        var controlled = machine(20, 16);
        controlled.toggleCrops();
        controlled.cycleMode();
        controlled.setEnergy(5240);
        for (int i : List.of(4, 12)) {
            test.expect(HarvestCrops.select(world, x + i, y, z + 2, ONION)
                    && ONION.equals(HarvestCrops.selected(world, x + i, y, z + 2)),
                "choose Onion through the extended harvest socket " + i);
            test.expect(Inspector.inspect(world, x + i, y, z + 4).stream().anyMatch(line -> line.contains("Onion")),
                "the controller reports its extended filter " + i);
            machine(i, 4).setEnergy(5240);
            var head = machine(i, 16);
            head.toggleCrops();
            head.cycleMode();
            head.setEnergy(5240);
            test.expect(machine(i, 22).framed() && machine(i, 22).extended(), "the extended socket opens a Range plot " + i);
        }
        for (int i : List.of(20, 26)) {
            FluidPort port = FluidLookup.find(world, x + i, y, z + 2, Direction.NORTH);
            var field = machine(i, 4);
            var builder = i == 20 ? new UUID(0xada, i) : null;
            try (var protection = MachinePermissions.register(c -> c.world() == world && c.x() == x + i
                    && c.y() == y && c.z() == z + 3 && c.kind() == MachinePermissions.Kind.USE
                    && "Circuitry_Fluid_Module".equals(c.action()) && java.util.Objects.equals(c.builder(), builder)
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                test.expect(port != null && port.insert("Water", 100, false) == 0 && field.inlet().amount() == 0
                        && FluidLookup.find(world, x + i, y, z + 2, Direction.NORTH) == null,
                    "a protected extender closes the Heart or irrigation coupling to a Fertilizer " + i);
            }
            test.expect(port != null && port.insert("Water", 100, false) == 100 && field.inlet().amount() == 100,
                "the extended irrigation socket fills its Fertilizer " + i);
            boolean[] removed = {false};
            try (var change = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x + i && c.y() == y && c.z() == z + 4 && !removed[0]
                        && c.kind() == MachinePermissions.Kind.USE && "Circuitry_Fluid_Module".equals(c.action())) {
                    removed[0] = true;
                    put(i, 0, 3, "air");
                }
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(port != null && port.insert("Water", 100, false) == 0 && removed[0] && field.inlet().amount() == 100,
                    "a support removed during the final fluid check cancels the Fertilizer delivery " + i);
            }
            if (!removed[0]) put(i, 0, 3, "air");
            test.expect(port == null || port.insert("Water", 100, false) == 0 && field.inlet().amount() == 100,
                "the stale irrigation handle closes immediately on disconnection " + i);
        }
    }

    private void intercept() {
        changes = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK && c.y() == y && c.z() == z + 17) {
                int i = c.x() - x;
                if (i == 20 && !gated && machine(20, 16).working()) {
                    var control = MachineModule.at(world, x + 20, y, z + 15);
                    gated = control.select(world, x + 20, y, z + 15, ControlMode.HIGH);
                }
                if (i == 4 || i == 12) {
                    int slot = i == 4 ? 0 : 1;
                    if (!removed[slot] && machine(i, 16).working()) {
                        removed[slot] = true;
                        put(i, 0, 15, "air");
                    }
                }
            }
            return MachinePermissions.Decision.PASS;
        });
    }

    private void first() {
        changes.close();
        var controlled = machine(20, 16);
        test.expect(gated && controlled.getAmount() == 5240 && controlled.output().isEmpty()
                && SEAM.equals(Blocks.type(world, x + 20, y, z + 17).getId()),
            "switching the Control module to its inactive input at contact stops a stale stroke");
        var control = MachineModule.at(world, x + 20, y, z + 15);
        test.expect(control.select(world, x + 20, y, z + 15, ControlMode.LOW), "reopen the third Dig");
        for (int i : List.of(4, 12)) {
            var head = machine(i, 16);
            test.expect(removed[i == 4 ? 0 : 1] && head.getAmount() == 5240 && head.output().isEmpty()
                    && SEAM.equals(Blocks.type(world, x + i, y, z + 17).getId()),
                "removing the fitting in the final permission hook stops a stale stroke " + i);
            var farm = machine(i, 4);
            test.expect(farm.getAmount() == 5240 && farm.output().isEmpty()
                    && "StageFinal".equals(Blocks.state(world, x + i, y, z + 5)),
                "the extended Onion filter keeps ripe wheat in place " + i);
            test.expect(HarvestCrops.select(world, x + i, y, z + 2, WHEAT), "open the extended Wheat filter " + i);
            put(i, 0, 21, "air");
        }
    }

    private void second() {
        var controlled = machine(20, 16);
        test.expect(controlled.getAmount() == 0 && Blocks.type(world, x + 20, y, z + 17) == BlockType.EMPTY
                && Containers.stacks(controlled.output()).equals(List.of(new ItemStack("Rock_Gem_Diamond"))),
            "reopened control permits exactly one paid stroke");
        for (int i : List.of(4, 12)) {
            var head = machine(i, 16);
            test.expect(head.getAmount() == 0 && Blocks.type(world, x + i, y, z + 17) == BlockType.EMPTY
                    && Containers.stacks(head.output()).equals(List.of(new ItemStack("Rock_Gem_Diamond"))),
                "a later ordinary stroke yields exactly one diamond " + i);
            var farm = machine(i, 4);
            test.expect(farm.getAmount() == 0 && !farm.output().isEmpty()
                    && "Stage1".equals(Blocks.state(world, x + i, y, z + 5)),
                "the matching extended filter permits one Wheat pick " + i);
            test.expect(!machine(i, 22).extended(), "disconnecting the arm closes the Range plot " + i);
        }
    }
}
