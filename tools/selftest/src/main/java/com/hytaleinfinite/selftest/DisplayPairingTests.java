package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.instruments.DisplayPairing;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record DisplayPairingTests(SelfTest test, World world, Vector3i at) {
    void run(PretendPlayer visitor, Runnable then) {
        int x = at.x, y = at.y, z = at.z;
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var before = items.getItemStack(slot);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var prior = new Rotation3f(head.getRotation());
        var link = new Vector3i(x + 5, y, z);
        visitor.stand(x + .5, y - 1, z + 3.5);
        items.setItemStackForSlot(slot, new ItemStack(Instruments.LINK, 2), false);
        test.place(x, y, z, Instruments.TUBE, UP);
        test.place(x + 3, y, z, Instruments.TUBE, UP);
        test.place(x, y, z - 1, Instruments.LINK, UP);
        test.place(x + 4, y, z, "Rock_Stone", UP);
        test.later(5, () -> {
            test.expect(Instruments.configure(world, x, y, z - 1, 1, Instrument.Port.REAR, Instrument.Mode.TEXT, 0, "BASE", "")
                && DisplayPairing.select(world, visitor.ref(), at, false), "mark one cell with a display link in the active hand");
            visitor.stand(x + 8.5, y - 1, z + .5);
            var eye = BlockHit.eye(store, ref);
            head.setRotation(Rotation3f.lookAt(new Vector3d(x + 5, y + .5, z + .5).sub(eye)));
            var event = new PlaceBlockEvent(world.getChunkStore(), items.getItemStack(slot), new Vector3i(link), RotationTuple.NONE);
            store.invoke(ref, event);
            event.setCancelled(true);
        });
        test.later(9, () -> {
            var event = new PlaceBlockEvent(world.getChunkStore(), items.getItemStack(slot), new Vector3i(link), RotationTuple.NONE);
            store.invoke(ref, event);
            test.expect(!event.isCancelled() && event.getTargetBlock().equals(link)
                && Blocks.place(world, link.x, y, z, Instruments.LINK, event.getRotation()), "retry the normal placement on a stone face");
        });
        test.later(14, () -> {
            var s = Instrument.at(world, link.x, y, z);
            var saved = Instrument.CODEC.decode(Instrument.CODEC.encode(s));
            test.expect(saved.port() == Instrument.Port.LEFT && Long.valueOf(BlockPos.pack(x, y, z)).equals(saved.destination()),
                "the uncancelled link remembers the clicked source and marked cell · " + saved.destination() + " " + saved.port());
            test.expect(Instruments.configure(world, link.x, y, z, 1, s.port(), Instrument.Mode.TEXT, 0, "MINE", ""),
                "programme the targeted link on the same channel as an ambient broadcast");
            test.place(x + 1, y, z, Instruments.TUBE, UP);
        });
        test.later(19, () -> {
            test.expect("MINE".equals(Instrument.at(world, x, y, z).text()) && "MINE".equals(Instrument.at(world, x + 1, y, z).text())
                && "BASE".equals(Instrument.at(world, x + 3, y, z).text()), "only the marked row hears the private message after growing");
            long source = BlockPos.pack(link.x, y, z), target = BlockPos.pack(x, y, z);
            var up = com.hytaleinfinite.api.world.Direction.UP;
            var down = up.opposite();
            long lifted = BlockPos.offset(source, up), raised = BlockPos.offset(target, up);
            test.expect(BlockMotion.carry(world, new long[]{source, target}, up)
                && Long.valueOf(raised).equals(Instrument.at(world, link.x, y + 1, z).destination()),
                "a direct link tracks a target carried in the same stroke");
            test.expect(BlockMotion.carry(world, new long[]{lifted}, down)
                && Long.valueOf(raised).equals(Instrument.at(world, link.x, y, z).destination())
                && BlockMotion.carry(world, new long[]{raised}, down), "moving the source alone preserves the remote address");
            InstrumentUse.adjust(world, link.x, y, z, true, null, false);
        });
        test.later(23, () -> {
            test.expect(Instrument.at(world, link.x, y, z).destination() == null
                && "BASE".equals(Instrument.at(world, x, y, z).text()) && "MINE".equals(Instrument.at(world, x + 3, y, z).text()),
                "clearing the destination restores nearest-channel behaviour");
            test.place(x + 1, y, z, "air", UP);
            test.place(link.x, y, z, "air", UP);
            test.place(x, y, z, Instruments.SIGN, UP);
            var tag = Parcel.tune(new ItemStack(Parcel.TAG), "Pier 7");
            InstrumentUse.adjust(world, x, y, z, false, tag, false);
        });
        test.later(25, () -> {
            test.expect("Pier 7|||".equals(Instrument.at(world, x, y, z).text()),
                "a Workshop Sign ignores unrelated channel broadcasts");
            test.expect(DisplayPairing.select(world, visitor.ref(), at, false), "mark a written Workshop Sign in hand");
            var eye = BlockHit.eye(store, ref);
            head.setRotation(Rotation3f.lookAt(new Vector3d(x + 5, y + .5, z + .5).sub(eye)));
            var event = new PlaceBlockEvent(world.getChunkStore(), items.getItemStack(slot), new Vector3i(link), RotationTuple.NONE);
            store.invoke(ref, event);
            test.expect(!event.isCancelled() && Blocks.place(world, link.x, y, z, Instruments.LINK, event.getRotation()),
                "place the marked link a second time beside the same source");
        });
        test.later(29, () -> {
            Instruments.configure(world, link.x, y, z, 1, Instrument.Port.LEFT, Instrument.Mode.TEXT, 2,
                "RECEIVING|12345678901234567", "");
        });
        test.later(36, () -> {
            var sign = Instrument.at(world, x, y, z);
            test.expect("Pier 7|RECEIVING|123456789012345|".equals(sign.text()) && "Pier 7".equals(sign.sign().address())
                && sign.clone().sign().lines().get(1).isEmpty(),
                "a two-line overlay starts at row two, clips to 15 letters and leaves the saved destination intact · " + sign.text());
            Instruments.configure(world, link.x, y, z, 1, Instrument.Port.LEFT, Instrument.Mode.TEXT, 0, "READY|GO", "");
        });
        test.later(42, () -> {
            test.expect("READY|GO||".equals(Instrument.at(world, x, y, z).text()), "a whole-sign link starts at the top");
            InstrumentUse.adjust(world, link.x, y, z, true, null, false);
        });
        test.later(47, () -> {
            test.expect("Pier 7|||".equals(Instrument.at(world, x, y, z).text()),
                "disconnecting restores the original ink and leaves channel broadcasts off the sign");
            test.place(link.x, y, z, "air", UP);
            for (int row = 0; row < 3; row++) test.place(x, y + row, z, Instruments.BOARD, UP);
            Instruments.configure(world, x, y, z - 1, 1, Instrument.Port.REAR, Instrument.Mode.TEXT, 1, "UP|MID|END", "");
        });
        test.later(51, () -> {
            test.expect(DisplayPairing.select(world, visitor.ref(), at, false), "mark the bottom board in a three-row display");
            var event = new PlaceBlockEvent(world.getChunkStore(), items.getItemStack(slot), new Vector3i(link), RotationTuple.NONE);
            store.invoke(ref, event);
            test.expect(!event.isCancelled() && Blocks.place(world, link.x, y, z, Instruments.LINK, event.getRotation()),
                "place a private link for a single line");
        });
        test.later(55, () -> Instruments.configure(world, link.x, y, z, 1, Instrument.Port.LEFT, Instrument.Mode.TEXT, 2, "MINE", ""));
        test.later(61, () -> {
            test.expect("UP".equals(Instrument.at(world, x, y + 2, z).text()) && "MINE".equals(Instrument.at(world, x, y + 1, z).text())
                && "END".equals(Instrument.at(world, x, y, z).text()),
                "a direct row overlays the middle of a broadcast and leaves both other rows live");
            Instruments.configure(world, x, y, z - 1, 1, Instrument.Port.REAR, Instrument.Mode.TEXT, 0, "NEW|MID|LOW", "");
        });
        test.later(65, () -> {
            test.expect("NEW".equals(Instrument.at(world, x, y + 2, z).text()) && "MINE".equals(Instrument.at(world, x, y + 1, z).text())
                && "LOW".equals(Instrument.at(world, x, y, z).text()),
                "a whole-board broadcast keeps updating behind a directly addressed line");
            Instruments.configure(world, link.x, y, z, 1, Instrument.Port.LEFT, Instrument.Mode.TEXT, 0, "ALL|HERE", "");
        });
        test.later(70, () -> {
            test.expect("ALL".equals(Instrument.at(world, x, y + 2, z).text()) && "HERE".equals(Instrument.at(world, x, y + 1, z).text())
                && Instrument.at(world, x, y, z).text().isEmpty(), "a whole-board private link still owns every row");
            test.place(x, y + 2, z, "air", UP);
            test.place(x, y + 1, z, "air", UP);
            items.setItemStackForSlot(slot, before, false);
            head.setRotation(prior);
            for (int i : new int[]{0, 1, 3, 4, 5}) test.place(x + i, y, z, "air", UP);
            test.place(x, y, z - 1, "air", UP);
            then.run();
        });
    }
}
