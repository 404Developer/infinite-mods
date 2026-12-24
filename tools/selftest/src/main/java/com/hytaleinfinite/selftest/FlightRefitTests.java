package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.equipment.Equipment.*;

/** Upgrade both paths to an Ion without draining, resetting or copying the stored pack. */
record FlightRefitTests(SelfTest test, World world, int x, int y, int z) {
    private static final int PRICE = 6_144;
    private static final String TAG = "FlightTestTag";

    int schedule() {
        int first = world.getTps() * 8 + 25, duration = (int) Math.ceil(world.getTps() * 2.4);
        int lane = 0;
        for (var job : List.of(new Conversion(PULSE, VECTOR),
                new Conversion(PULSE, HARNESS),
                new Conversion(HARNESS, ION), new Conversion(VECTOR, ION),
                new Conversion(PULSE, VECTOR, true), new Conversion(HARNESS, ION, true))) {
            int a = x + 4 + 7 * (lane++ % 4);
            int begin = job.useBoard ? first + 27 + duration : 0;
            int ready = begin + first;
            test.step(begin, () -> clear(a));
            test.step(begin + 3, () -> test.place(a, y, z, PoweredMachine.ASSEMBLER, UP));
            test.step(begin + 10, () -> {
                for (var part : Assemblies.of(world).missing(a, y, z)) {
                    var p = part.pos();
                    test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
                }
            });
            test.step(ready, () -> start(a, job));
            test.step(ready + 6, () -> valid(a, job));
            test.step(ready + 16, () -> {
                var assembler = machine(a);
                if (job.usesPack()) {
                    test.expect(assembler.getAmount() == PRICE && assembler.output().isEmpty()
                        && assembler.input().getItemStack((short) 2) != null, "never consume excess Utility Pack charge " + job);
                    assembler.input().setItemStackForSlot((short) 2, Glyph.INDUCTION.raise(donor(1_234_567), false));
                }
            });
            test.step(ready + 20, () -> {
                var assembler = machine(a);
                if (job.usesPack()) {
                    test.expect(assembler.getAmount() == PRICE && assembler.output().isEmpty()
                            && Glyph.INDUCTION.level(assembler.input().getItemStack((short) 2)) == 1,
                        "a personalized secondary pack cannot be lost in an upgrade " + job);
                    assembler.input().setItemStackForSlot((short) 2, donor(1_234_567));
                }
            });
            test.step(ready + 26, () -> {
                var assembler = machine(a);
                test.expect(assembler.progressShare() > 0 && assembler.getAmount() < PRICE
                        && CabinGlueTests.reload(world, BlockPos.pack(a, y, z),
                            ChunkStore.REGISTRY.getData().getComponentType(PoweredMachine.ID), null),
                    "reload a partially paid refit " + job);
            });
            test.step(ready + 22 + duration, () -> collect(a, job));
            test.step(ready + 24 + duration, () -> clear(a));
        }
        return 2 * (first + 27 + duration);
    }

    private record Conversion(Equipment from, Equipment to, boolean useBoard) {
        Conversion(Equipment from, Equipment to) { this(from, to, false); }
        boolean usesPack() { return to == HARNESS || from == VECTOR; }
    }

    private void clear(int a) {
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++) for (int h = 2; h >= 0; h--) {
            if (!Blocks.isClear(Blocks.type(world, a + i, y + h, z + j))) test.place(a + i, y + h, z + j, "air", UP);
        }
    }

    private PoweredMachine machine(int a) { return PoweredMachines.at(world, a, y, z); }
    private ItemStack donor(long charge) { return Equipment.charged(new ItemStack(PACK.id()), charge); }

    private void start(int a, Conversion job) {
        var port = ItemLookup.find(world, a, y, z, UP);
        var pack = Equipment.charged(new ItemStack(job.from.id()), 32_481);
        pack = SuitMode.cycle(Equipment.fuelled(pack, 3_571));
        if (job.usesPack()) {
            pack = pack.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
                new ItemDisplayMetadata(Message.raw("Wayfinder"), Message.raw("Return to hangar 3")));
        }
        pack = Glyph.INDUCTION.raise(pack, false).withMetadata(TAG, Codec.STRING, "keeper");
        var tank = PortableTank.unpack(new ItemStack(PortableTank.SMALL));
        tank.insert("Water", 1, false);
        var items = job.usesPack()
            ? List.of(pack, new ItemStack("Circuitry_Lift_Impeller", 5), donor(1_234_567), tank.write(new ItemStack(PortableTank.SMALL)))
            : List.of(pack, new ItemStack("Glider_Scrap"),
                new ItemStack(job.useBoard ? "Circuitry_Logic_Board" : "Circuitry_Processor", 2),
                new ItemStack("Ingredient_Powder_Boom", 5));
        var press = machine(a);
        press.setEnergy(PRICE);
        if (!job.usesPack()) press.output().setItemStackForSlot((short) 0, new ItemStack("Circuitry_Machine_Frame"));
        test.expect(port != null && port.canInsertAll(items) && press.input().isEmpty()
                && items.stream().allMatch(item -> port.insert(item, false) == item.getQuantity()),
            "ordered feed accepts each charged pack and the remaining parts " + job);
    }

    private void valid(int a, Conversion job) {
        var press = machine(a);
        if (job.usesPack()) {
            var tank = PortableTank.unpack(press.input().getItemStack((short) 3));
            test.expect(press.getAmount() == PRICE && press.output().isEmpty() && tank != null && tank.amount() == 1,
                "a tank with one mB stays intact in the Assembler " + job);
            press.input().setItemStackForSlot((short) 3, new ItemStack(PortableTank.SMALL));
            press.input().setItemStackForSlot((short) 2, donor(5_000_000));
        } else {
            test.expect(press.getAmount() == PRICE && !press.output().isEmpty() && !press.input().isEmpty(),
                "a blocked flight pack remains unspent " + job);
            press.output().clear();
        }
    }

    private void collect(int a, Conversion job) {
        var press = machine(a);
        var port = ItemLookup.find(world, a, y, z, DOWN);
        var made = port == null ? null : port.outputsOnly().extract(1, s -> Equipment.of(s) == job.to, false);
        test.expect(!ItemStack.isEmpty(made) && made.getQuantity() == 1 && Equipment.fuel(made) == 3_571
                && Equipment.energy(made) == 32_481 + (job.usesPack() ? 1_234_567 : 0)
                && SuitMode.of(made) == SuitMode.PRECISION && Glyph.INDUCTION.level(made) == 1
                && "keeper".equals(made.getFromMetadataOrNull(TAG, Codec.STRING))
                && press.getAmount() == 0 && press.input().isEmpty() && press.output().isEmpty(),
            "one refit pays exactly for fuel, combined charge, name data, mode and enchantment " + job);
        if (ItemStack.isEmpty(made)) return;
        var display = made.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var title = job.usesPack() ? Message.raw("Wayfinder") : made.getItem().getTranslationMessage();
        var text = job.usesPack() ? Message.raw("Return to hangar 3") : made.getItem().getDescriptionTranslationMessage();
        test.expect(display != null && title.getFormattedMessage().equals(display.getName().getFormattedMessage())
                && text.getFormattedMessage().equals(display.getDescription().getChildren().getLast()
                    .getChildren().getLast().getFormattedMessage()),
            "the refit keeps personalized text and updates factory instructions below the meter and glyph " + job);
    }
}
