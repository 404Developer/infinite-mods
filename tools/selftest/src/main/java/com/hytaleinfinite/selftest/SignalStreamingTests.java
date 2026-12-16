package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalBoundary;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SignalSensor;
import com.hytaleinfinite.signals.SignalTimer;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Two real 25-block circuits watch the far side of a seam in a separate test area.
 * A third, equally close to the seam, watches the sky and must keep running.
 * A shorter relay line is interrupted with a pulse still in its delay queue.
 * Only an untouched section containing the observer targets is ever unloaded.
 */
final class SignalStreamingTests {
    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, z;
    private static final int Y = 234;
    private static final int SOURCE = -25, REPEATER = -13, LAMP = -2, EYE = -1;
    private static final int RELAY = -3;
    private CompletableFuture<Ref<ChunkStore>> near, far;
    private Ref<ChunkStore> old;
    private ChunkSection pinned;
    private WorldChunk column;
    private int phase, left, received, pipeline;
    private String activeWire;
    private long since;
    private boolean placed, done;
    private boolean quietThroughout = true;

    SignalStreamingTests(SelfTest test, World world, int x, int z) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        this.x = x + 6;
        this.z = (z & ~ChunkUtil.SIZE_MASK) - 192;
    }

    void schedule() {
        test.step(1, () -> {
            near = load(-1);
            far = load(0);
        });
        for (int t = 2; t <= 435; t++) test.step(t, this::tick);
        test.step(436, () -> {
            test.expect(done, "streaming circuit completed its real section reload, phase " + phase);
            cleanup();
        });
    }

    private CompletableFuture<Ref<ChunkStore>> load(int dz) {
        return world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, Y, z + dz);
    }

    private void tick() {
        if (done || near == null || far == null) return;
        try {
            var store = world.getChunkStore().getStore();
            if (pinned != null) {
                pinned.resetActiveTimer();
                if (store.getComponent(near.join(), ChunkStore.REGISTRY.getNonTickingComponentType()) != null) {
                    store.tryRemoveComponent(near.join(), ChunkStore.REGISTRY.getNonTickingComponentType());
                }
            }
            long now = signals.stepCount();
            if (phase >= 2) quietThroughout &= quiet(x) && quiet(x + 8) && quiet(x + 16);
            switch (phase) {
                case 0 -> {
                    if (!near.isDone() || !far.isDone()) return;
                    if (near.join() == null || far.join() == null || !near.join().isValid() || !far.join().isValid()) {
                        throw new IllegalStateException("missing dedicated section");
                    }
                    old = far.join();
                    if (old == near.join() || z % (ChunkUtil.SIZE_MASK + 1) != 0) throw new IllegalStateException("invalid seam");
                    var section = store.getComponent(near.join(), ChunkSection.getComponentType());
                    var chunk = world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x, z - 1),
                        WorldChunk.getComponentType());
                    if (section == null || chunk == null) throw new IllegalStateException("missing circuit column");
                    pinned = section;
                    column = chunk;
                    pinned.addKeepLoaded();
                    column.addKeepLoaded();
                    placed = true;
                    build(x, "Signals_Button");
                    build(x + 8, "Signals_Lever");
                    build(x + 16, "Signals_Button");
                    buildRelay();
                    since = now;
                    phase++;
                }
                case 1 -> {
                    if (now - since < 6) return;
                    test.expect(use(x) && use(x + 8) && use(x + 16), "start three long streaming lines");
                    for (int i = 0; i < 3; i++) {
                        SensorInteraction.configure(world, BlockPos.pack(x + 4, Y, z + RELAY), null, false);
                    }
                    test.expect(relay().delay() == 8 && LeverInteraction.use(world, x + 4, Y, z + RELAY - 1),
                        "queue a button pulse for the longest relay delay");
                    since = now;
                    phase++;
                }
                case 2 -> {
                    if (now - since < 7) return;
                    left = remaining();
                    received = input(x);
                    activeWire = Blocks.state(world, x + 8, Y, z + SOURCE + 1);
                    pipeline = queued();
                    test.expect(pipeline != 0 && input(x + 4) == 0, "relay holds a real pending edge before unload");
                    test.expect(left > 1 && received > 0 && input(x + 8) == received && input(x + 16) == received,
                        "three long lines arrive before unloading");
                    var target = store.getComponent(old, ChunkSection.getComponentType());
                    if (target == null || target.shouldKeepLoaded()) throw new IllegalStateException("target belongs to another loader");
                    world.getChunkStore().removeSection(old, RemoveReason.UNLOAD);
                    test.expect(absent(), "observer target section really left the loaded world");
                    since = now;
                    phase++;
                }
                case 3 -> {
                    if (now - since < 3) return;
                    test.expect(held() && Inspector.inspect(world, x, Y, z + SOURCE).stream()
                            .anyMatch(line -> line.startsWith("Paused")), "pause reaches the button 25 cells from the seam");
                    test.place(x + 8, Y, z + SOURCE, "air", UP);
                    phase++;
                }
                case 4 -> {
                    if (now - since < 30) return;
                    test.expect(held() && input(x + 8) == received, "hold every sampled face past the original release");
                    test.expect(SignalBoundary.paused(world, x + 4, Y, z + RELAY)
                            && queued() == pipeline && input(x + 4) == 0 && relay().level() == 0,
                        "the paused relay stores every pending sample without delivering or shifting");
                    test.expect(activeWire.equals(Blocks.state(world, x + 8, Y, z + SOURCE + 1)),
                        "a cut line keeps its visible signal until its clock resumes");
                    test.expect(!SignalBoundary.paused(world, x + 16, Y, z + EYE) && input(x + 16) == 0 && !lit(x + 16)
                            && SignalTimer.at(world, x + 16, Y, z + SOURCE).remaining() == 0,
                        "same distance to the missing section does not stall an independent clock");
                    far = load(0);
                    phase++;
                }
                case 5 -> {
                    if (!far.isDone()) return;
                    var next = far.join();
                    if (next == null || !next.isValid() || next == old) throw new IllegalStateException("no new section owner");
                    if (SignalBoundary.paused(world, x, Y, z + SOURCE)) return;
                    test.expect(remaining() == left - 1 && input(x) == received, "rejoin on exactly the next button step");
                    since = now;
                    phase++;
                }
                case 6 -> {
                    if (now - since < 7) return;
                    test.expect(input(x + 8) == 0 && !lit(x + 8) && input(x) == received,
                        "removing one source while interrupted produces one ordinary falling edge on wake");
                    test.expect(input(x + 4) == 15 && lit(x + 4), "the queued relay edge reaches its lamp after resume");
                    phase++;
                }
                case 7 -> {
                    if (now - since < left + 16) return;
                    test.expect(input(x + 4) == 0 && !lit(x + 4) && queued() == 0,
                        "the relay releases after the same button duration and empties its queue");
                    test.expect(input(x) == 0 && remaining() == 0 && !lit(x) && !lit(x + 8)
                            && !SignalBoundary.paused(world, x + 8, Y, z + EYE)
                            && quietThroughout,
                        "long line finishes both repeater delay and lamp glow without another observer pulse");
                    done = true;
                    cleanup();
                }
                default -> throw new IllegalStateException("invalid stream phase");
            }
        } catch (RuntimeException failure) {
            test.fail("signal section streaming phase " + phase + " failed with " + failure.getClass().getSimpleName()
                + " (" + failure.getMessage() + ")");
            phase = -1;
            cleanup();
            near = null;
        }
    }

    private void build(int i, String source) {
        for (int d = SOURCE; d <= EYE; d++) {
            Blocks.place(world, i, Y, z + d, "air", UP);
            Blocks.place(world, i, Y - 1, z + d, "Rock_Stone", UP);
            if (d == REPEATER) {
                test.expect(Blocks.place(world, i, Y, z + d, "Signals_Repeater", SignalPlacement.along(0, 1)),
                    "place long line booster");
            } else if (d == EYE) {
                test.place(i, Y, z + d, "Signals_Observer", i == x + 16 ? UP : SOUTH);
            } else {
                test.place(i, Y, z + d, d == SOURCE ? source : d == LAMP ? "Signals_Lamp" : "Signals_Wire", UP);
            }
        }
    }

    private void buildRelay() {
        for (int d = RELAY - 1; d <= EYE; d++) {
            Blocks.place(world, x + 4, Y, z + d, "air", UP);
            Blocks.place(world, x + 4, Y - 1, z + d, "Rock_Stone", UP);
        }
        test.place(x + 4, Y, z + RELAY - 1, "Signals_Button", UP);
        test.expect(Blocks.place(world, x + 4, Y, z + RELAY, "Signals_Wire_Relay", SignalPlacement.along(0, 1)),
            "install a relay facing the seam");
        test.place(x + 4, Y, z + LAMP, "Signals_Lamp", UP);
        test.place(x + 4, Y, z + EYE, "Signals_Observer", SOUTH);
    }

    private SignalSensor relay() { return SignalSensor.at(world, x + 4, Y, z + RELAY); }

    private int queued() {
        return SignalSensor.CODEC.encode(relay(), new ExtraInfo()).asDocument().getInt32("Pipeline").getValue();
    }

    private boolean absent() {
        return Blocks.sectionRef(world, x, Y, z) == null && Blocks.sectionRef(world, x, Y, z - 1) != null;
    }

    private boolean held() {
        return absent() && remaining() == left && input(x) == received
            && SignalInputs.level(world, x, Y, z + LAMP, NORTH) == received
            && SignalBoundary.paused(world, x, Y, z + SOURCE)
            && SignalLogic.at(world, x, Y, z + REPEATER).sleeping() && SignalLogic.at(world, x + 8, Y, z + EYE).sleeping();
    }

    private boolean use(int i) { return LeverInteraction.use(world, i, Y, z + SOURCE); }
    private boolean quiet(int i) {
        SignalLogic eye = SignalLogic.at(world, i, Y, z + EYE);
        return eye.output() == 0 && eye.remaining() == 0;
    }
    private int remaining() { return SignalTimer.at(world, x, Y, z + SOURCE).remaining(); }
    private int input(int i) { return SignalInputs.level(world, i, Y, z + LAMP); }
    private boolean lit(int i) { return "On".equals(Blocks.state(world, i, Y, z + LAMP)); }

    private void cleanup() {
        if (placed) {
            for (int i : new int[] {x, x + 4, x + 8, x + 16}) {
                for (int d = i == x + 4 ? RELAY - 1 : SOURCE; d <= EYE; d++) {
                    Blocks.place(world, i, Y, z + d, "air", UP);
                    Blocks.place(world, i, Y - 1, z + d, "air", UP);
                }
            }
            placed = false;
        }
        if (pinned != null) {
            pinned.removeKeepLoaded();
            pinned = null;
        }
        if (column != null) {
            column.removeKeepLoaded();
            column = null;
        }
    }
}
