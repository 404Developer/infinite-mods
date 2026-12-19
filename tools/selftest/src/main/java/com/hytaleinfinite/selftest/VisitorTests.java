package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.tutorial.FieldGuide;
import java.util.Collections;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Independent connections at the same workbench and on the same moving floor. */
record VisitorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String GAUGE = "Kinetic_Speed_Gauge";
    private static final String STONE = "Rock_Stone";

    void run(Runnable finish) {
        var a = new PretendPlayer();
        var b = new PretendPlayer(2);
        a.join();
        b.join();
        test.when(() -> a.hasJoined() & b.hasJoined(), 60 * world.getTps(), () -> {
            if (!test.expect(a.hasJoined() && b.hasJoined(), "two operators join the same workshop")) {
                finish.run();
                return;
            }
            test.later(16, () -> guides(a, b, () -> drawings(a, b, () -> slabs(a, b, () -> ride(a, b, finish)))));
        });
    }

    private void hold(PretendPlayer reader, ItemStack stack) {
        var ref = reader.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.getInventory().setItemStackForSlot((short) 0, stack, false);
        if (bar.getActiveSlot() != 0) bar.setActiveSlot((byte) 0, ref, store);
    }

    private void book(PretendPlayer reader, int lane) {
        reader.keepUp(true);
        reader.stand(x + lane + .5, y, z + .5);
        var ref = reader.ref().getReference();
        var store = ref.getStore();
        if (store.getComponent(ref, Player.getComponentType()).getGameMode() == GameMode.Creative) {
            Player.setGameMode(ref, GameMode.Adventure, store);
        }
        store.getComponent(ref, HeadRotation.getComponentType()).setRotation(new Rotation3f());
        hold(reader, new ItemStack(FieldGuide.ITEM));
        test.expect(FieldGuide.open(world, reader.ref()), "open an independent guide in lane " + lane);
    }

    private Set<Integer> models(PretendPlayer reader, String item) {
        var ids = reader.displayNumbers(item);
        ids.removeIf(id -> world.getEntityStore().getRefFromNetworkId(id) != null);
        return ids;
    }

    private void guides(PretendPlayer a, PretendPlayer b, Runnable then) {
        book(a, 0);
        book(b, 2);
        test.later(6, () -> {
            a.click("ModelOpen");
            b.click("ModelOpen");
        });
        test.later(12, () -> {
            var first = models(a, SHAFT);
            var second = models(b, SHAFT);
            test.expect(!first.isEmpty() && !second.isEmpty() && Collections.disjoint(first, second),
                "two simultaneous readers receive disjoint workshop models");
            a.click("ModelNext");
            b.click("ModelPlay");
            test.later(6, () -> {
                test.expect(!models(a, GAUGE).isEmpty() && models(b, GAUGE).isEmpty()
                        && a.text("ModelStep").startsWith("STEP 2") && b.text("ModelStep").startsWith("STEP 1")
                        && b.text("ModelPlayLabel").equals("Play") && a.text("ModelPlayLabel").equals("Pause"),
                    "the new step, play state and added gauge stay private");
                a.dismiss();
            });
            test.later(12, () -> {
                test.expect(!a.hasPage() && models(a, SHAFT).isEmpty() && models(a, GAUGE).isEmpty()
                        && b.hasPage() && second.equals(models(b, SHAFT)),
                    "closing one book removes only its own models");
                b.click("ModelNext");
            });
            test.later(18, () -> {
                test.expect(!models(b, GAUGE).isEmpty() && models(a, GAUGE).isEmpty(),
                    "the remaining reader retains a working independent lesson");
                b.dismiss();
            });
            test.later(24, () -> searches(a, b, then));
        });
    }

    private void searches(PretendPlayer a, PretendPlayer b, Runnable then) {
        test.expect(FieldGuide.recipes(world, a.ref()), "first reader opens the recipe index");
        test.later(5, () -> a.click("SearchSync"));
        test.later(10, () -> a.type("RecipeSearch", "Shaft"));
        test.later(15, () -> {
            a.dismiss();
            test.expect(FieldGuide.recipes(world, b.ref()), "second reader opens the recipe index");
        });
        test.later(20, () -> {
            test.expect(b.text("SearchSyncText").equals("Sync off") && b.text("RecipeSearch").isEmpty(),
                "search sharing does not expose another reader's terms or settings");
            b.click("SearchSync");
        });
        test.later(25, () -> b.type("RecipeSearch", "Cogwheel"));
        test.later(30, () -> {
            b.dismiss();
            test.expect(FieldGuide.recipes(world, a.ref()), "first reader reopens a shared search");
        });
        test.later(35, () -> test.expect(FieldGuide.recipes(world, b.ref()), "second reader reopens a shared search"));
        test.later(40, () -> {
            test.expect(a.text("RecipeSearch").equals("Shaft") && b.text("RecipeSearch").equals("Cogwheel"),
                "nearby readers with search sharing enabled keep separate queries");
            a.dismiss();
            b.dismiss();
        });
        test.later(45, then);
    }

    private void aim(PretendPlayer reader, int lane, int length) {
        test.place(x + lane, y + 1, z + 3, STONE, UP);
        var from = new Vector3i(x, y, z + 10);
        var plan = BlueprintStation.survey(world, from, new Vector3i(from).add(length - 1, 0, 0));
        if (!test.expect(plan != null, "survey a separate " + length + "-block drawing")) return;
        var ref = reader.ref().getReference();
        var store = ref.getStore();
        store.getComponent(ref, HeadRotation.getComponentType()).setRotation(
            Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + lane + .5, y + 1.5, z + 3.5)));
        hold(reader, plan);
    }

    private void drawings(PretendPlayer a, PretendPlayer b, Runnable then) {
        for (int i = 0; i < 3; i++) test.place(x + i, y, z + 10, STONE, UP);
        aim(a, 0, 1);
        aim(b, 2, 3);
        test.later(17, () -> {
            var left = a.blueprint;
            var right = b.blueprint;
            test.expect(left != null && left.blocksChange.length == 1 && left.position.x() == x
                    && right != null && right.blocksChange.length == 3 && right.position.x() == x + 2,
                "nearby players see only their own blueprint and target");
            test.expect(Blocks.type(world, x, y + 1, z + 2) == BlockType.EMPTY
                    && Blocks.type(world, x + 2, y + 1, z + 2) == BlockType.EMPTY,
                "neither private drawing creates a shared block");
            hold(a, new ItemStack(FieldGuide.ITEM));
            test.later(12, () -> {
                test.expect(a.blueprint == null && right != null && b.blueprint == right,
                    "putting one drawing away leaves the other preview intact");
                hold(b, new ItemStack(FieldGuide.ITEM));
            });
            test.later(23, () -> {
                test.expect(b.blueprint == null, "both private drawings clear on release");
                then.run();
            });
        });
    }

    private void ground(PretendPlayer player, int dx, double dy, int lane) {
        player.stand(x + dx + .5, y + dy, z + lane + .5);
        var ref = player.ref().getReference();
        var state = Pushing.states(ref.getStore(), ref);
        if (state != null) {
            state.flying = state.falling = state.fallingFar = state.jumping = false;
            state.onGround = true;
        }
    }

    private boolean at(PretendPlayer player, int dx, double dy, int lane) {
        var ref = player.ref().getReference();
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition()
            .distance(x + dx + .5, y + dy, z + lane + .5) < .05;
    }

    private long[] deck(int dx, int dy) {
        return new long[]{BlockPos.pack(x + dx, y + dy, z), BlockPos.pack(x + dx, y + dy, z + 1)};
    }

    private void slabs(PretendPlayer a, PretendPlayer b, Runnable then) {
        for (int lane = 0; lane < 2; lane++) test.place(x + 12, y, z + lane, "Rock_Stone_Brick_Half", UP);
        var boxes = Blocks.boxes(world, x + 12, y, z);
        test.expect(boxes.length == 1 && Math.abs(boxes[0].max.y - .5) < .001,
            "use the actual half-block collision height for two passengers · " + java.util.Arrays.toString(boxes));
        ground(a, 12, .5, 0);
        ground(b, 12, .5, 1);
        if (!test.expect(BlockMotion.carry(world, deck(12, 0), EAST) && at(a, 13, .5, 0) && at(b, 13, .5, 1),
                "two passengers follow moving lower slabs without snapping to a whole block")) {
            then.run();
            return;
        }
        test.later(10, () -> {
            test.place(x + 13, y + 3, z + 1, STONE, UP);
            test.expect(!BlockMotion.carry(world, deck(13, 0), UP) && at(a, 13, .5, 0) && at(b, 13, .5, 1),
                "one low ceiling stops both half-height landings");
            test.place(x + 13, y + 3, z + 1, "air", UP);
            test.expect(BlockMotion.carry(world, deck(13, 0), UP), "lift the two occupied slabs past their old level");
        });
        test.later(20, () -> {
            var from = deck(13, 1);
            var to = java.util.Map.of(from[0], BlockPos.pack(x + 15, y + 1, z + 3),
                from[1], BlockPos.pack(x + 16, y + 1, z + 3));
            test.expect(at(a, 13, 1.5, 0) && at(b, 13, 1.5, 1) && BlockMotion.carry(world, to, UP, 1),
                "turn the raised slab pair with both passengers");
        });
        test.later(30, () -> {
            test.expect(at(a, 15, 1.5, 3) && at(b, 16, 1.5, 3),
                "both acknowledged passenger positions retain the half-height after a quarter turn");
            then.run();
        });
    }

    private void ride(PretendPlayer a, PretendPlayer b, Runnable then) {
        test.place(x + 8, y, z, STONE, UP);
        test.place(x + 8, y, z + 1, STONE, UP);
        ground(a, 8, 1, 0);
        ground(b, 8, 1, 1);
        test.place(x + 9, y + 2, z + 1, STONE, UP);
        test.expect(!BlockMotion.carry(world, deck(8, 0), EAST) && at(a, 8, 1, 0) && at(b, 8, 1, 1),
            "an obstruction over one landing cancels the whole move before either rider shifts");
        test.place(x + 9, y + 2, z + 1, "air", UP);
        test.expect(BlockMotion.carry(world, deck(8, 0), EAST) && at(a, 9, 1, 0) && at(b, 9, 1, 1),
            "two standing passengers move together with separate landing positions");
        test.later(8, () -> {
            test.expect(at(a, 9, 1, 0) && at(b, 9, 1, 1) && BlockMotion.carry(world, deck(9, 0), UP),
                "both passengers acknowledge the horizontal move before the lift");
        });
        test.later(16, () -> {
            test.expect(at(a, 9, 2, 0) && at(b, 9, 2, 1), "the lift keeps both passengers aboard through acknowledgement");
            Universe.get().removePlayer(b.ref());
        });
        test.later(29, () -> {
            test.expect(b.ref() == null && BlockMotion.carry(world, deck(9, 1), WEST),
                "a disconnected passenger no longer blocks the moving floor");
        });
        test.later(38, () -> {
            test.expect(at(a, 8, 2, 0), "the remaining passenger travels safely after disconnect");
            then.run();
        });
    }
}
