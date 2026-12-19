package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.instruments.DisplayPairing;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.LivePages;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.PostedClipboard;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Use each mounting face, edit the last board in place and take the actual marked item back. */
record PostedClipboardTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<Direction> FACES = List.of(Direction.UP, Direction.DOWN, Direction.NORTH,
        Direction.SOUTH, Direction.WEST, Direction.EAST);

    void use(PretendPlayer visitor, Runnable then) {
        visitor.keepUp(true);
        // The previous fixtures in this bay held real stock. Isolate drops before mounting any boards.
        DroppedItems.collect(world, new Vector3d(x - 4, y - 6, z - 4), new Vector3d(x + 5, y + 5, z + 5),
            ContainerPort.of(new SimpleItemContainer((short) 32)));
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var home = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var look = new Rotation3f(head.getRotation());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var before = bar.getItemStack(slot);
        if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
        var sneaking = new MovementStates();
        sneaking.crouching = true;
        var board = AddressBook.record(new ItemStack(WorkshopKit.CLIPBOARD), "Workshop west")
            .withMetadata("WorkStamp", Codec.INTEGER, 117);
        Blocks.place(world, x, y, z, "Kinetic_Packager", Direction.UP);
        int step = 4;
        for (var face : FACES) {
            var target = new Vector3i(x + face.dx, y + face.dy, z + face.dz);
            test.later(step, () -> {
                motion.setMovementStates(sneaking);
                double height = BlockHit.eye(store, ref).y - store.getComponent(ref, TransformComponent.getComponentType()).getPosition().y;
                visitor.stand(x + .5 + face.dx * 4, y + .5 + face.dy * 4 - height, z + .5 + face.dz * 4);
                head.setRotation(Rotation3f.lookAt(-face.dx + .001, -face.dy, -face.dz));
                bar.setItemStackForSlot(slot, board, false);
                boolean posted = WorkshopUse.activate(world, visitor.ref());
                var p = PostedClipboard.at(world, target.x, target.y, target.z);
                var r = Blocks.rotation(world, target.x, target.y, target.z);
                test.expect(posted && p != null && board.equals(p.item()) && ItemStack.isEmpty(bar.getItemStack(slot))
                    && Direction.of(Blocks.rotate(r, 0, 1, 0)) == face
                    && (face.dy != 0 || Direction.of(Blocks.rotate(r, 0, 0, 1)) == Direction.UP),
                    "post the entire clipboard with the writing side out and clip upright · " + face);
                test.expect("Workshop west".equals(AddressBook.at(world, x, y, z))
                    && "1".equals(Freight.at(world, x, y, z).destination()),
                    "the board at " + face + " supplies an address without rewriting the press");
            });
            if (face != Direction.EAST) {
                test.later(step + 3, () -> {
                    // Only fit the floor after aiming, so the underside remains reachable.
                    floor("Rock_Stone");
                    Blocks.place(world, target.x, target.y, target.z, "air", Direction.UP);
                });
                test.later(step + 8, () -> recover(board, face));
            }
            step += Math.max(12, world.getTps() / 2 + 2);
        }
        var at = new Vector3i(x + 1, y, z);
        test.later(step, () -> {
            motion.setMovementStates(stance);
            Blocks.place(world, at.x, at.y + 1, at.z, Instruments.LINK, Direction.UP);
            test.expect(Instruments.configure(world, at.x, at.y + 1, at.z, 12, Instrument.Port.BELOW,
                Instrument.Mode.NOTES, 0, "", ""), "a display link can read a posted page");
            Blocks.place(world, x, y, z + 1, "Kinetic_Depot", Direction.UP);
            var depot = ItemLookup.find(world, x, y, z + 1, Direction.UP);
            test.expect(depot != null && depot.insert(new ItemStack("Ingredient_Bar_Copper", 3), false) == 3
                && FreightSystem.trigger(world, x, y, z), "press a shipment using the posted destination");
            test.expect(AddressBook.collect(visitor.ref(), slot).contains("Workshop west"),
                "a nearby posted clipboard contributes an address even with an empty hand");
            test.expect(PostedClipboard.open(world, visitor.ref(), at), "open a shared work order on the wall");
        });
        test.later(step + 5, () -> {
            if (!visitor.hasPage()) return;
            visitor.type("Draft", "Prepare spare shafts");
            visitor.click("Add");
        });
        String longNote = "Fit the new copper shaft and test the clutch before restarting";
        test.later(step + 10, () -> {
            if (!visitor.hasPage()) return;
            test.expect("Prepare spare shafts".equals(visitor.text("Note1")), "write to the mounted clipboard");
            visitor.type("Draft", longNote);
            visitor.click("Add");
        });
        test.later(step + 15, () -> {
            if (!visitor.hasPage()) return;
            test.expect((visitor.text("Upper2") + " " + visitor.text("Lower2")).equals(longNote),
                "a long note wraps across two labels without losing any words");
            visitor.click("Check2");
        });
        test.later(step + 20, () -> {
            if (visitor.hasPage()) visitor.click("ClearDone");
        });
        test.later(step + 25, () -> {
            if (!visitor.hasPage()) return;
            test.expect(visitor.text("Hint").contains("again") && !visitor.text("Lower2").isEmpty(),
                "clearing checked notes needs a second click");
            visitor.click("ClearDone");
        });
        test.later(step + 30, () -> {
            if (!visitor.hasPage()) return;
            test.expect("Workshop notes · 2".equals(visitor.text("Title")), "clearing keeps both unchecked lines");
            bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.CLIPBOARD), false);
            visitor.click("Share");
        });
        var live = new Vector3i(x + 3, y + 2, z);
        test.later(step + 35, () -> {
            if (visitor.hasPage()) visitor.dismiss();
            var display = Instrument.at(world, at.x, at.y + 1, at.z);
            test.expect(display != null && display.value() == 1 && "#WORKSHOP WEST|PREPARE SPARE SHAFTS".equals(display.text()),
                "a live link reads the edited notes page · " + (display == null ? "missing" : display.text()));
            Blocks.place(world, at.x, at.y + 1, at.z, "air", Direction.UP);
            var post = PostedClipboard.at(world, at.x, at.y, at.z);
            if (post != null) {
                var saved = PostedClipboard.CODEC.decode(PostedClipboard.CODEC.encode(post, new ExtraInfo()), new ExtraInfo());
                test.expect(saved.item().equals(post.item()) && ClipboardBook.lines(saved.item(), false).size() == 2
                    && ClipboardBook.lines(saved.item(), false).equals(ClipboardBook.lines(bar.getItemStack(slot), false))
                    && bar.getItemStack(slot).getFromMetadataOrNull("WorkStamp", Codec.INTEGER) == null,
                    "a mounted board saves private marks while its held copy gets just the public notes");
            }
            bar.setItemStackForSlot(slot, new ItemStack(Instruments.LINK), false);
            test.expect(DisplayPairing.select(world, visitor.ref(), at, false), "mark the posted clipboard as a destination");
            Blocks.place(world, x + 2, y + 2, z, "Rock_Stone", Direction.UP);
            var eye = BlockHit.eye(store, ref);
            head.setRotation(Rotation3f.lookAt(new Vector3d(x + 3, y + 2.5, z + .5).sub(eye)));
            var event = new PlaceBlockEvent(world.getChunkStore(), bar.getItemStack(slot), new Vector3i(live), RotationTuple.NONE);
            store.invoke(ref, event);
            test.expect(!event.isCancelled() && Blocks.place(world, live.x, live.y, z, Instruments.LINK, event.getRotation()),
                "mount a marked clipboard link beside the support");
        });
        test.later(step + 39, () -> {
            head.setRotation(Rotation3f.lookAt(-1, 0, 0));
            bar.removeItemStackFromSlot(slot, false);
            test.expect(Instruments.configure(world, live.x, live.y, z, 5, Instrument.Port.LEFT,
                Instrument.Mode.TEXT, 50, "LAST PAGE|TWO|THREE|FOUR|OVERFLOW", ""), "address the last live page");
        });
        test.later(step + 43, () -> {
            var rows = LivePages.read(world, at.x, at.y, at.z);
            test.expect(rows.size() == 200 && "LAST PAGE".equals(rows.get(196)) && "FOUR".equals(rows.getLast())
                && PostedClipboard.open(world, visitor.ref(), at), "limit a linked reading to fifty pages · " + rows.size());
        });
        test.later(step + 48, () -> {
            if (!test.expect(visitor.hasPage() && "LAST PAGE".equals(visitor.text("Note0"))
                && "50 / 50".equals(visitor.text("Page")), "the reader starts at the targeted live page")) return;
            visitor.click("Remove");
            visitor.click("Remove");
            Instruments.configure(world, live.x, live.y, z, 5, Instrument.Port.LEFT,
                Instrument.Mode.TEXT, 0, "SHIFT|B|C|D|SECOND PAGE", "");
        });
        test.later(step + 54, () -> {
            if (!test.expect(visitor.hasPage() && "SECOND PAGE".equals(visitor.text("Note0")),
                "the live reader follows the source and clamps to its new page count")) return;
            visitor.click("Previous");
        });
        test.later(step + 59, () -> {
            if (!test.expect(visitor.hasPage() && "SHIFT".equals(visitor.text("Note0")), "browse the first live page")) return;
            visitor.click("Notes");
        });
        test.later(step + 64, () -> {
            test.expect(visitor.hasPage() && "Prepare spare shafts".equals(visitor.text("Note1"))
                && "Workshop west".equals(AddressBook.at(world, x, y, z)), "live rows cannot edit a work order or its destination");
            if (visitor.hasPage()) visitor.dismiss();
            Blocks.place(world, live.x, live.y, z, "air", Direction.UP);
            Blocks.place(world, x + 2, y + 2, z, "air", Direction.UP);
            visitor.stand(x + 35.5, y, z);
            test.expect(!AddressBook.collect(visitor.ref(), slot).contains("Workshop west")
                && !PostedClipboard.open(world, visitor.ref(), at), "a distant board grants no address or editing access");
            var output = ItemLookup.find(world, x, y, z, null);
            var box = output == null ? null : output.extract(1, Parcel::box, false);
            test.expect("Workshop west".equals(Parcel.destination(box)),
                "the shipment bears its posted address");
            Blocks.place(world, x, y, z + 1, "air", Direction.UP);
            Blocks.place(world, x, y, z, "Kinetic_Repackager", Direction.UP);
            var redirect = ItemLookup.find(world, x, y, z, null);
            var marked = Parcel.seal(List.of(new ItemStack("Ingredient_Bar_Iron")), "Original");
            test.expect(redirect != null && redirect.insert(marked, false) == 1, "redirect from a board without setting a tag");
        });
        // Start the repackaging window after the reader closes and the redirected box arrives.
        int ready = step + 64 + Math.max(59, 2 * world.getTps());
        test.later(ready, () -> {
            var output = ItemLookup.find(world, x, y, z, null);
            var box = output == null ? null : output.extract(1, Parcel::box, false);
            test.expect("Workshop west".equals(Parcel.destination(box)) && Parcel.contents(box)
                .equals(List.of(new ItemStack("Ingredient_Bar_Iron"))), "the repackager keeps the contents and follows the board");
            floor("Rock_Stone");
            Blocks.place(world, at.x, at.y, at.z, "air", Direction.UP);
            test.expect(AddressBook.at(world, x, y, z).isEmpty(), "taking the board down restores unpack mode");
            Blocks.place(world, x, y, z, "air", Direction.UP);
        });
        test.later(ready + 6, () -> {
            var changed = ClipboardBook.write(board, false, List.of(new ClipboardBook.Line("#Workshop west", false),
                new ClipboardBook.Line("Prepare spare shafts", false)));
            recover(changed, Direction.EAST);
            if (ItemStack.isEmpty(before)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, before, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            head.setRotation(look);
            visitor.stand(home.x, home.y, home.z);
            then.run();
        });
    }

    // A fixed number of ticks can be long enough for a dropped board to fall past the search box.
    private void floor(String id) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            Blocks.place(world, x + dx, y - 2, z + dz, id, Direction.UP);
    }

    private void recover(ItemStack expected, Direction face) {
        var out = ContainerPort.of(new SimpleItemContainer((short) 3));
        int count = DroppedItems.collect(world, new Vector3d(x - 3, y - 5, z - 3), new Vector3d(x + 4, y + 4, z + 4), out);
        var recovered = out.extract(1, item -> true, false);
        test.expect(count == 1 && expected.equals(recovered),
            "taking a clipboard down restores the one marked item and latest notes · " + face
                + " · recovered " + count + (expected.equals(recovered) ? "" : " · " + recovered));
        floor("air");
    }
}
