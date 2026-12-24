package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import java.util.ArrayDeque;
import java.util.Queue;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Deposit using the same inventory, mounted parts and controls as a player on a running server. */
record FluidDepositTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PUMP = "Circuitry_Fluid_Pump";
    private static final ItemStack WATER = new ItemStack(FluidContainers.WATER);
    private static final ItemStack EMPTY = new ItemStack(FluidContainers.EMPTY);

    private static InventoryComponent.Hotbar bar(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    private static void hold(PretendPlayer visitor, ItemStack stack) {
        var hand = bar(visitor);
        hand.getInventory().setItemStackForSlot(hand.getActiveSlot(), stack, false);
    }

    private static ItemStack hand(PretendPlayer visitor) {
        var hand = bar(visitor);
        return hand.getInventory().getItemStack(hand.getActiveSlot());
    }

    private void build(int dx, int dz, String id) {
        test.place(x + dx, y, z + dz, id, UP);
        for (var part : Assemblies.of(world).missing(x + dx, y, z + dz)) {
            long p = part.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
        }
    }

    void run(PretendPlayer visitor, Runnable then) {
        var visit = new StorageScreenTests.Visit(visitor, then);
        test.place(x, y, z, PUMP, UP);
        build(5, 0, FieldMachines.FERTILIZER);
        build(10, 0, Transmission.STATION);
        build(15, 0, SteamTurbines.TURBINE);
        build(0, 7, CompactGenerators.LAVA);
        build(6, 7, PoweredMachine.CENTRIFUGE);
        test.place(x + 6, y, z + 8, "Circuitry_Fluid_Attachment", UP);
        build(12, 7, FluidProcessors.CHILLER);
        build(18, 7, FluidProcessors.REFINERY);
        build(12, 13, CompactGenerators.LAVA);
        build(18, 13, FluidProcessors.TAINTED);
        test.later(5 * world.getTps() + 24, () -> {
            var face = CompactGenerators.socketFace(world, x, y, z + 7);
            test.expect(Blocks.place(world, x + 10, y - 1, z, "Circuitry_Fluid_Module", ModulePlacement.rotation(UP)),
                "mount the station liquid option");
            for (int dy = 0; dy < 2; dy++) {
                test.expect(Blocks.place(world, x + face.dx, y + dy, z + 7 + face.dz, SteamTurbines.BOILER,
                    ModulePlacement.rotation(face.opposite())), "mount a water jacket for hand deposits");
            }
            pump(visitor);
            test.later(12, () -> gauges(visitor, visit));
        });
    }

    private void pump(PretendPlayer visitor) {
        var pos = new Vector3i(x, y, z);
        var ref = visitor.ref().getReference();
        visitor.stand(x + .5, y + 1, z + 1.5);
        var pump = FluidPump.at(world, x, y, z);
        var port = pump.fluidPort(null);
        hold(visitor, new ItemStack(LiquidMeasure.WATER));
        boolean[] seen = {false};
        try (var rule = MachinePermissions.register(c -> {
            if (c.world() != world || c.x() != x || c.y() != y || c.z() != z) return MachinePermissions.Decision.PASS;
            seen[0] = visitor.ref().getUuid().equals(c.builder()) && !StorageUse.use(world, ref, pos, false);
            return MachinePermissions.Decision.DENY;
        })) {
            test.expect(!StorageUse.use(world, ref, pos, false) && seen[0] && port.amount() == 0
                && LiquidMeasure.WATER.equals(hand(visitor).getItemId()), "veto a pump deposit and recursive policy entry");
        }
        var running = Blocks.type(world, x, y, z).getBlockForState("Running");
        test.expect(running != null && running.getInteractions() != null && running.getInteractions().get(InteractionType.Use) != null,
            "the running pump retains its Use action");
        var hotbar = bar(visitor);
        var control = new BareControlTests(test, world, visitor, hotbar, hotbar.getActiveSlot(), pos);
        test.expect(control.use() && port.amount() == 1000 && pump.getAmount() == 0
            && LiquidMeasure.BUCKET.equals(hand(visitor).getItemId()),
            "the registered pump Use action consumes a water bucket without a powered stroke");
        hold(visitor, new ItemStack(FluidContainers.LAVA));
        test.expect(!StorageUse.use(world, ref, pos, false) && port.amount() == 1000
            && FluidContainers.LAVA.equals(hand(visitor).getItemId()), "a pump refuses a different liquid without losing the offer");
        hold(visitor, EMPTY);
        test.expect(StorageUse.use(world, ref, pos, false) && port.amount() == 0 && WATER.equals(hand(visitor)),
            "the pump returns one measured canister");
        try (var rule = MachinePermissions.register(c -> {
            hold(visitor, new ItemStack(FluidContainers.LAVA));
            return MachinePermissions.Decision.PASS;
        })) {
            test.expect(!StorageUse.use(world, ref, pos, false) && port.amount() == 0
                && FluidContainers.LAVA.equals(hand(visitor).getItemId()), "recheck the pump hand after a policy callback");
        }
    }

    private record Case(int dx, int dz, String id, String button, FluidPort tank, String fluid, int productCapacity) {
        Case(int dx, int dz, String id, String button, FluidPort tank, String fluid) {
            this(dx, dz, id, button, tank, fluid, 0);
        }
    }

    private void gauges(PretendPlayer player, StorageScreenTests.Visit visit) {
        var rotor = SteamTurbines.at(world, x + 15, y, z);
        rotor.setEnergy(rotor.getCapacity());
        var drone = Transmission.at(world, x + 10, y, z);
        var furnace = CompactGenerators.at(world, x, y, z + 7);
        furnace.setEnergy(furnace.getCapacity());
        var jacket = SteamTurbines.boilerReturn(world, x, y, z + 7, false, false);
        if (!test.expect(jacket != null && jacket.capacity() == 16_000 && drone.fluidEnabled(),
                "both mounted jackets and the fluid drone are online")) {
            visit.finish();
            return;
        }
        var entries = new ArrayDeque<Case>();
        entries.add(new Case(5, 0, FieldMachines.FERTILIZER, "CollectWater", FieldMachines.at(world, x + 5, y, z).inlet(), "MineralSlurry"));
        entries.add(new Case(10, 0, Transmission.STATION, "CollectSend", drone.sendTank(), "Water"));
        entries.add(new Case(15, 0, SteamTurbines.TURBINE, "CollectSteam", rotor.steam(), "Steam"));
        entries.add(new Case(0, 7, CompactGenerators.LAVA, "CollectWater", jacket, "Water"));
        entries.add(new Case(6, 7, PoweredMachine.CENTRIFUGE, "CollectFeed", FluidAttachment.at(world, x + 6, y, z + 8), "Water"));
        entries.add(new Case(12, 7, FluidProcessors.CHILLER, "CollectFeedLevel", FluidProcessors.at(world, x + 12, y, z + 7).inlet(), "Water"));
        entries.add(new Case(18, 7, FluidProcessors.REFINERY, "CollectFeed", FluidProcessors.at(world, x + 18, y, z + 7).inlet(), "CrudeOil"));
        var lava = CompactGenerators.at(world, x + 12, y, z + 13);
        lava.setEnergy(lava.getCapacity());
        entries.add(new Case(12, 13, CompactGenerators.LAVA, "CollectFuelAmount", lava.fuelReturn(), "Lava"));
        entries.add(new Case(15, 0, SteamTurbines.TURBINE, "CollectWater", rotor.water(), "Water", 8000));
        entries.add(new Case(0, 7, CompactGenerators.LAVA, "CollectSteam",
            SteamTurbines.boilerReturn(world, x, y, z + 7, false, true), "Steam", 16_000));
        entries.add(new Case(6, 7, PoweredMachine.CENTRIFUGE, "CollectProduct",
            PoweredMachines.at(world, x + 6, y, z + 7).fluidPort(null), "Biofuel", 16_000));
        entries.add(new Case(18, 7, FluidProcessors.REFINERY, "CollectBase",
            FluidProcessors.at(world, x + 18, y, z + 7).outlet(0), "HeavyOil", 8000));
        entries.add(new Case(18, 13, FluidProcessors.TAINTED, "CollectBase",
            FluidProcessors.at(world, x + 18, y, z + 13).outlet(0), "Naphtha", 16_000));
        next(player, visit, entries);
    }

    private boolean open(PretendPlayer player, StorageScreenTests.Visit visit, String id, Vector3i pos) {
        if (!FieldMachines.FERTILIZER.equals(id)) return visit.open(world, id, pos);
        player.stand(pos.x + .5, pos.y + 2, pos.z + .5);
        var page = FieldPage.fertilizer(player.ref(), world, pos);
        if (page == null) return false;
        player.open(page);
        return true;
    }

    private void next(PretendPlayer player, StorageScreenTests.Visit visit, Queue<Case> entries) {
        var c = entries.poll();
        if (c == null) {
            paid(player, visit);
            return;
        }
        var pos = new Vector3i(x + c.dx, y, z + c.dz);
        var full = FluidContainers.fill(EMPTY, c.fluid);
        hold(player, full);
        test.expect(full != null && open(player, visit, c.id, pos), "open the inlet gauge on " + c.id);
        test.later(5, () -> player.click(c.button));
        test.later(10, () -> {
            test.expect(EMPTY.equals(hand(player)) && c.tank.amount() == 1000 && c.fluid.equals(c.tank.fluid()),
                c.id + " accepts one " + c.fluid + " canister through " + c.button + ", saw " + c.tank.amount());
            var shell = new ItemStack(PortableTank.SMALL);
            var tank = PortableTank.unpack(shell);
            tank.insert(c.fluid, 35, false);
            hold(player, tank.write(shell));
        });
        test.later(15, () -> player.click(c.button));
        test.later(20, () -> {
            var tank = PortableTank.unpack(hand(player));
            test.expect(tank != null && tank.amount() == 1035 && c.tank.amount() == 0 && c.fluid.equals(tank.fluid()),
                c.id + " still tops up a partial tank from the chosen gauge");
            Runnable advance = () -> {
                player.dismiss();
                test.later(3, () -> next(player, visit, entries));
            };
            if (c.productCapacity > 0) bounds(player, c, full, advance);
            else advance.run();
        });
    }

    private static ItemStack supply(String fluid) {
        var shell = new ItemStack(PortableTank.LARGE);
        var stock = PortableTank.unpack(shell);
        stock.insert(fluid, stock.capacity(), false);
        return stock.write(shell);
    }

    private void bounds(PretendPlayer player, Case c, ItemStack full, Runnable then) {
        var wrong = FluidContainers.fill(EMPTY, "Milk");
        hold(player, wrong);
        test.later(5, () -> player.click(c.button));
        test.later(10, () -> {
            test.expect(wrong.equals(hand(player)) && c.tank.amount() == 0 && !c.tank.canInsert()
                    && c.tank.insert(c.fluid, 1000, false) == 0, c.id + " rejects the wrong product and stays output only for pipes");
            hold(player, supply(c.fluid));
        });
        test.later(15, () -> player.click(c.button));
        test.later(20, () -> {
            var left = PortableTank.unpack(hand(player));
            test.expect(left != null && left.amount() == PortableTank.REINFORCED - c.productCapacity
                    && c.tank.amount() == c.productCapacity && c.fluid.equals(c.tank.fluid()),
                c.id + " takes exactly its product capacity from the selected reservoir");
            hold(player, full);
        });
        test.later(25, () -> player.click(c.button));
        test.later(30, () -> {
            test.expect(full.equals(hand(player)) && c.tank.amount() == c.productCapacity
                    && c.tank.extract(c.fluid, Integer.MAX_VALUE, false) == c.productCapacity && c.tank.amount() == 0,
                c.id + " returns a refused full measure intact and releases the existing stock only once");
            then.run();
        });
    }

    private void paid(PretendPlayer player, StorageScreenTests.Visit visit) {
        var bowl = PoweredMachines.at(world, x + 6, y, z + 7);
        var tower = FluidProcessors.at(world, x + 18, y, z + 7);
        var fuel = CompactGenerators.at(world, x, y, z + 7);
        var rotor = SteamTurbines.at(world, x + 15, y, z);
        test.expect(bowl.getAmount() == 0 && tower.getAmount() == 0 && fuel.getAmount() == fuel.getCapacity()
                && rotor.getAmount() == rotor.getCapacity() && tower.inlet().amount() == 0 && rotor.steam().amount() == 0
                && FluidProcessors.at(world, x + 18, y, z + 13).inlet().amount() == 0
                && SteamTurbines.boilerReturn(world, x, y, z + 7, false, false).amount() == 0,
            "returning products bypasses no energy cost and changes no unrelated feed");
        hold(player, supply("CrudeOil"));
        test.expect(visit.open(world, PoweredMachine.CENTRIFUGE, new Vector3i(x + 6, y, z + 7)), "open a paid separator");
        bowl.input().setItemStackForSlot((short) 0, new ItemStack("Rock_Shale_Cobble"));
        bowl.setEnergy(50_000);
        test.later(6, () -> player.click("CollectProduct"));
        test.later(11, () -> {
            var left = PortableTank.unpack(hand(player));
            test.expect(left != null && left.amount() == PortableTank.REINFORCED - 15_750
                    && bowl.fluidPort(null).amount() == 15_750 && bowl.progressShare() > 0,
                "a paid separator keeps 250 mB free for the shale co-product");
            player.dismiss();
        });
        test.later(15, () -> {
            hold(player, supply("HeavyOil"));
            test.expect(visit.open(world, FluidProcessors.REFINERY, new Vector3i(x + 18, y, z + 7))
                    && tower.inlet().insert("CrudeOil", 1000, false) == 1000 && tower.select("oil"),
                "start a paid single-deck fraction");
            tower.setEnergy(50_000);
        });
        test.later(21, () -> player.click("CollectBase"));
        test.later(26, () -> {
            var left = PortableTank.unpack(hand(player));
            test.expect(left != null && left.amount() == PortableTank.REINFORCED - 7000
                    && tower.outlet(0).amount() == 7000 && tower.progressShare() > 0,
                "the short tower reserves both halves of its 1000 mB combined product");
            player.dismiss();
        });
        test.later(4 * world.getTps() + 25, () -> {
            test.expect(bowl.input().isEmpty() && bowl.fluidPort(null).amount() == 16_000 && !bowl.output().isEmpty()
                    && tower.outlet(0).amount() == 8000 && tower.inlet().amount() == 0
                    && bowl.getAmount() < 50_000 && tower.getAmount() < 50_000,
                "the real cycles consume inputs and energy and publish into both reservations");
            protections(player, visit);
        });
    }

    private static ItemStack sample(String valve) {
        var shell = new ItemStack(PortableTank.SMALL);
        var tank = PortableTank.unpack(shell);
        tank.insert("Water", 175, false);
        var saved = PortableTank.CODEC.encode(tank, new ExtraInfo()).asDocument();
        saved.put("Valve", new BsonString(valve));
        return PortableTank.CODEC.decode(saved, new ExtraInfo()).write(shell);
    }

    private void jacket(PretendPlayer player, StorageScreenTests.Visit visit) {
        var face = CompactGenerators.socketFace(world, x, y, z + 7);
        int a = x + face.dx, b = z + 7 + face.dz;
        var first = SteamTurbines.boiler(world, a, y, b).water();
        var other = SteamTurbines.boiler(world, a, y + 1, b).water();
        var sealed = sample("Off");
        hold(player, sealed);
        test.expect(visit.open(world, CompactGenerators.LAVA, new Vector3i(x, y, z + 7)), "open the paired jackets");
        test.later(5, () -> player.click("CollectWater"));
        test.later(10, () -> {
            test.expect(sealed.equals(hand(player)) && first.amount() + other.amount() == 0,
                "a shut valve cannot supply either jacket");
            hold(player, sample("Export"));
        });
        test.later(15, () -> player.click("CollectWater"));
        test.later(20, () -> {
            var tank = PortableTank.unpack(hand(player));
            test.expect(tank != null && tank.amount() == 0 && first.amount() == 175 && other.amount() == 0,
                "an export-only portable tank pays its exact remaining volume");
            first.insert("Water", 7_325, false);
            hold(player, WATER);
        });
        test.later(25, () -> {
            boolean[] seen = {false};
            var gate = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != a || c.y() != y + 1 || c.z() != b
                        || !SteamTurbines.BOILER.equals(c.action()) || !"Water".equals(c.product()))
                    return MachinePermissions.Decision.PASS;
                seen[0] = player.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            });
            player.click("CollectWater");
            test.later(4, () -> {
                gate.close();
                test.expect(seen[0] && first.amount() == 7500 && other.amount() == 0 && WATER.equals(hand(player)),
                    "a denied jacket prevents spending an indivisible canister that only partly fits the other");
                player.click("CollectWater");
            });
        });
        test.later(35, () -> {
            test.expect(first.amount() == 8000 && other.amount() == 500 && EMPTY.equals(hand(player)),
                "a whole canister can pay two authorized jackets together");
            hold(player, WATER);
        });
        test.later(40, () -> {
            var swap = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == a && c.y() == y + 1 && c.z() == b
                        && SteamTurbines.BOILER.equals(c.action()) && "Water".equals(c.product()))
                    Blocks.place(world, a, y + 1, b, "air", UP);
                return MachinePermissions.Decision.PASS;
            });
            player.click("CollectWater");
            test.later(5, () -> {
                swap.close();
                test.expect(SteamTurbines.boiler(world, a, y + 1, b) == null && other.amount() == 500 && WATER.equals(hand(player)),
                    "detaching the receiver during authorization does not debit the hand or refill the old receiver");
                player.dismiss();
                test.later(3, visit::finish);
            });
        });
    }

    private void protections(PretendPlayer player, StorageScreenTests.Visit visit) {
        var tank = FieldMachines.at(world, x + 5, y, z).inlet();
        hold(player, WATER);
        test.expect(open(player, visit, FieldMachines.FERTILIZER, new Vector3i(x + 5, y, z)), "open the fertilizer before a veto");
        test.later(5, () -> {
            boolean[] seen = {false};
            var rule = MachinePermissions.register(c -> {
                if (!"CollectWater".equals(c.product())) return MachinePermissions.Decision.PASS;
                seen[0] = player.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            });
            player.click("CollectWater");
            test.later(4, () -> {
                rule.close();
                test.expect(seen[0] && tank.amount() == 0 && WATER.equals(hand(player)), "a changed claim vetoes a pour after opening");
                var swap = MachinePermissions.register(c -> {
                    if ("CollectWater".equals(c.product())) hold(player, new ItemStack(FluidContainers.LAVA));
                    return MachinePermissions.Decision.PASS;
                });
                player.click("CollectWater");
                test.later(4, () -> {
                    swap.close();
                    test.expect(tank.amount() == 0 && FluidContainers.LAVA.equals(hand(player).getItemId()),
                        "a hand swap during authorization cancels both sides of a pour");
                    player.dismiss();
                    test.later(3, () -> jacket(player, visit));
                });
            });
        });
    }
}
