package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record BoardLetterTests(SelfTest test, World world, Vector3i at) {
    private Instrument board(int col, int row) {
        return Instrument.at(world, at.x + col, at.y + row, at.z);
    }

    private int letters(int row, boolean lit) {
        return Instruments.boardLetters(world, at.x, at.y + row, at.z, lit)
            + Instruments.boardLetters(world, at.x + 1, at.y + row, at.z, lit);
    }

    private void use(int row, boolean crouch, ItemStack stack) {
        test.expect(InstrumentUse.adjust(world, at.x, at.y + row, at.z, crouch, stack, false) != null,
            "change board row " + row + " using " + (stack == null ? "empty hand" : stack.getItemId()));
    }

    void run(Runnable then) {
        int x = at.x, y = at.y, z = at.z;
        test.place(x, y, z - 1, "Kinetic_Creative_Motor", SOUTH);
        for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) test.place(x + i, y + j, z, Instruments.BOARD, UP);
        test.later(6, () -> {
            test.expect(KineticSource.set(world, x, y, z - 1, 128), "power a two by two display");
            use(1, false, Parcel.tune(new ItemStack(Parcel.TAG), "ON"));
            use(0, false, Parcel.tune(new ItemStack(Parcel.TAG), "GO"));
            use(1, false, new ItemStack("Cloth_Block_Wool_Cyan_Light"));
            use(0, false, new ItemStack("Cloth_Block_Wool_Purple"));
            use(1, false, new ItemStack("Ingredient_Crystal_Yellow"));
        });
        test.later(15, () -> {
            var loaded = Instrument.CODEC.decode(Instrument.CODEC.encode(board(1, 1)));
            test.expect(loaded.glowing() && loaded.ink().equals("Cyan_Light") && !board(0, 0).glowing()
                && board(1, 0).ink().equals("Purple"), "colour and illumination survive per row");
            test.expect(letters(1, true) == 2 && letters(0, false) == 2,
                "one bright and one matte row on the same display · " + letters(1, true) + "/" + letters(0, false));
            use(1, false, new ItemStack("Infinite_Canister_Water"));
            KineticSource.set(world, x, y, z - 1, 0);
        });
        test.later(22, () -> {
            test.expect(letters(1, true) == 0 && letters(0, false) == 0 && !board(0, 1).glowing() && board(0, 1).ink().isEmpty(),
                "a stopped board loses every extra letter and a rinse clears both style settings");
            KineticSource.set(world, x, y, z - 1, 128);
            use(1, false, new ItemStack("Kinetic_Paper"));
            use(1, true, new ItemStack("Cloth_Block_Wool_Green"));
            use(1, true, new ItemStack("Ingredient_Crystal_Yellow"));
            var notes = ClipboardBook.write(new ItemStack(WorkshopKit.CLIPBOARD), false, List.of(
                new ClipboardBook.Line("WORKSHOP", false), new ClipboardBook.Line("STOCK123", false),
                new ClipboardBook.Line("IGNORE", true), new ClipboardBook.Line("NEXT", false),
                new ClipboardBook.Line("SHIFT", false)));
            use(1, false, notes);
        });
        test.later(30, () -> {
            var loaded = Instrument.CODEC.decode(Instrument.CODEC.encode(board(1, 1)));
            test.expect(loaded.twoLines() && loaded.lowerInk().equals("Green") && loaded.lowerGlow()
                && loaded.lowerCaption().equals("STOCK123"), "the second line retains its text and independent glow after saving");
            test.expect(board(0, 0).twoLines() && "NEXT|SHIFT".equals(board(0, 0).text()) && board(0, 0).row() == 3
                && board(1, 1).height() == 4 && "WORKSHOP|STOCK123".equals(board(1, 1).text())
                && letters(1, false) == 8 && letters(1, true) == 8, "two boards fit eight letters on each of two lines · "
                + board(1, 1).text() + " · " + letters(1, false) + "/" + letters(1, true));
            use(1, false, null);
            use(0, false, null);
            for (int i = 3; i <= 4; i++) test.place(x + i, y, z, Instruments.LINK, UP);
            test.expect(Instruments.configure(world, x + 3, y, z, 1, Instrument.Port.REAR, Instrument.Mode.TEXT, 0,
                "Top|Middle|Field|End", "") && Instruments.configure(world, x + 4, y, z, 1, Instrument.Port.REAR,
                Instrument.Mode.TEXT, 2, "Line2", ""), "address the lower half of a board separately from its sign");
        });
        test.later(38, () -> {
            test.expect("TOP|LINE2".equals(board(0, 1).text()) && "FIELD|END".equals(board(0, 0).text()),
                "an addressed lower line overrides the general message only there · " + board(0, 1).text() + "/" + board(0, 0).text());
            use(0, false, new ItemStack("Kinetic_Paper"));
        });
        test.later(45, () -> {
            test.expect(!board(1, 1).twoLines() && board(0, 0).row() == 2 && board(1, 1).height() == 2
                && letters(1, true) == 0, "paper switches the sign back to large lettering");
            for (int i = 3; i <= 4; i++) test.place(x + i, y, z, "air", UP);
            for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) test.place(x + i, y + j, z, "air", UP);
            test.place(x, y, z - 1, "air", SOUTH);
            then.run();
        });
    }
}
