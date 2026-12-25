package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SignalSensor;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Two rotated loops, independent spool users, physical loads, storage pulses and travelling vibrations. */
final class SensorsTests {
    private static final String POST = "Signals_Wire_Post";
    private static final String RELAY = "Signals_Wire_Relay";
    private static final String HOOK = "Signals_Tripwire_Hook";
    private static final String LIGHT = "Signals_Light_Weighted_Pressure_Plate";
    private static final String HEAVY = "Signals_Heavy_Weighted_Pressure_Plate";
    private static final String SENSOR = "Signals_Vibration_Sensor";
    private static final String READER = "Signals_Trapped_Reader";
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STONE = "Rock_Stone";
    private static final String DISPLAY = "Signals_Display";
    private static final UUID FIRST = new UUID(18, 1);
    private static final UUID SECOND = new UUID(18, 2);
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final SignalNetwork signals;
    private long start;
    private int checked;
    private long arrival;
    private int ringing;
    private int cooled;
    private Ref<EntityStore> prop;

    SensorsTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        signals = SignalNetwork.of(world);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(10, this::build);
        test.step(17, this::link);
        test.step(25, this::begin);
        for (int tick = 26; tick <= 57; tick++) {
            test.step(tick, this::trace);
        }
        test.step(32, () -> chest().setItemStackForSlot((short) 0, new ItemStack(IRON, 6), false));
        test.step(40, () -> {
            test.expect(level(at(23, 16)) == 0, "reader ignores unselected material");
            chest().setItemStackForSlot((short) 1, new ItemStack(STICK, 11), false);
        });
        test.step(48, this::deposit);
        test.step(61, this::boost);
        test.step(68, this::handoff);
        test.step(74, this::cut);
        test.step(81, this::restore);
        test.step(88, this::breakPost);
        test.step(96, this::replace);
        test.step(104, this::weights);
        test.step(124, this::filter);
        test.step(135, this::contacts);
        test.step(157, this::release);
        test.step(164, this::vibrate);
        for (int tick = 165; tick <= 265; tick++) {
            test.step(tick, this::echo);
        }
        test.step(268, this::quiet);
        test.step(275, this::clear);
        test.step(281, () -> test.expect(pieces("Signals_Wire_Span", 4) == 0
            && pieces("Signals_Tripwire_Line", 15) == 0, "removing the final terminal retires every visible span"));
        return 282;
    }

    private void clear() {
        for (int i = 0; i <= 27; i++) {
            for (int k = 0; k <= 27; k++) {
                for (int h = -1; h <= 5; h++) {
                    if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z + k))) {
                        Blocks.place(world, x + i, y + h, z + k, "air", UP);
                    }
                }
            }
        }
    }

    private long at(int i, int k) { return pack(x + i, y, z + k); }

    private long copy(int i, int k) { return pack(x + k, y + 5, z + 26 - i); }

    private void put(long p, String id) { put(p, id, SOUTH); }

    private void put(long p, String id, Direction front) {
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, SignalPlacement.along(front.dx, front.dz)),
            "place " + id + " at " + BlockPos.toString(p));
    }

    private SignalSensor part(long p) { return SignalSensor.at(world, x(p), y(p), z(p)); }
    private int level(long p) { return signals.strength(x(p), y(p), z(p)); }
    private int input(long p) { return SignalInputs.level(world, x(p), y(p), z(p)); }
    private String state(long p) { return Blocks.state(world, x(p), y(p), z(p)); }

    private SignalSensor saved(long p) {
        SignalSensor current = part(p);
        var result = SignalSensor.CODEC.decode(SignalSensor.CODEC.encode(current, new ExtraInfo()), new ExtraInfo());
        test.expect(result.connections() == current.connections() && result.level() == current.level()
            && result.cooldown() == current.cooldown() && result.travel() == current.travel()
            && result.nextOutput() == current.nextOutput() && result.remaining() == current.remaining()
            && result.filter().equals(current.filter()), "sensor preserves configuration and clock at " + BlockPos.toString(p));
        return result;
    }

    private boolean probe(long p, String phrase) {
        return Inspector.inspect(world, x(p), y(p), z(p)).stream().anyMatch(line -> line.contains(phrase));
    }

    private void click(UUID player, long p, String expected) {
        String response = SensorInteraction.select(world, player, p);
        test.expect(expected.equals(response), "spool " + expected + " at " + BlockPos.toString(p) + " got " + response);
    }

    private void link(long a, long b) {
        click(FIRST, a, "start");
        click(FIRST, b, "linked");
    }

    private void use(long p, ItemStack sample, boolean wrench) {
        String result = SensorInteraction.configure(world, p, sample, wrench);
        test.expect("".equals(result), "configure " + BlockPos.toString(p) + " got " + result);
    }

    private void flip(long p) {
        test.expect(LeverInteraction.use(world, x(p), y(p), z(p)), "switch the loop at " + BlockPos.toString(p));
    }

    private SimpleItemContainer chest() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 23, y, z + 15).getItemContainer();
    }

    private void build() {
        for (String name : List.of(POST, RELAY, HOOK, LIGHT, HEAVY, SENSOR, READER)) {
            var block = BlockType.getAssetMap().getAsset(name);
            test.expect(block != null && block.getCustomModelAnimation() == null && block.getLight() == null,
                name + " has a still unlit held model");
        }
        for (String name : List.of("Wire_Span", "Wire_Span_On", "Tripwire_Line", "Tripwire_Line_On")) {
            var item = Item.getAssetMap().getAsset("Signals_" + name);
            test.expect(item != null && item.isVariant() && !item.hasBlockType() && item.getModel() != null
                && item.getTexture() != null, name + " has an internal display model");
        }
        for (String sound : List.of("Link", "Echo", "Trip")) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Signals_" + sound, -1) >= 0,
                sound + " sound registered");
        }
        // The duplicate is installed in reverse order and turned a quarter turn.
        put(at(2, 1), "Signals_Lever");
        put(at(2, 2), "Signals_Wire");
        put(at(2, 3), "Signals_Wire");
        put(at(2, 4), POST);
        put(at(10, 4), POST);
        put(at(6, 7), POST, NORTH);
        put(at(6, 8), "Signals_Lever");
        put(at(18, 4), RELAY);
        put(at(24, 4), POST);
        put(at(24, 5), DISPLAY);
        put(at(25, 4), DISPLAY);
        put(copy(24, 5), DISPLAY);
        put(copy(24, 4), POST, EAST);
        put(copy(18, 4), RELAY, EAST);
        put(copy(6, 7), POST, WEST);
        put(copy(10, 4), POST, EAST);
        put(copy(2, 4), POST, EAST);
        put(copy(2, 3), "Signals_Wire");
        put(copy(2, 2), "Signals_Wire");
        put(copy(2, 1), "Signals_Lever");

        put(at(0, 0), POST);
        put(at(27, 27), POST);
        put(at(13, 10), POST);
        put(at(13, 9), "Signals_Constant");
        put(offset(at(21, 10), 0, 4, 0), POST);
        put(at(2, 15), HOOK);
        put(at(14, 15), HOOK);
        put(at(14, 16), HOOK);
        put(at(23, 15), "Furniture_Crude_Chest_Small");
        put(at(23, 16), READER);
        put(at(23, 17), DISPLAY);
        for (int i : new int[]{3, 9, 14}) {
            put(offset(at(i, 21), DOWN), STONE);
            put(at(i, 21), i == 9 ? HEAVY : LIGHT);
        }
        put(offset(at(8, 15), DOWN), STONE);
        put(offset(at(19, 24), DOWN), STONE);
        put(at(23, 24), SENSOR);
        put(at(23, 25), DISPLAY);
    }

    private void link() {
        click(FIRST, at(0, 0), "start");
        click(FIRST, at(27, 27), "range");
        click(FIRST, at(0, 0), "start");
        click(FIRST, at(0, 0), "cancel");
        click(FIRST, at(2, 15), "hook");
        click(FIRST, at(14, 16), "align");
        click(FIRST, at(2, 15), "hook");
        click(FIRST, at(2, 4), "mixed");
        use(at(14, 15), new ItemStack(STICK, 1), false);
        click(FIRST, at(2, 4), "start");
        click(SECOND, at(2, 15), "hook");
        click(FIRST, at(10, 4), "linked");
        click(SECOND, at(14, 15), "armed");
        test.expect(part(at(2, 4)).connections() == 1 && part(at(14, 15)).connections() == 1
            && STICK.equals(part(at(2, 15)).filter()),
            "two spool users complete independent connections");
        click(FIRST, at(14, 16), "hook");
        click(FIRST, at(14, 15), "full");
        link(at(10, 4), at(6, 7));
        link(at(6, 7), at(2, 4));
        link(at(10, 4), at(18, 4));
        link(at(18, 4), at(24, 4));
        link(copy(18, 4), copy(24, 4));
        link(copy(10, 4), copy(18, 4));
        link(copy(6, 7), copy(2, 4));
        link(copy(10, 4), copy(6, 7));
        link(copy(2, 4), copy(10, 4));
        link(at(13, 10), offset(at(21, 10), 0, 4, 0));
        for (int i = 0; i < 3; i++) {
            use(at(18, 4), null, false);
            use(copy(18, 4), null, false);
        }
        use(at(23, 24), new ItemStack(STICK, 1), false);
    }

    private void begin() {
        test.expect("Linked".equals(state(at(2, 4))) && saved(at(10, 4)).connections() == 3,
            "loop and branch are quiet and saved together");
        test.expect("Linked".equals(state(at(2, 15))) && level(at(14, 15)) == 0
            && pieces("Signals_Tripwire_Line", 15) == 3, "three visible pieces never trip their own line");
        test.expect(level(offset(at(21, 10), 0, 4, 0)) == 15, "diagonal up a four-block rise carries full signal");
        test.expect(probe(at(18, 4), "400 ms") && saved(at(18, 4)).delay() == 8,
            "Probe shows the saved eight-step relay delay");
        test.expect(probe(at(23, 16), "Viewers") && level(at(23, 16)) == 0, "closed chest has no viewers");
        use(at(23, 16), new ItemStack(STICK, 1), false);
        flip(at(2, 1));
        flip(copy(2, 1));
        start = signals.stepCount();
    }

    private void trace() {
        int step = (int) (signals.stepCount() - start);
        if (step == checked || step > 16) {
            return;
        }
        checked = step;
        int post = step == 2 ? 14 : 0;
        int delayed = step == 10 ? 14 : 0;
        test.expect(level(at(2, 4)) == post && level(at(10, 4)) == post && level(at(6, 7)) == post
            && level(copy(2, 4)) == post && level(copy(10, 4)) == post && level(copy(6, 7)) == post,
            "both lossless loops carry a one-step pulse then clear at step " + step);
        test.expect(level(at(18, 4)) == delayed && level(copy(18, 4)) == delayed
            && input(at(24, 5)) == delayed && input(copy(24, 5)) == delayed && input(at(25, 4)) == 0,
            "both relays send the delayed pulse only out the front at step " + step);
        if (step == 1) {
            flip(at(2, 1));
            flip(copy(2, 1));
        } else if (step == 9) {
            test.expect(saved(at(18, 4)).nextOutput() == 14 && part(copy(18, 4)).clone().nextOutput() == 14,
                "a relay save just before delivery retains the one-step pulse");
        }
    }

    private void deposit() {
        test.expect(saved(at(23, 16)).level() == 11 && input(at(23, 17)) == 11 && chest().getItemStack((short) 1).getQuantity() == 11,
            "reader emits the exact deposit pulse without consuming stock");
    }

    private void boost() {
        test.expect(checked == 16, "both loop traces included the full delay");
        test.expect(level(at(23, 16)) == 0, "the storage pulse expires");
        use(at(23, 16), null, false); // clear sample
        use(at(23, 16), null, false); // deposits only
        use(at(23, 16), new ItemStack(STICK, 1), false);
        use(at(18, 4), null, false);
        use(at(18, 4), null, true);
        SignalSensor relay = saved(at(18, 4));
        test.expect(relay.delay() == 1 && relay.boosted(), "wrench enables boost independently of delay");
        flip(at(2, 1));
        flip(at(6, 8));
    }

    private void handoff() {
        test.expect(level(at(2, 4)) == 15 && level(at(6, 7)) == 15 && input(at(24, 5)) == 15,
            "the strongest of two live rear inputs wins throughout the loop");
        test.expect(pieces("Signals_Wire_Span_On", 4) == 6, "active runs have six bright four-block or shorter sections");
        flip(at(6, 8));
        chest().removeItemStackFromSlot((short) 1, 4);
    }

    private void cut() {
        test.expect(level(at(6, 7)) == 14 && level(at(18, 4)) == 15 && input(at(24, 5)) == 15,
            "handoff preserves the weaker loop input while the relay boosts its branch");
        test.expect(level(at(23, 16)) == 0, "deposit mode ignores withdrawals");
        chest().setItemStackForSlot((short) 1, new ItemStack(STICK, 10), false);
        put(at(6, 4), STONE);
        put(offset(at(17, 10), 0, 2, 0), STONE);
    }

    private void restore() {
        test.expect(level(at(2, 4)) == 14 && level(at(10, 4)) == 0 && level(at(6, 7)) == 0
            && probe(at(10, 4), "Obstructed") && input(at(24, 5)) == 0,
            "a solid block interrupts a live wire and its downstream relay");
        test.expect(level(offset(at(21, 10), 0, 4, 0)) == 0, "diagonal run checks intervening height");
        test.expect(level(at(23, 16)) == 3, "deposits count only the incoming quantity");
        use(at(23, 16), null, false);
        use(at(23, 16), null, false);
        use(at(23, 16), new ItemStack(STICK, 1), false);
        put(at(6, 4), "air");
        put(offset(at(17, 10), 0, 2, 0), "air");
    }

    private void breakPost() {
        test.expect(input(at(24, 5)) == 15 && level(offset(at(21, 10), 0, 4, 0)) == 15,
            "removing the obstructions restores both saved runs");
        chest().removeItemStackFromSlot((short) 1, 2);
        click(FIRST, at(10, 4), "start");
        put(at(10, 4), "air");
    }

    private void replace() {
        test.expect(level(at(23, 16)) == 2 && chest().getItemStack((short) 1).getQuantity() == 8
            && chest().getItemStack((short) 0).getQuantity() == 6, "withdrawal pulse leaves both stacks intact");
        test.expect(input(at(24, 5)) == 0 && part(at(2, 4)).connections() == 1 && part(at(18, 4)).connections() == 1,
            "removing a branch post clears all three reciprocal records");
        put(at(10, 4), POST);
        click(FIRST, at(24, 4), "missing");
        put(at(6, 4), STONE);
        click(FIRST, at(2, 4), "start");
        click(FIRST, at(10, 4), "blocked");
        test.expect(part(at(10, 4)).connections() == 0, "replacement terminals inherit no links");
        click(FIRST, at(24, 4), "start");
        click(FIRST, at(18, 4), "removed");
        test.expect(part(at(24, 4)).connections() == 0 && part(at(18, 4)).connections() == 0,
            "repeating a link in reverse cuts both ends");
        test.expect("cleared".equals(SensorInteraction.configure(world, at(2, 4), null, true))
            && part(at(6, 7)).connections() == 0, "wrench clears the last outgoing run at its far end");
    }

    private void weights() {
        for (int i : new int[] {3, 9, 14}) {
            for (int press = 0; press < 4; press++) SensorInteraction.configure(world, at(i, 21), null, false); // Every item.
        }
        use(at(14, 21), new ItemStack(STICK, 1), false);
        test.expect(STICK.equals(saved(at(2, 15)).filter()), "a tripwire pair shares a saved example");
        drop(3, 21, STICK, 7);
        drop(9, 21, IRON, 11);
        drop(14, 21, IRON, 20);
        drop(8, 15, IRON, 2);
        prop = ItemDisplays.spawn(world.getEntityStore().getStore(), new ItemDisplays.Shown(new ItemStack(STICK, 1),
            new Vector3d(x + 14.5, y + .15, z + 21.5), 0, 1));
    }

    private void drop(int i, int k, String item, int amount) {
        DroppedItems.drop(world, x + i + .5, y + .25, z + k + .5, new ItemStack(item, amount));
    }

    private void filter() {
        test.expect(level(at(3, 21)) == 7 && "Level7".equals(state(at(3, 21))), "seven dropped items press the light plate to level seven");
        test.expect(level(at(9, 21)) == 2 && "Level2".equals(state(at(9, 21))), "eleven dropped items press the heavy plate to level two");
        test.expect(prop != null && prop.isValid() && level(at(14, 21)) == 0 && level(at(2, 15)) == 0,
            "filters ignore other materials and a matching non-pickup display");
        use(at(14, 21), new ItemStack(IRON, 1), false);
        use(at(14, 15), new ItemStack(IRON, 1), false);
    }

    private void contacts() {
        test.expect(level(at(14, 21)) == 15 && "Level15".equals(state(at(14, 21))), "light plate saturates at fifteen");
        test.expect(level(at(2, 15)) == 15 && level(at(14, 15)) == 15 && "On".equals(state(at(2, 15)))
            && pieces("Signals_Tripwire_Line_On", 15) == 3, "both hook outputs and the visible line agree");
        int light = collect(3, 21), heavy = collect(9, 21), filtered = collect(14, 21), line = collect(8, 15);
        test.expect(light == 7 && heavy == 11 && filtered == 20 && line == 2,
            "all measured items remain available and no span or display is collectible");
        if (prop != null && prop.isValid()) {
            prop.getStore().removeEntity(prop, RemoveReason.REMOVE);
        }
    }

    private int collect(int i, int k) {
        return DroppedItems.collect(world, new Vector3d(x + i, y - .1, z + k),
            new Vector3d(x + i + 1, y + 1, z + k + 1), ContainerPort.of(new SimpleItemContainer((short) 8)));
    }

    private void release() {
        for (long p : new long[]{at(3, 21), at(9, 21), at(14, 21), at(2, 15), at(14, 15)}) {
            test.expect(level(p) == 0, "sensor releases after the weight leaves " + BlockPos.toString(p));
        }
        test.expect("Linked".equals(state(at(14, 15))), "line remains armed after release");
        put(at(2, 15), "air");
    }

    private void vibrate() {
        test.expect(part(at(14, 15)).connections() == 0 && Blocks.DEFAULT_STATE.equals(state(at(14, 15)))
            && pieces("Signals_Tripwire_Line", 15) == 0, "broken hook drops its mate's line and signal");
        test.expect(probe(at(23, 24), "Listening") && STICK.equals(part(at(23, 24)).filter()),
            "a tuned resonator has stayed quiet");
        DroppedItems.drop(world, x + 19.5, y + 3, z + 24.5, new ItemStack(STICK, 1));
        checked = 0;
        start = signals.stepCount();
    }

    private void echo() {
        int step = (int) (signals.stepCount() - start);
        if (checked == step) {
            return;
        }
        checked = step;
        long p = at(23, 24);
        var sensor = part(p);
        if (arrival == 0 && sensor.travel() > 0) {
            arrival = step + sensor.travel();
            test.expect(saved(p).travel() >= 4 && sensor.travel() <= 6, "vibration travels one block per step");
        }
        if (arrival == 0 || step < arrival) {
            test.expect(input(at(23, 25)) == 0, "no signal before the vibration arrives");
            return;
        }
        long elapsed = step - arrival;
        if (elapsed < 30) {
            ringing++;
            test.expect(level(p) >= 6 && level(p) <= 8 && input(at(23, 25)) == level(p)
                && "On".equals(state(p)) && sensor.remaining() == 30 - elapsed,
                "distance-dependent pulse at active step " + elapsed);
            if (elapsed == 12) {
                saved(p);
            }
        } else if (elapsed < 40) {
            cooled++;
            test.expect(level(p) == 0 && "Cooldown".equals(state(p)) && sensor.cooldown() == 40 - elapsed,
                "silent cooldown step " + (elapsed - 30));
            if (elapsed == 35) {
                saved(p);
            }
        } else {
            test.expect(level(p) == 0 && Blocks.DEFAULT_STATE.equals(state(p)), "a stationary drop makes no new vibration");
        }
    }

    private void quiet() {
        test.expect(ringing == 30 && cooled == 10, "complete thirty-step pulse and ten-step cooldown");
        test.expect(collect(19, 24) == 1, "listening leaves the dropped sample intact");
        use(at(23, 24), null, false);
        use(at(23, 24), null, false);
        test.expect(probe(at(23, 24), "Building"), "building-only mode is reachable without a sample");
    }

    /** Count real non-pickup entities along one horizontal run. */
    private int pieces(String id, int k) {
        int[] found = {0};
        Query<EntityStore> query = Query.and(TransformComponent.getComponentType(), ItemComponent.getComponentType(),
            PreventPickup.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var p = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (p.x >= x && p.x < x + 28 && p.y >= y && p.y < y + 1 && Math.abs(p.z - z - k - .5) < .001) {
                    ItemStack stack = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                    if (!ItemStack.isEmpty(stack) && stack.getOverrideDroppedItemAnimation() && id.equals(stack.getItemId())) {
                        found[0]++;
                    }
                }
            }
        });
        return found[0];
    }
}
