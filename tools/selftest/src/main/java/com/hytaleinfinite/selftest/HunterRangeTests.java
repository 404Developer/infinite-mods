package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.mining.QuarryWork.Action;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.Collections;
import java.util.function.LongSupplier;
import org.bson.BsonString;
import org.joml.Vector3i;

/** Exercise the real range button, the owner's pack and the original Hunter beside a spliced Heart. */
record HunterRangeTests(SelfTest test, World world, int x, int y, int z, PretendPlayer owner) {
    private MiningMachine lens() { return MiningMachines.at(world, x, y, z); }
    private boolean act(Action action) { return QuarryWork.configure(world, x, y, z, owner.ref(), action); }
    private void stand() { owner.stand(x + .5, y + 1, z - 1.5); }

    void run(Runnable done) {
        var ref = owner.ref().getReference();
        var armor = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        short chest = (short) ItemArmorSlot.Chest.getValue();
        var before = armor.getItemStack(chest);
        armor.setItemStackForSlot(chest, Equipment.charged(new ItemStack(Equipment.PACK.id()), 0), false);
        LongSupplier held = () -> Equipment.energy(armor.getItemStack(chest));
        testLegacyRange();
        Runnable restore = () -> {
            armor.setItemStackForSlot(chest, before, false);
            done.run();
        };
        Runnable finish = () -> nextRange("Fittings", "Range 64.5", 64.5, restore);
        Runnable auto = () -> nextRange("Range 16.5", "Fittings", 4.5, () -> fittings(held, finish));
        Runnable medium = () -> nextRange("Range 4.5", "Range 16.5", 16.5, () -> check(16.5, held, auto));
        nextRange("Range 64.5", "Range 4.5", 4.5, () -> check(4.5, held, medium));
    }

    private void testLegacyRange() {
        stand();
        if (!test.expect(act(Action.START), "start a full-range Hunter")) return;
        var old = MiningMachine.CODEC.encode(lens().cloneSerializable(), new ExtraInfo()).asDocument();
        var plot = old.getDocument("Plot");
        plot.remove("HuntRange");
        var run = plot.getDocument("Run");
        run.getDocument("Program").remove("HuntRange");
        run.getDocument("Optics").remove("Hunters");
        test.expect(MiningMachine.CODEC.decode(old, new ExtraInfo()).running(),
            "a legacy Start without range fields still authorizes full reach");
        plot.put("HuntRange", new BsonString("UNKNOWN"));
        test.expect(!MiningMachine.CODEC.decode(old, new ExtraInfo()).running(),
            "an unknown Hunter range disarms the saved run");
        act(Action.STOP);
    }

    private void nextRange(String before, String after, double radius, Runnable next) {
        stand();
        var page = MiningPage.laser(owner.ref(), world, new Vector3i(x, y, z));
        if (!test.expect(page != null, "open the Hunter range selector")) {
            next.run();
            return;
        }
        owner.open(page);
        test.later(4, () -> {
            test.expect(owner.seen().contains("#RunMode") && before.equals(owner.text("RunMode #Caption")),
                "the Hunter title button reads " + before + ", got " + owner.text("RunMode #Caption"));
            owner.click("RunMode");
        });
        test.later(9, () -> {
            test.expect(after.equals(owner.text("RunMode #Caption"))
                    && ("Hunter · " + radius + " blocks").equals(owner.text("Mode"))
                    && Inspector.inspect(world, x, y, z).stream().anyMatch(line -> line.contains(radius + " blocks")),
                "select " + after + " on the stopped Hunter, got " + owner.text("Mode"));
            owner.dismiss();
            test.later(3, next);
        });
    }

