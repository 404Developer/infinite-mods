package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.Pistons;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPiston;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SignalTimer;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real signal sources, paired observers, two competing actuators and a reversible load. */
final class PistonTests {
    private static final String ROCK = "Rock_Stone";
    private static final String DIRT = "Soil_Dirt";
    private static final String WALL = "Rock_Bedrock";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STICK = "Ingredient_Stick";
    private static final String POWER = "Signals_Constant";
    private static final String EYE = "Signals_Observer";
    private static final String BUTTON = "Signals_Button";
    private static final String LEVER = "Signals_Lever";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final SignalNetwork network;
    private long sampled;
    private long triggered;
    private int basePulse;
    private int headPulse;
    private Ref<EntityStore> outlet, adjacent, cargo, trapped, display;

    PistonTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        network = SignalNetwork.of(world);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(10, this::build);
        test.step(20, this::drive);
        for (int t = 21; t <= 66; t++) {
            test.step(t, this::watch);
        }
        test.step(32, this::extended);
        test.step(44, this::release);
        test.step(56, this::retracted);
        test.step(68, this::startPulse);
        for (int t = 69; t <= 88; t++) {
            test.step(t, this::pulse);
        }
        test.step(82, this::jammed);
        test.step(96, this::recovered);
        test.step(110, this::handoff);
        test.step(124, this::rebuild);
        test.step(138, this::reverseOrder);
        test.step(152, this::finish);
        test.step(160, this::clear);
        test.step(168, this::buildOutlets);
        test.step(180, this::activateOutlets);
        test.step(192, this::checkOutlets);
        test.step(207, this::retryOutlet);
        test.step(223, this::collectOutlets);
        test.step(231, this::clear);
        return 232;
    }

    private void clear() {
        for (int h = 8; h >= 1; h--) {
            for (int i = 1; i <= 26; i++) {
                for (int k = 1; k <= 26; k++) {
                    if (type(i, h, k) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + k, "air", UP);
                    }
                    if (Fluids.fluid(world, x + i, y + h, z + k) != null) {
                        Fluids.set(world, x + i, y + h, z + k, null, 0);
                    }
                }
            }
        }
    }

    private void put(int i, int h, int k, String id) { put(i, h, k, id, UP); }
    private void put(int i, int h, int k, String id, Direction d) {
        test.place(x + i, y + h, z + k, id, d);
    }
    private BlockType type(int i, int h, int k) { return Blocks.type(world, x + i, y + h, z + k); }
    private boolean is(int i, int h, int k, String id) {
        BlockType type = type(i, h, k);
        return type != null && id.equals(type.getId());
    }
    private boolean air(int i, int h, int k) { return is(i, h, k, BlockType.EMPTY_KEY); }
    private String state(int i, int h, int k) { return Blocks.state(world, x + i, y + h, z + k); }
    private SignalPiston piston(int i, int h, int k) { return SignalPiston.at(world, x + i, y + h, z + k); }
    private Direction facing(int i, int h, int k) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x + i, y + h, z + k), 0, 1, 0));
    }
    private boolean hint(int i, int k, String text) {
        return Inspector.inspect(world, x + i, y + 3, z + k).stream().anyMatch(line -> line.contains(text));
    }
    private SignalPiston saved(SignalPiston value) {
        return SignalPiston.CODEC.decode(SignalPiston.CODEC.encode(value, new ExtraInfo()), new ExtraInfo());
    }

    private void build() {
        for (String sound : new String[]{"SFX_Signals_Piston_Out", "SFX_Signals_Piston_In"}) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault(sound, -1) >= 0, sound + " is available");
        }
        for (int k : new int[]{3, 9}) {
            for (Direction d : ALL) {
                int i = 3 + 4 * d.ordinal();
                put(i, 4, k, k == 3 ? Pistons.NORMAL : Pistons.STICKY, d);
                put(i + d.dx, 4 + d.dy, k + d.dz, ROCK, EAST);
            }
        }
        // Watch a downward-facing piston and the space directly beneath it.
        put(4, 4, 3, EYE, WEST);
        put(4, 3, 3, EYE, WEST);
        put(24, 3, 15, Pistons.NORMAL);
        put(4, 3, 15, Pistons.STICKY, EAST);
        put(5, 3, 15, ROCK);
        put(3, 3, 15, EYE, WEST);

        for (int k : new int[]{19, 22, 25}) {
            put(2, 3, k, Pistons.NORMAL, EAST);
            int end = k == 22 ? 15 : 14;
            for (int i = 3; i <= end; i++) {
                put(i, 3, k, material(i, k));
            }
        }
        put(3, 4, 25, DIRT);
        put(21, 2, 19, ROCK);
        put(21, 3, 19, CHEST);
        put(20, 3, 19, Pistons.NORMAL, EAST);
        put(21, 3, 22, WALL);
        put(20, 3, 22, Pistons.NORMAL, EAST);
        put(22, 3, 25, Pistons.NORMAL, WEST);
        put(20, 3, 25, Pistons.NORMAL, EAST);
        put(19, 7, 19, Pistons.NORMAL, SOUTH);
        put(18, 7, 20, Pistons.NORMAL, EAST);
        put(19, 7, 20, ROCK);
        buildAdhesion();
    }

    private String material(int i, int k) {
        return i == 3 && k == 25 ? Pistons.BONDING : (i & 1) == 0 ? ROCK : DIRT;
    }

    private void drive() {
        for (Direction face : ALL) {
            test.expect(Pistons.aim(world, x + 24, y + 3, z + 15, face) && facing(24, 3, 15) == face,
                "wrench aims a seated piston " + face);
        }
        put(25, 3, 15, POWER);
        driveAxes(POWER);
    }

    private void driveAxes(String id) {
        for (int k : new int[]{3, 9}) {
            for (Direction d : ALL) {
                put(3 + 4 * d.ordinal() - d.dx, 4 - d.dy, k - d.dz, id);
            }
        }
    }

    private void watch() {
        if (sampled != network.stepCount()) {
            sampled = network.stepCount();
            if (network.strength(x + 4, y + 4, z + 3) == 15) {
                basePulse++;
            }
            if (network.strength(x + 4, y + 3, z + 3) == 15) {
                headPulse++;
            }
        }
    }

    private void checkAxes(boolean out) {
        for (int k : new int[]{3, 9}) {
            boolean sticky = k == 9;
            for (Direction d : ALL) {
                int i = 3 + 4 * d.ordinal();
                int a = i + d.dx, b = 4 + d.dy, c = k + d.dz;
                String label = (sticky ? "sticky " : "normal ") + d + (out ? " out" : " in");
                var reading = SignalReadings.read(world, x + i, y + 4, z + k, SignalReadings.Kind.ACTIVITY);
                var type = type(i, 4, k);
                String action = out ? "Extended" : "Retracted";
                String folder = "Blocks/Infinite/Signals/Motion/";
                String model = (sticky ? "Sticky_Piston" : "Piston") + (out ? "_Extended" : "");
                test.expect(action.equals(state(i, 4, k))
                        && facing(i, 4, k) == d && reading != null && reading.level() == (out ? 15 : 0)
                        && (folder + "Piston_" + action + ".blockyanim").equals(type.getCustomModelAnimation())
                        && (folder + model + ".blockymodel").equals(type.getCustomModel())
                        && !type.isLooping() && type.getCustomModelAnimationSpeed() > 0,
                    "piston state, animation and activity " + label + " (got " + state(i, 4, k) + ")");
                if (out) {
                    long tip = BlockPos.pack(x + a, y + b, z + c);
                    test.expect(is(a, b, c, sticky ? Pistons.STICKY_HEAD : Pistons.HEAD)
                            && facing(a, b, c) == d && Blocks.boxes(world, x + a, y + b, z + c).length >= 2
                            && !BlockMotion.movable(world, tip) && !Pistons.aim(world, x + i, y + 4, z + k, d.opposite()),
                        "piston carries a protected head and locks rotation " + label);
                }
                int distance = !out && sticky ? 1 : 2;
                test.expect(is(i + distance * d.dx, 4 + distance * d.dy, k + distance * d.dz, ROCK)
                        && facing(i + distance * d.dx, 4 + distance * d.dy, k + distance * d.dz) == EAST
                        && (out || (sticky ? air(a + d.dx, b + d.dy, c + d.dz) : air(a, b, c))),
                    "piston moves one stone and keeps its orientation " + label);
            }
        }
    }

    private void extended() {
        checkAxes(true);
        SignalPiston live = piston(3, 4, 9);
        test.expect(live != null && live.gripping() && live.clone().gripping() && saved(live).gripping(),
            "piston grip stays armed across a save");
        test.expect(Blocks.DEFAULT_STATE.equals(state(24, 3, 15)), "the front face cannot drive a piston");
        put(25, 3, 15, "air");
        put(24, 4, 15, POWER);
    }

    private void release() {
        test.expect(basePulse == 2 && headPulse == 2, "piston extension makes one observer pulse at the base and at the head");
        test.expect(is(25, 3, 15, Pistons.HEAD), "a side signal can extend an empty piston");
        put(25, 3, 15, ROCK);
        driveAxes("air");
    }

    private void retracted() {
        checkAxes(false);
        var base = piston(24, 3, 15);
        test.expect(base != null && base.detached() && saved(base).detached()
                && is(25, 3, 15, ROCK) && "Retracted".equals(state(24, 3, 15)),
            "removing a powered head leaves a replacement untouched until the signal drops");
        put(24, 4, 15, "air");
    }

    private void buildAdhesion() {
        put(9, 3, 15, Pistons.STICKY, EAST);
        put(10, 3, 15, Pistons.BONDING);
        put(10, 4, 15, Pistons.BONDING);
        put(10, 5, 15, ROCK);
        put(9, 4, 15, ROCK);
        put(10, 3, 14, DIRT);
        put(10, 4, 14, Pistons.BONDING);
        put(10, 3, 16, Pistons.RESIN);
        put(16, 3, 15, Pistons.STICKY, EAST);
        put(17, 3, 15, Pistons.RESIN);
        put(17, 3, 14, DIRT);
        put(17, 3, 16, Pistons.BONDING);
    }

    private void adhesion(boolean out) {
        int i = out ? 11 : 10;
        test.expect(is(i, 3, 15, Pistons.BONDING) && is(i, 4, 15, Pistons.BONDING)
                && is(i, 5, 15, ROCK) && is(i - 1, 4, 15, ROCK)
                && is(i, 3, 14, DIRT) && is(i, 4, 14, Pistons.BONDING)
                && is(10, 3, 16, Pistons.RESIN) && piston(9, 3, 15).lastMoved() == 6,
            "piston carries a six-block loop and trailing stone exactly once " + (out ? "out" : "back"));
        test.expect(is(18, 3, 15, Pistons.RESIN) && is(18, 3, 14, DIRT) && is(17, 3, 16, Pistons.BONDING)
                && (out ? air(17, 3, 14) : air(17, 3, 15) && is(17, 3, 14, WALL)),
            out ? "resin carries dirt and slides past bonding" : "an obstructed return leaves the entire resin load out");
    }

    private void startPulse() {
        test.expect(basePulse == 4 && headPulse == 4,
            "retracting a piston triggers each observer exactly once more");
        test.expect(is(25, 3, 15, ROCK) && air(26, 3, 15) && !piston(24, 3, 15).queued(),
            "resetting the broken piston cannot replay the held signal");
        triggered = network.stepCount();
        put(2, 3, 15, ROCK); // The observer sends two signal steps into the sticky piston.
        put(24, 4, 15, POWER);
        put(8, 3, 15, POWER);
        put(15, 3, 15, POWER);
        var port = ItemLookup.find(world, x + 21, y + 3, z + 19, UP);
        test.expect(port != null && port.insert(new ItemStack(STICK, 11), false) == 11,
            "stock the chest in the piston lane");
        for (int k : new int[]{19, 22, 25}) {
            put(1, 3, k, POWER);
        }
        put(19, 3, 19, POWER);
        put(19, 3, 22, POWER);
        put(23, 3, 25, POWER);
        put(19, 3, 25, POWER);
        put(19, 7, 18, POWER);
        put(17, 7, 20, POWER);
    }

    private void pulse() {
        long now = network.stepCount();
        if (now == sampled || now - triggered > 11) {
            return;
        }
        sampled = now;
        long step = now - triggered;
        boolean out = step >= 3 && step < 7;
        String expected = step < 3 ? Blocks.DEFAULT_STATE : out ? "Extended" : "Retracted";
        test.expect(expected.equals(state(4, 3, 15)) && (step < 3 ? is(5, 3, 15, ROCK)
                : is(6, 3, 15, ROCK) && (out ? is(5, 3, 15, Pistons.STICKY_HEAD) : air(5, 3, 15))),
            "piston finishes a short pulse without taking the stone back at step " + step);
        if (step == 4) {
            SignalPiston live = piston(4, 3, 15);
            test.expect(live != null && !saved(live).gripping() && saved(live).remaining() == 3,
                "saving an extending piston keeps the remaining stroke and short pulse");
        }
    }

    private void jammed() {
        test.expect(is(25, 3, 15, Pistons.HEAD) && is(26, 3, 15, ROCK), "a released piston can push again");
        put(24, 3, 15, "air");
        put(24, 4, 15, "air");
        adhesion(true);
        put(17, 3, 14, WALL);
        put(8, 3, 15, "air");
        put(15, 3, 15, "air");
        pushed(19);
        for (int k : new int[]{22, 25}) {
            int end = k == 22 ? 15 : 14;
            boolean intact = air(end + 1, 3, k) && hint(2, k, "12-block limit");
            for (int i = 3; i <= end; i++) {
                intact &= is(i, 3, k, material(i, k));
            }
            test.expect(intact && (k == 22 || is(3, 4, 25, DIRT)),
                "piston leaves all thirteen blocks untouched in lane " + k);
        }
        put(15, 3, 22, "air");
        put(3, 4, 25, "air");
        test.expect(is(21, 3, 22, WALL) && air(22, 3, 22) && hint(20, 22, "Clear the path"),
            "piston reports a fixed block without deleting it");
        put(21, 3, 22, "air");
        winners();
        put(19, 3, 25, "air");
        put(17, 7, 20, "air");
    }

    private void pushed(int k) {
        boolean ok = is(3, 3, k, Pistons.HEAD) && air(16, 3, k) && piston(2, 3, k).lastMoved() == 12;
        for (int i = 3; i <= 14; i++) {
            ok &= is(i + 1, 3, k, material(i, k));
        }
        test.expect(ok, "piston shifts twelve blocks in order in lane " + k);
    }

    private void winners() {
        test.expect(is(21, 3, 25, Pistons.HEAD) && facing(21, 3, 25) == EAST
                && "Extended".equals(state(20, 3, 25)) && !"Extended".equals(state(22, 3, 25)),
            "the lower-coordinate piston wins a simultaneous head conflict");
        test.expect(is(19, 7, 20, Pistons.HEAD) && facing(19, 7, 20) == EAST
                && is(20, 7, 20, ROCK) && air(19, 7, 21), "two pistons claiming a stone move it only once");
    }

    private void recovered() {
        test.expect(air(25, 3, 15) && is(26, 3, 15, ROCK), "an orphan head disappears without moving terrain");
        test.expect(is(21, 3, 22, Pistons.HEAD), "a blocked piston retries when its path clears");
        test.expect(is(21, 3, 25, Pistons.HEAD) && facing(21, 3, 25) == WEST
                && "Extended".equals(state(22, 3, 25)), "the other piston takes its turn after release");
        test.expect(is(19, 7, 20, Pistons.HEAD) && facing(19, 7, 20) == SOUTH
                && is(20, 7, 20, ROCK) && air(19, 7, 21), "a retry cannot move a departed load");
        adhesion(false);
        test.expect(air(11, 3, 15) && air(11, 4, 15) && air(11, 5, 15) && air(11, 3, 14) && air(11, 4, 14),
            "the bonding block return leaves no extra copies");
        for (int k : new int[]{19, 22, 25}) {
            pushed(k);
            put(1, 3, k, "air");
        }
        put(23, 3, 25, "air");
        put(19, 7, 18, "air");
        put(19, 3, 22, "air");
        put(19, 3, 19, "air");
        put(3, 3, 15, POWER);
    }

    private void handoff() {
        var chest = ItemLookup.find(world, x + 21, y + 3, z + 19, UP);
        var stack = chest == null ? null : chest.extract(64, s -> STICK.equals(s.getItemId()), false);
        test.expect(stack != null && stack.getQuantity() == 11 && chest.extract(64, s -> true, true) == null
                && is(21, 3, 19, CHEST) && air(22, 3, 19),
            "piston leaves the chest in place with all eleven items and no duplicate");
        test.expect(is(5, 3, 15, Pistons.STICKY_HEAD) && is(6, 3, 15, ROCK),
            "a sustained signal reaches the stone left by the short pulse");
        put(3, 3, 15, "air");
        for (int i : new int[]{20, 22}) {
            put(i, 3, 25, "air");
        }
    }

    private void rebuild() {
        test.expect(is(5, 3, 15, ROCK) && air(6, 3, 15), "sustained sticky power recovers the ejected stone");
        put(20, 3, 25, Pistons.NORMAL, EAST);
        put(22, 3, 25, Pistons.NORMAL, WEST);
        put(19, 3, 25, POWER);
        put(23, 3, 25, POWER);
    }

    private void reverseOrder() {
        test.expect(is(21, 3, 25, Pistons.HEAD) && facing(21, 3, 25) == EAST,
            "reversing placement and activation order leaves the same winner");
        put(19, 3, 25, "air");
        put(23, 3, 25, "air");
    }

    private void finish() {
        test.expect(air(21, 3, 25) && air(19, 7, 20), "both contested spaces are clear on release");
        test.expect(DroppedItems.within(world, new Vector3d(x + 1, y + 1, z + 1),
            new Vector3d(x + 27, y + 9, z + 27)).isEmpty(), "piston heads and moved blocks never turn into dropped items");
    }

    private ItemStack sample(int count) {
        return new ItemStack(STICK, count).withMetadata("PistonLane", Codec.STRING, "Sample" + count);
    }

    private Ref<EntityStore> drop(double i, double k, int count) {
        return DroppedItems.spawn(world, new Vector3d(x + i, y + 3.25, z + k), new Vector3d(), sample(count));
    }

    private boolean at(Ref<EntityStore> ref, double i, double k, int count) {
        if (ref == null || !ref.isValid()) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
        return body != null && item != null && sample(count).equals(item.getItemStack())
            && Math.abs(body.getPosition().x - x - i) < .03 && Math.abs(body.getPosition().z - z - k) < .03;
    }

    private boolean fixture(int i, int h, int k, String id, Direction face) {
        var block = Blocks.withoutState(type(i, h, k));
        return block != null && id.equals(block.getId()) && facing(i, h, k) == face;
    }

    private void buildOutlets() {
        // A stop crosses the dispenser outlet. Only one stack is in its path.
        for (int i = 2; i <= 5; i++) {
            for (int k = 8; k <= 11; k++) {
                put(i, 2, k, ROCK);
            }
        }
        put(4, 3, 8, Pistons.NORMAL, SOUTH);
        put(5, 3, 8, LEVER);
        test.expect(Blocks.place(world, x + 3, y + 3, z + 9, Controls.DISPENSER, SignalPlacement.along(1, 0)),
            "place the outlet beside the piston");
        put(2, 3, 9, BUTTON);
        outlet = drop(4.34, 9.46, 3);
        adjacent = drop(5.5, 9.5, 2);

        for (int i = 9; i <= 15; i++) {
            put(i, 2, 4, ROCK);
            put(i, 2, 9, ROCK);
        }
        put(11, 3, 4, Pistons.STICKY, EAST);
        put(12, 3, 4, ROCK);
        cargo = drop(13.5, 4.61, 4);
        put(11, 3, 9, Pistons.NORMAL, WEST);
        put(9, 3, 9, WALL);
        put(10, 2, 8, ROCK);
        trapped = drop(10.48, 9.33, 5);

        // The same plate can sit on the load, on a neighbouring wall or on a separate support.
        for (int k : new int[]{4, 9, 14, 19, 24}) {
            put(17, 3, k, k == 19 ? Pistons.STICKY : Pistons.NORMAL, EAST);
            put(18, 3, k, ROCK);
        }
        put(18, 4, 4, BUTTON);
        put(18, 3, 11, ROCK);
        put(18, 3, 10, BUTTON, NORTH);
        put(18, 3, 15, LEVER, SOUTH);
        put(19, 3, 24, ROCK);
        put(19, 4, 24, BUTTON);
        put(4, 3, 16, Pistons.NORMAL, NORTH);
        put(4, 3, 14, WALL);
        display = ItemDisplays.spawn(world.getEntityStore().getStore(), new ItemDisplays.Shown(new ItemStack(STICK, 1),
            new Vector3d(x + 4.5, y + 3.25, z + 15.5), 0, 1));
    }

    private void activateOutlets() {
        test.expect(LeverInteraction.use(world, x + 2, y + 3, z + 9)
            && LeverInteraction.use(world, x + 5, y + 3, z + 8), "press the dispenser button and piston lever");
        put(10, 3, 4, POWER);
        put(12, 3, 9, POWER);
        for (int k : new int[]{4, 9, 14, 19, 24}) {
            put(16, 3, k, POWER);
        }
        put(4, 3, 17, POWER);
    }

    private void checkOutlets() {
        var pulse = SignalTimer.at(world, x + 2, y + 3, z + 9);
        test.expect(is(4, 3, 9, Pistons.HEAD) && at(outlet, 4.34, 10.46, 3) && at(adjacent, 5.5, 9.5, 2),
            "the stop slides only the stack ahead, preserving its lateral offset, tag and entity");
        test.expect(fixture(2, 3, 9, BUTTON, UP) && pulse != null && pulse.remaining() > 0
            && fixture(5, 3, 8, LEVER, UP), "both nearby controls stay mounted and the button keeps its pulse");
        test.expect(is(13, 3, 4, ROCK) && at(cargo, 14.5, 4.61, 4), "the moving stone pushes its own front stack east");
        test.expect(is(10, 3, 9, Pistons.HEAD) && at(trapped, 10.48, 8.33, 5),
            "a stack with a wall ahead of it comes out at the nearest open side");
        test.expect(is(19, 3, 4, ROCK) && air(18, 4, 4) && is(19, 3, 14, ROCK) && air(18, 3, 15),
            "floor and wall switches come off when their support moves away");
        test.expect(is(19, 3, 9, ROCK) && fixture(18, 3, 10, BUTTON, NORTH),
            "a button mounted on the opposite wall leaves the lane free");
        test.expect(is(20, 3, 24, ROCK) && is(19, 3, 24, ROCK) && fixture(19, 4, 24, BUTTON, UP),
            "identical full blocks can slide underneath a button while keeping it supported");
        test.expect(is(19, 3, 19, ROCK), "a free support can move out before a button is fitted");
        put(19, 4, 19, BUTTON);
        put(16, 3, 19, "air");
        var body = display != null && display.isValid()
            ? display.getStore().getComponent(display, TransformComponent.getComponentType()) : null;
        test.expect(is(4, 3, 15, Pistons.HEAD) && body != null && body.getPosition().z == z + 15.5,
            "an uncollectible display in the swept space neither moves nor blocks the head");
        test.expect(LeverInteraction.use(world, x + 5, y + 3, z + 8), "the lever can release the stop");
        put(9, 3, 9, "air");
        put(10, 3, 4, "air");
    }

    private void retryOutlet() {
        test.expect(air(4, 3, 9) && at(outlet, 4.34, 10.46, 3) && at(adjacent, 5.5, 9.5, 2),
            "the returning head leaves the original two stacks in place");
        test.expect(is(12, 3, 4, ROCK) && at(cargo, 14.5, 4.61, 4), "sticky return pulls only the stone");
        test.expect(is(18, 3, 19, ROCK) && air(19, 3, 19) && air(19, 4, 19),
            "a sticky head pulls its stone out from under a newly installed button");
        test.expect(at(trapped, 10.48, 8.33, 5), "a stack that came out at the side stays there");
        put(12, 3, 9, "air");
        for (int k : new int[]{4, 9, 14, 24}) {
            put(16, 3, k, "air");
        }
        put(4, 3, 17, "air");
    }

    private void collectOutlets() {
        if (display != null && display.isValid()) {
            display.getStore().removeEntity(display, RemoveReason.REMOVE);
        }
        var pulse = SignalTimer.at(world, x + 2, y + 3, z + 9);
        test.expect(pulse != null && pulse.remaining() == 0 && fixture(2, 3, 9, BUTTON, UP)
            && fixture(5, 3, 8, LEVER, UP), "the mounted button finishes its pulse after retraction");
        var tray = new SimpleItemContainer((short) 16);
        int amount = DroppedItems.collect(world, new Vector3d(x + 1, y + 1, z + 1),
            new Vector3d(x + 27, y + 9, z + 27), ContainerPort.of(tray));
        var left = Containers.stacks(tray);
        test.expect(amount == 17 && left.containsAll(List.of(sample(2), sample(3), sample(4), sample(5)))
            && left.stream().filter(s -> BUTTON.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 2
            && left.stream().filter(s -> LEVER.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 1,
            "recover all four tagged stacks, and only the two buttons and the lever that came off, got " + amount);
    }
}
