package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionPort;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A complete 66-block shell across 27 sections. The second process starts with the first one's paid fuel. */
record FissionRestartTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FUEL = "Circuitry_Plutonium_Pellet";
    private static final int PULSE = 128 * 12 * 64;

    void run(boolean resume, Runnable done) {
        var loads = new ArrayList<CompletableFuture<?>>();
        for (int dx = 0; dx <= 64; dx += 32) for (int dz = 0; dz <= 64; dz += 32) {
            for (int dy = 0; dy <= 64; dy += 32) {
                loads.add(world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x + dx, y + dy, z + dz));
            }
        }
        test.when(() -> loads.stream().allMatch(CompletableFuture::isDone), 500, () -> {
            for (int dx = 0; dx <= 64; dx += 32) for (int dz = 0; dz <= 64; dz += 32) {
                var chunk = world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x + dx, z + dz),
                    WorldChunk.getComponentType());
                if (chunk != null) chunk.addKeepLoaded();
                for (int dy = 0; dy <= 64; dy += 32) {
                    var ref = Blocks.sectionRef(world, x + dx, y + dy, z + dz);
                    if (ref == null || !ref.isValid()) {
                        test.expect(false, "load the full reactor area");
                        done.run();
                        return;
                    }
                    ref.getStore().getComponent(ref, ChunkSection.getComponentType()).addKeepLoaded();
                }
            }
            if (resume) ready(true, done);
            else layer(0, done);
        });
    }

    private FissionReactor plant() { return FissionPlants.reactor(world, x + 1, y + 1, z); }
    private FissionReactor tiny() { return FissionPlants.reactor(world, x + 69, y + 64, z + 5); }
    private FissionPort monitor() { return FissionPlants.port(world, BlockPos.pack(x + 2, y + 1, z)); }

    private void layer(int h, Runnable done) {
        for (int dz = 0; dz <= 65; dz++) for (int dx = 0; dx <= 65; dx++) {
            Part part;
            if (h == 1 && dz == 0 && dx == 1) continue;
            if (h == 1 && dz == 0 && dx == 2) part = Part.SENSOR;
            else if (h == 1 && dz == 0 && dx == 3) part = Part.OUTLET;
            else if (dz == 1 && dx == 1 && h > 0) part = h == 65 ? Part.FUEL : Part.QUAD;
            else if (dz == 1 && dx == 2 && h > 0) part = h == 65 ? Part.COOLANT : Part.SINK;
            else if (dx == 0 || dx == 65 || dz == 0 || dz == 65 || h == 0 || h == 65) part = h == 32 ? Part.WINDOW : Part.WALL;
            else {
                if (!Blocks.isClear(Blocks.type(world, x + dx, y + h, z + dz))) test.place(x + dx, y + h, z + dz, "air", UP);
                continue;
            }
            test.place(x + dx, y + h, z + dz, part.id, UP);
        }
        if (h < 65) test.later(1, () -> layer(h + 1, done));
        else {
            // This 3-cube can finish its whole silent mount before the first simulation step.
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) for (int c = -1; c <= 1; c++) {
                var small = a == 0 && b == 0 && c == -1 ? Part.PANEL
                    : a == 0 && c == 0 && b >= 0 ? (b == 0 ? Part.SINGLE : Part.FUEL) : Part.WALL;
                test.place(x + 69 + a, y + 64 + b, z + 6 + c, small.id, UP);
            }
            test.place(x + 1, y + 1, z, Part.PANEL.id, UP);
            ready(false, done);
        }
    }

    private void ready(boolean resume, Runnable done) {
        test.when(() -> plant() != null && plant().grid() != null && tiny() != null && tiny().grid() != null, 160, () -> {
            var panel = plant();
            if (!test.expect(panel != null && panel.grid() != null && panel.grid().size() == 4_096
                    && panel.grid().dimensions().equals("66 × 66 × 66") && panel.outlets() == 1
                    && panel.feed(0) != null && panel.feed(1) != null && monitor() != null,
                    "the full shell links across nine chunks · " + (panel == null ? "absent" : panel.status()))) {
                for (var pos : new long[] {BlockPos.pack(x + 2, y + 1, z), BlockPos.pack(x + 3, y + 1, z),
                        BlockPos.pack(x + 1, y + 65, z + 1), BlockPos.pack(x + 2, y + 65, z + 1)}) {
                    var terminal = FissionPlants.port(world, pos);
                    test.expect(terminal != null, "live terminal at " + BlockPos.toString(pos)
                        + " · " + (terminal == null ? "absent" : terminal.kind()));
                }
                done.run();
                return;
            }
            var small = tiny();
            if (!test.expect(small != null && small.grid() != null && small.grid().size() == 1 && small.feed(0) != null,
                    "the minimum reactor links alongside the largest · "
                        + (small == null ? Blocks.type(world, x + 69, y + 64, z + 5) : small.status()))) {
                done.run();
                return;
            }
            if (!resume) {
                small.setEnabled(true);
                small.setSafety(true);
                small.feed(0).input().addItemStack(new ItemStack(FUEL));
                BlockEntities.markChanged(world, x + 69, y + 64, z + 5);
                BlockEntities.markChanged(world, x + 69, y + 65, z + 6);
                // A previously active rod in another section can outlive its controller on disk.
                test.place(x + 68, y + 64, z + 1, Part.QUAD.id, UP);
                test.expect(Blocks.setState(world, x + 68, y + 64, z + 1, "Working")
                        && FissionTests.rod(world, x + 68, y + 64, z + 1, Part.QUAD, true),
                    "prepare a saved rod light with no controller");
                test.place(x + 68, y + 64, z + 2, Part.WINDOW.id, UP);
                test.place(x + 68, y + 64, z + 3, Part.WALL.id, UP);
                test.expect(Blocks.setState(world, x + 68, y + 64, z + 2, "MountedEast")
                        && Blocks.setState(world, x + 68, y + 64, z + 3, "Unfold"),
                    "prepare a saved wall actuator and a fitted pane with no controller");
                test.expect(panel.feed(0).port(UP).insert(new ItemStack(FUEL, 2), false) == 2
                    && panel.feed(1).port(UP).insert(new ItemStack("Rock_Ice", 12), false) == 12,
                    "load two real pellets and twelve ice blocks");
                monitor().advanceMeter();
                monitor().advanceMeter();
                BlockEntities.markChanged(world, x + 2, y + 1, z);
                panel.setSafety(true);
                panel.setAlarm(1234);
                panel.setExtended(true);
                panel.setEnabled(true);
                panel.insert(137, false);
                BlockEntities.markChanged(world, x + 1, y + 1, z);
            } else {
                check("after a new server process");
                test.expect(FissionTests.rod(world, x + 68, y + 64, z + 1, Part.QUAD, false),
                    "an orphan rod from a reloaded section returns to idle light");
                test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 68, y + 64, z + 2))
                        && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 68, y + 64, z + 3))
                        && Part.WINDOW.id.equals(Blocks.type(world, x + 68, y + 64, z + 2).getId())
                        && Part.WALL.id.equals(Blocks.type(world, x + 68, y + 64, z + 3).getId()),
                    "orphan fittings reload as the original whole blocks");
            }
            long first = panel.stored();
            test.when(() -> panel.stored() >= first + PULSE * 6, 60, () -> {
                test.expect(panel.stored() >= first + PULSE * 6, "the assembled plant continues making power");
                check(resume ? "after another six steps" : "before server shutdown");
                test.expect(bright(true), "paid fuel lights every layer of the full-size reactor");
                test.expect(tiny() != null && tiny().production() > 0 && tiny().assembling() == !resume,
                    "the small plant burns its pellet and only animates the shell on first construction");
                if (!resume) {
                    test.expect("Unfold".equals(Blocks.state(world, x, y, z)) && panel.assembling(),
                        "save the full-size plant during a moving assembly");
                    done.run();
                } else {
                    test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z)),
                        "restored actuators return to their seated positions without a second ignition · "
                            + Blocks.state(world, x, y, z));
                    var middle = Blocks.section(world, x + 1, y + 32, z + 1);
                    short revision = middle.getLocalChangeCounter();
                    test.later(4, () -> {
                        test.expect(bright(true) && revision == middle.getLocalChangeCounter(),
                            "steady rod light leaves the middle section unchanged while power continues");
                        interrupt(done);
                    });
                }
            });
        });
    }

    private void check(String when) {
        var panel = plant();
        var fuel = panel.feed(0);
        var water = panel.feed(1);
        int ticks = (int) (panel.stored() / PULSE);
        int ice = ticks * 64;
        int blocks = Math.ceilDiv(ice, 1000);
        test.expect(panel.safety() && panel.extended() && panel.enabled() && panel.alarm() == 1234
            && monitor().meter().equals("Energy stored"), "range, refill, safety, alarm and monitor mode " + when);
        test.expect(ticks >= 6 && panel.stored() == 137L + ticks * PULSE && panel.grid().heat(0) == ticks * 60,
            "one quad stack produces 98,304 E and retains 60 heat per step " + when + " · " + ticks);
        test.expect(fuel.capacity() == 40_000 && fuel.remaining() == 40_000 - ticks * 256
            && new ItemStack(FUEL).equals(fuel.input().getItemStack((short) 0)),
            "the active pellet and exactly one queued pellet balance " + when + " · " + fuel.remaining());
        test.expect(water.capacity() == 1_000 && water.remaining() == blocks * 1_000 - ice
            && new ItemStack("Rock_Ice", 12 - blocks).equals(water.input().getItemStack((short) 0)),
            "cooling consumes exactly 64 units per step " + when + " · " + water.remaining());
    }

    private boolean bright(boolean burning) {
        for (int i = 1; i <= 64; i++) {
            if (!FissionTests.rod(world, x + 1, y + i, z + 1, Part.QUAD, burning)) return false;
        }
        return true;
    }

    private void interrupt(Runnable done) {
        long stored = plant().stored();
        var port = plant().feed(0);
        int fuel = port.remaining();
        test.place(x + 65, y + 65, z + 65, "air", UP);
        test.later(5, () -> {
            test.expect(plant().grid() == null && plant().stored() == stored && port.remaining() == fuel,
                "opening the opposite corner after restart stops work without spending a pellet");
            test.expect(bright(false), "a missing far corner dims all 64 layers after reload");
            test.place(x + 65, y + 65, z + 65, Part.WALL.id, UP);
            test.when(() -> plant().stored() > stored, 100, () -> {
                test.expect(plant().grid() != null && plant().stored() > stored, "the repaired maximum shell restarts");
                test.expect(bright(true), "repairing the far corner restores the rod lights");
                if (plant().grid() != null) check("after repairing the far corner");
                done.run();
            });
        });
    }
}
