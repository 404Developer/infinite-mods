package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.Sequencer.Mode;
import com.hytaleinfinite.kinetic.power.Sequencer.Step;
import com.hytaleinfinite.kinetic.power.ShiftInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import org.joml.Vector3i;

/** Real placements and switches, including two simultaneous changes and one complete smelt. */
final class SignalTests {
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x;
    private final int y;
    private final int z;
    private long idle;
    private float progress;
    private long energy;

    SignalTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(100, this::checkRelease);
        test.step(start - 6, this::checkReload);
        test.step(start, this::build);
        test.step(start + 5, this::enable);
        test.step(start + 10, this::live);
        test.step(start + 15, this::handoff);
        test.step(start + 20, this::release);
        test.step(start + 25, this::secondPulse);
        test.step(start + 30, this::running);
        test.step(start + 39, this::steady);
        test.step(start + 46, this::load);
        test.step(start + 55, () -> flip(19, 14));
        test.step(start + 60, this::paused);
        test.step(start + 70, this::resume);
        test.step(start + 75, this::resumed);
        test.step(start + 80, this::leaveWaiting);
        test.step(start + 87, this::checkWaiting);
        for (int i = 0; i < 46; i++) {
            int tick = i;
            test.step(start + 95 + tick, () -> replay(tick));
        }
        // The pulse test measures world-wide solves. Run it after the last replay switch.
        new PulseTests(test, world, x, y, z).schedule(start + 145);
        test.step(start + 220, this::finished);
        return start + 297;
    }

    private void clear() {
        for (int i = 0; i <= 24; i++) {
            for (int j = 0; j <= 16; j++) {
                // Leave the direct input and its drive alone until the saved Wait has been checked.
                if (j == 10 && i >= 9 && i <= 11 || j == 11 && i == 10) {
                    continue;
                }
                if (j == 14 && i <= 2) {
                    continue; // Keep a pulse from the previous run until its release check.
                }
                Blocks.place(world, x + i, y, z + j, "air", Direction.UP);
            }
        }
        for (int i : new int[] {18, 19, 20}) {
            for (int dy : new int[] {-1, 1}) {
                Blocks.place(world, x + i, y + dy, z + 3, "air", Direction.UP);
            }
        }
        Blocks.place(world, x + 19, y + 1, z + 12, "air", Direction.UP);
    }

    void leavePulse() {
        flip(0, 14);
        test.expect("On_2".equals(Blocks.state(world, x, y, z + 14)), "save the world with a wired button pressed");
    }

    private void checkRelease() {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z + 14));
        if (block != null && "Signals_Button".equals(block.getId())) {
            test.expect("Off_2".equals(Blocks.state(world, x, y, z + 14)) && signals.strength(x + 1, y, z + 14) == 0
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 2, y, z + 14)),
                "a saved button releases its wire and lamp after the world loads");
        }
        for (int i = 0; i <= 2; i++) {
            floor(i, 14, "air");
        }
    }

    private void floor(int i, int row, String id) {
        test.place(x + i, y, z + row, id, Direction.UP);
    }

    private void flip(int i, int row) {
        test.expect(LeverInteraction.use(world, x + i, y, z + row), "switch at " + i + ", " + row);
    }

    private void level(int i, int row, int expected) {
        int actual = signals.strength(x + i, y, z + row);
        test.expect(actual == expected, "signal at " + i + ", " + row + " expected " + expected + ", got " + actual);
    }

    private void drive(int i, String control) {
        test.place(x + i - 1, y, z + 10, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(x + i, y, z + 10, control, Direction.EAST);
        test.place(x + i + 1, y, z + 10, "Kinetic_Shaft", Direction.EAST);
    }

    private Sequencer sequencer() {
        return Sequencer.get(world, x + 10, y, z + 10);
    }

    private void build() {
        // Same 16-wire line, assembled in opposite orders.
        for (int i = 0; i <= 16; i++) {
            floor(i, 0, i == 0 ? LEVER : WIRE);
            floor(16 - i, 2, i == 16 ? LEVER : WIRE);
            floor(24, 16 - i, i == 0 ? LEVER : WIRE);
        }
        // Closed ring with a branch in the middle.
        floor(0, 4, LEVER);
        for (int i = 1; i <= 5; i++) {
            floor(i, 4, WIRE);
            floor(i, 6, WIRE);
            if (i % 2 == 1) {
                floor(i, 5, WIRE);
            }
        }
        // From the top of a block, around to its east face, then to the bottom.
        floor(19, 3, "Rock_Stone");
        test.place(x + 18, y + 1, z + 3, LEVER, Direction.UP);
        test.place(x + 19, y + 1, z + 3, WIRE, Direction.UP);
        test.place(x + 20, y, z + 3, WIRE, Direction.EAST);
        test.place(x + 19, y - 1, z + 3, WIRE, Direction.DOWN);
        test.place(x + 20, y, z + 4, WIRE, Direction.EAST);
        // One line with a branch into each of the three controls.
        for (int i = 0; i <= 12; i++) {
            floor(i, 8, i == 0 || i == 12 ? LEVER : WIRE);
        }
        for (int i : new int[] {2, 6, 10}) {
            floor(i, 9, WIRE);
        }
        drive(2, "Kinetic_Gearshift");
        drive(6, "Kinetic_Clutch");
        drive(10, "Kinetic_Sequenced_Gearshift");
        floor(19, 12, "Circuitry_Powered_Furnace");
        test.place(x + 19, y + 1, z + 12, "Circuitry_Heating_Coil", Direction.UP);
        floor(19, 13, WIRE);
        floor(19, 14, LEVER);
    }

    private void enable() {
        Item reel = Item.getAssetMap().getAsset(WIRE);
        test.expect(reel != null && "Items/Infinite/Signals/Wire_Reel.blockymodel".equals(reel.getModel())
            && "Items/Infinite/Signals/Wire_Reel.png".equals(reel.getTexture())
            && WIRE.equals(new ItemStack(WIRE, 1).getBlockKey()), "the held reel still places one signal wire");
        BlockType loose = BlockType.getAssetMap().getAsset(WIRE);
        test.expect(loose != null && "Blocks/Infinite/Signals/Wire_0.blockymodel".equals(loose.getCustomModel())
            && loose.getCustomModelAnimation() == null, "an isolated placed wire uses the red cable");
        for (String name : new String[]{"Lever", "Button"}) {
            String id = "Signals_" + name;
            Item item = Item.getAssetMap().getAsset(id);
            BlockType rest = BlockType.getAssetMap().getAsset(id);
            test.expect(item != null && ("Items/Infinite/Signals/" + name + "_Held.blockymodel").equals(item.getModel())
                && ("Items/Infinite/Signals/" + name + "_Held.png").equals(item.getTexture())
                && id.equals(new ItemStack(id, 1).getBlockKey()) && rest != null && rest.getCustomModelAnimation() == null,
                name + " pairs its still item model with its own texture in hand and on belts");
        }
        test.expect("Low_2".equals(Blocks.state(world, x, y, z + 8))
            && Blocks.type(world, x, y, z + 8).getCustomModelAnimation() == null,
            "a fresh lever connects to the east wire without a throw");
        level(1, 0, 0);
        test.expect(Blocks.state(world, x + 1, y, z).equals("Dark10"), "unpowered straight wire joins both ends");
        test.expect(!LeverInteraction.use(world, x + 1, y, z), "a wire cannot be switched by hand");
        for (String sound : new String[] {"SFX_Signals_On", "SFX_Signals_Off"}) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault(sound, -1) >= 0, sound + " has a click");
        }
        Vector3i hit = new Vector3i(x + 19, y, z + 3);
        for (Direction face : Direction.ALL) {
            var target = new Vector3i(hit).add(face.dx, face.dy, face.dz);
            var rotation = SignalPlacement.facing(world, target, hit);
            test.expect(Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == face, "wire mounts on " + face);
        }
        var wall = new Vector3i(x + 20, y, z + 3);
        var along = SignalPlacement.facing(world, new Vector3i(wall).add(0, 0, 1), wall);
        test.expect(Direction.of(Blocks.rotate(along, 0, 1, 0)) == Direction.EAST, "extending a wall wire stays on the wall");
        Sequencer.set(world, x + 10, y, z + 10, 0, new Step(Mode.WAIT));
        Sequencer.set(world, x + 10, y, z + 10, 1, new Step(Mode.TURN, 90, 1));
        for (int row : new int[] {0, 2, 4, 8}) {
            flip(0, row);
        }
        test.expect(LeverInteraction.use(world, x + 18, y + 1, z + 3), "turn on the upper switch");
    }

    private void checkToggle(String state) {
        BlockType lever = Blocks.type(world, x, y, z + 8);
        String pose = "On".equals(state) ? "Lever" : "Lever_Rest";
        test.expect(lever != null && (state + "_2").equals(Blocks.state(world, x, y, z + 8))
            && ("Blocks/Infinite/Signals/" + pose + "_2.blockymodel").equals(lever.getCustomModel())
            && ("Blocks/Infinite/Signals/Lever_" + state + ".blockyanim").equals(lever.getCustomModelAnimation())
            && !lever.isLooping(), "the placed lever plays one swing to " + state);
    }

    private void live() {
        checkToggle("On");
        for (int i = 1; i <= 16; i++) {
            level(i, 0, 16 - i);
            level(i, 2, 16 - i);
        }
        level(3, 5, 12);
        level(5, 6, 9);
        level(20, 3, 14);
        level(20, 4, 13);
        test.expect(signals.strength(x + 19, y - 1, z + 3) == 13, "wire wraps from wall to ceiling");
        for (int i = 1; i <= 15; i++) {
            String state = (i <= 5 ? "Bright" : i <= 10 ? "Warm" : "Low") + "10From8";
            var type = Blocks.type(world, x + i, y, z);
            test.expect(state.equals(Blocks.state(world, x + i, y, z)) && state.equals(Blocks.state(world, x + i, y, z + 2))
                && type.isLooping() && type.getCustomModelAnimation().endsWith("Wire_Pulse_10.blockyanim"),
                "each brightness carries the pulse east in either placement order at " + i);
        }
        test.expect(Blocks.type(world, x + 16, y, z).getCustomModelAnimation() == null,
            "the animation stops at the end of powered wire");
        test.expect(test.animationRate(x + 1, y, z) == 1 && test.animationRate(x + 15, y, z) == 1,
            "the server starts the near and far ends on the shared animation clock");
        test.expect(Blocks.state(world, x + 1, y, z + 4).endsWith("From8")
            && Blocks.state(world, x + 3, y, z + 5).endsWith("From1"),
            "the wave splits at a branch and follows its south arm");
        test.expect(Inspector.inspect(world, x + 7, y, z).contains("Wire signal: 9 / 15"), "probe reports exact wire strength");
        test.expectSpeed(x + 3, y, z + 10, -16, "live wire reverses the gearshift");
        test.expectSpeed(x + 7, y, z + 10, 0, "live wire opens the clutch");
        test.expect(!ShiftInteraction.use(world, x + 2, y, z + 10), "a powered gearshift stays reversed");
        test.expect(sequencer().playing() == 0 && sequencer().current().mode() == Mode.WAIT, "rising edge starts a program");
        test.expect(SignalInputs.level(world, x + 10, y, z + 10) == 5, "the sequencer reads the branch from the tenth wire");
        flip(0, 8);
        flip(12, 8);
        floor(5, 0, "air");
        floor(0, 4, "air");
        floor(16, 2, LEVER);
        flip(16, 2);
    }

    private void handoff() {
        checkToggle("Off");
        level(4, 0, 12);
        level(6, 0, 0);
        level(3, 5, 0);
        level(5, 6, 0);
        level(8, 2, 8);
        level(12, 2, 12);
        test.expect("Warm10From10".equals(Blocks.state(world, x + 8, y, z + 2))
            && "Bright10From2".equals(Blocks.state(world, x + 12, y, z + 2))
            && "Bright10From8".equals(Blocks.state(world, x + 4, y, z + 2)),
            "pulses from two levers travel toward their common centre");
        test.expect(SignalInputs.level(world, x + 10, y, z + 10) == 13 && sequencer().playing() == 0,
            "changing switches in one step makes no false pulse");
        test.expectSpeed(x + 3, y, z + 10, -16, "another source holds the gearshift");
        flip(0, 8);
        flip(12, 8);
        floor(5, 0, WIRE);
        floor(16, 2, "air");
    }

    private void release() {
        checkToggle("On");
        level(15, 0, 1);
        level(12, 2, 4);
        test.expect(sequencer().playing() == 0 && SignalInputs.level(world, x + 10, y, z + 10) == 5,
            "a handoff in the opposite order also holds Wait");
        flip(0, 8);
    }

    private void secondPulse() {
        test.expectSpeed(x + 3, y, z + 10, 16, "switching off restores the gearshift");
        test.expectSpeed(x + 7, y, z + 10, 16, "switching off closes the clutch");
        test.expect(sequencer().playing() == 0, "falling edge does not advance Wait");
        flip(12, 8);
    }

    private void running() {
        test.expectSpeed(x + 11, y, z + 10, 16, "a second rising edge advances Wait once");
        test.expect(sequencer().playing() == 1, "the turn is in progress");
        idle = SelfTest.solves(signals, x, y, z);
    }

    private void steady() {
        test.expect(idle > 0 && SelfTest.solves(signals, x, y, z) == idle, "an unchanged line needs no new solve");
        floor(12, 8, "air");
    }

    private PoweredMachine furnace() {
        return PoweredMachines.at(world, x + 19, y, z + 12);
    }

    private void load() {
        var port = ItemLookup.find(world, x + 19, y, z + 12, Direction.UP);
        test.expect(port != null && port.insert(new ItemStack("Ore_Copper", 1), false) == 1, "load a wired furnace");
        furnace().setEnergy(10_000);
        test.expectSpeed(x + 3, y, z + 10, 16, "breaking the last live switch releases the gearshift");
    }

    private void paused() {
        progress = furnace().progressShare();
        energy = furnace().getAmount();
        test.expect(progress > 0 && furnace().status() == PoweredMachine.Status.PAUSED && !furnace().isLit(),
            "the live line stops a working furnace mid-batch");
        test.expect(Inspector.inspect(world, x + 19, y, z + 12).contains("Signal input: 15 / 15"), "probe shows the furnace input");
    }

    private void resume() {
        test.expect(furnace().progressShare() == progress && furnace().getAmount() == energy, "paused work costs no energy or progress");
        flip(19, 14);
    }

    private void resumed() {
        test.expect(furnace().progressShare() > progress && furnace().getAmount() < energy, "the furnace resumes the same batch");
    }

    private void leaveWaiting() {
        floor(10, 11, LEVER);
        flip(10, 11);
    }

    private void checkWaiting() {
        test.expect(SignalInputs.level(world, x + 10, y, z + 10) == 15 && sequencer() != null
            && sequencer().playing() == 0 && sequencer().current().mode() == Mode.WAIT,
            "a held lever keeps the program on its first Wait, including across a world reload");
    }

    private void checkReload() {
        if ("On".equals(Blocks.state(world, x + 10, y, z + 11))) {
            checkWaiting();
        }
        for (int i = 9; i <= 11; i++) {
            Blocks.place(world, x + i, y, z + 10, "air", Direction.UP);
        }
        Blocks.place(world, x + 10, y, z + 11, "air", Direction.UP);
    }

    /** Compare every wire every tick, with the same inputs in different placement and switch orders. */
    private void replay(int tick) {
        if (tick == 0) {
            floor(16, 2, WIRE);
            flip(24, 16);
        } else if (tick > 2) {
            boolean match = true;
            for (int i = 1; i <= 16; i++) {
                int reference = signals.strength(x + i, y, z);
                match &= reference == signals.strength(x + i, y, z + 2)
                    && reference == signals.strength(x + 24, y, z + 16 - i);
            }
            test.expect(match, "moved, rotated and rebuilt lines agree on replay tick " + tick);
        }
        if (tick > 0 && tick % 4 == 0) {
            flip(0, 0);
            flip(24, 16);
            flip(0, 2);
        }
    }

    private void finished() {
        test.expect(furnace().getAmount() == 10_000 - 100 * 32 && furnace().contents().stream()
            .anyMatch(s -> "Ingredient_Bar_Copper".equals(s.getItemId()) && s.getQuantity() == 1), "one smelt costs exactly one job");
    }
}
