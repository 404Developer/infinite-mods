package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HangarDoors;
import com.hytaleinfinite.circuitry.machine.IndustrialDoors;
import com.hytaleinfinite.circuitry.machine.MachinePaint;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Signal an installed upper panel and verify paint survives state changes, regrouping and frame scans. */
record ConstructionFinishTests(SelfTest test, World world, int x, int y, int z) {
    private static final String POWER = "Signals_Constant";
    private static final String PAINT = "Amber";
    private long pos(int dx, int dz) { return BlockPos.pack(x + dx, y, z + dz); }
    private String finish(int dx, int dz) { return Blocks.finish(world, x + dx, y, z + dz); }
    private boolean colour(int dx, int dz) { return MachinePaint.apply(world, pos(dx, dz), PAINT, () -> true); }
    private void put(int dx, int dy, int dz, String id) { test.place(x + dx, y + dy, z + dz, id, Direction.UP); }

    private void door(boolean open, String reason) {
        var state = Blocks.state(world, x, y, z);
        int power = SignalInputs.level(world, x, y, z);
        test.expect((state.endsWith(open ? "Open" : "Closed") || !open && Blocks.DEFAULT_STATE.equals(state))
                && power == (open ? 15 : 0)
                && Blocks.base(world, x, y + 1, z) == pos(0, 0),
            "industrial door " + reason + " · " + state + " at " + power);
    }

    void schedule() {
        test.step(6, () -> {
            put(0, -1, 0, "Rock_Stone");
            put(1, 1, 0, POWER);
            put(0, 0, 0, IndustrialDoors.DOOR);
            put(5, 0, 0, HangarDoors.ID);
            put(9, 0, 0, "Circuitry_Jade_Girder");
            put(13, 0, 0, "Circuitry_Enamel_Pillar");
            test.expect(Blocks.place(world, x, y, z + 6, FieldMachines.BREAKER, RotationTuple.NONE), "place the field head");
            for (int a = -1; a <= 1; a++) {
                for (int b = 7; b <= 9; b++) if (a != 0 || b != 8) put(a, 0, b, WorkArea.MARKER);
            }
            put(4, 0, 9, WorkArea.MARKER);
        });
        test.step(18, () -> {
            door(true, "opens beside an already powered upper panel");
            test.expect(colour(0, 0) && colour(5, 0), "paint an open shutter and a closed hangar panel");
            test.expect(colour(9, 0) && colour(13, 0), "paint a girder and a pillar before connecting them");
            put(10, 0, 0, "Circuitry_Enamel_Girder");
            put(13, 1, 0, "Circuitry_Violet_Pillar");
            put(5, -1, 0, POWER);
            put(1, 0, 0, POWER);
            put(1, 1, 0, "air");
            for (var id : List.of("Item_Filter", "Item_Splitter", "Transmission_Pole", "Transmission_Terminal",
                    "Portable_Tank", "Portable_Tank_Large", "Fluid_Tank", "Brood_Beacon", "Rune_Infuser",
                    "Soul_Crucible", "Soul_Bloom", "Area_Marker")) {
                var base = BlockType.getAssetMap().getAsset("Circuitry_" + id);
                test.expect(base != null && base.getBlockForState(Blocks.finished(Blocks.DEFAULT_STATE, PAINT)) != null,
                    "paint states on " + id);
            }
            var used = new AtomicInteger();
            var denied = MachinePermissions.register(c -> c.world() == world && c.kind() == MachinePermissions.Kind.USE
                    && MachinePaint.ID.equals(c.action()) && c.x() == x - 1 && c.y() == y && c.z() == z + 9
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            try {
                test.expect(!MachinePaint.apply(world, pos(0, 6), PAINT, () -> used.incrementAndGet() == 1)
                        && used.get() == 0 && finish(0, 6).isEmpty() && finish(1, 9).isEmpty(),
                    "a protected far corner prevents spending paint or changing any part of the frame");
            } finally {
                denied.close();
            }
            var racing = MachinePermissions.register(c -> {
                if (c.world() == world && c.kind() == MachinePermissions.Kind.USE && MachinePaint.ID.equals(c.action())
                        && c.x() == x - 1 && c.y() == y && c.z() == z + 9)
                    Blocks.setFinish(world, x, y, z + 6, "Glacier");
                return MachinePermissions.Decision.PASS;
            });
            try {
                test.expect(!MachinePaint.apply(world, pos(0, 6), PAINT, () -> used.incrementAndGet() == 1)
                        && used.get() == 0 && "Glacier".equals(finish(0, 6)) && finish(1, 9).isEmpty(),
                    "a change during the last permission checks cancels the earlier color request without spending");
            } finally {
                racing.close();
            }
            test.expect(MachinePaint.apply(world, pos(0, 6), PAINT, () -> used.incrementAndGet() == 1)
                    && PAINT.equals(finish(0, 6)) && PAINT.equals(finish(0, 7))
                    && PAINT.equals(finish(-1, 8)) && PAINT.equals(finish(1, 9)) && finish(4, 9).isEmpty()
                    && WorkArea.find(world, pos(0, 6), Direction.SOUTH, 1, WorkArea.LIMIT).valid()
                    && !MachinePaint.apply(world, pos(0, 6), PAINT, () -> used.incrementAndGet() > 0) && used.get() == 1,
                "one cartridge colours a complete frame, leaves a stray marker alone and preserves the area");
        });
        // Keep this motor outside the other yard's shared sound-count windows.
        test.step(47, () -> {
            door(true, "stays open during an upper-to-lower handoff");
            test.expect(PAINT.equals(finish(0, 0)) && PAINT.equals(finish(5, 0))
                    && "Open".equals(Blocks.state(world, x + 5, y, z)),
                "opening the hangar keeps both finishes");
            test.expect(PAINT.equals(finish(9, 0)) && PAINT.equals(finish(13, 0))
                    && "End".equals(Blocks.state(world, x + 9, y, z))
                    && "Foot".equals(Blocks.state(world, x + 13, y, z)),
                "new horizontal and vertical joins keep their original paint · "
                    + Blocks.state(world, x + 9, y, z) + "/" + finish(9, 0) + ", "
                    + Blocks.state(world, x + 13, y, z) + "/" + finish(13, 0));
            put(1, 0, 0, "air");
            put(5, -1, 0, "air");
            put(10, 0, 0, "air");
            put(13, 1, 0, "air");
        });
        test.step(60, () -> {
            door(false, "closes when the last source disappears");
            test.expect(PAINT.equals(finish(0, 0)) && PAINT.equals(finish(5, 0))
                    && "Closed".equals(Blocks.state(world, x + 5, y, z))
                    && PAINT.equals(finish(9, 0)) && PAINT.equals(finish(13, 0)),
                "retraction and disconnection preserve installed finishes");
            put(0, 2, 0, POWER);
        });
        test.step(73, () -> {
            door(true, "opens through the very top of the header");
            put(0, 0, 0, "air");
        });
        test.step(88, () -> {
            test.expect(SignalInputs.level(world, x, y, z) == 0 && Blocks.type(world, x, y + 1, z) == BlockType.EMPTY,
                "removing the base also removes the upper receiver and its live reading");
            put(0, 2, 0, "air");
            put(0, 0, 0, IndustrialDoors.DOOR);
        });
        test.step(103, () -> {
            door(false, "a new installation inherits no old signal");
            test.expect(finish(0, 0).isEmpty(), "a fresh door inherits no earlier cartridge");
        });
    }
}
