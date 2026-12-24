package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.RefineryChamber;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two independent chamber valves, a real supply pipe and a paid batch. */
record ChamberDepositTests(SelfTest test, World world, int x, int y, int z) {
    private static final String OPTION = "DeckFlow";
    private static final ItemStack WATER = new ItemStack(FluidContainers.WATER);
    private static final ItemStack EMPTY = new ItemStack(FluidContainers.EMPTY);

    private FluidProcessor tower() { return FluidProcessors.at(world, x, y, z); }
    private FluidPort deck(int index) { return FluidLookup.find(world, x + 1, y + index + 1, z, EAST); }

    private void open(PretendPlayer player, int index) {
        player.stand(x + .5, y + 2, z + 2.5);
        var page = ProcessingPage.refinery(player.ref(), world, new Vector3i(x, y + index + 1, z));
        test.expect(page != null, "open the fitted chamber " + index);
        if (page != null) player.open(page);
    }

    private static InventoryComponent.Hotbar bar(PretendPlayer player) {
        var ref = player.ref().getReference();
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    private static void hold(PretendPlayer player, ItemStack stack) {
        var hand = bar(player);
        hand.getInventory().setItemStackForSlot(hand.getActiveSlot(), stack, false);
    }

    private static ItemStack hand(PretendPlayer player) {
        var hand = bar(player);
        return hand.getInventory().getItemStack(hand.getActiveSlot());
    }

    void run(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        test.place(x, y, z, FluidProcessors.REFINERY, UP);
        for (int height = 2; height <= 3; height++) test.place(x, y + height, z, FluidProcessors.CHAMBER, UP);
        for (int height : new int[]{y, y + 2, y + 3}) {
            for (var cell : Assemblies.of(world).missing(x, height, z)) {
                test.place(BlockPos.x(cell.pos()), BlockPos.y(cell.pos()), BlockPos.z(cell.pos()), cell.part(), UP);
            }
        }
        test.later(5 * world.getTps() + 25, () -> {
            test.place(x + 2, y + 2, z, "Circuitry_Fluid_Pipe", UP);
            test.place(x + 3, y + 2, z, "Circuitry_Fluid_Pump", UP);
            test.later(8, () -> menu(player, visit));
        });
    }

    private void menu(PretendPlayer player, StorageScreenTests.Visit visit) {
        var previous = deck(1);
        var supply = FluidPump.at(world, x + 3, y + 2, z).fluidPort(null);
        test.expect(previous != null && !previous.canInsert() && !deck(2).canInsert()
                && supply.insert("Water", 1000, false) == 1000
                && "circuitry.fluidRouting.pull".equals(PipeInteraction.adjust(world, x + 2, y + 2, z,
                    new BlockHit(EAST, .45, 0, 0))), "output-only defaults on both chambers before arming a real pipe");
        hold(player, WATER);
        open(player, 1);
        test.later(5, () -> {
            player.click(OPTION);
            player.click("CollectMiddle");
        });
        test.later(10, () -> {
            test.expect(supply.amount() == 1000 && previous.amount() == 0 && WATER.equals(hand(player)) && !previous.canInsert(),
                "a hidden switch or a full hand cannot reverse an ordinary fraction output");
            player.click("Plans");
        });
        test.later(15, () -> {
            test.expect("Deck 1 · Output only".equals(player.text("DeckFlowText")), "the selected chamber names its own valve");
            boolean[] checked = {false};
            var gate = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != x || c.y() != y + 2 || c.z() != z || !OPTION.equals(c.product()))
                    return MachinePermissions.Decision.PASS;
                checked[0] = player.ref().getUuid().equals(c.builder());
                return MachinePermissions.Decision.DENY;
            });
            player.click(OPTION);
            test.later(5, () -> {
                gate.close();
                test.expect(checked[0] && !deck(1).canInsert() && supply.amount() == 1000,
                    "a late chamber veto preserves the pipe and hand stock");
                player.click(OPTION);
            });
        });
        test.later(32, () -> {
            test.expect("Deck 1 · Fill and draw".equals(player.text("DeckFlowText")) && !previous.canExtract()
                    && previous.insert("Water", 1, false) == 0 && deck(1).canInsert() && !deck(2).canInsert()
                    && tower().outlet(1).amount() == 1000 && supply.amount() == 0 && tower().inlet().amount() == 0,
                "the armed pipe delivers through a connected frame only on the selected deck and old handles expire");
            player.click("Plans");
        });
        test.later(38, () -> player.click("CollectMiddle"));
        test.later(43, () -> exchange(player, visit));
    }

    private void exchange(PretendPlayer player, StorageScreenTests.Visit visit) {
        var active = deck(1);
        test.expect(EMPTY.equals(hand(player)) && active.amount() == 2000 && deck(2).amount() == 0
                && active.insert("Diesel", 1, false) == 0 && active.insert("Water", 99_999, true) == 2000
                && active.amount() == 2000 && tower().getAmount() == 0 && tower().inlet().amount() == 0,
            "the chamber pays a full hand and preserves purity, capacity and the refinery feed");
        var shell = new ItemStack(PortableTank.SMALL);
        var vessel = PortableTank.unpack(shell);
        vessel.insert("Water", vessel.capacity(), false);
        var data = PortableTank.CODEC.encode(vessel, new ExtraInfo()).asDocument();
        data.put("Valve", new BsonString("Off"));
        var sealed = PortableTank.CODEC.decode(data, new ExtraInfo()).write(shell);
        hold(player, sealed);
        test.later(5, () -> player.click("CollectMiddle"));
        test.later(10, () -> {
            test.expect(active.amount() == 2000 && sealed.equals(hand(player)), "the chamber respects a sealed portable valve");
            hold(player, EMPTY);
        });
        test.later(15, () -> player.click("CollectMiddle"));
        test.later(20, () -> {
            test.expect(WATER.equals(hand(player)) && active.extract("Water", 4000, false) == 1000
                    && active.amount() == 0, "an empty hand and a pipe each draw exactly one paid bucket");
            save(player, visit, active);
        });
    }

    private void save(PretendPlayer player, StorageScreenTests.Visit visit, FluidPort active) {
        var type = ChunkStore.REGISTRY.getData().getComponentType(RefineryChamber.ID);
        var chamber = (RefineryChamber) BlockEntities.get(type, world, x, y + 2, z);
        var saved = RefineryChamber.CODEC.encode(chamber, new ExtraInfo()).asDocument();
        var clone = RefineryChamber.CODEC.decode(saved, new ExtraInfo()).clone();
        var legacy = RefineryChamber.CODEC.decode(new BsonDocument(), new ExtraInfo());
        test.expect(saved.getBoolean("Fill", BsonBoolean.FALSE).getValue()
                && saved.equals(RefineryChamber.CODEC.encode(clone, new ExtraInfo()))
                && !RefineryChamber.CODEC.encode(legacy, new ExtraInfo()).asDocument().getBoolean("Fill", BsonBoolean.FALSE).getValue()
                && clone.fluidPort(null) == null, "save and clone the valve without copying a live controller or changing old defaults");
        var matrix = new ItemStack("Circuitry_Prism_Matrix");
        visit.give(0, matrix);
        test.later(5, () -> player.click("Storage", 0, false));
        test.later(10, () -> {
            test.expect(matrix.equals(tower().input().getItemStack((short) 0)) && visit.count(matrix.getItemId()) == 0
                    && WATER.equals(hand(player)) && active.amount() == 0,
                "ingredient clicks still load a recipe instead of pouring the selected hotbar measure");
            tower().input().clear();
            test.expect(tower().select("fire") && tower().inlet().insert("Lava", 1000, false) == 1000,
                "prepare a three-fraction run after hand recovery");
            tower().setEnergy(50_000);
        });
        test.later(17, () -> {
            test.expect(tower().progressShare() > 0 && active.insert("Water", 1, false) == 0
                    && active.insert("SulfuricAcid", 4000, true) == 3900 && active.amount() == 0
                    && active.insert("SulfuricAcid", 4000, false) == 3900, "preserve the paid 100 mB product before accepting deposits");
        });
        test.later(7 * world.getTps() + 12, () -> {
            test.expect(active.amount() == 4000 && "SulfuricAcid".equals(active.fluid()) && tower().outlet(0).amount() == 4000
                    && deck(2).amount() == 200 && tower().inlet().amount() == 0 && tower().getAmount() < 50_000,
                "the actual paid recipe completes into the reserved space without creating a second fraction");
            player.click("Plans");
            test.later(5, () -> player.click(OPTION));
            test.later(10, () -> {
                test.expect(!deck(1).canInsert() && !active.canExtract() && active.extract("SulfuricAcid", 1, false) == 0
                        && deck(1).amount() == 4000, "closing the chamber preserves stock and invalidates the old input");
                player.dismiss();
                test.later(3, () -> upper(player, visit));
            });
        });
    }

    private void upper(PretendPlayer player, StorageScreenTests.Visit visit) {
        open(player, 2);
        test.later(5, () -> player.click("Plans"));
        test.later(10, () -> player.click(OPTION));
        test.later(15, () -> {
            var upper = deck(2);
            test.expect("Deck 2 · Fill and draw".equals(player.text("DeckFlowText")) && !deck(1).canInsert()
                    && upper.insert("SheolFire", 10, false) == 10 && upper.amount() == 210,
                "the independent top chamber opens with the middle still output only");
            test.place(x, y + 2, z, "air", UP);
            player.click(OPTION);
            test.later(5, () -> {
                test.expect(!player.hasPage() && !upper.canInsert() && upper.insert("SheolFire", 10, false) == 0
                        && tower().outlet(2).amount() == 210, "detaching the lower deck closes the upper screen and expires a quoted transfer");
                player.dismiss();
                test.later(3, visit::finish);
            });
        });
    }
}
