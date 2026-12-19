package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.server.core.asset.type.inputaction.InputActionDefinition;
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
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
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
    private static final UUID PARTNER = new UUID(15, 90);

    int schedule() {
        int duration = (int) Math.ceil(1.5 * world.getTps());
        int release = PRESS + duration;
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
        int write = release + 25;
        test.step(release + 18, () -> KineticSource.set(world, x + 5, y, z + 7, 30));
        test.step(write, this::writeSign);
        test.step(write + 3, () -> test.expect(state(5, 1, 8).startsWith("Glyph")
            && "MINE".equals(at(5, 1, 8).text()), "a slow flap keeps its incoming text available during the spin"));
        int burst = write + Math.ceilDiv(45 * world.getTps(), 20) + 2;
        var movements = new java.util.HashSet<String>();
        var landings = new java.util.HashSet<Integer>();
        for (int tick = write + 1; tick < burst; tick++) {
            test.step(tick, () -> {
                String current = state(5, 1, 8);
                if (current.startsWith("Glyph")) movements.add(current);
                int matches = 0;
                for (int col = 0; col < 4; col++) {
                    if (state(5 + col, 1, 8).equals("Glyph" + "MINE".charAt(col))) matches++;
                    if (state(5 + col, 0, 8).equals("Glyph" + "DOCK".charAt(col))) matches++;
                }
                landings.add(matches);
            });
        }
        test.step(burst, () -> {
            test.expect(movements.size() >= 3 && landings.size() >= 3 && landings.contains(8),
                "the lowest board speed cycles letters and lands each flap separately · " + movements + " " + landings);
            burst();
        });
        test.step(burst + 1, this::readSign);
        test.step(burst + 10, () -> InstrumentUse.adjust(world, x + 6, y, z + 8, false,
            Parcel.tune(new ItemStack(Parcel.TAG, 1), "Ramp"), false));
        test.step(burst + 13, () -> row(0, "RAMP", "GlyphR", "GlyphA", "GlyphM", "GlyphP"));
        test.step(burst + 15, () -> {
            use(6, 0, 8, false, false);
            use(14, 0, 7, false, false);
        });
        test.step(burst + 20, () -> {
            test.expect(at(7, 0, 8).caption().isEmpty() && at(7, 0, 8).channel() == 13
                && !at(7, 0, 8).text().equals("RAMP") && at(7, 1, 8).text().equals("MINE"),
                "clearing just the lower caption restores its channel without disturbing the top");
            test.expect("Value15".equals(state(14, 0, 7)), "a cleared tube goes back to local signal strength");
        });
        test.step(burst + 21, this::colourTube);
        test.step(burst + 25, () -> {
            var tube = at(14, 0, 7);
            test.expect("Blue_Light".equals(tube.ink()) && tube.value() == 15 && tubeLetters(world, x + 14, y, z + 7) == 2,
                "two coloured filaments retain the full direct reading");
            InstrumentUse.adjust(world, x + 14, y, z + 7, false, Parcel.tune(new ItemStack(Parcel.TAG), "WX"), false);
        });
        test.step(burst + 29, () -> {
            var tube = at(14, 0, 7);
            test.expect("WX".equals(tube.text()) && tubeLetters(world, x + 14, y, z + 7) == 2
                && "Blue_Light".equals(Instrument.CODEC.decode(Instrument.CODEC.encode(tube)).ink()),
                "both hand-written letters survive the colour change and the ink saves");
            InstrumentUse.adjust(world, x + 14, y, z + 7, false, new ItemStack("Infinite_Canister_Water"), false);
            use(14, 0, 7, false, false);
        });
        test.step(burst + 32, () -> test.expect("Value15".equals(state(14, 0, 7)) && tubeLetters(world, x + 14, y, z + 7) == 0,
            "washing the row restores the ordinary amber display without extra props"));
        test.step(burst + 2, () -> tap(PARTNER, 15, 1));
        test.step(burst + 4, () -> tap(OPERATOR, 15, 1));
        test.step(burst + 6, () -> tap(PARTNER, 15, 2));
        // Two 20 Hz wiring samples per tap, plus the receiver-to-machine handoff.
        test.step(burst + (14 * world.getTps() + 19) / 20 + 4, this::checkBurst);
        test.step(burst + duration + 1, () -> test.expect(at(15, 0, 2).output() == 0 && at(12, 0, 2).output() == 15,
            "the other key releases on its own deadline during a burst"));
        test.step(burst + duration + 5, () -> test.expect(at(12, 0, 2).output() == 15,
            "the first player's release leaves the second player's hold intact"));
        int flood = burst + duration + 10;
        test.step(flood, this::flood);
        int drained = flood + (32 * world.getTps() + 19) / 20 + 5;
        test.step(drained, this::checkFlood);
        test.step(drained + 2, this::clear);
        return drained + 3;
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
        test.place(x + 10, y, z + 7, LINK, UP);
        test.place(x + 14, y, z + 7, TUBE, UP);
        test.place(x + 15, y, z + 7, "Signals_Constant", UP);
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
        KineticSource.set(world, x + 5, y, z + 7, 256);
        for (int n = 0; n < 4; n++) {
            use(6, 1, 8, true, false);
            use(10, 0, 8, true, false);
        }
        test.expect(configure(world, x + 10, y, z + 7, 11, Port.FRONT, Mode.TUBES, 0, "", ""),
            "repeat a tube readout on a different channel");
        test.expect(configure(world, x + 2, y, z + 3, 13, Port.REAR, Mode.TEXT, 0, "Hall|idle", "Open|run!")
            && configure(world, x + 9, y, z + 3, 14, Port.LEFT, Mode.ITEMS, 2, "n=#", "")
            && configure(world, x + 12, y, z + 4, 12, Port.REAR, Mode.AUTO, 0, "", ""),
            "route a double-height message and point an independent counter at the chest on its left");
        test.expect(!configure(world, x + 2, y, z + 3, 17, Port.FRONT, Mode.FLUID, 65, "", "")
            && !configure(world, x + 12, y, z + 3, 1, Port.REAR, Mode.AUTO, 0, "", ""),
            "reject invalid channels and attempts to reprogramme a bell as a display link");
        test.expect(!configure(world, x + 2, y, z + 3, 13, Port.FRONT, Mode.FLUID, 65, "", "")
            && configure(world, x + 10, y, z + 7, 11, Port.FRONT, Mode.TUBES, 64, "", ""),
            "reject a sixty-fifth line while accepting the last physical row");
        Instrument edge = at(10, 0, 7);
        test.expect(Instrument.CODEC.decode(Instrument.CODEC.encode(edge, new ExtraInfo()), new ExtraInfo()).line() == 64,
            "the line selector survives a component round trip on the last page");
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
        test.expect("HALL".equals(at(10, 0, 8).text()) && "HALL".equals(at(10, 0, 7).text()),
            "a link repeats the whole message behind a scrolling pair of filaments");
        test.expect("Value15".equals(state(14, 0, 7)), "a single tube reads fifteen from its side · " + state(14, 0, 7));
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
        test.expect("N=23".equals(at(10, 0, 8).text()) && "N=23".equals(at(10, 0, 7).text()),
            "a tube relay follows the closest addressed message including its value marker");
        var link = at(9, 0, 3);
        var programme = Instrument.CODEC.decode(Instrument.CODEC.encode(link, new ExtraInfo()), new ExtraInfo());
        test.expect(programme.port() == Port.LEFT && programme.line() == 2 && programme.caption().equals("N=#"),
            "the selected source face, addressed line and value marker survive a reload");
        stock(42);
    }

    private void live() {
        row(0, "N=42", "GlyphN", "GlyphEqual", "Glyph4", "Glyph2");
        test.expect(at(10, 0, 8).value() == 42
                && Inspector.inspect(world, x + 5, y, z + 8).stream().anyMatch(line -> line.contains("N=42")),
            "a formatted stock count remains numeric at the tube and legible in the Probe");
        configure(world, x + 9, y, z + 3, 13, Port.LEFT, Mode.ITEMS, 2, "", "");
    }

    private void digits() {
        row(0, "", Blocks.DEFAULT_STATE, Blocks.DEFAULT_STATE, Blocks.DEFAULT_STATE, "Value42");
        test.expect("Value42".equals(state(10, 0, 8)) && tubeLetters(world, x + 10, y, z + 8) == 0
            && "42".equals(at(10, 0, 7).text()), "numeric mode removes floating letters and fits two digits on one tube");
        configure(world, x + 9, y, z + 3, 13, Port.LEFT, Mode.ITEMS, 2, "HI", "");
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
        test.expect("HI".equals(at(10, 0, 8).text()) && tubeLetters(world, x + 10, y, z + 8) == 2,
            "two letter models share a single glass housing");
        Blocks.place(world, x + 10, y, z + 8, "air", UP);
        use(6, 0, 8, false, true);
        Blocks.place(world, x + 9, y, z + 3, "air", UP);
    }

    private void split() {
        test.expect(tubeLetters(world, x + 10, y, z + 8) == 0 && at(10, 0, 7).text().isEmpty(),
            "removing a tube also removes both letter props and its relay");
        test.expect(at(8, 0, 8).channel() == 12 && at(5, 1, 8).channel() == 13 && at(7, 1, 8).height() == 1,
            "a wrench peels one row onto another channel without retuning the upper row");
        use(7, 0, 8, false, false);
    }

    private void fallback() {
        row(0, "IDLE", "GlyphI", "GlyphD", "GlyphL", "GlyphE");
        test.expect(at(8, 0, 8).height() == 2 && at(12, 0, 4).value() == 2,
            "matching rows join again and use the general message when a dedicated source is removed");
    }

    private void writeSign() {
        var book = ClipboardBook.write(new ItemStack(WorkshopKit.CLIPBOARD, 1), false, List.of(
            new ClipboardBook.Line("done", true), new ClipboardBook.Line("Mine", false), new ClipboardBook.Line("Dock", false)));
        InstrumentUse.adjust(world, x + 6, y + 1, z + 8, false, book, false);
        InstrumentUse.adjust(world, x + 14, y, z + 7, false, Parcel.tune(new ItemStack(Parcel.TAG, 1), "AB"), false);
    }

    private void readSign() {
        row(1, "MINE", "GlyphM", "GlyphI", "GlyphN", "GlyphE");
        row(0, "DOCK", "GlyphD", "GlyphO", "GlyphC", "GlyphK");
        var sign = at(5, 1, 8);
        var restored = Instrument.CODEC.decode(Instrument.CODEC.encode(sign.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(restored.caption().equals("MINE") && "AB".equals(at(14, 0, 7).text())
            && tubeLetters(world, x + 14, y, z + 7) == 2, "keep a clipboard caption through reload and show two tag letters");
        KineticSource.set(world, x + 5, y, z + 7, 256);
    }

    private void tap(UUID who, int channel, int presses) {
        var remote = RemoteControl.tuned(new ItemStack(RemoteControl.ITEM, 1), channel);
        for (int i = 0; i < presses; i++) {
            RemoteControl.press(world, BlockPos.pack(x + 8, y, z + 14), who, remote);
        }
    }

    private void burst() {
        tap(OPERATOR, 15, 3);
        tap(OPERATOR, 16, 1);
        var remote = RemoteControl.tuned(new ItemStack(RemoteControl.ITEM, 1), 15);
        RemoteControl.press(world, BlockPos.pack(x + 12 + 256, y, z + 2), new UUID(15, 91), remote);
    }

    private void checkBurst() {
        test.expect(at(12, 0, 3).count() == 9 && at(2, 0, 3).count() == 8,
            "two players' seven taps make seven distinct edges at both the bell and the display link"
                + " (rings " + at(12, 0, 3).count() + "/9, link " + at(2, 0, 3).count() + "/8)");
        test.expect(at(12, 0, 2).output() == 15 && at(15, 0, 3).count() == 2,
            "the last tap holds the receiver high and rapid taps do not interrupt the neighbouring channel");
    }

    private void flood() {
        test.expect(at(12, 0, 2).output() == 0 && at(15, 0, 2).output() == 0,
            "the end of an overlapping burst reliably releases both channels");
        tap(OPERATOR, 15, 40);
        tap(PARTNER, 15, 40);
    }

    private void checkFlood() {
        test.expect(at(12, 0, 3).count() == 25 && at(2, 0, 3).count() == 24 && at(12, 0, 2).output() == 0,
            "a packet flood delivers eight taps per player, drains in order, and never sticks high"
                + " (rings " + at(12, 0, 3).count() + "/25, link " + at(2, 0, 3).count() + "/24, level "
                + at(12, 0, 2).output() + ")");
    }

    private static void type(PretendPlayer visitor, String field, String value) {
        var edit = new BsonDocument("Button", new BsonString(field)).append("@Value", new BsonString(value));
        visitor.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    private void colourTube() {
        var type = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(TUBE);
        for (String wool : List.of("Black", "Blue", "Blue_Light", "Cyan", "Cyan_Light", "Gray", "Gray_Light", "Green",
                "Green_Light", "Orange", "Orange_Light", "Pink", "Pink_Light", "Purple", "Purple_Light",
                "Red", "Red_Light", "White", "Yellow", "Yellow_Light")) {
            var colour = new ItemStack("Cloth_Block_Wool_" + wool, 2);
            var glyph = type.getBlockForState("Ink" + wool.replace("_", "") + "GlyphQuestion");
            test.expect(glyph != null && !glyph.isUnknown() && InstrumentUse.adjust(world, x + 14, y, z + 7, false, colour, false) != null
                && wool.equals(at(14, 0, 7).ink()) && colour.getQuantity() == 2, "set tube wool ink " + wool);
        }
        InstrumentUse.adjust(world, x + 14, y, z + 7, false, new ItemStack("Cloth_Block_Wool_Blue_Light"), false);
    }

    private void clearDesk() {
        for (int dx : new int[]{19, 21}) {
            for (int dz = 20; dz <= 21; dz++) {
                Blocks.place(world, x + dx, y, z + dz, "air", UP);
            }
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.keepUp(true);
        // This desk is separate from the scheduled motor test. Return the visitor's hand unaltered.
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var inventory = bar.getInventory();
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var before = inventory.getItemStack(slot);
        var link = new Vector3i(x + 19, y, z + 21);
        clearDesk();
        test.later(2, () -> {
            test.place(link.x, link.y, link.z, LINK, UP);
            test.place(link.x, link.y, link.z - 1, WIRELESS, UP);
            test.place(link.x + 2, link.y, link.z - 1, WIRELESS, UP);
            test.place(link.x + 2, link.y, link.z, BELL, UP);
            visitor.stand(link.x + .5, y, link.z + 2.5);
        });
        test.later(7, () -> {
            for (int dx : new int[]{19, 21}) {
                use(dx, 0, 20, false, false);
                for (int i = 0; i < (dx == 19 ? 3 : 5); i++) {
                    use(dx, 0, 20, false, true);
                }
            }
            test.expect(BlockScreen.open(LINK, ref, store, world, link), "open the display link at arm's length");
        });
        test.later(9, () -> {
            visitor.click("Modes");
            visitor.click("Mode1");
        });
        test.later(11, () -> {
            test.expect(at(19, 0, 21).mode() == Mode.FLUID_LIST && "Fluids".equals(visitor.text("ModeText1")),
                "the second display page selects a fluid report · " + at(19, 0, 21).mode() + " · " + visitor.text("ModeText1"));
            visitor.click("Modes");
            visitor.click("Modes");
            visitor.click("Modes");
            visitor.click("Mode10");
            visitor.click("Side4");
            for (int i = 1; i < 8; i++) visitor.click("Rows");
            visitor.click("Line8");
            visitor.click("Ch14");
            type(visitor, "Edit", "hAll #|9!");
            visitor.click("Write");
            visitor.click("Ch999");
        });
        test.later(14, () -> {
            Instrument s = at(19, 0, 21);
            test.expect(s != null && s.port() == Port.RIGHT && s.mode() == Mode.TEXT && s.line() == 64 && "64".equals(visitor.text("LineText8"))
                    && s.channel() == 14 && s.caption().equals("HALL #|9!")
                    && "HALL #|9!".equals(visitor.text("Normal")) && "H".equals(visitor.text("Flap0")),
                "the link accepts its own selectors and typed message, previews the first letter and rejects unknown keys");
            visitor.click("Rows");
            visitor.click("Line5");
            visitor.click("Side0");
            visitor.click("Mode9");
        });
        test.later(16, () -> {
            Instrument s = at(19, 0, 21);
            test.expect(s.port() == Port.REAR && s.mode() == Mode.PULSES && s.line() == 5 && s.count() == 0,
                "the desk counter starts at zero and samples the receiver behind it");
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
            test.expect(at(19, 0, 20).output() == 15 && at(19, 0, 21).count() == 1
                    && RemoteControl.active(inventory.getItemStack(slot)) == 5,
                "send a different command from the open handset without changing the left-click key");
            visitor.keepUp(false);
            visitor.click("Send0");
            visitor.click("Send0");
            visitor.click("Send0");
        });
        test.later(32, () -> visitor.click("Send0"));
        test.later(34, () -> visitor.keepUp(true));
        test.later(49, () -> {
            test.expect(at(19, 0, 21).count() == 5 && visitor.text("Active").contains("×5")
                    && RemoteControl.active(inventory.getItemStack(slot)) == 5,
                "repeat Send taps before feedback arrives and count each one without changing the selected key"
                    + " (counter " + at(19, 0, 21).count() + "/5, panel " + visitor.text("Active") + ")");
            visitor.click("Key0");
            visitor.click("Ch12");
            visitor.click("Send0");
        });
        test.later(54, () -> {
            test.expect(RemoteControl.channel(inventory.getItemStack(slot)) == 12 && at(19, 0, 21).count() == 5
                    && at(21, 0, 20).output() == 15 && at(21, 0, 21).count() == 1,
                "retuning a key while its previous channel is still high sends only on the new channel"
                    + " (counter " + at(19, 0, 21).count() + "/5, bell " + at(21, 0, 21).count() + "/1)");
            inventory.setItemStackForSlot(slot, new ItemStack(STICK, 1), false);
            visitor.click("Ch8");
            visitor.click("Send0");
        });
        test.later(59, () -> {
            test.expect(!visitor.hasPage() && STICK.equals(inventory.getItemStack(slot).getItemId())
                    && at(21, 0, 21).count() == 1,
                "stale tuning and send events close the handset without an extra command or a change to the replacement item");
            if (visitor.hasPage()) {
                visitor.dismiss();
            }
        });
        short left = (short) ((slot + 1) % 9), right = (short) ((slot + 2) % 9);
        var oldLeft = inventory.getItemStack(left);
        var oldRight = inventory.getItemStack(right);
        var firstItem = new ItemStack(STICK, 3);
        var secondItem = new ItemStack("Ingredient_Bar_Iron", 5);
        test.later(63, () -> {
            inventory.setItemStackForSlot(left, firstItem, false);
            inventory.setItemStackForSlot(right, secondItem, false);
            inventory.setItemStackForSlot(slot, new ItemStack(RemoteControl.ITEM, 1), false);
            test.expect(BlockScreen.open(RemoteControl.ITEM, ref, store, world, link), "open both frequency slots");
        });
        test.later(67, () -> {
            visitor.click("Key3");
            visitor.click("Hotbar", left, false);
            visitor.click("Hotbar", right, true);
        });
        test.later(72, () -> {
            var key = RemoteControl.frequency(inventory.getItemStack(slot), 3);
            test.expect(key.first().equals(STICK) && key.second().equals(secondItem.getItemId())
                && visitor.text("FirstName").equals("Stick") && visitor.text("SecondName").equals("Bar Iron"),
                "two hotbar clicks fill consecutive examples on the selected key · " + key);
            visitor.click("Sample0", 0, false);
        });
        test.later(76, () -> {
            var key = RemoteControl.frequency(inventory.getItemStack(slot), 3);
            test.expect(key.first().isEmpty() && key.second().equals(secondItem.getItemId()),
                "clearing a sample preserves the other half of the pair");
            visitor.click("First");
            visitor.click("Hotbar", left, false);
            visitor.click("Ch16");
        });
        test.later(81, () -> {
            var key = RemoteControl.frequency(inventory.getItemStack(slot), 3);
            test.expect(key.number() == 16 && firstItem.equals(inventory.getItemStack(left))
                && secondItem.equals(inventory.getItemStack(right)), "return to channel 16 without moving either sample");
            visitor.click("Close");
            if (ItemStack.isEmpty(oldLeft)) inventory.removeItemStackFromSlot(left, false);
            else inventory.setItemStackForSlot(left, oldLeft, false);
            if (ItemStack.isEmpty(oldRight)) inventory.removeItemStackFromSlot(right, false);
            else inventory.setItemStackForSlot(right, oldRight, false);
        });
        int begin = 64 + 2 * world.getTps();
        var handset = RemoteControl.tuned(RemoteControl.select(
            RemoteControl.tuned(new ItemStack(RemoteControl.ITEM, 1), 14), 1), 12);
        test.later(begin, () -> {
            for (int key = 0; key < RemoteControl.KEYS; key++) {
                String id = "Kinetic_Remote_" + (char) ('A' + key);
                var binding = InputActionDefinition.getAssetMap().getAsset(id);
                test.expect(binding != null && !binding.isUnknown() && binding.toPacket().scancode != null,
                    "register a remappable handset key " + id);
            }
            test.expect(at(19, 0, 20).output() == 0 && at(21, 0, 20).output() == 0, "previous Send pulses have ended");
            inventory.setItemStackForSlot(slot, handset, false);
            visitor.input("Kinetic_Remote_A", InputActionTrigger.Started);
            visitor.input("Kinetic_Remote_B", InputActionTrigger.Started);
        });
        test.later(begin + 5, () -> {
            test.expect(at(19, 0, 20).output() == 15 && at(21, 0, 20).output() == 15,
                "two independent held bindings reach the two receiver channels together");
            visitor.input("Kinetic_Remote_B", InputActionTrigger.Started);
        });
        int end = begin + 2 * world.getTps() + 8;
        test.later(end, () -> {
            test.expect(at(19, 0, 20).output() == 15 && at(21, 0, 20).output() == 15
                && at(19, 0, 21).count() == 6 && at(21, 0, 21).count() == 2,
                "held channels outlast click pulses without repeating the bell or counter");
            visitor.input("Kinetic_Remote_A", InputActionTrigger.Completed);
        });
        test.later(end + 5, () -> {
            test.expect(at(19, 0, 20).output() == 0 && at(21, 0, 20).output() == 15,
                "releasing A does not interrupt held B");
            visitor.input("Kinetic_Remote_B", InputActionTrigger.Canceled);
        });
        test.later(end + 10, () -> {
            test.expect(at(21, 0, 20).output() == 0, "a canceled key releases its channel immediately");
            visitor.input("Kinetic_Remote_A", InputActionTrigger.Started);
        });
        test.later(end + 15, () -> {
            test.expect(at(19, 0, 20).output() == 15, "start another physical hold");
            inventory.setItemStackForSlot(slot, new ItemStack(STICK, 1), false);
        });
        test.later(end + 20, () -> {
            test.expect(at(19, 0, 20).output() == 0, "changing items releases a key even without a release packet");
            visitor.input("Kinetic_Remote_B", InputActionTrigger.Started);
        });
        test.later(end + 24, () -> inventory.setItemStackForSlot(slot, handset, false));
        test.later(end + 29, () -> {
            test.expect(at(19, 0, 20).output() == 0 && at(21, 0, 20).output() == 0
                    && handset.equals(inventory.getItemStack(slot)),
                "a key held without a remote cannot start when the handset returns");
            visitor.input("Kinetic_Remote_A", InputActionTrigger.Completed);
            visitor.input("Kinetic_Remote_B", InputActionTrigger.Completed);
            new RemoteStandTests(test, world, new Vector3i(link.x, y, link.z + 3)).run(visitor, handset, () -> {
                if (ItemStack.isEmpty(before)) {
                    inventory.removeItemStackFromSlot(slot, false);
                } else {
                    inventory.setItemStackForSlot(slot, before, false);
                }
                if (active < 0) {
                    bar.setActiveSlot(active, ref, store);
                }
                visitor.stand(origin.x(), origin.y(), origin.z());
                clearDesk();
                then.run();
            });
        });
    }
}
