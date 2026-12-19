package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import com.hytaleinfinite.signals.SignalPlacement;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.bson.BsonDocument;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** A pair of radios and a workshop dashboard driven by actual storage, shafts and signal ports. */
record InstrumentTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String DISPLAY = "Signals_Display";
    private static final String CONSTANT = "Signals_Constant";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String LEVER = "Kinetic_Analog_Lever";
    private static final int PRESS_AT = 251;

    private int pulseTicks() {
        return (int) Math.ceil(1.5 * world.getTps());
    }

    int schedule() {
        // Run between the world-wide quiet checks, since adjusting a transmitter changes the wiring.
        test.step(220, this::clear);
        test.step(223, this::build);
        test.step(224, this::remoteControls);
        test.step(230, this::configure);
        test.step(241, this::measure);
        test.step(PRESS_AT, this::remote);
        test.step(261, this::retune);
        test.step(274, this::count);
        test.step(287, this::reset);
        test.step(301, this::unplug);
        int quietAt = Math.max(324, PRESS_AT + pulseTicks() + 5);
        test.step(quietAt, this::quiet);
        test.step(quietAt + 6, this::clear);
        return quietAt + 7;
    }

    private void clear() {
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 10; j++) {
                Blocks.place(world, x + i, y, z + j, "air", UP);
            }
        }
    }

    private void put(int i, int j, String block) {
        test.place(x + i, y, z + j, block, UP);
    }

    private Instrument at(int i, int j) {
        return Instrument.at(world, x + i, y, z + j);
    }

    private void use(int i, int j, boolean crouch) {
        InstrumentUse.adjust(world, x + i, y, z + j, crouch, null, false);
    }

    private void wrench(int i, int j) {
        InstrumentUse.adjust(world, x + i, y, z + j, false, null, true);
    }

    private void tune(int i, int j, int channel, boolean crouch) {
        for (int n = 0; n < 16 && at(i, j).channel() != channel; n++) {
            use(i, j, crouch);
        }
    }

    private void state(int i, int j, String expected, String detail) {
        String actual = Blocks.state(world, x + i, y, z + j);
        test.expect(expected.equals(actual), detail + " · expected " + expected + ", saw " + actual);
    }

    private int signal(int i, int j) {
        return SignalInputs.level(world, x + i, y, z + j);
    }

    private void build() {
        put(0, 0, LEVER);
        put(0, 1, WIRELESS);
        put(3, 1, CONSTANT); // Feed the second transmitter from its side.
        put(2, 1, WIRELESS);
        put(4, 1, WIRELESS);
        put(4, 2, DISPLAY);
        put(5, 1, DISPLAY);
        put(7, 1, WIRELESS);
        put(7, 2, DISPLAY);

        put(9, 0, "Furniture_Crude_Chest_Small");
        put(9, 1, OBSERVER);
        put(9, 2, LINK);
        test.place(x + 11, y, z, MOTOR, SOUTH);
        put(11, 1, BOARD);
        put(12, 1, BOARD);
        put(14, 1, TUBE);
        put(15, 1, TUBE);
        put(10, 4, LAMP);
        put(10, 5, DISPLAY);

        put(0, 5, "Circuitry_Battery");
        put(0, 6, LINK);
        put(3, 5, "Circuitry_Fluid_Tank");
        put(3, 6, LINK);
        test.expect(Blocks.place(world, x + 4, y, z + 5, OBSERVER, SignalPlacement.along(1, 0)),
            "turn a second observer to face east, with the tank behind it");
        put(5, 5, DISPLAY);
        test.place(x + 6, y, z + 5, MOTOR, SOUTH);
        put(6, 6, CLOCK);
        put(6, 7, LINK);
        put(9, 6, LEVER);
        put(9, 7, LINK);
        put(11, 7, TUBE);
        put(12, 7, TUBE);
        put(14, 7, LAMP);
        put(15, 7, LAMP);
        test.place(x + 2, y, z + 8, MOTOR, SOUTH);
        put(2, 9, LINK);
    }

    private ItemContainer chest() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 9, y, z).getItemContainer();
    }

    private static Interaction singleClick(Item item, InteractionType button) {
        String id = item.getInteractions().get(button);
        var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
        if (root == null || !root.toPacket().requireNewClick || root.getInteractionIds().length != 1) {
            return null;
        }
        return Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
    }

    private void remoteControls() {
        var item = Item.getAssetMap().getAsset(RemoteControl.ITEM);
        if (!test.expect(item != null && item.getMaxStack() == 1, "each remote has its own slot and channel")) {
            return;
        }
        var tune = singleClick(item, InteractionType.Secondary);
        test.expect(tune instanceof RemoteControl.Tune && tune.toPacket() instanceof SimpleInteraction tuning
            && tuning.next < 0 && tuning.failed < 0 && tune.getEffects().getItemAnimationId() == null
            && tune.getEffects().getLocalSoundEventId() == null && tune.getEffects().getWorldSoundEventId() == null,
            "right click only tunes the remote, with no flash or extra click");
        var press = singleClick(item, InteractionType.Primary);
        if (press == null || press.getClass() != RemoteControl.class || !(press.toPacket() instanceof SimpleInteraction packet)) {
            test.fail("left click must send exactly one remote pulse per press");
            return;
        }
        if (!test.expect(packet.waitForDataFrom == WaitForDataFrom.Server && packet.next >= 0 && packet.failed < 0
            && press.getEffects().getItemAnimationId() == null, "the remote waits for server approval before moving the button")) {
            return;
        }
        var gesture = Interaction.getAssetMap().getAsset(packet.next);
        if (!test.expect(gesture != null && !(gesture instanceof RemoteControl)
            && gesture.toPacket() instanceof SimpleInteraction end && end.next < 0 && end.failed < 0
            && gesture.getRunTime() == 0.2f, "one short button press plays on success")) {
            return;
        }
        var effects = gesture.getEffects();
        var animations = ItemPlayerAnimations.getAssetMap().getAsset(item.getPlayerAnimationsId());
        var clip = animations == null || effects.getItemAnimationId() == null ? null
            : animations.getAnimations().get(effects.getItemAnimationId());
        String pressPath = "Characters/Animations/Infinite/Kinetic/Remote_Press";
        if (test.expect(clip != null && !clip.looping && effects.isClearAnimationOnFinish()
            && (pressPath + "_FPS.blockyanim").equals(clip.firstPerson)
            && (pressPath + ".blockyanim").equals(clip.thirdPerson)
            && clip.thirdPerson.equals(clip.thirdPersonMoving),
            "the remote uses its button and light animation in hand, from outside and while walking")) {
            checkLight(clip.firstPerson);
            checkLight(clip.thirdPerson);
        }
        test.expect(SoundEvent.getAssetMap().getAsset("SFX_Kinetic_Shift") != null
            && press.getEffects().getLocalSoundEventId() == null && press.getEffects().getWorldSoundEventId() == null
            && effects.getLocalSoundEventId() == null && effects.getWorldSoundEventId() == null,
            "the remote has a click sound and its gesture adds no echo");
    }

    private void checkLight(String path) {
        var asset = CommonAssetRegistry.getByName(path);
        if (asset == null) {
            test.fail("missing remote animation " + path);
            return;
        }
        // Loading a clip can require file I/O. Let the world keep ticking while it loads.
        var data = asset.getBlob();
        test.when(data::isDone, 30, () -> test.expect(data.isDone() && !data.isCompletedExceptionally()
            && flashesOnce(data.resultNow()),
            "the remote tip lights only while the key is down in " + path));
    }

    static boolean flashesOnce(byte[] data) {
        var clip = BsonDocument.parse(new String(data, StandardCharsets.UTF_8));
        var tracks = clip.getDocument("nodeAnimations");
        if (!tracks.containsKey("TipLit") || clip.getInt32("duration").getValue() != 12
            || clip.getBoolean("holdLastKeyframe").getValue()) {
            return false;
        }
        var light = tracks.getDocument("TipLit").getArray("shapeVisible");
        boolean lit = false;
        int key = 0;
        for (int frame = 0; frame <= 12; frame++) {
            if (key < light.size() && light.get(key).asDocument().getInt32("time").getValue() == frame) {
                lit = light.get(key++).asDocument().getBoolean("delta").getValue();
            }
            if (lit != (frame >= 4 && frame <= 6)) {
                return false;
            }
        }
        return key == light.size();
    }

    private void filter(String item) {
        InstrumentUse.adjust(world, x + 9, y, z + 1, false, new ItemStack(item, 1), false);
    }

    private Instrument reload(int i, int j) {
        var data = Instrument.CODEC.encode(at(i, j), new ExtraInfo());
        test.expect(Instrument.CODEC.encode(at(i, j).clone(), new ExtraInfo()).equals(data),
            "copying the instrument keeps its settings at " + i + ", " + j);
        return Instrument.CODEC.decode(data, new ExtraInfo());
    }

    private void configure() {
        test.expect(!reload(9, 2).tuned() && at(12, 1).value() == -1,
            "fresh links keep their measurements off channel one, including after a save");
        test.expect(com.hytaleinfinite.kinetic.instruments.Instruments.configure(world, x + 9, y, z + 2, 1, Instrument.Port.REAR, Instrument.Mode.AUTO, 0, "", "")
            && reload(9, 2).tuned(), "choosing channel one enables a saved broadcast");
        Controls.configure(world, x, y, z, 9);
        use(4, 1, false);
        use(7, 1, false);
        tune(7, 1, 2, true);
        chest().setItemStackForSlot((short) 0, new ItemStack(STICK, 34));
        chest().setItemStackForSlot((short) 1, new ItemStack(IRON, 3));
        chest().setItemStackForSlot((short) 2, new ItemStack(STICK, 8));
        filter(STICK);
        KineticSource.set(world, x + 11, y, z, 128);
        tune(0, 6, 2, true);
        tune(3, 6, 3, true);
        tune(6, 7, 4, true);
        tune(9, 7, 5, true);
        tune(11, 7, 5, false);
        tune(2, 9, 7, true);
        for (int n = 0; n < 9; n++) {
            use(9, 7, false);
        }
        for (int i = 14; i <= 15; i++) {
            tune(i, 7, 6, true);
            for (int n = 0; n < 5; n++) {
                InstrumentUse.adjust(world, x + i, y, z + 7, true, null, true);
            }
        }
        put(14, 6, CONSTANT);
        var battery = EnergyLookup.find(world, x, y, z + 5, null);
        for (int n = 0; n < 30 && battery.getAmount() < 4321; n++) {
            battery.insert(4321 - battery.getAmount(), false);
        }
        InstrumentUse.adjust(world, x + 4, y, z + 5, false, new ItemStack(FluidContainers.WATER, 1), false);
        var tank = FluidLookup.find(world, x + 3, y, z + 5, null);
        test.expect(tank.insert("Water", 8765, false) == 8765, "fill a tank for the display link");
        int hour = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime().getHour();
        for (int n = 0; n < 24 && at(6, 6).alarm() != hour; n++) {
            use(6, 6, false);
        }
    }

    private void measure() {
        test.expect(signal(4, 2) == 15 && signal(5, 1) == 15 && signal(7, 2) == 0,
            "the strongest wireless sender reaches the receiver front and side, with a quiet second channel");
        state(4, 1, "ReceiveOn", "wireless receiver shows reception");
        test.expect(reload(7, 1).channel() == 2, "the receiver keeps its frequency");
        test.expect(at(9, 1).value() == 42 && signal(9, 2) == 15 && STICK.equals(reload(9, 1).filter()),
            "observer sees both matching stacks, skips iron, remembers its filter and powers the link");
        test.expect(chest().getItemStack((short) 0).getQuantity() == 34 && chest().getItemStack((short) 2).getQuantity() == 8,
            "watching the chest takes no items");
        state(9, 2, "On", "link transmits the filtered count");
        state(12, 1, "Value42", "the driven board shows the linked item count");
        state(14, 1, "Value4", "the left tube shows the tens");
        state(15, 1, "Value2", "the right tube shows the units");
        state(10, 4, "Green", "the indicator shows a high reading");
        test.expect(signal(10, 5) == 15, "the indicator drives a circuit from the front");
        test.expect(at(0, 6).value() == 4321 && at(3, 6).value() == 8765 && at(2, 9).value() == 16,
            "linked battery, tank and motor report actual energy, millibuckets and RPM");
        test.expect(at(4, 5).value() == 8765 && signal(5, 5) == 15, "a water sample matches the tank behind a rotated observer");
        InstrumentUse.adjust(world, x + 4, y, z + 5, false, new ItemStack(FluidContainers.LAVA, 1), false);
        var clock = at(6, 6);
        long time = clock.value();
        var output = SignalOutputs.source(Blocks.type(world, x + 6, y, z + 6)).sample(world, x + 6, y, z + 6);
        test.expect(time >= 0 && time <= 2359 && at(6, 7).value() == time && output.face() == DOWN
            && output.level() == (time / 100 == clock.alarm() ? 15 : 0) && reload(6, 6).alarm() == clock.alarm(),
            "the driven clock shares hours and minutes, remembers the alarm and sends it down");
        state(14, 7, "Blue", "the first lamp in a latching bank is selected");
        put(2, 1, "air");
        put(14, 6, "air");
        var rule = new HandlingFilter().sample(new ItemStack(STICK, 1)).change(false);
        var card = RoutingTools.write(new ItemStack(Handling.FILTER, 1), rule);
        InstrumentUse.adjust(world, x + 9, y, z + 1, false, card, false);
        var savedRule = reload(9, 1).rule();
        test.expect(savedRule != null && savedRule.denies() && savedRule.accepts(new ItemStack(IRON, 1))
            && !savedRule.accepts(new ItemStack(STICK, 1)), "the observer saves the card rule without keeping the card");
        use(10, 4, false);
        Controls.configure(world, x + 9, y, z + 6, 8);
        var remote = RemoteControl.tuned(new ItemStack(RemoteControl.ITEM, 1), 2);
        RemoteControl.press(world, BlockPos.pack(x + 7 + 256, y, z + 1), new UUID(0, 1), remote);
        RemoteControl.press(world, BlockPos.pack(x, y, z), new UUID(0, 2), new ItemStack(STICK, 1));
    }

    private void remote() {
        test.expect(signal(4, 2) == 9, "breaking a transmitter restores the quieter signal and a stick cannot send a pulse");
        test.expect(signal(7, 2) == 0, "a handset 256 blocks away is out of range");
        state(15, 1, "Value3", "a new observer filter reaches the tube");
        state(12, 1, "Glyph3", "a single digit on a board has no leading zero");
        chest().setItemStackForSlot((short) 3, new ItemStack(IRON, 60));
        chest().setItemStackForSlot((short) 4, new ItemStack(IRON, 60));
        test.later(5, () -> {
            state(14, 1, "Value1", "a three-digit count starts with one digit");
            state(15, 1, "Value23", "the two low digits stay together");
            use(12, 1, false);
            use(14, 1, false);
        });
        test.expect(at(4, 5).value() == 0 && signal(5, 5) == 0 && FluidLookup.find(world, x + 3, y, z + 5, null).amount() == 8765,
            "a different canister rejects the water without draining it");
        state(10, 4, Blocks.DEFAULT_STATE, "a minimum of five rejects three");
        test.expect(at(9, 7).count() == 1 && at(12, 7).value() == 1, "one long pulse counts once across the whole row");
        state(14, 7, "Blue", "the selected lamp stays on after release");
        put(15, 6, CONSTANT);
        var original = new ItemStack(RemoteControl.ITEM, 1);
        var remote = RemoteControl.tuned(original, 2);
        test.expect(RemoteControl.ITEM.equals(remote.getItemId()) && remote.getQuantity() == 1
            && Double.compare(remote.getDurability(), original.getDurability()) == 0,
            "tuning keeps the handset without using durability");
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(remote, new ExtraInfo()), new ExtraInfo());
        test.expect(RemoteControl.channel(saved) == 2 && RemoteControl.channel(original) == 1,
            "each remote keeps its own frequency after saving");
        RemoteControl.press(world, BlockPos.pack(x, y, z), new UUID(0, 2), saved);
        RemoteControl.press(world, BlockPos.pack(x - 300, y, z), new UUID(0, 3), saved);
        int ticks = pulseTicks();
        test.later(ticks - 1, () -> test.expect(at(7, 1).output() == 15 && signal(7, 2) == 15,
            "the receiver holds full strength through the last tick of the remote pulse"));
        test.later(ticks, () -> test.expect(at(7, 1).output() == 0,
            "the remote releases the receiver after 1.5 seconds of server ticks"));
        Controls.configure(world, x + 9, y, z + 6, 0);
    }

    private void retune() {
        test.expect(signal(7, 2) == 15 && signal(4, 2) == 9, "a nearby player's remote powers only channel two");
        state(11, 1, "Value43", "turning one board tunes both to the battery's thousands and hundreds");
        state(12, 1, "Value21", "battery tens and units");
        test.expect(at(14, 1).value() == 4321 && Inspector.inspect(world, x + 14, y, z + 1).stream()
            .noneMatch(line -> line.contains("Scrolling")), "two tubes fit all four digits without scrolling");
        state(14, 1, "Value43", "pair the thousands and hundreds in the first tube");
        state(15, 1, "Value21", "pair the tens and units in the second tube");
        test.expect(Inspector.inspect(world, x + 15, y, z + 1).stream().anyMatch(line -> line.contains("4,321")),
            "the probe shows the whole reading even on a short row");
        state(14, 7, Blocks.DEFAULT_STATE, "another edge releases the last latch");
        state(15, 7, "Blue", "the second lamp is selected");
        Controls.configure(world, x + 9, y, z + 6, 11);
        use(11, 1, false);
        KineticSource.set(world, x + 11, y, z, 16);
        chest().clear();
    }

    private void count() {
        test.expect(at(9, 1).output() == 0 && signal(9, 2) == 0, "observer drops its output after the last matching stack leaves");
        state(11, 1, Blocks.DEFAULT_STATE, "the board goes blank below 30 RPM");
        state(12, 7, "Value2", "two separate rising edges count twice");
        var saved = reload(9, 7);
        test.expect(saved.count() == 2 && saved.mode() == Instrument.Mode.PULSES && saved.channel() == 5,
            "counter settings and count survive saving");
        wrench(9, 7);
        KineticSource.set(world, x + 11, y, z, -128);
    }

    private void reset() {
        test.expect(at(9, 7).count() == 0 && at(12, 7).value() == 0, "reset during a held input does not count a fresh edge");
        state(11, 1, "Value87", "reverse drive restores the board with the tank reading");
        state(12, 1, "Value65", "the four digits come from one source");
        put(3, 6, "air");
        put(0, 6, "air");
        put(15, 0, CONSTANT);
        put(6, 5, "air");
    }

    private void unplug() {
        state(11, 1, Blocks.DEFAULT_STATE, "removing the display link clears its row");
        state(14, 1, "Value1", "unlinked tubes read their rear signal together");
        state(15, 1, "Value5", "unlinked tubes show fifteen");
        test.expect(at(6, 6).value() == -1 && at(6, 6).output() == 0, "a stopped clock stops the alarm");
        put(0, 0, "air");
    }

    private void quiet() {
        test.expect(signal(4, 2) == 0 && signal(7, 2) == 0, "both a broken feed and an expired remote leave their receivers off");
    }
}
