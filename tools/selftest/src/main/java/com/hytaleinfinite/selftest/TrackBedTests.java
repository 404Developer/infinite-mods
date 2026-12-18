package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailWorkshopCargo;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.Arrays;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A train lays shoulders uphill on three gauges. An understocked train must skip the whole slope. */
final class TrackBedTests {
    private static final String STONE = "Rock_Stone", PAVING = "Rock_Basalt", HALF = "Rock_Basalt_Half";
    private static final int START = 3, END = 10;
    private static final RotationTuple EASTBOUND = Arrays.stream(RotationTuple.VALUES)
        .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST)
        .findFirst().orElseThrow();

    private final SelfTest test;
    private final World world;
    private final long origin;

    TrackBedTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        origin = pack(x, y, z + 5);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, this::equip);
        test.step(22, this::load);
        test.step(29, this::depart);
        test.step(234, this::inspect);
        test.step(242, this::clear);
        test.step(247, this::sweep);
        test.step(255, this::sweep);
        return 256;
    }

    private long cell(int line, int i) { return offset(origin, i, Math.clamp(i - 5, 0, 2), 9 * line); }
    private static int radius(int line) { return line == 1 ? 2 : 1; }
    private static boolean ramp(int i) { return i == 5 || i == 6; }
    private static int supply(int line) { return line == 2 ? 1 : 10; }
    private void put(long p, String id, Direction face) { test.place(x(p), y(p), z(p), id, face); }

    private void sweep() {
        // Recover the contents released by removing the loaded wagons before they fall into the yards below.
        DroppedItems.collect(world, new Vector3d(x(origin), y(origin) - 12, z(origin) - 5),
            new Vector3d(x(origin) + 16, y(origin) + 8, z(origin) + 24),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    private void clear() {
        for (int line = 0; line < 3; line++) {
            for (int i = START - 1; i <= END; i++) {
                for (int d = -2; d <= 2; d++) {
                    for (int h = 5; h >= -2; h--) {
                        long p = offset(cell(line, i), 0, h, d);
                        if (Blocks.type(world, x(p), y(p), z(p)) != BlockType.EMPTY)
                            Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
                        if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
                    }
                }
            }
        }
    }

    private void build() {
        test.expect(FieldMaterials.halfBlock(new ItemStack(HALF)) && !FieldMaterials.paving(new ItemStack(HALF))
            && !FieldMaterials.halfBlock(new ItemStack(PAVING)), "only lower half blocks finish sloping shoulders");
        for (int line = 0; line < 3; line++) {
            for (int i = START - 1; i <= END; i++) {
                long p = cell(line, i);
                put(offset(p, DOWN), STONE, UP);
                for (int d = -radius(line); d <= radius(line); d++) {
                    if (d != 0) put(offset(p, 0, -2, d), STONE, UP);
                }
                String track = Railways.track(line == 0 ? Rail.STANDARD : line == 1 ? Rail.WIDE : Rail.COMPACT)
                    .get(ramp(i) ? Rail.RAMP : Rail.STRAIGHT);
                test.expect(Blocks.place(world, x(p), y(p), z(p), track, EASTBOUND), "track bed rail " + line + "/" + i);
            }
        }
    }

    private void use(long p, ItemStack item, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (item != null) hand.setItemStackForSlot((short) 0, item);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, expected == PARKED);
        test.expect(result == expected && ItemStack.isEmpty(hand.getItemStack((short) 0)),
            "roller wagon at " + BlockPos.toString(p) + " expected " + expected + ", got " + result);
    }

    private void equip() {
        for (int line = 0; line < 3; line++) {
            long p = cell(line, START);
            use(p, new ItemStack(Railways.WAGON), PARKED);
            put(offset(p, UP), ROLLER, DOWN);
            put(offset(p, 0, 2, 0), CHEST, UP);
        }
    }

    private void load() {
        for (int line = 0; line < 3; line++) {
            long head = offset(cell(line, START), UP), box = offset(head, UP);
            test.expect(Bonds.join(world, head, box) == 1, "glue the paving chest to the roller");
            for (int n = 0; n < 5; n++) MobileWorkshop.configure(world, x(head), y(head), z(head), null, false);
            MobileWorkshop.configure(world, x(head), y(head), z(head), new ItemStack(PAVING), false);
            var roller = MobileTool.at(world, head);
            test.expect(roller != null && "TRACK".equals(roller.operation(ROLLER)) && MobileWorkshop.face(world, head) == DOWN,
                "set the downward roller to follow the track");
            var chest = MobileHold.at(world, x(box), y(box), z(box));
            test.expect(chest != null && chest.port(null).insert(new ItemStack(STONE, 8), false) == 8
                && chest.port(null).insert(new ItemStack(PAVING, 32), false) == 32
                && chest.port(null).insert(new ItemStack(HALF, supply(line)), false) == supply(line), "supply full and half blocks");
        }
    }

    private void depart() {
        for (int line = 0; line < 3; line++) {
            long p = cell(line, START);
            int parts = WagonBody.attach(world, p, false);
            test.expect(parts == 2, "board the paving crew " + line + " with both parts, got " + parts);
            use(p, null, RELEASED);
        }
    }

    private boolean block(long p, String id) {
        var type = Blocks.type(world, x(p), y(p), z(p));
        return id == null ? type == BlockType.EMPTY : type != null && id.equals(Blocks.withoutState(type).getId());
    }

    private static int count(MobileHold chest, String id) {
        return chest.contents().stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void inspect() {
        for (int line = 0; line < 3; line++) {
            int blocks = 0, halves = 0;
            for (int i = START; i < END; i++) {
                long p = cell(line, i);
                test.expect(block(offset(p, DOWN), STONE), "the roller leaves the rail foundation intact");
                for (int d = -radius(line); d <= radius(line); d++) {
                    if (d == 0) continue;
                    boolean fill = !ramp(i) || line != 2, cap = fill && ramp(i);
                    if (fill) blocks++;
                    if (cap) halves++;
                    test.expect(block(offset(p, 0, -1, d), fill ? PAVING : null)
                        && block(offset(p, 0, 0, d), cap ? HALF : null), "track bed section " + line + "/" + i + "/" + d);
                }
            }
            long end = cell(line, END);
            var cargo = RailWorkshopCargo.aboard(Rail.at(world, x(end), y(end), z(end)));
            if (!test.expect(cargo != null && cargo.holds().size() == 1, "roller reaches the summit " + line)) continue;
            var chest = cargo.holds().getFirst();
            test.expect(count(chest, STONE) == 8 && count(chest, PAVING) == 32 - blocks
                && count(chest, HALF) == supply(line) - halves, "charge only placed blocks " + line + " " + chest.contents());
        }
    }
}
