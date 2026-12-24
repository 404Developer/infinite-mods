package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldDevice;
import com.hytaleinfinite.circuitry.accelerator.QuantumResearch;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.ArcanePage;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.arcane.SoulPage;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.ui.AcceleratorPage;
import com.hytaleinfinite.circuitry.ui.ResearchPage;
import com.hytaleinfinite.circuitry.ui.UpgradeLabPage;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Use each real station screen, then exercise the same faces as an item pipe. */
record StationFaceTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> STATIONS = List.of(Accelerators.ID, Accelerators.RESEARCH,
        Augmentations.RESEARCH, Augmentations.AUGMENTATION, Augmentations.ARCANE, ArcaneMachines.LOOM,
        SoulMachine.CRUCIBLE, SoulMachine.INFUSER, SoulMachine.BEACON);
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final List<String> LINES = List.of(Accelerators.ID, Augmentations.RESEARCH,
        ArcaneMachines.LOOM, SoulMachine.INFUSER);
    private static final ItemStack PRODUCT = new ItemStack("Ingredient_Bar_Iron");
    private Vector3i position(int n) { return new Vector3i(x + 6 * (n % 5), y, z + 8 * (n / 5)); }

    void run(PretendPlayer player, Runnable next) {
        for (int i = 0; i < STATIONS.size(); i++) {
            var at = position(i);
            test.place(at.x, at.y, at.z, STATIONS.get(i), UP);
            test.place(at.x, at.y - 1, at.z + 3, "Rock_Stone", UP);
        }
        test.later(6, () -> {
            for (int i = 0; i < STATIONS.size(); i++) {
                var at = position(i);
                for (var site : Assemblies.of(world).missing(at.x, at.y, at.z)) {
                    long part = site.pos();
                    test.place(BlockPos.x(part), BlockPos.y(part), BlockPos.z(part), site.part(), UP);
                }
            }
            test.later(4 * world.getTps(), () -> visit(player, 0, next));
        });
    }

    private ItemPorts machine(String name, Vector3i at) {
        return switch (name) {
            case Accelerators.ID -> Accelerators.at(world, at.x, at.y, at.z);
            case Accelerators.RESEARCH -> Accelerators.research(world, at.x, at.y, at.z);
            case Augmentations.RESEARCH, Augmentations.ARCANE, Augmentations.AUGMENTATION ->
                Augmentations.at(world, at.x, at.y, at.z);
            case ArcaneMachines.LOOM -> ArcaneMachines.at(world, at.x, at.y, at.z);
            default -> SoulMachines.at(world, at.x, at.y, at.z);
        };
    }

    private BlockScreen open(String name, Vector3i at, PretendPlayer player) {
        var who = player.ref();
        return switch (name) {
            case Accelerators.ID -> AcceleratorPage.open(who, world, at);
            case Accelerators.RESEARCH -> ResearchPage.open(who, world, at);
            case Augmentations.AUGMENTATION -> UpgradeLabPage.open(who, world, at, false);
            case Augmentations.RESEARCH, Augmentations.ARCANE -> UpgradeLabPage.open(who, world, at, true);
            case ArcaneMachines.LOOM -> ArcanePage.open(who, world, at, ArcaneMachine.Kind.RUNE);
            default -> SoulPage.open(who, world, at);
        };
    }

    private void visit(PretendPlayer player, int n, Runnable done) {
        if (n == STATIONS.size()) {
            drivePipes(done);
            return;
        }
        var name = STATIONS.get(n);
        var at = position(n);
        player.stand(at.x + .5, at.y, at.z + 3.5);
        var page = open(name, at, player);
        var device = machine(name, at);
        Runnable next = () -> {
            if (player.hasPage()) player.dismiss();
            test.later(3, () -> visit(player, n + 1, done));
        };
        if (!test.expect(page != null && device != null && Assemblies.isReady(world, at.x, at.y, at.z),
                "open the fitted item controls of " + name)) {
            next.run();
            return;
        }
        player.open(page);
        boolean closed = device instanceof SoulMachine || device instanceof ArcaneMachine;
        test.later(3, () -> {
            test.expect(player.hasPage() && "Split faces".equals(player.text("ItemFaces #Caption")),
                "saved defaults keep separate faces on " + name);
            if (closed) {
                test.expect(!port(at, UP).canInsert(), "a face selection cannot open sealed pipes on " + name);
                player.click("Pipes");
            }
        });
        test.later(7, () -> {
            var bottom = port(at, DOWN);
            test.expect(port(at, UP).canInsert() && !bottom.canInsert(), "split loading still respects direction on " + name);
            var veto = MachinePermissions.register(contact -> contact.world() == world && contact.x() == at.x
                && contact.y() == y && contact.z() == at.z && "ItemFaces".equals(contact.product())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            player.click("ItemFaces");
            test.later(4, () -> {
                veto.close();
                test.expect(!port(at, DOWN).canInsert(), "a denied face edit leaves " + name + " split");
                player.click("ItemFaces");
                test.later(4, () -> {
                    test.expect("All faces".equals(player.text("ItemFaces #Caption")) && !bottom.canInsert(),
                        "the title control opens a new route on " + name);
                    exercise(name, at, player, device);
                    save(name, device);
                    var held = port(at, DOWN);
                    player.click("ItemFaces");
                    test.later(4, () -> {
                        test.expect(!port(at, DOWN).canInsert(), "restore split pipes on " + name);
                        player.click("ItemFaces");
                        test.later(4, () -> {
                            test.expect(!held.canInsert() && port(at, DOWN).canInsert(),
                                "switching away and back retires the old route on " + name);
                            next.run();
                        });
                    });
                });
            });
        });
    }

    private ItemPort port(Vector3i at, Direction side) {
        return ItemLookup.find(world, at.x, at.y, at.z, side);
    }

    private ItemStack supply(String name) {
        return switch (name) {
            case Accelerators.ID, Accelerators.RESEARCH -> new ItemStack("Circuitry_Prism_Wafer");
            case Augmentations.AUGMENTATION -> new ItemStack(Augment.MAGNET.item());
            case Augmentations.RESEARCH, Augmentations.ARCANE -> Augment.MAGNET.ingredients()[0].withQuantity(1);
            case ArcaneMachines.LOOM -> new ItemStack("Tool_Pickaxe_Iron");
            case SoulMachine.BEACON -> new ItemStack(SoulMachine.BLOOM);
            default -> new ItemStack("Weapon_Sword_Iron");
        };
    }

    private SimpleItemContainer input(ItemPorts device) {
        return switch (device) {
            case FieldDevice f -> f.input();
            case Lab lab -> lab.input();
            case ArcaneMachine m -> m.input();
            case SoulMachine m -> m.input();
            default -> throw new AssertionError(device);
        };
    }

    private SimpleItemContainer output(ItemPorts device) {
        return switch (device) {
            case FieldDevice f -> f.output();
            case Lab lab -> lab.output();
            case ArcaneMachine m -> m.output();
            case SoulMachine m -> m.output();
            default -> throw new AssertionError(device);
        };
    }

    private void exercise(String name, Vector3i at, PretendPlayer player, ItemPorts device) {
        var ingredient = supply(name);
        var input = input(device);
        var output = output(device);
        for (var side : Direction.ALL) {
            var label = name + " · " + side;
            var port = port(at, side);
            boolean accepted = port != null && port.canInsert() && port.canInsertAll(List.of(ingredient))
                && port.insert(ingredient, true) == 1 && input.isEmpty() && port.insert(ingredient, false) == 1;
            test.expect(accepted, "station accepts one paid input on " + label);
            if (!accepted) continue;
            test.expect(port.outputsOnly().extract(1, s -> true, false) == null,
                "ordinary collection leaves the ingredient on " + label);
            if (!name.equals(SoulMachine.BEACON)) {
                output.setItemStackForSlot((short) 0, PRODUCT, false);
                test.expect(PRODUCT.equals(port.outputsOnly().extract(1, s -> true, true))
                        && PRODUCT.equals(port.extract(1, s -> true, false)) && output.isEmpty(),
                    "station releases the finished product first on " + label);
            }
            if (device instanceof Lab || device instanceof SoulMachine) {
                test.expect(ingredient.equals(port.extract(1, ingredient::equals, false)) && input.isEmpty(),
                    "a targeted recovery returns just the idle input on " + label);
            } else {
                test.expect(port.extract(1, s -> true, false) == null && !input.isEmpty(),
                    "the ingredient stays inside a production tray on " + label);
                input.clear();
            }
        }
        for (long part : Assemblies.parts(world, BlockPos.pack(at.x, at.y, at.z))) {
            for (var side : Direction.ALL) {
                var linked = ItemLookup.find(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part), side);
                test.expect(linked != null && linked.insert(ingredient, true) == 1,
                    "the fitted part of " + name + " shares its controller face " + side);
            }
        }
        if (!name.equals(SoulMachine.BEACON)) lateClaim(player, at, name, output);
    }

    // Wire up a real horizontal feed and pickup for each controller family. The unloaded
    // station must keep its input, even while a second unfiltered pipe drains its output.
    private void drivePipes(Runnable done) {
        for (String name : LINES) {
            var at = position(STATIONS.indexOf(name));
            for (int offset : List.of(-1, 1)) {
                test.place(at.x, y - 1, at.z + 2 * offset, "Rock_Stone", UP);
                test.place(at.x, y, at.z + 2 * offset, CHEST, UP);
                test.place(at.x, y, at.z + offset, "Circuitry_Item_Pipe", UP);
            }
        }
        test.later(12, () -> {
            for (String name : LINES) {
                var at = position(STATIONS.indexOf(name));
                for (int offset : List.of(-1, 1)) {
                    PipeInteraction.adjust(world, at.x, y, at.z + offset, new BlockHit(NORTH, 0, 0, -.5));
                    test.expect(ItemPipe.at(world, at.x, y, at.z + offset).pulls(NORTH),
                        "set a horizontal pipe to pull at " + name + " · " + offset);
                }
                output(machine(name, at)).setItemStackForSlot((short) 0, PRODUCT, false);
                var chest = ItemLookup.find(world, at.x, y, at.z - 2, SOUTH);
                test.expect(chest.insert(supply(name), false) == 1, "stock the side feed at " + name);
            }
            test.later(3 * world.getTps(), () -> {
                delivered("before shutdown");
                done.run();
            });
        });
    }

    private void delivered(String phase) {
        for (String name : LINES) {
            var at = position(STATIONS.indexOf(name));
            var host = machine(name, at);
            var source = ItemLookup.find(world, at.x, y, at.z - 2, SOUTH);
            var chest = ItemLookup.find(world, at.x, y, at.z + 2, NORTH);
            test.expect(host != null && source != null && chest != null && source.extract(64, i -> true, true) == null
                    && supply(name).equals(input(host).getItemStack((short) 0)) && output(host).isEmpty()
                    && PRODUCT.equals(chest.extract(64, i -> true, true)) && chest.extract(64, i -> !PRODUCT.equals(i), true) == null,
                "real side pipes leave the input and collect one product at " + name + " " + phase);
        }
    }

    void resume(UUID operator) {
        for (int i = 0; i < STATIONS.size(); i++) {
            var name = STATIONS.get(i);
            var at = position(i);
            for (var side : Direction.ALL) {
                var view = port(at, side);
                test.expect(view != null && view.canInsert() && (name.equals(SoulMachine.BEACON) || view.canExtract()),
                    "unattended item routing resumes at " + name + " · " + side);
            }
            try (var deny = MachinePermissions.register(c -> c.world() == world && c.x() == at.x && c.y() == y
                    && c.z() == at.z && operator.equals(c.builder())
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                var view = port(at, DOWN);
                test.expect(view != null && !view.canInsert(), "saved routes still answer to the operator's claim at " + name);
            }
        }
        delivered("after restart");
    }

    private void lateClaim(PretendPlayer player, Vector3i at, String name, SimpleItemContainer output) {
        var port = port(at, UP).outputsOnly();
        output.setItemStackForSlot((short) 0, PRODUCT, false);
        boolean[] denied = {false};
        try (var claim = MachinePermissions.register(c -> denied[0] && c.world() == world
                && c.x() == at.x && c.y() == y && c.z() == at.z && player.ref().getUuid().equals(c.builder())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            var stolen = port.extract(1, s -> denied[0] = true, false);
            test.expect(denied[0] && stolen == null && !port.canExtract() && !output.isEmpty(),
                "a revoked route protects the advertised item on " + name);
        }
        test.expect(PRODUCT.equals(port.extract(1, s -> true, false)) && output.isEmpty(),
            "restoring access releases one product on " + name);
    }

    private void save(String name, ItemPorts device) {
        switch (device) {
            case Accelerator a -> checkSave(name, Accelerator.CODEC, a.clone());
            case QuantumResearch lab -> checkSave(name, QuantumResearch.CODEC, lab.clone());
            case Lab lab -> checkSave(name, Lab.CODEC, lab.clone());
            case ArcaneMachine m -> checkSave(name, ArcaneMachine.CODEC, m.clone());
            case SoulMachine m -> checkSave(name, SoulMachine.CODEC, m.clone());
            default -> throw new AssertionError(device);
        }
    }

    private <T extends ItemPorts> void checkSave(String name, BuilderCodec<T> codec, T copy) {
        var data = codec.encode(copy, new ExtraInfo()).asDocument();
        var saved = codec.decode(data, new ExtraInfo());
        data.remove("AllFacesBy");
        var old = codec.decode(data, new ExtraInfo());
        test.expect(copy.port(DOWN).canInsert() && saved.port(DOWN).canInsert() && !old.port(DOWN).canInsert(),
            "item routing survives cloning and reload while old saves stay split on " + name);
    }
}
