package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instrument.Mode;
import com.hytaleinfinite.kinetic.instruments.Instrument.Port;
import com.hytaleinfinite.kinetic.instruments.Instrument.Tone;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** A powered sign with a second source on one line and two independently tuned chimes. */
record WorkshopInstrumentTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String STICK = "Ingredient_Stick";
    private static final int PRESS = 243;
    private static final UUID OPERATOR = new UUID(15, 9);

    int schedule() {
        int release = PRESS + (int) Math.ceil(1.5 * world.getTps());
        test.step(216, this::clear);
        test.step(219, this::build);
        test.step(227, this::prepare);
        test.step(237, this::idle);
        test.step(PRESS, this::press);
        test.step(PRESS + 6, this::chimes);
        test.step(PRESS + 16, this::address);
        test.step(PRESS + 20, this::live);
        test.step(PRESS + 25, this::digits);
        test.step(release + 6, this::quiet);
        test.step(release + 12, this::split);
        test.step(release + 17, this::fallback);
        test.step(release + 24, this::clear);
        return release + 25;
    }

    private void clear() {
        for (int dx = 2; dx <= 15; dx++) {
            for (int dz = 2; dz <= 8; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
        }
    }

    private void build() {
        for (int dx : new int[]{2, 12, 15}) {
            test.place(x + dx, y, z + 2, WIRELESS, UP);
            test.place(x + dx, y, z + 3, dx == 2 ? LINK : BELL, UP);
        }
        test.place(x + 12, y, z + 4, LINK, UP);
        test.place(x + 8, y, z + 3, "Furniture_Crude_Chest_Small", UP);
        test.place(x + 9, y, z + 3, LINK, UP);
        test.place(x + 5, y, z + 7, MOTOR, SOUTH);
        for (int dx = 5; dx < 9; dx++) {
            test.place(x + dx, y, z + 8, BOARD, UP);
            test.place(x + dx, y + 1, z + 8, BOARD, UP);
        }
        test.place(x + 10, y, z + 8, TUBE, UP);
    }

    private Instrument at(int dx, int dy, int dz) {
        return Instrument.at(world, x + dx, y + dy, z + dz);
    }

    private String state(int dx, int dy, int dz) {
        return Blocks.state(world, x + dx, y + dy, z + dz);
    }

    private void use(int dx, int dy, int dz, boolean crouch, boolean wrench) {
        InstrumentUse.adjust(world, x + dx, y + dy, z + dz, crouch, null, wrench);
    }

    private void receiver(int dx, int channel) {
        use(dx, 0, 2, false, false);
        for (int n = 0; n < 16 && at(dx, 0, 2).channel() != channel; n++) {
            use(dx, 0, 2, false, true);
        }
    }

    private void stock(int amount) {
        var box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 8, y, z + 3);
        box.getItemContainer().setItemStackForSlot((short) 0, new ItemStack(STICK, amount));
    }

    private void prepare() {
        receiver(2, 15);
        receiver(12, 15);
        receiver(15, 16);
        use(12, 0, 3, true, false);
        use(15, 0, 3, false, true);
        stock(23);
        KineticSource.set(world, x + 5, y, z + 7, 64);
        for (int n = 0; n < 4; n++) {
            use(6, 1, 8, true, false);
            use(10, 0, 8, true, false);
        }
        test.expect(configure(world, x + 2, y, z + 3, 13, Port.REAR, Mode.TEXT, 0, "Hall|idle", "Open|run!")
            && configure(world, x + 9, y, z + 3, 14, Port.LEFT, Mode.ITEMS, 2, "n=#", "")
            && configure(world, x + 12, y, z + 4, 12, Port.REAR, Mode.AUTO, 0, "", ""),
            "route a double-height message and point an independent counter at the chest on its left");
        test.expect(!configure(world, x + 2, y, z + 3, 17, Port.FRONT, Mode.FLUID, 9, "", "")
            && !configure(world, x + 12, y, z + 3, 1, Port.REAR, Mode.AUTO, 0, "", ""),
            "reject invalid channels and attempts to reprogramme a bell as a display link");
    }

    private void row(int dy, String text, String... states) {
        for (int col = 0; col < states.length; col++) {
            var cell = at(5 + col, dy, 8);
            String actual = state(5 + col, dy, 8);
            test.expect(states[col].equals(actual) && text.equals(cell.text()) && cell.channel() == 13,
                "sign row " + (2 - dy) + " column " + (col + 1) + " expected " + states[col] + ", saw " + actual);
        }
    }

    private void idle() {
        row(1, "HALL", "GlyphH", "GlyphA", "GlyphL", "GlyphL");
        row(0, "IDLE", "GlyphI", "GlyphD", "GlyphL", "GlyphE");
        test.expect(at(7, 0, 8).row() == 2 && at(7, 1, 8).height() == 2 && at(9, 0, 3).value() == 23
                && at(10, 0, 8).value() == 0 && at(12, 0, 3).count() == 0,
            "one tuned rectangle, one separate channel, and no numeric leak from text into a tube");
        var linked = at(2, 0, 3);
        var saved = Instrument.CODEC.decode(Instrument.CODEC.encode(linked.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.channel() == 13 && saved.mode() == Mode.TEXT && saved.caption().equals("HALL|IDLE")
                && saved.litCaption().equals("OPEN|RUN!") && saved.value() == -1,
            "save both captions and channel while leaving the live input to be sampled again");
        for (String suffix : new String[]{"_Low", "", "_High"}) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Chime" + suffix, -1) >= 0,
                "workshop chime sound is available " + suffix);
        }
    }

    private void press() {
        var blank = new ItemStack(RemoteControl.ITEM, 1);
        var a = RemoteControl.named(RemoteControl.tuned(blank, 15), "Low");
        var b = RemoteControl.named(RemoteControl.tuned(RemoteControl.select(a, 1), 16), "High");
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(b, new ExtraInfo()), new ExtraInfo());
        var first = RemoteControl.select(saved, 0);
        test.expect(RemoteControl.channel(blank) == 1 && RemoteControl.channel(first) == 15
                && RemoteControl.active(saved) == 1 && RemoteControl.channel(saved) == 16
                && RemoteControl.label(first, 1).equals("High") && RemoteControl.label(saved, 0).equals("Low")
                && first.getQuantity() == 1 && Double.compare(blank.getDurability(), saved.getDurability()) == 0,
            "six independent keys travel with one handset without altering stock or durability");
        long origin = BlockPos.pack(x + 8, y, z + 14);
        RemoteControl.press(world, origin, OPERATOR, first);
        RemoteControl.press(world, origin, OPERATOR, saved);
    }

    private void chimes() {
        row(1, "OPEN", "GlyphO", "GlyphP", "GlyphE", "GlyphN");
        row(0, "RUN!", "GlyphR", "GlyphU", "GlyphN", "GlyphBang");
        test.expect("Ringing".equals(state(12, 0, 3)) && "Ringing".equals(state(15, 0, 3))
                && at(12, 0, 3).tone() == Tone.LOW && at(15, 0, 3).tone() == Tone.HIGH
                && at(12, 0, 4).value() == 1 && at(10, 0, 8).value() == 0,
            "two commands from one player ring different notes and a link reports the chime count");
        configure(world, x + 9, y, z + 3, 13, Port.LEFT, Mode.ITEMS, 2, "N=#", "");
    }

    private void address() {
        var bell = at(12, 0, 3);
        var saved = Instrument.CODEC.decode(Instrument.CODEC.encode(bell.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(at(12, 0, 2).output() == 15 && saved.count() == 1 && saved.tone() == Tone.LOW
                && Blocks.DEFAULT_STATE.equals(state(12, 0, 3)),
            "the striker settles once after twelve ticks even while a command is still held");
        row(1, "OPEN", "GlyphO", "GlyphP", "GlyphE", "GlyphN");
        row(0, "N=23", "GlyphN", "GlyphEqual", "Glyph2", "Glyph3");
        var link = at(9, 0, 3);
        var programme = Instrument.CODEC.decode(Instrument.CODEC.encode(link, new ExtraInfo()), new ExtraInfo());
        test.expect(programme.port() == Port.LEFT && programme.line() == 2 && programme.caption().equals("N=#"),
            "the selected source face, addressed line and value marker survive a reload");
        stock(42);
    }

    private void live() {
        row(0, "N=42", "GlyphN", "GlyphEqual", "Glyph4", "Glyph2");
        test.expect("Value2".equals(state(10, 0, 8))
                && Inspector.inspect(world, x + 5, y, z + 8).stream().anyMatch(line -> line.contains("N=42")),
            "a formatted stock count remains numeric at the tube and legible in the Probe");
        configure(world, x + 9, y, z + 3, 13, Port.LEFT, Mode.ITEMS, 2, "", "");
    }

    private void digits() {
        row(0, "", Blocks.DEFAULT_STATE, Blocks.DEFAULT_STATE, Blocks.DEFAULT_STATE, "Value42");
        test.expect(at(12, 0, 3).count() == 1 && at(15, 0, 3).count() == 1,
            "a steady high signal never repeats a chime");
    }

    private void quiet() {
        test.expect(at(12, 0, 2).output() == 0 && at(15, 0, 2).output() == 0,
            "both channels released after one and a half seconds");
        row(1, "HALL", "GlyphH", "GlyphA", "GlyphL", "GlyphL");
        use(12, 0, 3, false, false);
        use(12, 0, 3, false, false);
        test.expect(at(12, 0, 3).count() == 2 && "Ringing".equals(state(12, 0, 3)),
            "a manual press rings, and a second press during the same swing is ignored");
        use(6, 0, 8, false, true);
        Blocks.place(world, x + 9, y, z + 3, "air", UP);
    }

    private void split() {
        test.expect(at(8, 0, 8).channel() == 12 && at(5, 1, 8).channel() == 13 && at(7, 1, 8).height() == 1,
            "a wrench peels one row onto another channel without retuning the upper row");
        use(7, 0, 8, false, false);
    }

    private void fallback() {
        row(0, "IDLE", "GlyphI", "GlyphD", "GlyphL", "GlyphE");
        test.expect(at(8, 0, 8).height() == 2 && at(12, 0, 4).value() == 2,
            "matching rows join again and use the general message when a dedicated source is removed");
    }

    private static void type(PretendPlayer visitor, String field, String value) {
        var edit = new BsonDocument("Button", new BsonString(field)).append("@Value", new BsonString(value));
        visitor.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    void use(PretendPlayer visitor, Runnable then) {
        // These two blocks are separate from the scheduled motor test. Return the visitor's hand unaltered.
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var inventory = bar.getInventory();
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var before = inventory.getItemStack(slot);
        var link = new Vector3i(x + 19, y, z + 21);
        for (int dz = 20; dz <= 21; dz++) {
            Blocks.place(world, x + 19, y, z + dz, "air", UP);
        }
        test.later(2, () -> {
            test.place(link.x, link.y, link.z, LINK, UP);
            test.place(link.x, link.y, link.z - 1, WIRELESS, UP);
            visitor.stand(link.x + .5, y, link.z + 2.5);
        });
        test.later(7, () -> {
            use(19, 0, 20, false, false);
            for (int i = 0; i < 3; i++) {
                use(19, 0, 20, false, true);
            }
            test.expect(BlockScreen.open(LINK, ref, store, world, link), "open the display link at arm's length");
        });
        test.later(10, () -> {
            visitor.click("Mode10");
            visitor.click("Side4");
            visitor.click("Line5");
            visitor.click("Ch14");
            type(visitor, "Edit", "hAll #|9!");
            visitor.click("Write");
            visitor.click("Ch999");
        });
        test.later(14, () -> {
            Instrument s = at(19, 0, 21);
            test.expect(s != null && s.port() == Port.RIGHT && s.mode() == Mode.TEXT && s.line() == 5
                    && s.channel() == 14 && s.caption().equals("HALL #|9!")
                    && "HALL #|9!".equals(visitor.text("Normal")) && "H".equals(visitor.text("Flap0")),
                "the link accepts its own selectors and typed message, previews the first letter and rejects unknown keys");
            visitor.click("Close");
        });
        test.later(18, () -> {
            if (active < 0) {
                bar.setActiveSlot((byte) slot, ref, store);
            }
            inventory.setItemStackForSlot(slot, new ItemStack(RemoteControl.ITEM, 1), false);
            test.expect(BlockScreen.open(RemoteControl.ITEM, ref, store, world, link), "open the active handset");
        });
        test.later(21, () -> {
            visitor.click("Ch14");
            type(visitor, "NameField", "Lift");
            visitor.click("Rename");
            visitor.click("Key5");
            visitor.click("Ch11");
        });
        test.later(25, () -> {
            var handset = inventory.getItemStack(slot);
            test.expect(RemoteControl.active(handset) == 5 && RemoteControl.channel(handset) == 11
                    && RemoteControl.channel(handset, 0) == 14 && RemoteControl.label(handset, 0).equals("Lift")
                    && visitor.text("Frequency0").equals("14") && visitor.text("Frequency5").equals("11")
                    && at(19, 0, 20).output() == 0,
                "the visitor can rename and tune individual commands without sending a pulse");
            visitor.click("Send0");
        });
        test.later(30, () -> {
            test.expect(at(19, 0, 20).output() == 15 && RemoteControl.active(inventory.getItemStack(slot)) == 5,
                "send a different command from the open handset without changing the left-click key");
            inventory.setItemStackForSlot(slot, new ItemStack(STICK, 1), false);
            visitor.click("Ch8");
        });
        test.later(34, () -> {
            test.expect(!visitor.hasPage() && STICK.equals(inventory.getItemStack(slot).getItemId()),
                "a stale tuning event closes the handset and leaves the replacement item intact");
            if (visitor.hasPage()) {
                visitor.dismiss();
            }
            if (ItemStack.isEmpty(before)) {
                inventory.removeItemStackFromSlot(slot, false);
            } else {
                inventory.setItemStackForSlot(slot, before, false);
            }
            if (active < 0) {
                bar.setActiveSlot(active, ref, store);
            }
            visitor.stand(origin.x(), origin.y(), origin.z());
            Blocks.place(world, link.x, link.y, link.z, "air", UP);
            Blocks.place(world, link.x, link.y, link.z - 1, "air", UP);
            then.run();
        });
    }
}