    private void check(double radius, LongSupplier held, Runnable next) {
        long before = held.getAsLong();
        test.expect(act(Action.START), "authorize the " + radius + " block Hunter");
        savedRange(radius);
        var page = MiningPage.laser(owner.ref(), world, new Vector3i(x, y, z));
        if (page != null) owner.open(page);
        test.later(4, () -> {
            if (page != null) owner.click("RunMode");
        });
        test.later(9, () -> {
            test.expect(lens().running() && page != null && ("Hunter · " + radius + " blocks").equals(owner.text("Mode")),
                "the range button cannot change a running Hunter");
            if (page != null) owner.dismiss();
            test.later(3, () -> charge(radius, held, before, next));
        });
    }

    private void charge(double radius, LongSupplier held, long before, Runnable next) {
        owner.stand(x + .5, y + .5, z + 1.5 + radius + .125);
        lens().setEnergy(93);
        int delay = world.getTps() / 2 + 4;
        test.later(delay, () -> {
            test.expect(lens().running() && lens().getAmount() == 93 && held.getAsLong() == before,
                "outside " + radius + " blocks the Hunter keeps its 93 E, pack gained " + (held.getAsLong() - before));
            owner.stand(x + .5, y + .5, z + 1.5 + radius - .125);
        });
        test.later(delay * 2, () -> {
            test.expect(lens().running() && lens().getAmount() == 0 && held.getAsLong() == before + 93,
                "inside " + radius + " blocks the pack gains exactly 93 E");
            stand();
            act(Action.STOP);
            lens().setEnergy(0);
            next.run();
        });
    }

    private void savedRange(double radius) {
        var snap = lens().cloneSerializable();
        var saved = MiningMachine.CODEC.encode(snap, new ExtraInfo()).asDocument();
        var plot = saved.getDocument("Plot");
        var restored = MiningMachine.CODEC.decode(saved, new ExtraInfo());
        test.expect(!snap.running() && !lens().clone().running() && restored.running()
                && plot.isString("HuntRange") && !act(Action.REPEAT),
            "a saved " + radius + " block hunt resumes only through the codec");
        if (plot.isString("HuntRange") && "FITTINGS".equals(plot.getString("HuntRange").getValue())) {
            var optics = plot.getDocument("Run").getDocument("Optics");
            var count = optics.remove("Hunters");
            test.expect(count != null && count.asInt32().getValue() == 2
                    && !MiningMachine.CODEC.decode(saved, new ExtraInfo()).running(),
                "a saved Fittings hunt cannot lose its installed count");
            if (count != null) optics.put("Hunters", count);
        }
        plot.put("HuntRange", new BsonString("FULL"));
        test.expect(!MiningMachine.CODEC.decode(saved, new ExtraInfo()).running(),
            "a wider saved range cannot reuse the original Start");
    }

    private void fittings(LongSupplier held, Runnable next) {
        test.expect(act(Action.START), "start the single physical Hunter in Fittings mode");
        heart(1);
        test.later(6, () -> {
            test.expect(!lens().running() && lens().status() == MiningMachine.Status.BORDER_CHANGED,
                "adding a Hunter inside a Heart disarms a short-range run before it can reach farther");
            if (lens().running()) act(Action.STOP);
            check(16.5, held, () -> {
                test.place(x - 1, y, z + 1, "air", Direction.UP);
                heart(2);
                test.later(6, () -> {
                    test.expect(Inspector.inspect(world, x, y, z).stream().anyMatch(line -> line.contains("64.5 blocks")),
                        "two Hunters inside a Heart and one physical fitting reach 64.5 blocks");
                    test.place(x - 1, y, z + 1, "air", Direction.UP);
                    test.later(6, next);
                });
            });
        });
    }

    private void heart(int count) {
        var stack = new ItemStack("Circuitry_Heart_Module").withMetadata("CircuitryFittings", Codec.STRING,
            String.join(",", Collections.nCopies(count, "Circuitry_Hunter_Module")));
        test.expect(owner.place(stack, new Vector3i(x - 1, y, z + 1), ModulePlacement.rotation(Direction.EAST)),
            "install " + count + " Hunter Module(s) inside a Heart");
    }
}
