package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.joml.Vector3d;

/** Move below a real pinned, quarter-turned strip. The material and selected scroll must travel too. */
record MobilePrintTests(SelfTest test, World world, int x, int y, int z) {
    private long head(int step) { return BlockPos.pack(x, y + 1, z + step); }
    private MobileHold chest(int step) { return MobileHold.at(world, x + 1, y + 1, z + step); }

    private WorkshopStep.Result step(int index, boolean end) {
        long[] load = {head(index), BlockPos.offset(head(index), Direction.EAST)};
        return WorkshopStep.run(world, load, Direction.SOUTH, new LongOpenHashSet(), end, true);
    }

    private void finish(Runnable then) {
        for (int i = 0; i <= 3; i++) {
            var hold = chest(i);
            if (hold != null) {
                var port = hold.port(null);
                if (port != null) for (var stack : hold.contents()) port.extract(stack.getQuantity(), s -> true, false);
            }
            test.place(x, y + 1, z + i, "air", Direction.UP);
            test.place(x + 1, y + 1, z + i, "air", Direction.UP);
            test.place(x, y, z + i, "air", Direction.UP);
        }
        then.run();
    }

    private void mine(PretendPlayer player, Runnable then) {
        test.place(x, y + 1, z, MobileWorkshop.DEPLOYER, Direction.SOUTH);
        test.place(x + 1, y + 1, z, MobileWorkshop.CHEST, Direction.UP);
        test.place(x, y + 1, z + 1, "Rock_Stone", Direction.UP);
        test.later(5, () -> {
            var pick = new ItemStack("Tool_Pickaxe_Iron").withMaxDurability(20).withDurability(20);
            MobileWorkshop.configure(world, x, y + 1, z, pick, false, player.ref());
            var tool = MobileTool.at(world, head(0));
            test.expect("STRIKE".equals(tool.operation(MobileWorkshop.DEPLOYER))
                    && MobileWorkshop.face(world, head(0)) == Direction.SOUTH && chest(0).port(null).insert(pick, false) == 1,
                "a forward-facing mobile hand accepts an iron pick");
            var last = new WorkshopStep.Result[] {step(0, false)};
            test.expect(!last[0].blocked() && !last[0].moved(), "the leading tool waits for a paid strike · " + last[0].status());
            test.when(() -> {
                if (!last[0].blocked() && !last[0].moved()) last[0] = step(0, false);
                return last[0].blocked() || last[0].moved();
            }, 110, () -> {
                var hold = chest(1);
                test.expect(last[0].moved() && hold != null
                        && hold.contents().stream().anyMatch(s -> pick.getItemId().equals(s.getItemId()) && s.getDurability() < 20)
                        && hold.contents().contains(new ItemStack("Rock_Stone_Cobble"))
                        && MobileWorkshop.DEPLOYER.equals(Blocks.withoutState(Blocks.type(world, x, y + 1, z + 1)).getId()),
                    "the hand clears the leading cell, returns the worn pick and takes the cobble · " + last[0].status());
                finish(() -> test.later(5, () -> strike(player, then)));
            });
        });
    }

