package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.Collision;
import com.hytaleinfinite.circuitry.accelerator.FieldDetector;
import com.hytaleinfinite.circuitry.accelerator.FieldPower;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.circuitry.accelerator.Accelerators.*;

/** Additional independent lines in the collision fixture. All shots start by paying from real motor buffers. */
record BeamRouteTests(SelfTest test, World world, int x, int y, int z, List<Long> placed) {
    private static final String CARBON = "Circuitry_Carbon_Dust";

    BeamRouteTests(SelfTest test, World world, int x, int y, int z) {
        this(test, world, x, y, z, new ArrayList<>());
    }

    int schedule() {
        test.step(2, this::build);
        test.step(6, this::prepare);
        for (int tick = 6; tick < 69; tick++) test.step(tick, this::chargeBelow);
        test.step(10, this::firstPulse);
        test.step(12, this::secondShot);
        test.step(17, this::readBranches);
        int expiry = 12 + Math.ceilDiv(9 * world.getTps(), 20);
        test.step(expiry - 2, () -> reading(15, 251));
        test.step(expiry + 4, this::afterPulse);
        test.step(69, this::releaseBelow);
        test.step(76, this::verifyBelow);
        test.step(80, this::catchRays);
        test.step(85, this::saturated);
        test.step(88, this::partial);
        test.step(92, this::empty);
        test.step(93, () -> {
            for (long pos : placed) Blocks.place(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), "air", Direction.UP);
        });
        return 94;
    }

    private void put(int dx, int dy, int dz, String id) {
        if (!Blocks.place(world, x + dx, y + dy, z + dz, id, RotationTuple.NONE)) {
            test.fail("could not build beam test at " + dx + ", " + dy + ", " + dz + " · " + id);
        } else if (!id.equals("air")) placed.add(BlockPos.pack(x + dx, y + dy, z + dz));
    }

    private FieldPower cell(int dx, int dy, int dz) {
        return Accelerators.power(world, BlockPos.pack(x + dx, y + dy, z + dz));
    }

    private Accelerator injector(int dx, int dy, int dz) { return Accelerators.at(world, x + dx, y + dy, z + dz); }

    private void source(int dx, int dy, int dz) {
        put(dx, dy, dz, ID);
        put(dx, dy - 1, dz, MOTOR);
    }

    private void build() {
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            for (int dx : new int[]{14, 22}) {
                source(dx, 0, 2 * i + 1);
                put(dx, 1, 2 * i + 1, "Signals_Constant");
            }
        }
        source(13, 6, 1);
        for (int dx : new int[]{14, 16, 18, 19}) put(dx, 6, 1, MOTOR);
        for (int dx : new int[]{15, 17, 20}) put(dx, 6, 1, DETECTOR);
        put(21, 6, 1, CHANNEL);
        put(22, 6, 1, "Rock_Stone");
        source(13, 6, 5);
        source(21, 6, 5);
        put(17, 7, 5, ABSORBER);
        put(17, 8, 5, ABSORBER);
        put(17, 7, 4, MOTOR);
        for (int lane : new int[]{9, 15, 21}) {
            source(22, 6, lane == 15 ? 13 : lane);
            put(18, 6, lane, CHANNEL);
            put(16, 6, lane, DETECTOR);
        }
        for (var facing : RotationTuple.VALUES) {
            if (!Blocks.rotate(facing, 1, 0, 0).equals(-1, 0, 0) || !Blocks.rotate(facing, 0, 1, 0).equals(0, 1, 0)) continue;
            test.expect(Blocks.place(world, x + 20, y + 6, z + 13, CHANNEL, facing), "guide an incoming diagonal branch");
            placed.add(BlockPos.pack(x + 20, y + 6, z + 13));
            break;
        }
    }

    private void feed(int dx, int dy, int lane, boolean reverse, int recipe, String material) {
        var machine = injector(dx, dy, lane);
        if (machine.reversed() != reverse) machine.reverse();
        if (machine.recipe() != recipe + 3) machine.selectRecipe(recipe + 3);
        if (!machine.injector() || machine.reversed() != reverse
                || machine.port(Direction.UP).insert(new ItemStack(material), false) != 1) {
            test.fail("feed rejected by launcher " + dx + ", " + dy + ", " + lane);
        }
        if (!machine.enabled()) machine.toggle();
    }

    private void shot(int dx, int lane, boolean reverse) {
        cell(dx, 5, lane).setEnergy(311_250);
        feed(dx, 6, lane, reverse, 0, CARBON);
    }

    private void prepare() {
        int[] top = {10, 50, 75, 100, 150, 250, 500, 750, 1000, 2500, 5000, 7500, 10000, 15000};
        for (int i = 0; i < top.length; i++) {
            test.expect(FieldDetector.strength(top[i]) == i + 1 && FieldDetector.strength(top[i] + 1) == i + 2,
                "a speed of " + top[i] + " is the last of detector band " + (i + 1));
        }
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            var recipe = Collision.RECIPES.get(i);
            feed(14, 0, 2 * i + 1, false, i, recipe.first());
            feed(22, 0, 2 * i + 1, true, i, recipe.second());
        }
        cell(16, 6, 1).setEnergy(2_499);
        cell(18, 6, 1).setEnergy(5_010);
        cell(19, 6, 1).setEnergy(2_510);
        shot(13, 1, false);
        for (int lane : new int[]{9, 15, 21}) {
            cycleChannel(world, x + 18, y + 6, z + lane);
            if (lane != 21) put(18, 7, lane, "Signals_Constant");
        }
        cycleChannel(world, x + 20, y + 6, z + 13);
    }

    private void chargeBelow() {
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            int speed = Collision.RECIPES.get(i).threshold() / 2 - 1;
            int lane = 2 * i + 1;
            int paid = injector(14, 0, lane).speed();
            long remain = 5L * (speed * (speed - 1L) - paid * (paid - 1L));
            var motor = cell(14, -1, lane);
            motor.insert(remain - motor.getAmount(), false);
            cell(22, -1, lane).insert(5_000_000, false);
        }
    }

    private void releaseBelow() {
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            int lane = 2 * i + 1;
            int speed = Collision.RECIPES.get(i).threshold() / 2;
            test.expect(injector(14, 0, lane).speed() == speed - 1 && injector(22, 0, lane).speed() == speed
                    && !injector(14, 0, lane).inFlight() && !injector(22, 0, lane).inFlight(),
                "signals hold both primed launchers at " + (speed - 1) + " and " + speed);
            put(14, -1, lane, "air");
            put(14, 1, lane, "air");
            put(22, 1, lane, "air");
        }
    }

    private void verifyBelow() {
        for (int i = 0; i < Collision.RECIPES.size(); i++) {
            var recipe = Collision.RECIPES.get(i);
            var a = injector(14, 0, 2 * i + 1);
            var b = injector(22, 0, 2 * i + 1);
            test.expect(a.impact() == recipe.threshold() - 1 && b.impact() == a.impact()
                    && a.event().contains("too slow") && b.event().contains("too slow")
                    && a.batches() == 0 && b.batches() == 0 && a.output().isEmpty() && b.output().isEmpty()
                    && a.input().isEmpty() && b.input().isEmpty(),
                recipe.name() + " fails exactly one below its speed requirement · " + a.impact() + " · " + a.event());
        }
    }

    private FieldDetector meter(int dx, int lane) { return detector(world, x + dx, y + 6, z + lane); }

    private void reading(int dx, int speed) {
        var automatic = SignalReadings.read(world, x + dx, y + 6, z + 1, SignalReadings.Kind.AUTO);
        var dial = SignalReadings.read(world, x + dx, y + 6, z + 1, SignalReadings.Kind.PROGRESS);
        test.expect(automatic != null && automatic.equals(dial) && dial.amount() == speed
                && dial.level() == FieldDetector.strength(speed),
            "automatic readers get a short detector pulse for " + speed + " blocks/s at " + dx + " · " + dial);
    }

    private void firstPulse() {
        test.expect(meter(15, 1).speed() == 250 && meter(17, 1).speed() == 250 && meter(20, 1).speed() == 252
                && cell(16, 6, 1).getAmount() == 2_499 && cell(18, 6, 1).getAmount() == 2_510
                && cell(19, 6, 1).getAmount() == 0,
            "empty and marginal motors skip the shot and two paid passes cost 2,500 then 2,510 E");
        reading(15, 250);
        reading(20, 252);
        put(18, 7, 9, "air");
    }

    @SuppressWarnings("unchecked")
    private void secondShot() {
        var type = (ComponentType<ChunkStore, FieldDetector>) ChunkStore.REGISTRY.getData().getComponentType(FieldDetector.ID);
        var block = BlockModule.getBlockEntity(world, x + 18, y + 6, z + 9);
        var channel = block.getStore().getComponent(block, type);
        var restored = FieldDetector.CODEC.decode(FieldDetector.CODEC.encode(channel, new ExtraInfo()), new ExtraInfo());
        block.getStore().putComponent(block, type, restored.clone());
        for (int i = 0; i < 3; i++) cycleDetector(world, x + 15, y + 6, z + 1);
        cell(14, 6, 1).setEnergy(2_500);
        shot(13, 1, false);
        for (int lane : new int[]{9, 13, 21}) shot(22, lane, true);
    }

    private void readBranches() {
        test.expect(meter(15, 1).speed() == 251 && meter(15, 1).level() == 7
                && cell(14, 6, 1).getAmount() == 0 && cell(18, 6, 1).getAmount() == 0,
            "a second live particle crosses the next signal band at the same detector");
        reading(15, 251);
        test.expect(meter(16, 9).speed() == 250, "restoring a switched bend accepts a return through its straight branch");
        test.expect(meter(16, 15).speed() == 250, "a powered bend accepts a diagonal return from the saved branch");
        test.expect(meter(16, 21).speed() == 0 && injector(22, 6, 21).detectors() == 0,
            "a bend that was never switched rejects the same straight return");
        cycleChannel(world, x + 18, y + 6, z + 9);
        shot(22, 9, true);
    }

    private void afterPulse() {
        reading(15, 0);
        var meter = meter(15, 1);
        var saved = FieldDetector.CODEC.decode(FieldDetector.CODEC.encode(meter, new ExtraInfo()), new ExtraInfo());
        test.expect(meter.level() == 7 && saved.mode() == 3 && saved.level() == 0 && saved.speed() == 0,
            "the longer front signal is independent of the comparator and a reload creates no stale pulse");
        var reset = injector(22, 6, 9);
        test.expect(!reset.inFlight() && reset.impact() == 250 && reset.detectors() == 0,
            "adjusting the bend again closes the old straight return");
    }

    private void catchRays() {
        cell(17, 7, 5).setEnergy(999_900);
        cell(17, 8, 5).setEnergy(0);
        cell(17, 7, 4).setEnergy(5_000_000);
        shot(13, 5, false);
        shot(21, 5, true);
    }

    private void saturated() {
        var absorber = cell(17, 7, 5);
        var receiver = cell(17, 7, 4);
        var saved = FieldPower.CODEC.decode(FieldPower.CODEC.encode(absorber, new ExtraInfo()), new ExtraInfo());
        test.expect(injector(13, 6, 5).impact() == 500 && absorber.getAmount() == 1_000_000
                && saved.absorber() && saved.getAmount() == 1_000_000 && saved.insert(1, false) == 0
                && cell(17, 8, 5).getAmount() == 0 && receiver.getAmount() == 5_000_000,
            "a full receiver leaves the first absorber saturated and a second cannot collect the same ray");
        receiver.extract(25_000, false);
    }

    private void partial() {
        var receiver = cell(17, 7, 4);
        test.expect(receiver.getAmount() == 5_000_000 && cell(17, 7, 5).getAmount() == 975_000,
            "the absorber sends exactly what its rear receiver can accept");
        receiver.extract(5_000_000, false);
    }

    private void empty() {
        test.expect(cell(17, 7, 4).getAmount() == 975_000 && cell(17, 7, 5).getAmount() == 0
                && cell(17, 8, 5).getAmount() == 0, "the remaining radiation leaves once and stays paid out");
    }
}
