package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentPlacement;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

record SignTests(SelfTest test, World world, int x, int y, int z) {
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var at = new Vector3i(x + 1, y, z);
        visitor.keepUp(true);
        visitor.stand(x + 4.5, y, z + .5);
        Blocks.place(world, x, y, z, "Kinetic_Packager", Direction.UP);
        String full = "North Workshop [1-5] West";
        var tag = Parcel.tune(new ItemStack(Parcel.TAG), full);
        for (var side : Direction.ALL) {
            var p = new Vector3i(x + side.dx, y + side.dy, z + side.dz);
            var r = InstrumentPlacement.align(world, p, Instruments.SIGN, side, RotationTuple.NONE);
            test.expect(r != null && Direction.of(Blocks.rotate(r, 0, 0, 1)) == side
                && Blocks.place(world, p.x, p.y, p.z, Instruments.SIGN, r)
                && InstrumentUse.adjust(world, p.x, p.y, p.z, false, tag, false) != null
                && full.equals(AddressBook.at(world, x, y, z)), "fit and stamp a press sign on " + side);
            Blocks.place(world, p.x, p.y, p.z, "air", Direction.UP);
        }
        var turn = InstrumentPlacement.align(world, at, Instruments.SIGN, Direction.EAST, RotationTuple.NONE);
        Blocks.place(world, at.x, y, z, Instruments.SIGN, turn);
        Blocks.place(world, at.x, y + 1, z, Instruments.LINK, Direction.UP);
        test.expect(Instruments.configure(world, at.x, y + 1, z, 13, Instrument.Port.BELOW,
            Instrument.Mode.NOTES, 0, "", ""), "connect a link above the workshop sign");
        test.later(4, () -> {
            test.expect(BlockScreen.open(Instruments.SIGN, ref, store, world, at), "open the four-line sign");
        });
        test.later(9, () -> {
            if (!visitor.hasPage()) return;
            visitor.type("Draft0", "North Pier");
            visitor.type("Draft1", "Line 4");
            visitor.type("Draft2", "Set 15 RPM");
            visitor.type("Draft3", "Ready!");
            visitor.click("Save");
        });
        test.later(22, () -> {
            var sign = Instrument.at(world, at.x, y, z);
            var link = Instrument.at(world, at.x, y + 1, z);
            var copy = Instrument.CODEC.decode(Instrument.CODEC.encode(sign, new ExtraInfo()), new ExtraInfo()).clone();
            test.expect(copy.sign().lines().equals(List.of("North Pier", "Line 4", "Set 15 RPM", "Ready!"))
                && "North Pier".equals(AddressBook.at(world, x, y, z)), "the press reads line one and all four lines persist");
            int count = Instruments.signLetters(world, at.x, y, z);
            test.expect(link.value() == 4 && link.text().equals("NORTH PIER|LINE 4|SET 15 RPM|READY!")
                && count == 28, "a link and the nearby physical letters agree · " + link.text() + " · " + count);
            if (!visitor.hasPage()) return;
            visitor.type("Draft2", "X".repeat(16));
            visitor.click("Save");
        });
        test.later(27, () -> {
            if (!visitor.hasPage()) return;
            test.expect("Set 15 RPM".equals(visitor.text("Line2")), "a bad line never half-replaces a sign");
            visitor.type("Draft2", "Clear");
            visitor.type("Draft0", "");
            visitor.click("Save");
        });
        test.later(32, () -> {
            var board = Instrument.at(world, at.x, y, z);
            test.expect(board.sign().lines().equals(List.of("North Pier", "Line 4", "Clear", "Ready!")),
                "editing one line keeps the other three");
            InstrumentUse.adjust(world, at.x, y, z, false, tag, false);
            if (visitor.hasPage()) visitor.click("Save");
        });
        test.later(37, () -> {
            var sign = Instrument.at(world, at.x, y, z);
            var copy = Instrument.CODEC.decode(Instrument.CODEC.encode(sign, new ExtraInfo()), new ExtraInfo());
            test.expect(full.equals(copy.sign().address()) && full.equals(AddressBook.at(world, x, y, z))
                && !visitor.hasPage(), "a late editor cannot overwrite a new 25-character tag");
            if (visitor.hasPage()) visitor.dismiss();
            visitor.stand(x + 20.5, y, z + .5);
        });
        test.later(46, () -> {
            test.expect(Instruments.signLetters(world, at.x, y, z) == 0 && full.equals(AddressBook.at(world, x, y, z)),
                "without a reader the letter props clear and the address survives");
            Blocks.place(world, at.x, y + 1, z, "air", Direction.UP);
            Blocks.place(world, at.x, y, z, "air", Direction.UP);
            test.expect("1".equals(AddressBook.at(world, x, y, z)), "removing the sign restores the stored address");
            Blocks.place(world, x, y, z, "air", Direction.UP);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        });
    }
}