    private void strike(PretendPlayer player, Runnable then) {
        test.place(x, y + 1, z, MobileWorkshop.DEPLOYER, Direction.DOWN);
        test.place(x + 1, y + 1, z, MobileWorkshop.CHEST, Direction.UP);
        test.place(x, y - 1, z, "Rock_Stone", Direction.UP);
        for (Direction side : Direction.ALL) if (side.dy == 0) test.place(x + side.dx, y, z + side.dz, "Rock_Stone", Direction.UP);
        test.later(5, () -> {
            var sword = new ItemStack("Weapon_Sword_Iron").withMaxDurability(20).withDurability(20);
            MobileWorkshop.configure(world, x, y + 1, z, sword, false, player.ref());
            var store = world.getEntityStore().getStore();
            var npc = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + .5, y + .01, z + .5), new Rotation3f());
            test.expect(npc != null && chest(0).port(null).insert(sword, false) == 1, "prepare a mobile sword stroke");
            test.later(3, () -> {
                var target = npc == null ? null : npc.first();
                var stats = target == null || !target.isValid() ? null : store.getComponent(target, EntityStatMap.getComponentType());
                int hp = DefaultEntityStatTypes.getHealth();
                float before = stats == null ? 0 : stats.get(hp).get();
                var result = new WorkshopStep.Result[]{step(0, true)};
                test.expect(before > 0 && !result[0].finished() && !result[0].blocked() && chest(0).contents().contains(sword),
                    "a side strike winds up before disassembly without charging for a hit");
                // Service the carrier every tick. A live target can leave the work cell during a long pause.
                test.when(() -> {
                    result[0] = step(0, true);
                    return result[0].finished() || result[0].blocked();
                }, world.getTps(), () -> {
                    var pose = target != null && target.isValid() ? store.getComponent(target, TransformComponent.getComponentType()) : null;
                    var tool = MobileTool.at(world, head(0));
                    test.expect(result[0].finished() && tool != null && tool.done()
                            && stats != null && (!target.isValid() || stats.get(hp).get() < before)
                            && chest(0).contents().contains(sword.withDurability(19)) && step(0, true).finished()
                            && chest(0).contents().contains(sword.withDurability(19)),
                        "exactly one melee stroke wears the sword in cargo · " + result[0].status()
                            + " · " + (tool == null ? "missing hand" : tool.status())
                            + " · target " + (pose == null ? "gone" : pose.getPosition()) + " · " + chest(0).contents());
                    if (npc != null && npc.first().isValid()) store.removeEntity(npc.first(), RemoveReason.REMOVE);
                    for (Direction side : Direction.ALL) if (side.dy == 0) test.place(x + side.dx, y, z + side.dz, "air", Direction.UP);
                    test.place(x, y - 1, z, "air", Direction.UP);
                    finish(() -> test.later(5, () -> standard(player, then)));
                });
            });
        });
    }

    private void standard(PretendPlayer player, Runnable then) {
        test.place(x, y + 1, z, Deployer.BLOCK, Direction.UP);
        test.place(x + 1, y + 1, z, MobileWorkshop.CHEST, Direction.UP);
        for (int i : new int[]{0, 2}) test.place(x, y - 1, z + i, "Kinetic_Fluid_Tank", Direction.UP);
        var empty = new ItemStack(LiquidMeasure.BUCKET);
        test.later(5, () -> {
            var arm = Deployer.at(world, x, y + 1, z);
            arm.bind(player.ref().getUuid());
            var first = FluidLookup.find(world, x, y - 1, z, Direction.UP);
            var second = FluidLookup.find(world, x, y - 1, z + 2, Direction.UP);
            test.expect(MobileWorkshop.face(world, head(0)) == Direction.DOWN && arm.mounted().extended()
                    && Deployers.filter(world, x, y + 1, z, empty) && arm.insert(empty, false) == 1
                    && chest(0).port(null).insert(empty, false) == 1 && first.insert("Water", 1200, false) == 1200
                    && second.insert("Water", 1300, false) == 1300, "fit a standard Deployer with a held bucket and a spare");
            var state = new WorkshopStep.Result[] {step(0, false)};
            test.expect(!state[0].moved() && !state[0].blocked() && empty.equals(arm.hand()),
                "the standard arm keeps its supply through windup · " + state[0].status());
            test.when(() -> {
                if (!state[0].moved() && !state[0].blocked()) state[0] = step(0, false);
                return state[0].moved() || state[0].blocked();
            }, 60, () -> {
                var next = Deployer.at(world, x, y + 1, z + 1);
                var filled = new ItemStack(LiquidMeasure.WATER);
                boolean carried = test.expect(next != null && next.hand() == null && next.products().isEmpty()
                        && player.ref().getUuid().equals(next.owner()) && next.supply().equals(empty.getItemId())
                        && first.amount() == 200 && chest(1).contents().equals(java.util.List.of(empty, filled)),
                    "the arm stores the filled bucket in cargo while keeping its owner and supply filter · " + state[0].status());
                if (!carried || !test.expect(step(1, false).moved(), "the hand travels across a gap without spending its spare")) {
                    clearStandard(then);
                    return;
                }
                test.expect(!arm.canInsert() && !arm.canExtract() && arm.insert(empty, false) == 0
                        && arm.extract(1, s -> true, false) == null,
                    "a cached port on the previous arm cannot add or duplicate its supplies");
                test.expect(Deployers.filter(world, x, y + 1, z + 2, null), "clear the filter to use compatible cargo");
                step(2, true);
                test.when(() -> step(2, true).finished(), 60, () -> {
                    var last = Deployer.at(world, x, y + 1, z + 2);
                    test.expect(last != null && last.hand() == null && second.amount() == 300 && last.products().isEmpty()
                            && chest(2).contents().stream().filter(s -> filled.getItemId().equals(s.getItemId()))
                                .mapToInt(ItemStack::getQuantity).sum() == 2,
                        "an unfiltered arm finds the spare and returns both full buckets to the travelling hold");
                    test.later(5, () -> {
                        var loose = new SimpleItemContainer((short) 12);
                        DroppedItems.collect(world, new Vector3d(x - 2, y - 4, z - 2),
                            new Vector3d(x + 3, y + 4, z + 5), ContainerPort.of(loose));
                        test.expect(com.hytaleinfinite.api.item.Containers.stacks(loose).stream()
                                .noneMatch(s -> s.getItemId().equals(filled.getItemId())),
                            "moving the standard arm never scatters a second bucket");
                        clearStandard(then);
                    });
                });
            });
        });
    }

    private void clearStandard(Runnable then) {
        for (int i = 0; i <= 2; i++) {
            var arm = Deployer.at(world, x, y + 1, z + i);
            if (arm != null) for (var product : arm.products()) arm.extract(product.getQuantity(), s -> true, false);
            test.place(x, y - 1, z + i, "air", Direction.UP);
        }
        finish(then);
    }

    private void operate(PretendPlayer player, Runnable then) {
        test.place(x, y + 1, z, MobileWorkshop.DEPLOYER, Direction.DOWN);
        test.place(x + 1, y + 1, z, MobileWorkshop.CHEST, Direction.UP);
        test.place(x, y, z, "Kinetic_Fluid_Tank", Direction.UP);
        test.place(x, y - 1, z + 1, "Rock_Stone", Direction.UP);
        test.place(x, y, z + 1, "Deco_Lantern", Direction.UP);
        test.later(5, () -> {
            var sample = new ItemStack(LiquidMeasure.BUCKET);
            MobileWorkshop.configure(world, x, y + 1, z, sample, false, player.ref());
            var tool = MobileTool.at(world, head(0));
            var source = FluidLookup.find(world, x, y, z, Direction.UP);
            test.expect("USE".equals(tool.operation(MobileWorkshop.DEPLOYER))
                    && chest(0).port(null).insert(sample, false) == 1 && source != null && source.insert("Water", 1120, false) == 1120,
                "use a real bucket supplied by the traveling chest");
            var first = step(0, false);
            test.expect(!first.moved() && !first.blocked(), "a mobile use stroke winds up · " + first.status());
            var last = new WorkshopStep.Result[] {first};
            test.when(() -> {
                if (!last[0].moved() && !last[0].blocked()) last[0] = step(0, false);
                return last[0].moved() || last[0].blocked();
            }, 40, () -> {
                if (!test.expect(last[0].moved() && chest(1) != null, "the moving hand clears the tank · "
                        + last[0].status() + " · " + tool.status() + " · " + (source == null ? -1 : source.amount()))) {
                    finish(then);
                    return;
                }
                test.expect(source != null && source.amount() == 120
                        && chest(1).contents().equals(java.util.List.of(new ItemStack(LiquidMeasure.WATER))),
                    "one bucket of water returns to the moving hold");
                MobileWorkshop.configure(world, x, y + 1, z + 1, sample, false, player.ref());
                test.expect(MobileTool.at(world, head(1)).sample().isEmpty() && !step(1, true).finished(),
                    "clear the sample to operate a control with an empty hand");
                test.later(12, () -> {
                    test.expect(step(1, true).finished() && "Off".equals(Blocks.state(world, x, y, z + 1))
                            && chest(1).contents().equals(java.util.List.of(new ItemStack(LiquidMeasure.WATER))),
                        "the moving control stroke toggles a lantern without spending cargo");
                    test.place(x, y - 1, z + 1, "air", Direction.UP);
                    finish(() -> test.later(5, () -> mine(player, then)));
                });
            });
        });
    }

    private void build(PretendPlayer player, Runnable then) {
        test.place(x, y + 1, z, MobileWorkshop.DEPLOYER, Direction.DOWN);
        test.place(x + 1, y + 1, z, MobileWorkshop.CHEST, Direction.UP);
        for (int i = 0; i < 2; i++) test.place(x, y - 1, z + i, "Rock_Stone", Direction.UP);
        test.later(4, () -> {
            var sample = new ItemStack("Kinetic_Shaft");
            MobileWorkshop.configure(world, x, y + 1, z, sample, false, player.ref());
            var tool = MobileTool.at(world, head(0));
            var load = sample.withQuantity(2);
            test.expect("BUILD".equals(tool.operation(MobileWorkshop.DEPLOYER))
                    && player.ref().getUuid().equals(tool.operator()) && chest(0).port(null).insert(load, false) == 2,
                "sample a shaft and bind its operator to a moving build head");
            test.expect(!step(0, false).moved(), "an oriented part takes one stroke");
            test.later(10, () -> {
                var move = step(0, false);
                if (!test.expect(move.moved() && chest(1) != null, "shaft builder and cargo advance together")) {
                    finish(then);
                    return;
                }
                var next = MobileTool.at(world, head(1));
                test.expect(sample.getItemId().equals(Blocks.type(world, x, y, z).getId())
                        && chest(1).contents().equals(java.util.List.of(sample)) && player.ref().getUuid().equals(next.operator()),
                    "spend exactly one shaft and carry the operator with the head");
                step(1, true);
                var cargo = chest(1).port(null);
                test.expect(sample.equals(cargo.extract(1, sample::equals, false)), "take out the next supply during a stroke");
                test.later(10, () -> {
                    test.expect(step(1, true).finished() && Blocks.type(world, x, y, z + 1) == BlockType.EMPTY,
                        "the moving hand cannot place a missing supply");
                    for (int i = 0; i < 2; i++) test.place(x, y - 1, z + i, "air", Direction.UP);
                    finish(() -> test.later(5, () -> operate(player, then)));
                });
            });
        });
    }

    void run(PretendPlayer player, ItemStack sheet, ItemStack other, Runnable then) {
        test.place(x, y + 1, z, MobileWorkshop.DEPLOYER, Direction.DOWN);
        test.place(x + 1, y + 1, z, MobileWorkshop.CHEST, Direction.UP);
        test.later(4, () -> {
            var tool = MobileTool.at(world, head(0));
            if (!test.expect(tool != null && chest(0) != null && sheet != null, "set up an overhead drawing carriage")) {
                finish(then);
                return;
            }
            MobileWorkshop.configure(world, x, y + 1, z, other, false, player.ref());
            test.expect(!"PRINT".equals(tool.operation(MobileWorkshop.DEPLOYER)), "an unpinned drawing cannot program the head");
            MobileWorkshop.configure(world, x, y + 1, z, sheet, false, player.ref());
            var cargo = chest(0).port(null);
            test.expect("PRINT".equals(tool.operation(MobileWorkshop.DEPLOYER))
                && MobileWorkshop.face(world, head(0)) == Direction.DOWN
                && cargo.insert(new ItemStack("Rock_Sandstone_Brick", 2), false) == 2 && cargo.insert(other, false) == 1,
                "the operator binds the exact pin and loads cargo");
            test.expect(step(0, true).finished() && Blocks.type(world, x, y, z) == BlockType.EMPTY,
                "a different drawing in the hold cannot redirect a print");
            test.expect(cargo.insert(sheet, false) == 1 && !step(0, false).moved()
                && Blocks.type(world, x, y, z) == BlockType.EMPTY, "an eligible cell starts one paid stroke");
            test.later(10, () -> {
                Fluids.set(world, x, y, z, "Water_Source", 8);
                var visit = step(0, false);
                if (!test.expect(visit.moved() && chest(1) != null, "the deployer and chest move together · " + visit.status())) {
                    finish(then);
                    return;
                }
                var moved = chest(1).port(null);
                test.expect(Fluids.fluid(world, x, y, z) == null, "the traveling print head clears water at impact");
                test.expect("Rock_Sandstone_Brick".equals(Blocks.type(world, x, y, z).getId())
                    && chest(1).contents().contains(new ItemStack("Rock_Sandstone_Brick"))
                    && chest(1).contents().contains(sheet), "placed the last drawn block first, paying once and keeping the drawing");
                test.expect(step(1, true).finished() && Blocks.type(world, x, y, z + 1) == BlockType.EMPTY,
                    "a different material never substitutes for missing basalt");
                moved.insert(new ItemStack("Rock_Basalt"), false);
                test.expect(!step(1, true).finished() && sheet.equals(moved.extract(1, sheet::equals, false)),
                    "withdraw the pinned drawing during the next stroke");
                test.later(10, () -> {
                    test.expect(step(1, true).finished() && Blocks.type(world, x, y, z + 1) == BlockType.EMPTY
                        && chest(1).contents().contains(new ItemStack("Rock_Basalt")), "an interrupted visit spends no basalt");
                    moved.insert(sheet, false);
                    step(1, true);
                    test.later(10, () -> {
                        test.expect(step(1, true).finished() && "Rock_Basalt".equals(Blocks.type(world, x, y, z + 1).getId())
                            && !chest(1).contents().contains(new ItemStack("Rock_Basalt"))
                            && chest(1).contents().contains(sheet), "resupply the same drawing and finish the next cell");
                        finish(() -> test.later(5, () -> build(player, then)));
                    });
                });
            });
        });
    }
}
