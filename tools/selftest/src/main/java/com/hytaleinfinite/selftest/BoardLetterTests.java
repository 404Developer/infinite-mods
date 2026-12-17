package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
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
            for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) test.place(x + i, y + j, z, "air", UP);
            test.place(x, y, z - 1, "air", SOUTH);
            then.run();
        });
    }
}
