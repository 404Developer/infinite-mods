package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.motion.Chassis;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import com.hytaleinfinite.kinetic.motion.MotionGroup;
import com.hytaleinfinite.kinetic.motion.MotionSettings;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Settings stay with the chassis through movement, they never transfer to a fresh replacement. */
record ChassisTests(SelfTest test, World world, int ox, int oy, int oz) {
    int schedule() {
        test.step(174, this::clear);
        test.step(177, this::build);
        test.step(182, this::testLinear);
        test.step(185, this::testRadius);
        test.step(190, this::replace);
        test.step(194, this::cut);
        test.step(201, this::powered);
        test.step(263, this::clear);
        return 265;
    }

    private long cell(int dx, int dz) {
        return pack(ox + dx, oy, oz + dz);
    }

    private void clear() {
        for (int i = -5; i <= 5; i++) for (int j = -3; j <= 10; j++) for (int h = 2; h >= -1; h--) {
            if (!Blocks.isClear(Blocks.type(world, ox + i, oy + h, oz + j))) {
                test.place(ox + i, oy + h, oz + j, "air", UP);
            }
        }
    }

    private void build() {
        test.place(ox, oy, oz, LinearMotion.CHASSIS, EAST);
        test.place(ox, oy, oz + 1, LinearMotion.CHASSIS, EAST);
        test.place(ox, oy, oz + 2, LinearMotion.CHASSIS, WEST);
        test.place(ox, oy, oz + 7, Bearings.CHASSIS, UP);
        for (int dx : new int[]{-3, -2, -1, 1, 2, 3}) {
            test.place(ox + dx, oy, oz, "Rock_Stone", UP);
            test.place(ox + dx, oy, oz + 7, "Rock_Stone", UP);
        }
        test.place(ox + 1, oy, oz + 8, "Soil_Dirt", UP);
    }

    private void cut() {
        test.place(ox + 2, oy, oz + 4, MobileWorkshop.DRILL, EAST);
        test.place(ox + 3, oy, oz + 4, "Rock_Calcite", UP);
        test.place(ox + 3, oy - 1, oz + 4, "Rock_Stone", UP);
        test.place(ox + 2, oy, oz + 3, LinearMotion.CONTROL, NORTH);
        test.later(4, this::control);
    }

    private void powered() {
        long panel = cell(-4, 4);
        long[] load = {cell(-4, 5), panel};
        test.place(ox - 4, oy, oz + 5, "Rock_Stone", UP);
        test.place(ox - 4, oy, oz + 4, LinearMotion.CONTROL, NORTH);
        test.place(ox - 4, oy, oz + 3, "Signals_Constant", UP);
        test.later(5, () -> {
            test.expect(LinearMotion.paused(world, load), "a powered master panel stops the load without a button press");
            MotionControl.select(world, panel, MobileWorkshop.SAW);
            test.expect(!LinearMotion.paused(world, load) && MobileWorkshop.SAW.equals(MotionControl.disabledTool(world, panel)),
                "a signal on a selected panel disables just the saws");
            test.place(ox - 4, oy, oz + 3, "air", UP);
        });
        test.later(10, () -> {
            test.expect(MotionControl.disabledTool(world, panel) == null, "removing power releases a tool interlock");
            LinearMotion.adjust(world, x(panel), y(panel), z(panel), false);
            test.place(ox - 4, oy, oz + 3, "Signals_Constant", UP);
        });
        test.later(15, () -> test.place(ox - 4, oy, oz + 3, "air", UP));
        test.later(20, () -> test.expect(MobileWorkshop.SAW.equals(MotionControl.disabledTool(world, panel)),
            "a signal cycle leaves a manual tool pause in place"));
    }

