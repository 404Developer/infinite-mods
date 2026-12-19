package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.DoorDisplays;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A window follows the carried box. A player cannot keep using a removed or distant box. */
record CargoPageTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BAR = "Ingredient_Bar_Iron";
    private static final String STICK = "Ingredient_Stick";

    void use(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        test.place(x, y, z, MobileWorkshop.CHEST, UP);
        test.later(4, () -> {
            var box = MobileHold.at(world, x, y, z);
            if (!test.expect(box != null && box.port(null).insert(new ItemStack(BAR, 7), false) == 7
                    && moving(player), "open mobile cargo with a live player during a bearing turn")) {
                visit.finish();
                return;
            }
            visit.give(2, new ItemStack(STICK, 5));
            test.later(5, () -> {
                test.expect(player.slots("Cargo0").equals(List.of("7 " + BAR))
                    && player.slots("Cargo26").equals(List.of("")) && "1 / 27".equals(player.text("Used")),
                    "mobile cargo sends all twenty-seven slots and the occupied count");
                test.expect(MobileWorkshop.translate(world, new long[]{BlockPos.pack(x, y, z)}, EAST),
                    "a chest can travel while its page is open");
                test.place(x, y, z, MobileWorkshop.CHEST, UP);
                player.click("Cargo0", 0, true);
                player.click("Storage", 2, false);
            });
            test.later(13, () -> {
                var old = MobileHold.at(world, x, y, z);
                var live = MobileHold.at(world, x + 1, y, z);
                test.expect(old != null && old.contents().isEmpty() && live != null
                    && live.contents().equals(List.of(new ItemStack(BAR, 6), new ItemStack(STICK, 5)))
                    && visit.count(BAR) == 1 && visit.count(STICK) == 0, "item clicks follow the real chest through a step");
                test.expect(BlockPos.toString(BlockPos.pack(x + 1, y, z)).equals(player.text("Position"))
                    && "2 / 27".equals(player.text("Used")), "the page updates the position and stack count");
                player.stand(x + 14.5, y + 2, z + .5);
                player.click("Cargo0", 0, false);
            });
            test.later(23, () -> {
                test.expect(!player.hasPage() && visit.count(BAR) == 1, "moving beyond twelve blocks closes cargo and rejects a stale click");
                test.place(x, y, z, "air", UP);
                test.place(x + 1, y, z, "air", UP);
                shared(player, visit);
            });
        });
    }

    private boolean moving(PretendPlayer player) {
        long chest = BlockPos.pack(x, y, z), axle = BlockPos.offset(chest, 3, 0, 0);
        var actor = player.ref().getReference();
        var states = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType()).getMovementStates();
        boolean crouched = states.crouching;
        try {
            if (!DoorDisplays.show(world, axle, new long[]{chest}, new String[]{MobileWorkshop.CHEST},
                    new int[]{Blocks.rotation(world, x, y, z).index()}, .5)) return false;
            var prop = DoorDisplays.at(world, axle, 0);
            if (prop == null) return false;
            var store = prop.getStore();
            var actions = store.getComponent(prop, Interactions.getComponentType());
            test.expect(actions != null && "Kinetic_Moving_Use".equals(actions.getInteractionId(InteractionType.Use)),
                    "the interpolated chest advertises the moving use action");
            var pos = new Vector3d(store.getComponent(prop, TransformComponent.getComponentType()).getPosition());
            int tx = (int) Math.floor(pos.x), tz = (int) Math.floor(pos.z);
            states.crouching = true;
            player.stand(pos.x + .1, y + 7, pos.z);
            test.expect(!aim(actor, prop, pos), "an out-of-reach moving chest stays closed");
            player.stand(pos.x + .1, y + 2, pos.z);
            test.expect(!aim(actor, prop, new Vector3d(x + .5, y + .5, z + .5)),
                    "the hidden grid cell is not the moving chest");
            test.place(tx, y + 1, tz, "Rock_Stone", UP);
            test.expect(!aim(actor, prop, pos), "a solid block in front of the visible chest stops use");
            test.place(tx, y + 1, tz, "air", UP);
            boolean opened = aim(actor, prop, pos);
            test.expect(opened && !aim(actor, prop, pos), "one physical use cannot run twice on a moving chest");
            return opened;
        } finally {
            states.crouching = crouched;
            DoorDisplays.clear(world, axle);
        }
    }

    static boolean aim(Ref<EntityStore> actor, Ref<EntityStore> prop, Vector3d at) {
        var store = actor.getStore();
        var eye = BlockHit.eye(store, actor);
        store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(eye, at));
        boolean[] used = new boolean[1];
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, prop);
                used[0] = MovingUse.use(buffer, context);
            }
        });
        return used[0];
    }

    private void standalone(PretendPlayer player, StorageScreenTests.Visit visit, long from, String wood) {
        long axle = BlockPos.offset(from, -2, 0, 0);
        int turn = Blocks.rotation(world, x + 2, y, z).index();
        try {
            var actor = player.ref().getReference();
            long cover = BlockPos.offset(from, UP);
            boolean shown = DoorDisplays.show(world, axle, new long[]{from, cover},
                    new String[]{wood, "Rock_Stone"}, new int[]{turn, 0}, .5);
            var target = DoorDisplays.at(world, axle, 0);
            if (!test.expect(shown && target != null, "draw the moving wooden box and its cover")) {
                visit.finish();
                return;
            }
            var at = new Vector3d(actor.getStore().getComponent(target, TransformComponent.getComponentType()).getPosition());
            player.stand(at.x + .1, y + 2, at.z);
            test.expect(!aim(actor, target, at), "a carried cover also blocks the use ray");
            boolean clear = DoorDisplays.show(world, axle, new long[]{from}, new String[]{wood}, new int[]{turn}, .5);
            var uncovered = DoorDisplays.at(world, axle, 0);
            test.expect(clear && uncovered != null && aim(actor, uncovered, at),
                    "use the fitted wooden box directly, with no mobile chest on the carrier");
        } finally {
            DoorDisplays.clear(world, axle);
        }
        test.later(4, () -> {
            test.expect(player.hasPage() && player.slots("Cargo0").equals(List.of("3 " + STICK))
                    && BlockMotion.carry(world, new long[]{from}, WEST), "a viewed box can travel alone");
            player.click("Cargo0", 0, true);
        });
        test.later(10, () -> {
            var live = BlockMotion.storage(world, BlockPos.offset(from, WEST));
            test.expect(visit.count(STICK) == 2 && live != null && new ItemStack(STICK, 2).equals(live.getItemStack((short) 0)),
                    "wooden cargo opened mid-turn transfers exactly one item from the next landing");
            if (live != null) live.clear();
            player.dismiss();
            test.place(x + 1, y, z, "air", UP);
            test.place(x + 2, y, z, "air", UP);
            test.later(3, () -> lever(player, visit));
        });
    }

    private void lever(PretendPlayer player, StorageScreenTests.Visit visit) {
        String lever = "Signals_Lever";
        player.stand(x + .5, y + 4, z + .5);
        test.place(x - 1, y, z, "Kinetic_Creative_Motor", EAST);
        KineticSource.set(world, x - 1, y, z, 0);
        for (int i = 0; i <= 2; i++) test.place(x + i, y, z, LinearMotion.GANTRY, EAST);
        test.place(x, y + 1, z, MobileWorkshop.CAR, UP);
        test.place(x, y + 2, z, lever, UP);
        test.later(4, () -> {
            // Blocks commit one cell before their visible models finish the step.
            long car = BlockPos.pack(x + 1, y + 1, z);
            test.expect(KineticSource.set(world, x - 1, y, z, 64), "power the lever carriage");
            test.when(() -> !GantryDisplays.scenery(world, car).isEmpty(), 30, () -> {
                var parts = GantryDisplays.scenery(world, car);
                var actor = player.ref().getReference();
                boolean used = false;
                if (parts.size() == 1) {
                    var prop = parts.getFirst();
                    var center = actor.getStore().getComponent(prop, TransformComponent.getComponentType()).getPosition();
                    player.stand(center.x + .1, center.y + 1.5, center.z);
                    used = aim(actor, prop, new Vector3d(center).add(0, -.25, 0));
                }
                test.expect(used && SignalFittings.control(lever).read(world, BlockPos.offset(car, UP)) == 1,
                        "flip the visible lever while the work carriage is travelling · parts " + parts.size() + " · used " + used);
            });
        });
        test.later(65, () -> {
            test.expect(SignalFittings.control(lever).read(world, BlockPos.pack(x + 2, y + 2, z)) == 1,
                    "the lever selected on the moving carriage is on at the far stop");
            KineticSource.set(world, x - 1, y, z, 0);
            for (int i = -1; i <= 2; i++) for (int h = 2; h >= 0; h--) {
                if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z))) test.place(x + i, y + h, z, "air", UP);
            }
            fittings(player, visit);
        });
    }

    private void fittings(PretendPlayer player, StorageScreenTests.Visit visit) {
        String[] ids = {MobileWorkshop.TANK, LinearMotion.CONTROL, "Furniture_Crude_Door"};
        for (int i = 0; i < ids.length; i++) test.place(x + i, y, z, ids[i], UP);
        for (int n = 0; n < ids.length; n++) {
            int i = n;
            test.later(4 + 3 * n, () -> {
                var actor = player.ref().getReference();
                var store = actor.getStore();
                var hand = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
                byte active = hand.getActiveSlot();
                short slot = (short) Math.max(0, active);
                var items = hand.getInventory();
                long part = BlockPos.pack(x + i, y, z), axle = BlockPos.offset(part, 3, 0, 0);
                try {
                    if (active < 0) hand.setActiveSlot((byte) slot, actor, store);
                    if (i == 0) items.setItemStackForSlot(slot, new ItemStack(LiquidMeasure.WATER), false);
                    int turn = Blocks.rotation(world, x + i, y, z).index();
                    var cells = i == 2 ? new long[]{part, BlockPos.offset(part, UP)} : new long[]{part};
                    var names = i == 2 ? new String[]{ids[i], ids[i]} : new String[]{ids[i]};
                    int[] turns = i == 2 ? new int[]{turn, turn} : new int[]{turn};
                    boolean shown = DoorDisplays.show(world, axle, cells, names, turns, .5);
                    var prop = DoorDisplays.at(world, axle, 0);
                    var hit = prop == null ? null : store.getComponent(prop, BoundingBox.getComponentType());
                    if (!test.expect(shown && hit != null, "expose the moving target for " + ids[i])) return;
                    var box = hit.getBoundingBox();
                    var point = new Vector3d(box.min).add(box.max).mul(.5)
                            .add(store.getComponent(prop, TransformComponent.getComponentType()).getPosition());
                    player.stand(point.x + .08, point.y + 1.8, point.z);
                    boolean used = aim(actor, prop, point);
                    String state = Blocks.state(world, x + i, y, z);
                    switch (i) {
                        case 0 -> test.expect(used && new ItemStack(LiquidMeasure.BUCKET).equals(items.getItemStack(slot))
                                && MobileHold.at(world, x, y, z).amount() == 1000, "empty a water bucket into a tank mid-swing");
                        case 1 -> test.expect(used && "Paused".equals(state), "latch the moving control · " + state);
                        case 2 -> test.expect(used && state.startsWith("OpenDoor")
                                && DoorDisplays.at(world, axle, 1) == null, "open the single two-block door mid-swing · " + state);
                    }
                } finally {
                    items.removeItemStackFromSlot(slot, false);
                    if (active < 0) hand.setActiveSlot(active, actor, store);
                    DoorDisplays.clear(world, axle);
                }
            });
        }
        test.later(15, () -> {
            for (int i = 0; i < ids.length; i++) test.place(x + i, y, z, "air", UP);
            visit.finish();
        });
    }

    private void shared(PretendPlayer player, StorageScreenTests.Visit visit) {
        String wood = "Furniture_Crude_Chest_Small";
        long anchor = BlockPos.pack(x, y, z), box = BlockPos.offset(anchor, EAST), to = BlockPos.offset(box, EAST);
        for (int i = 0; i < 3; i++) {
            if (!Blocks.isClear(Blocks.type(world, x + i, y, z))) test.place(x + i, y, z, "air", UP);
            if (Blocks.isClear(Blocks.type(world, x + i, y - 1, z))) test.place(x + i, y - 1, z, "Rock_Stone", UP);
        }
        test.place(x, y, z, MobileWorkshop.CHEST, UP);
        test.place(x + 1, y, z, wood, UP);
        test.later(5, () -> {
            var slots = BlockMotion.storage(world, box);
            if (!test.expect(slots != null && ItemStack.isEmpty(slots.addItemStack(new ItemStack(STICK, 9)).getRemainder())
                && Bonds.join(world, anchor, box) == 1 && visit.open(world, MobileWorkshop.CHEST, new Vector3i(x, y, z)),
                "open a mobile chest attached to an ordinary wooden box")) {
                visit.finish();
                return;
            }
            test.later(4, () -> {
                test.expect("1 / 2".equals(player.text("PageNumber")), "the cargo window includes the glued wooden chest");
                player.click("Next");
                player.click("Cargo0", 0, false);
            });
            test.later(10, () -> {
                test.expect(visit.count(STICK) == 0 && player.slots("Cargo0").equals(List.of("9 " + STICK)),
                    "a click queued with the page turn cannot take items from the next chest");
                long[] from = {anchor, box};
                boolean moved = MobileWorkshop.translate(world, from, EAST);
                if (moved) Bonds.relocate(world, from, new long[]{box, to});
                test.expect(moved, "move the open wooden inventory and its mobile neighbour together");
                player.click("Cargo0", 0, true);
            });
            test.later(16, () -> {
                var live = BlockMotion.storage(world, to);
                test.expect(player.hasPage() && BlockPos.toString(to).equals(player.text("Position"))
                    && visit.count(STICK) == 1 && live != null && new ItemStack(STICK, 8).equals(live.getItemStack((short) 0)),
                    "the original window follows the wooden chest through overlapping carrier cells");
                if (live != null) live.clear();
                Bonds.release(world, box);
                test.place(x + 2, y, z, "air", UP);
                test.place(x + 2, y, z, wood, UP);
                var replacement = BlockMotion.storage(world, to);
                test.expect(replacement != null && replacement != live
                    && ItemStack.isEmpty(replacement.addItemStack(new ItemStack(STICK, 3)).getRemainder())
                    && Bonds.join(world, box, to) == 1, "replace and reglue a different wooden chest at the same position");
                player.click("Cargo0", 0, false);
            });
            test.later(23, () -> {
                var replacement = BlockMotion.storage(world, to);
                test.expect(!player.hasPage() && visit.count(STICK) == 1 && replacement != null
                    && new ItemStack(STICK, 3).equals(replacement.getItemStack((short) 0)), "the replacement cannot inherit the stale page");
                Bonds.release(world, box);
                test.place(x + 1, y, z, "air", UP);
                standalone(player, visit, to, wood);
            });
        });
    }
}
