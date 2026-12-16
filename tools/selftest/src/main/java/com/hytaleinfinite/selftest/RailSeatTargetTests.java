package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSeatTargets;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.Direction.*;

/** Native Use on a train prop must not need a target block or choose a neighbouring chair. */
final class RailSeatTargetTests {
    private static final String SEAT = "Kinetic_Seat";
    private static final String CAB = "Kinetic_Train_Controls";
    private static final short SLOT = 0;
    private record Stand(int x, int z, Direction facing, String fitting) {}
    private static final List<Stand> FITTED = List.of(new Stand(5, 5, EAST, CAB), new Stand(15, 5, WEST, SEAT),
        new Stand(5, 15, NORTH, SEAT), new Stand(5, 23, SOUTH, CAB));
    private static final Stand GLUED = new Stand(17, 17, EAST, CAB);

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Ref<EntityStore>> props = new ArrayList<>();

    RailSeatTargetTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, () -> {
            for (var bay : FITTED) prepare(bay);
            prepare(GLUED);
        });
        test.step(4, () -> {
            for (var bay : FITTED) track(bay);
            track(GLUED);
            test.place(x + GLUED.x, y + 1, z + GLUED.z, CAB, UP);
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 1, SEAT, UP);
        });
        test.step(9, () -> {
            for (var bay : FITTED) {
                park(bay);
                test.expect(RailRiders.fitting(world, x + bay.x, y, z + bay.z, hand(bay.fitting), SLOT),
                    "fit a directly selectable seat facing " + bay.facing);
            }
            park(GLUED);
            long pos = BlockPos.pack(x + GLUED.x, y, z + GLUED.z);
            long cab = BlockPos.offset(pos, UP);
            test.expect(Bonds.join(world, cab, BlockPos.offset(cab, SOUTH)) == 1
                && WagonBody.attach(world, pos, false) == 2, "carry two independently selectable seats");
        });
        test.step(15, () -> {
            for (var bay : FITTED) {
                props.add(find(bay, false));
                test.expect(RailOrders.wrench(world, x + bay.x, y, z + bay.z, false) == RailOrders.Result.REVERSED,
                    "change ends on parked stand facing " + bay.facing);
            }
            find(GLUED, false);
            find(GLUED, true);
        });
        test.step(22, () -> {
            for (int i = 0; i < FITTED.size(); i++) {
                var bay = FITTED.get(i);
                var visible = find(bay, false);
                test.expect(visible != null && visible.equals(props.get(i)),
                    "reversal preserves the exact Use target facing " + bay.facing);
            }
        });
        return 23;
    }

    private void prepare(Stand bay) {
        for (int i = x + bay.x - 2; i <= x + bay.x + 2; i++) {
            for (int j = z + bay.z - 2; j <= z + bay.z + 4; j++) {
                for (int h = y - 1; h <= y + 4; h++) {
                    Blocks.place(world, i, h, j, h < y ? "Rock_Stone" : "air", RotationTuple.NONE);
                    if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
                }
            }
        }
    }

    private void track(Stand bay) {
        var turn = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == bay.facing).findFirst().orElseThrow();
        for (int step = -1; step <= 1; step++) {
            test.expect(Blocks.place(world, x + bay.x + step * bay.facing.dx, y, z + bay.z + step * bay.facing.dz,
                "Kinetic_Rail", turn), "lay boarding test track facing " + bay.facing);
        }
    }

    private static SimpleItemContainer hand(String item) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot(SLOT, new ItemStack(item, 1));
        return hand;
    }

    private void park(Stand bay) {
        test.expect(RailOrders.use(world, x + bay.x, y, z + bay.z, hand(CartWorks.BOGIE), SLOT, true)
            == RailOrders.Result.PARKED, "park the boarding test bogie facing " + bay.facing);
    }

    @Nullable
    private Ref<EntityStore> find(Stand bay, boolean passenger) {
        int dx = bay.x, dz = bay.z + (passenger ? 1 : 0);
        String id = passenger ? SEAT : bay.fitting;
        var matches = new ArrayList<Ref<EntityStore>>();
        var store = world.getEntityStore().getStore();
        store.forEachChunk(Interactable.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var block = entities.getComponent(ref, BlockEntity.getComponentType());
                var pose = entities.getComponent(ref, TransformComponent.getComponentType());
                if (block != null && id.equals(block.getBlockTypeKey()) && pose != null
                    && pose.getPosition().distanceSquared(x + dx + .5, y + 1.5, z + dz + .5) < .0001) {
                    matches.add(ref);
                }
            }
        });
        if (!test.expect(matches.size() == 1, "one native target on " + id + " at " + dx + ", " + dz
            + " facing " + bay.facing + " found " + matches.size())) return null;
        var ref = matches.getFirst();
        var actions = store.getComponent(ref, Interactions.getComponentType());
        var key = actions == null ? null : actions.getInteractionId(InteractionType.Use);
        var root = key == null ? null : RootInteraction.getAssetMap().getAsset(key);
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        test.expect(root != null && root.toPacket().requireNewClick && root.getInteractionIds().length == 1
            && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof RailSeatTargets.Board
            && "kinetic.interactionHints.board".equals(actions.getInteractionHint())
            && store.getComponent(ref, Intangible.getComponentType()) == null
            && store.getComponent(ref, NetworkId.getComponentType()) != null && bounds != null
            && bounds.getBoundingBox().containsPosition(0, -.125, 0)
            && bounds.getBoundingBox().containsPosition(0, .4, 0),
            "native Use covers cushion and backrest on " + id + " facing " + bay.facing);
        return ref;
    }

    /** Supply the native entity hit only, deliberately no rail position. */
    private boolean press(Ref<EntityStore> actor, @Nullable Ref<EntityStore> seat) {
        if (seat == null) return false;
        boolean[] used = new boolean[1];
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, seat);
                used[0] = RailSeatTargets.use(buffer, context);
            }
        });
        return used[0];
    }

    void use(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        var bay = FITTED.getFirst();
        player.keepUp(true);
        player.stand(x + GLUED.x + .5, y, z + GLUED.z + 3.5);
        test.later(3, () -> {
            test.expect(!press(actor, props.getFirst()), "cannot board a remote cab by its entity ID");
            var passenger = find(GLUED, true);
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 2, "Rock_Stone", UP);
            test.expect(!press(actor, passenger), "a platform wall blocks the direct seat hit");
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 2, "air", UP);
            test.expect(press(actor, passenger), "request the glued chair beside the controls");
        });
        test.later(8, () -> {
            var store = actor.getStore();
            var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
            test.expect(RailRiders.riding(world, actor) && store.getComponent(actor, MountedComponent.getComponentType()) != null
                && !player.hasPage() && feet.distanceSquared(x + GLUED.x + .5, y + 1, z + GLUED.z + 1.5) < .01,
                "the hit selects the passenger chair even with a free cab beside it");
            RailRiders.leave(world, actor);
        });
        test.later(14, () -> player.stand(x + bay.x + .5, y, z + bay.z + 2.5));
        test.later(18, () -> test.expect(press(actor, find(bay, false)), "use the reversed fitted cab directly"));
        test.later(23, () -> {
            test.expect(RailRiders.riding(world, actor) && player.hasPage(), "a direct cab hit opens the driver panel");
            if (player.hasPage()) player.click("Close");
            else RailRiders.leave(world, actor);
        });
        test.later(30, () -> {
            var old = find(bay, false);
            var hand = new SimpleItemContainer((short) 1);
            test.expect(RailRiders.fitting(world, x + bay.x, y, z + bay.z, hand, SLOT)
                && new ItemStack(CAB, 1).equals(hand.getItemStack(SLOT)) && !press(actor, old),
                "taking back one paid cab invalidates its hit before the next render pass");
            test.later(3, () -> {
                test.expect(old != null && !old.isValid() && !RailRiders.riding(world, actor),
                    "no selectable ghost after removing a cab");
                then.run();
            });
        });
    }
}