    private void control() {
        long panel = cell(2, 3);
        long[] head = {cell(2, 4), panel};
        MotionControl.select(world, panel, MobileWorkshop.DRILL);
        LinearMotion.adjust(world, x(panel), y(panel), z(panel), false);
        test.expect(!LinearMotion.paused(world, head) && MobileWorkshop.DRILL.equals(MotionControl.disabledTool(world, panel)),
            "a panel set to drills switches the tool without braking the load");
        test.expect(WorkshopStep.prepare(world, head, EAST, new LongOpenHashSet(), false, true, head[0]).blocked()
            && WorkshopStep.prepare(world, head, WEST, new LongOpenHashSet(), false, true, head[0]).ready()
            && "Rock_Calcite".equals(Blocks.type(world, ox + 3, oy, oz + 4).getId()),
            "a disabled cutter leaves rock untouched and can travel the clear way");
        MotionControl.select(world, panel, MobileWorkshop.SAW);
        test.expect(MobileWorkshop.DRILL.equals(MotionControl.disabledTool(world, panel)), "no retargeting a paused panel");
        LinearMotion.adjust(world, x(panel), y(panel), z(panel), false);
        MotionControl.select(world, panel, MobileWorkshop.SAW);
        LinearMotion.adjust(world, x(panel), y(panel), z(panel), false);
        test.expect(MobileWorkshop.SAW.equals(MotionControl.disabledTool(world, panel)), "switch just the saws off instead");
        var type = ChunkStore.REGISTRY.getData().getResourceType("KineticMotionSettings");
        var saved = (MotionSettings) world.getChunkStore().getStore().getResource(type);
        var data = MotionSettings.CODEC.encode(saved, new ExtraInfo());
        test.expect(data.equals(MotionSettings.CODEC.encode(MotionSettings.CODEC.decode(data, new ExtraInfo()), new ExtraInfo()))
            && data.equals(MotionSettings.CODEC.encode(saved.clone(), new ExtraInfo())),
            "a tool filter and chassis settings survive the same save");
        test.when(() -> WorkshopStep.prepare(world, head, EAST,
                new LongOpenHashSet(), false, true, head[0]).ready(), 49, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, ox + 3, oy, oz + 4)),
                "an unboxed drill cuts calcite without a cargo inventory");
            test.later(4, () -> {
                var bin = ContainerPort.of(new SimpleItemContainer((short) 6));
                int drops = DroppedItems.collect(world, new Vector3d(ox + 1, oy - 2, oz + 2),
                    new Vector3d(ox + 5, oy + 4, oz + 6), bin);
                test.expect(drops > 0, "a bare cutter leaves the actual drop loose");
                if (!test.expect(MobileWorkshop.translate(world, head, WEST), "move a drill and its selected control")) return;
                long next = offset(panel, WEST);
                long[] moved = {offset(head[0], WEST), next};
                Bonds.relocate(world, head, moved);
                test.expect(!LinearMotion.paused(world, moved) && MobileWorkshop.SAW.equals(MotionControl.disabledTool(world, next)),
                    "the active tool filter travels with its panel");
                LinearMotion.adjust(world, x(next), y(next), z(next), false);
                MotionControl.select(world, next, MobileWorkshop.SAW);
                LinearMotion.adjust(world, x(next), y(next), z(next), false);
                test.expect(LinearMotion.paused(world, moved) && MotionControl.disabledTool(world, next) == null,
                    "the same sample clears the filter and restores the whole-load brake");
            });
        });
    }

    private void testLinear() {
        long first = cell(0, 0), other = cell(0, 1);
        LinearMotion.adjust(world, ox, oy, oz, false);
        LinearMotion.adjust(world, ox, oy, oz, false);
        Chassis.use(world, first, false);
        Chassis.use(world, first, true);
        var setting = Chassis.get(world, first, false);
        test.expect(setting.limit() == 2 && setting.faces() == Chassis.Faces.BOTH
            && Chassis.get(world, other, false).equals(setting)
            && Chassis.get(world, cell(0, 2), false).faces() == Chassis.Faces.FRONT,
            "copy two-sided reach only to adjoining chassis with the same orientation");
        long[] parts = MotionGroup.discover(world, first);
        test.expect(parts.length == 7 && Arrays.stream(parts).allMatch(p -> Math.abs(x(p) - ox) <= 2),
            "a two-sided chassis carries two blocks on each face and leaves the next ones behind");
        Chassis.use(world, first, false);
        test.expect(MotionGroup.discover(world, first).length == 5, "a back-only chassis releases its front row");
        var type = ChunkStore.REGISTRY.getData().getResourceType("KineticMotionSettings");
        var resource = (MotionSettings) world.getChunkStore().getStore().getResource(type);
        var data = MotionSettings.CODEC.encode(resource, new ExtraInfo());
        var copy = MotionSettings.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(MotionSettings.CODEC.encode(copy, new ExtraInfo()))
            && data.equals(MotionSettings.CODEC.encode(resource.clone(), new ExtraInfo())),
            "chosen reach and pickup faces round-trip through a world save");
        var moved = Arrays.stream(parts).map(p -> offset(p, UP)).toArray();
        if (test.expect(BlockMotion.carry(world, parts, UP), "move the complete bank of chassis")) {
            Bonds.relocate(world, parts, moved);
            test.expect(Chassis.get(world, offset(first, UP), false).faces() == Chassis.Faces.BACK
                && Chassis.get(world, offset(other, UP), false).equals(setting)
                && Chassis.get(world, first, false).reach() == 0, "the chassis settings travel with the platform");
        }
    }

    private void testRadius() {
        long hub = cell(0, 7);
        test.expect(MotionGroup.discover(world, hub).length == 8, "a radial chassis carries connected blocks beyond its neighbors");
        LinearMotion.adjust(world, ox, oy, oz + 7, false);
        LinearMotion.adjust(world, ox, oy, oz + 7, false);
        long[] disc = MotionGroup.discover(world, hub);
        test.expect(disc.length == 6 && Arrays.stream(disc).anyMatch(p -> p == cell(1, 8)),
            "radius two includes a connected diagonal and leaves the third block behind");
        Chassis.use(world, hub, false);
        test.expect(MotionGroup.discover(world, hub).length == 8, "a radial chassis resets to server reach");
    }

    private void replace() {
        long p = offset(cell(0, 0), UP);
        test.place(x(p), y(p), z(p), "air", UP);
        test.place(x(p), y(p), z(p), LinearMotion.CHASSIS, EAST);
        test.expect(Chassis.get(world, p, false).reach() == 0 && Chassis.get(world, p, false).faces() == Chassis.Faces.FRONT,
            "a replacement chassis never inherits the old pickup faces");
    }
}
